package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.OnUserEarnedRewardListener
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/** Why a rewarded ad cannot be shown right now (honest UI, no eternal "loading"). */
enum class RewardedUnavailableReason {
    ADS_DISABLED,
    BLANK_UNIT_ID,
    CONSENT_DENIED,
    NOT_LOADED_YET,
    LOAD_FAILED,
    SHOW_FAILED,
    NO_ACTIVITY,
    COOLDOWN,
    DAILY_CAP,
}

/** Honest, specific toast text for each unavailable reason, in the app language. */
fun RewardedUnavailableReason.userMessage(
    strings: com.barshon.dak.ui.theme.DakStrings,
): String = when (this) {
    RewardedUnavailableReason.ADS_DISABLED,
    RewardedUnavailableReason.BLANK_UNIT_ID,
    RewardedUnavailableReason.NO_ACTIVITY,
    -> strings.adUnavailable
    RewardedUnavailableReason.CONSENT_DENIED -> strings.adConsentToast
    RewardedUnavailableReason.NOT_LOADED_YET -> strings.adNotReadyToast
    RewardedUnavailableReason.LOAD_FAILED,
    RewardedUnavailableReason.SHOW_FAILED,
    -> strings.adLoadFailToast
    RewardedUnavailableReason.COOLDOWN -> strings.adCooldownToast
    RewardedUnavailableReason.DAILY_CAP -> strings.adDailyCapToast
}.let { base ->
    // Diagnostics (v46): a load/show failure toast carries the exact
    // AdMob error code (e.g. 3 = no fill) so it can be reported as-is.
    if (this == RewardedUnavailableReason.LOAD_FAILED ||
        this == RewardedUnavailableReason.SHOW_FAILED
    ) {
        AdManager.lastAdLoadErrors.value[AdPlacement.REWARDED]
            ?.let { "$base (code ${it.code})" } ?: base
    } else {
        base
    }
}

/** Ad placement a load error belongs to (diagnostics, v46). */
enum class AdPlacement(val label: String) {
    BANNER("banner"),
    INTERSTITIAL("interstitial"),
    REWARDED("rewarded"),
}

/** Last AdMob load/show error for one placement (diagnostics, v46). */
data class AdLoadErrorInfo(
    val placement: AdPlacement,
    val code: Int,
    val message: String,
)

/**
 * Retry delay after the [attempt]-th consecutive fullscreen load failure
 * (0-based): 30s -> 60s -> 120s, then capped at 120s. Retries do NOT
 * stop after a fixed number of attempts — a no-fill streak (new
 * mediation, limited serving) must recover on its own while the app is
 * in use, at most one request every two minutes per placement.
 */
fun adRetryDelayMs(attempt: Int): Long = when {
    attempt <= 0 -> 30_000L
    attempt == 1 -> 60_000L
    else -> 120_000L
}

/**
 * Milliseconds left of the interstitial cooldown. Prefers the monotonic
 * (elapsed-realtime) delta when it is usable — same boot, so it survives
 * process death — and falls back to the wall-clock delta clamped into
 * `[0, cooldown]`, so clock manipulation can neither stretch the cooldown
 * beyond its length nor (same boot) skip it.
 */
fun interstitialCooldownRemainingMs(
    lastShownWallMs: Long,
    lastShownElapsedMs: Long,
    nowWallMs: Long,
    nowElapsedMs: Long,
    cooldownSec: Int,
): Long {
    val cooldownMs = cooldownSec.coerceAtLeast(0) * 1000L
    if (cooldownMs == 0L || lastShownWallMs <= 0L) return 0L
    val deltaMs = if (lastShownElapsedMs > 0L && nowElapsedMs >= lastShownElapsedMs) {
        nowElapsedMs - lastShownElapsedMs
    } else {
        (nowWallMs - lastShownWallMs).coerceIn(0L, cooldownMs)
    }
    return (cooldownMs - deltaMs).coerceAtLeast(0L)
}

/**
 * Milliseconds left of the rewarded-ad cooldown (minimum gap between two
 * shown rewarded ads, IVT safety). Same clock rules as the interstitial
 * cooldown: monotonic delta preferred, wall-clock fallback clamped.
 */
fun rewardedCooldownRemainingMs(
    lastShownWallMs: Long,
    lastShownElapsedMs: Long,
    nowWallMs: Long,
    nowElapsedMs: Long,
    cooldownSec: Int,
): Long = interstitialCooldownRemainingMs(
    lastShownWallMs = lastShownWallMs,
    lastShownElapsedMs = lastShownElapsedMs,
    nowWallMs = nowWallMs,
    nowElapsedMs = nowElapsedMs,
    cooldownSec = cooldownSec,
)

/**
 * True when today's shown-rewarded count has reached the daily cap.
 * A stored count from a previous day never blocks today. Fail-safe: a
 * non-positive [dailyCap] means the default cap, never "unlimited".
 */
fun rewardedDailyCapReached(
    storedDayKey: String?,
    storedCount: Int,
    todayKey: String,
    dailyCap: Int,
): Boolean {
    val cap = if (dailyCap <= 0) RemoteAdConfig.DEFAULT_REWARDED_DAILY_CAP else dailyCap
    if (storedDayKey != todayKey) return false
    return storedCount >= cap
}

/**
 * `(dayKey, count)` after one more rewarded ad is shown today: increments
 * today's count, or resets to 1 when the stored count is from another day.
 */
fun nextRewardedDailyState(
    storedDayKey: String?,
    storedCount: Int,
    todayKey: String,
): Pair<String, Int> =
    if (storedDayKey == todayKey) todayKey to (storedCount.coerceAtLeast(0) + 1)
    else todayKey to 1

/** Local calendar-day key (`yyyy-MM-dd`) for the rewarded daily cap. */
fun rewardedDayKey(nowWallMs: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        .format(java.util.Date(nowWallMs))

/**
 * Wall-clock "now" for the rewarded daily cap, resistant to winding the
 * clock forward to reset the cap: when the last shown ad's monotonic
 * anchor is usable (same boot), now is extrapolated from that anchor
 * (`lastWall + elapsedDelta`), so a forward (or backward) clock jump
 * does not move the cap day. After a reboot the anchor is unusable and
 * the wall clock is trusted again — without a server clock that case
 * cannot be fully closed, and the 900s cooldown still applies.
 */
fun effectiveRewardedNowMs(
    lastShownWallMs: Long,
    lastShownElapsedMs: Long,
    nowWallMs: Long,
    nowElapsedMs: Long,
): Long =
    if (lastShownWallMs > 0L && lastShownElapsedMs > 0L && nowElapsedMs >= lastShownElapsedMs) {
        lastShownWallMs + (nowElapsedMs - lastShownElapsedMs)
    } else {
        nowWallMs
    }

/**
 * AdMob Manager (`AdManager`):
 * - Initializes `MobileAds` ONLY when the remote config has loaded
 *   (`RemoteAdsManager.configLoaded`, cache or fetch — P0-5 fail-closed),
 *   `ConsentManager.canRequestAds(context)` and `admobEnabled` are all true.
 * - Adaptive Banner helper (`getAdaptiveBannerAdSize`) used ONLY at the bottom of the Home Screen
 *   (banner is Home-only: never in the lobby, strictly hidden on `GameTableScreen`, and
 *   disposed while any modal overlay covers Home so it cannot impress obscured).
 * - Preloaded Interstitial ONLY at `MATCH_OVER` ("Play Again" / "Home") respecting the 180s (`interstitialCooldownSec`) cooldown.
 * - Preloaded Rewarded Video Ad (`RewardedAd`) to unlock premium Table Themes and background songs
 *   for 1 hour (max 2 ads per hour per item) and 1-time Offline single-player "Undo".
 */
object AdManager {

    private const val TAG = "DakAdManager"
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isInitialized = false

    private val _isInitializedState = MutableStateFlow(false)

    /** True only after the `MobileAds.initialize` callback has completed. Banner loads gate on this. */
    val isInitializedState: StateFlow<Boolean> = _isInitializedState.asStateFlow()

    /**
     * True from the moment an interstitial show is claimed until its
     * dismiss/failure callback fires `onContinue`. A second match-over tap
     * in that window must be dropped, not treated as "no ad ready" (which
     * would start the rematch/home transition under the rising ad and then
     * fire `onContinue` a second time on dismiss).
     */
    private val interstitialShowInFlight = AtomicBoolean(false)

    /**
     * Placement gate (item 4): an interstitial may only show after a
     * match has actually ended in this process. [noteMatchOver] arms
     * exactly one show opportunity; [showInterstitialIfReady] consumes
     * it whether or not an ad is ready. This makes "never on first
     * open, never mid-match/lobby" a code invariant instead of relying
     * on call sites alone — a stray call from Home/lobby/gameplay just
     * continues without an ad.
     */
    @Volatile
    private var matchOverArmed: Boolean = false

    /** Call when the match-over screen is reached (once per match). */
    fun noteMatchOver() {
        matchOverArmed = true
    }

    /** Call when leaving match-over without the interstitial path. */
    fun clearMatchOverArm() {
        matchOverArmed = false
    }

    @Volatile
    private var isInitializing = false

    /** Generation of the current MobileAds init attempt (timeout guard). */
    @Volatile
    private var initAttempt: Int = 0

    private var initTimeoutRunnable: Runnable? = null

    private const val MOBILE_ADS_INIT_TIMEOUT_MS = 10_000L

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoadingInterstitial = false

    @Volatile
    private var lastInterstitialShownElapsedMs: Long = 0L

    @Volatile
    private var lastInterstitialShownWallMs: Long = 0L

    @Volatile
    private var cooldownLoadedFromPrefs: Boolean = false

    @Volatile
    private var appContextRef: Context? = null

    private const val PREFS_NAME = "dak_ad_state"
    private const val PREF_KEY_LAST_INTERSTITIAL_WALL_MS = "last_interstitial_shown_wall_ms"
    private const val PREF_KEY_LAST_INTERSTITIAL_ELAPSED_MS = "last_interstitial_shown_elapsed_ms"
    private const val PREF_KEY_LAST_REWARDED_WALL_MS = "last_rewarded_shown_wall_ms"
    private const val PREF_KEY_LAST_REWARDED_ELAPSED_MS = "last_rewarded_shown_elapsed_ms"
    private const val PREF_KEY_REWARDED_DAY_KEY = "rewarded_shown_day_key"
    private const val PREF_KEY_REWARDED_DAY_COUNT = "rewarded_shown_day_count"
    private const val PREF_KEY_PENDING_REWARD = "pending_reward_key"

    /**
     * Reward earned in THIS process whose dismiss callback has not run
     * yet. The persisted pending reward is only consumed on a later
     * process start; in-process, the dismiss callback owns the grant.
     */
    @Volatile
    private var pendingRewardEarnedThisProcess: Boolean = false

    @Volatile
    private var lastRewardedShownWallMs: Long = 0L

    @Volatile
    private var lastRewardedShownElapsedMs: Long = 0L

    @Volatile
    private var rewardedDayKeyStored: String? = null

    @Volatile
    private var rewardedDayCount: Int = 0

    @Volatile
    private var rewardedStateLoadedFromPrefs: Boolean = false

    @Volatile
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var isLoadingRewarded = false

    private val _isRewardedAdReady = MutableStateFlow(false)
    val isRewardedAdReady: StateFlow<Boolean> = _isRewardedAdReady.asStateFlow()

    /** True while a fullscreen ad (rewarded/interstitial) is on screen. */
    private val _isFullscreenAdShowing = MutableStateFlow(false)
    val isFullscreenAdShowing: StateFlow<Boolean> = _isFullscreenAdShowing.asStateFlow()

    /** True after a rewarded load failure until a load succeeds again. */
    @Volatile
    private var rewardedLoadFailed: Boolean = false

    @Volatile
    private var rewardedRetryAttempt: Int = 0

    private val _lastAdLoadErrors =
        MutableStateFlow<Map<AdPlacement, AdLoadErrorInfo>>(emptyMap())

    /**
     * Last AdMob load/show error per placement (v46 diagnostics), shown
     * in Settings and as a toast suffix. Cleared per placement on the
     * next successful load. Empty map = no failure seen this process.
     */
    val lastAdLoadErrors: StateFlow<Map<AdPlacement, AdLoadErrorInfo>> =
        _lastAdLoadErrors.asStateFlow()

    /** Records a load/show failure for [placement] (banner calls this too). */
    fun recordAdLoadError(placement: AdPlacement, code: Int, message: String) {
        _lastAdLoadErrors.value = _lastAdLoadErrors.value +
            (placement to AdLoadErrorInfo(placement, code, message.take(160)))
    }

    /** Clears [placement]'s recorded error after a successful load. */
    fun recordAdLoadSuccess(placement: AdPlacement) {
        if (placement in _lastAdLoadErrors.value) {
            _lastAdLoadErrors.value = _lastAdLoadErrors.value - placement
        }
    }

    @Volatile
    private var interstitialRetryAttempt: Int = 0

    @Volatile
    private var interstitialRetryRunnable: Runnable? = null

    @Volatile
    private var rewardedRetryRunnable: Runnable? = null

    /**
     * Initializes `MobileAds` ONLY when both `ConsentManager.canRequestAds(context)` and `cfg.admobEnabled` are true.
     */
    fun initializeIfAllowed(context: Context) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        appContextRef = appContext
        loadPersistedInterstitialCooldown(appContext)
        loadPersistedRewardedState(appContext)
        if (!RemoteAdsManager.configLoaded.value ||
            !cfg.anyAdMobPlacementEnabled || !ConsentManager.canRequestAds(appContext)
        ) {
            return
        }
        if (isInitialized) {
            preloadInterstitial(appContext, cfg.interstitialAdUnitId)
            preloadRewardedAd(appContext, cfg.rewardedAdUnitId)
            return
        }
        if (isInitializing) return
        isInitializing = true
        val attempt = ++initAttempt
        // Init-hang guard: if the SDK callback never fires, reset
        // isInitializing after a bounded wait so a later trigger can
        // retry instead of ads being dead for the whole process. A late
        // callback from the timed-out attempt still marks init complete
        // (the SDK did initialize); preloads are idempotent.
        val timeout = Runnable {
            if (attempt == initAttempt && isInitializing && !isInitialized) {
                isInitializing = false
                Log.w(TAG, "MobileAds init callback timed out; will retry on next trigger")
            }
        }
        initTimeoutRunnable = timeout
        mainHandler.postDelayed(timeout, MOBILE_ADS_INIT_TIMEOUT_MS)

        runCatching {
            MobileAds.initialize(appContext) {
                initTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                initTimeoutRunnable = null
                isInitializing = false
                isInitialized = true
                _isInitializedState.value = true
                Log.d(TAG, "MobileAds initialized with UMP consent & mediation")
                preloadInterstitial(appContext, RemoteAdsManager.config.value.interstitialAdUnitId)
                preloadRewardedAd(appContext, RemoteAdsManager.config.value.rewardedAdUnitId)
            }
        }.onFailure { err ->
            initTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            initTimeoutRunnable = null
            isInitializing = false
            Log.w(TAG, "MobileAds initialization error: ${err.message}")
        }
    }

    fun initialize(context: Context) {
        initializeIfAllowed(context)
    }

    /**
     * Computes an anchored Adaptive Banner `AdSize` for the bottom of the Home Screen (Home-only).
     */
    fun getAdaptiveBannerAdSize(context: Context, maxWidthDp: Int = 360): AdSize {
        val displayMetrics = context.resources.displayMetrics
        val screenWidthDp = (displayMetrics.widthPixels / displayMetrics.density).toInt()
        val targetWidthDp = minOf(screenWidthDp, maxWidthDp).coerceIn(280, 520)
        return runCatching {
            AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, targetWidthDp)
        }.getOrDefault(AdSize.BANNER)
    }

    fun isInterstitialCooldownElapsed(
        cooldownSec: Int = RemoteAdsManager.config.value.interstitialCooldownSec,
    ): Boolean = interstitialCooldownRemainingMs(
        lastShownWallMs = lastInterstitialShownWallMs,
        lastShownElapsedMs = lastInterstitialShownElapsedMs,
        nowWallMs = System.currentTimeMillis(),
        nowElapsedMs = SystemClock.elapsedRealtime(),
        cooldownSec = cooldownSec,
    ) == 0L

    /** Restores the persisted cooldown once, so restarting the app cannot skip it. */
    private fun loadPersistedInterstitialCooldown(context: Context) {
        if (cooldownLoadedFromPrefs) return
        cooldownLoadedFromPrefs = true
        runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            lastInterstitialShownWallMs =
                prefs.getLong(PREF_KEY_LAST_INTERSTITIAL_WALL_MS, 0L)
            lastInterstitialShownElapsedMs =
                prefs.getLong(PREF_KEY_LAST_INTERSTITIAL_ELAPSED_MS, 0L)
        }
    }

    private fun persistInterstitialShown(context: Context) {
        lastInterstitialShownWallMs = System.currentTimeMillis()
        lastInterstitialShownElapsedMs = SystemClock.elapsedRealtime()
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(PREF_KEY_LAST_INTERSTITIAL_WALL_MS, lastInterstitialShownWallMs)
                .putLong(PREF_KEY_LAST_INTERSTITIAL_ELAPSED_MS, lastInterstitialShownElapsedMs)
                // commit: the spent cooldown must survive process death.
                .commit()
        }
    }

    /** Restores persisted rewarded cooldown/cap state once (restart-proof). */
    private fun loadPersistedRewardedState(context: Context) {
        if (rewardedStateLoadedFromPrefs) return
        rewardedStateLoadedFromPrefs = true
        runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            lastRewardedShownWallMs = prefs.getLong(PREF_KEY_LAST_REWARDED_WALL_MS, 0L)
            lastRewardedShownElapsedMs = prefs.getLong(PREF_KEY_LAST_REWARDED_ELAPSED_MS, 0L)
            rewardedDayKeyStored = prefs.getString(PREF_KEY_REWARDED_DAY_KEY, null)
            rewardedDayCount = prefs.getInt(PREF_KEY_REWARDED_DAY_COUNT, 0)
        }
    }

    /**
     * Records one actually-shown rewarded ad (called from
     * `onAdShowedFullScreenContent`, never on tap or load failure):
     * starts the cooldown and increments today's daily-cap count.
     */
    private fun persistRewardedShown(context: Context) {
        // Anchor on the clock-jump-resistant effective now, so winding
        // the wall clock forward cannot move the daily-cap day.
        val nowWallMs = effectiveRewardedNowMs(
            lastShownWallMs = lastRewardedShownWallMs,
            lastShownElapsedMs = lastRewardedShownElapsedMs,
            nowWallMs = System.currentTimeMillis(),
            nowElapsedMs = SystemClock.elapsedRealtime(),
        )
        lastRewardedShownWallMs = nowWallMs
        lastRewardedShownElapsedMs = SystemClock.elapsedRealtime()
        val (dayKey, count) = nextRewardedDailyState(
            storedDayKey = rewardedDayKeyStored,
            storedCount = rewardedDayCount,
            todayKey = rewardedDayKey(nowWallMs),
        )
        rewardedDayKeyStored = dayKey
        rewardedDayCount = count
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(PREF_KEY_LAST_REWARDED_WALL_MS, lastRewardedShownWallMs)
                .putLong(PREF_KEY_LAST_REWARDED_ELAPSED_MS, lastRewardedShownElapsedMs)
                .putString(PREF_KEY_REWARDED_DAY_KEY, dayKey)
                .putInt(PREF_KEY_REWARDED_DAY_COUNT, count)
                // commit: cap/cooldown spent must survive process death
                // (apply() could lose the increment if the process dies
                // while the fullscreen ad is up).
                .commit()
        }
    }

    /**
     * Persists an earned-but-not-yet-dismissed reward (theme/song key,
     * e.g. `theme:NEON_NIGHT`) with commit(), so if the process dies
     * while the fullscreen ad is still up the grant is not lost even
     * though the daily cap/cooldown were already spent at show time.
     */
    private fun persistPendingReward(context: Context, rewardKey: String) {
        pendingRewardEarnedThisProcess = true
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_KEY_PENDING_REWARD, rewardKey)
                .commit()
        }
    }

    private fun clearPendingReward(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(PREF_KEY_PENDING_REWARD)
                .commit()
        }
    }

    /**
     * Consumes a pending reward left by a previous process (earned, then
     * the process died before dismiss). Returns its key exactly once —
     * cleared with commit() before the caller grants it, so it can
     * neither double-grant nor double-spend the cap (the cap was counted
     * at show time and is not counted again). Returns null when the
     * reward was earned in this process (dismiss callback owns it).
     */
    fun consumePendingReward(context: Context): String? {
        if (pendingRewardEarnedThisProcess) return null
        return runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val key = prefs.getString(PREF_KEY_PENDING_REWARD, null)
                ?.takeIf { it.isNotBlank() } ?: return@runCatching null
            prefs.edit().remove(PREF_KEY_PENDING_REWARD).commit()
            key
        }.getOrNull()
    }

    fun preloadInterstitial(
        context: Context,
        adUnitId: String = RemoteAdsManager.config.value.interstitialAdUnitId,
    ) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        appContextRef = appContext
        loadPersistedInterstitialCooldown(appContext)
        if (!RemoteAdsManager.configLoaded.value || !cfg.isInterstitialEnabled) {
            return
        }
        if (!ConsentManager.canRequestAds(appContext)) {
            return
        }
        if (!isInitialized) {
            initializeIfAllowed(appContext)
            return
        }
        if (interstitialAd != null || isLoadingInterstitial) {
            return
        }

        val loadBlock = {
            if (interstitialAd == null && !isLoadingInterstitial) {
                isLoadingInterstitial = true
                val adRequest = AdRequest.Builder().build()
                InterstitialAd.load(
                    appContext,
                    adUnitId,
                    adRequest,
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            interstitialAd = ad
                            isLoadingInterstitial = false
                            interstitialRetryAttempt = 0
                            recordAdLoadSuccess(AdPlacement.INTERSTITIAL)
                            Log.d(TAG, "Interstitial ad preloaded for $adUnitId")
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            interstitialAd = null
                            isLoadingInterstitial = false
                            recordAdLoadError(
                                AdPlacement.INTERSTITIAL,
                                loadAdError.code,
                                loadAdError.message,
                            )
                            Log.w(
                                TAG,
                                "Interstitial failed to load: code=${loadAdError.code}, msg=${loadAdError.message}",
                            )
                            scheduleInterstitialRetry()
                        }
                    },
                )
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            loadBlock()
        } else {
            mainHandler.post(loadBlock)
        }
    }

    /**
     * Backoff retry after an interstitial load failure (v46; previously
     * a failed preload stayed dead until the next match-over tap).
     * Same schedule as rewarded: 30s -> 60s -> 120s capped, continuing
     * while the app is in use. One pending retry at a time; every gate
     * is re-checked at fire time by [preloadInterstitial].
     */
    private fun scheduleInterstitialRetry() {
        val context = appContextRef ?: return
        interstitialRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        val delayMs = adRetryDelayMs(interstitialRetryAttempt)
        interstitialRetryAttempt++
        val retry = Runnable {
            interstitialRetryRunnable = null
            val cfg = RemoteAdsManager.config.value
            if (RemoteAdsManager.configLoaded.value && cfg.isInterstitialEnabled &&
                ConsentManager.canRequestAds(context)
            ) {
                preloadInterstitial(context, cfg.interstitialAdUnitId)
            }
        }
        interstitialRetryRunnable = retry
        mainHandler.postDelayed(retry, delayMs)
    }

    /**
     * Shows the preloaded Interstitial ONLY at `MATCH_OVER` ("Play Again" / "Home")
     * if UMP consent is granted, `admobEnabled` is true, and the 180s (`interstitialCooldownSec`) cooldown has elapsed.
     */
    fun showInterstitialIfReady(
        activity: Activity?,
        onContinue: () -> Unit,
    ) {
        // Double-tap race: a show is already claimed and its ad has been
        // consumed, so a later call would see `ad == null` and continue
        // immediately under the fullscreen ad. Drop it instead — the first
        // call's dismiss/failure fires the single `onContinue`.
        if (interstitialShowInFlight.get()) {
            Log.d(TAG, "Interstitial show already in flight; dropping duplicate continue")
            return
        }
        if (!matchOverArmed) {
            // Not a post-match transition (first open / mid-match /
            // lobby): never show, just continue.
            Log.d(TAG, "Interstitial not armed (no match just ended); continuing without ad")
            onContinue()
            return
        }
        // One opportunity per finished match, consumed even when no ad
        // is ready / cooldown blocks the show.
        matchOverArmed = false
        val cfg = RemoteAdsManager.config.value
        val ad = interstitialAd
        if (activity != null) {
            loadPersistedInterstitialCooldown(activity)
            // Kill-switch recheck: bounded background refresh if stale.
            RemoteAdsManager.refreshIfStaleAsync(activity.applicationContext)
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed ||
            !RemoteAdsManager.configLoaded.value ||
            !cfg.isInterstitialEnabled ||
            !ConsentManager.canRequestAds(activity) ||
            !isInterstitialCooldownElapsed(cfg.interstitialCooldownSec) ||
            ad == null
        ) {
            if (activity != null && RemoteAdsManager.configLoaded.value && cfg.isInterstitialEnabled && ConsentManager.canRequestAds(activity)) {
                preloadInterstitial(activity.applicationContext, cfg.interstitialAdUnitId)
            }
            onContinue()
            return
        }

        // Claim the show BEFORE consuming the ad, so any concurrent/later
        // call observes the in-flight flag rather than a null ad. If the
        // claim fails, another call already owns the single onContinue.
        if (!interstitialShowInFlight.compareAndSet(false, true)) {
            Log.d(TAG, "Interstitial show already claimed; dropping duplicate continue")
            return
        }
        interstitialAd = null
        var handled = false
        fun finishOnce() {
            if (!handled) {
                handled = true
                interstitialShowInFlight.set(false)
                onContinue()
            }
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                _isFullscreenAdShowing.value = true
                persistInterstitialShown(activity.applicationContext)
            }

            override fun onAdDismissedFullScreenContent() {
                Log.d(TAG, "Interstitial dismissed")
                _isFullscreenAdShowing.value = false
                finishOnce()
                preloadInterstitial(activity.applicationContext, cfg.interstitialAdUnitId)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                recordAdLoadError(AdPlacement.INTERSTITIAL, adError.code, adError.message)
                Log.w(TAG, "Interstitial failed to show: code=${adError.code}, msg=${adError.message}")
                _isFullscreenAdShowing.value = false
                finishOnce()
                preloadInterstitial(activity.applicationContext, cfg.interstitialAdUnitId)
            }
        }
        runCatching {
            ad.show(activity)
        }.onFailure { err ->
            Log.w(TAG, "Exception showing Interstitial: ${err.message}")
            finishOnce()
            preloadInterstitial(activity.applicationContext, cfg.interstitialAdUnitId)
        }
    }

    /**
     * Preloads a Rewarded Video Ad (`RewardedAd`) for 24-hour Table Theme unlocks
     * and 1-time Offline single-player "Undo".
     */
    fun preloadRewardedAd(
        context: Context,
        adUnitId: String = RemoteAdsManager.config.value.rewardedAdUnitId,
    ) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        appContextRef = appContext
        loadPersistedRewardedState(appContext)
        RemoteAdsManager.refreshIfStaleAsync(appContext)
        if (!RemoteAdsManager.configLoaded.value || !cfg.isRewardedEnabled) {
            return
        }
        // Preload cap gate: never load an ad the daily cap would refuse
        // to show (wasted request, and it would sit expiring).
        if (rewardedDailyCapReached(
                storedDayKey = rewardedDayKeyStored,
                storedCount = rewardedDayCount,
                todayKey = rewardedDayKey(
                    effectiveRewardedNowMs(
                        lastRewardedShownWallMs,
                        lastRewardedShownElapsedMs,
                        System.currentTimeMillis(),
                        SystemClock.elapsedRealtime(),
                    ),
                ),
                dailyCap = cfg.rewardedDailyCap,
            )
        ) {
            return
        }
        if (!ConsentManager.canRequestAds(appContext)) {
            return
        }
        if (!isInitialized) {
            initializeIfAllowed(appContext)
            return
        }
        if (rewardedAd != null || isLoadingRewarded) {
            return
        }

        val loadBlock = {
            if (rewardedAd == null && !isLoadingRewarded) {
                isLoadingRewarded = true
                val adRequest = AdRequest.Builder().build()
                RewardedAd.load(
                    appContext,
                    adUnitId,
                    adRequest,
                    object : RewardedAdLoadCallback() {
                        override fun onAdLoaded(ad: RewardedAd) {
                            rewardedAd = ad
                            isLoadingRewarded = false
                            rewardedLoadFailed = false
                            rewardedRetryAttempt = 0
                            recordAdLoadSuccess(AdPlacement.REWARDED)
                            _isRewardedAdReady.value = true
                            Log.d(TAG, "Rewarded video ad preloaded for $adUnitId")
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            rewardedAd = null
                            isLoadingRewarded = false
                            rewardedLoadFailed = true
                            _isRewardedAdReady.value = false
                            recordAdLoadError(
                                AdPlacement.REWARDED,
                                loadAdError.code,
                                loadAdError.message,
                            )
                            Log.w(
                                TAG,
                                "Rewarded ad failed to load: code=${loadAdError.code}, msg=${loadAdError.message}",
                            )
                            scheduleRewardedRetry()
                        }
                    },
                )
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            loadBlock()
        } else {
            mainHandler.post(loadBlock)
        }
    }

    /**
     * Backoff retry after a rewarded load failure: 30s -> 60s -> 120s
     * capped, continuing beyond 3 attempts while the app is in use
     * (v46 — a no-fill streak must recover by itself, not stay dead
     * until the next tap). One pending retry at a time.
     */
    private fun scheduleRewardedRetry() {
        val context = appContextRef ?: return
        rewardedRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        val delayMs = adRetryDelayMs(rewardedRetryAttempt)
        rewardedRetryAttempt++
        val retry = Runnable {
            rewardedRetryRunnable = null
            val cfg = RemoteAdsManager.config.value
            if (RemoteAdsManager.configLoaded.value && cfg.isRewardedEnabled &&
                ConsentManager.canRequestAds(context)
            ) {
                preloadRewardedAd(context, cfg.rewardedAdUnitId)
            }
        }
        rewardedRetryRunnable = retry
        mainHandler.postDelayed(retry, delayMs)
    }

    /**
     * Why a rewarded ad cannot show right now, or null when one is ready.
     * Lets the UI say "ads unavailable" / "consent needed" / "couldn't load,
     * tap to retry" instead of promising a watch that can never happen.
     */
    fun rewardedUnavailableReason(context: Context?): RewardedUnavailableReason? {
        val cfg = RemoteAdsManager.config.value
        if (context != null) loadPersistedRewardedState(context)
        val nowWallMs = effectiveRewardedNowMs(
            lastShownWallMs = lastRewardedShownWallMs,
            lastShownElapsedMs = lastRewardedShownElapsedMs,
            nowWallMs = System.currentTimeMillis(),
            nowElapsedMs = SystemClock.elapsedRealtime(),
        )
        return when {
            !RemoteAdsManager.configLoaded.value || !cfg.isAdMobEnabled ||
                !cfg.rewardedThemeEnabled -> RewardedUnavailableReason.ADS_DISABLED
            cfg.rewardedAdUnitId.isBlank() -> RewardedUnavailableReason.BLANK_UNIT_ID
            context != null && !ConsentManager.canRequestAds(context) ->
                RewardedUnavailableReason.CONSENT_DENIED
            // IVT safety: daily cap first (longer wait), then the minimum
            // gap between shown rewarded ads. Both block even a loaded ad.
            rewardedDailyCapReached(
                storedDayKey = rewardedDayKeyStored,
                storedCount = rewardedDayCount,
                todayKey = rewardedDayKey(nowWallMs),
                dailyCap = cfg.rewardedDailyCap,
            ) -> RewardedUnavailableReason.DAILY_CAP
            rewardedCooldownRemainingMs(
                lastShownWallMs = lastRewardedShownWallMs,
                lastShownElapsedMs = lastRewardedShownElapsedMs,
                nowWallMs = nowWallMs,
                nowElapsedMs = SystemClock.elapsedRealtime(),
                cooldownSec = cfg.rewardedCooldownSec,
            ) > 0L -> RewardedUnavailableReason.COOLDOWN
            rewardedAd != null -> null
            rewardedLoadFailed -> RewardedUnavailableReason.LOAD_FAILED
            else -> RewardedUnavailableReason.NOT_LOADED_YET
        }
    }

    /**
     * Displays the preloaded Rewarded Video Ad to unlock a premium Table Theme / background song for 1 hour
     * or trigger the 1-time Offline single-player "Undo".
     */
    fun showRewardedAd(
        activity: Activity?,
        onRewardEarned: () -> Unit,
        onUnavailable: (RewardedUnavailableReason) -> Unit = {},
        onDismissedWithoutReward: () -> Unit = {},
        /**
         * Stable key for a grant that must survive process death between
         * earn and dismiss (`theme:<name>` / `song:<name>`), consumed on
         * next start via [consumePendingReward]. Null for grants tied to
         * process-local state (offline undo snapshot), which cannot be
         * meaningfully replayed after a restart.
         */
        rewardKey: String? = null,
    ) {
        val cfg = RemoteAdsManager.config.value
        val ad = rewardedAd
        if (activity != null) {
            RemoteAdsManager.refreshIfStaleAsync(activity.applicationContext)
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onUnavailable(RewardedUnavailableReason.NO_ACTIVITY)
            return
        }
        val reason = rewardedUnavailableReason(activity)
        if (reason != null || ad == null) {
            // A tap after a load failure (or before the first load lands)
            // kicks an immediate retry instead of only saying "loading".
            // Cooldown / daily-cap taps must NOT spin a preload-retry loop.
            if (reason != RewardedUnavailableReason.COOLDOWN &&
                reason != RewardedUnavailableReason.DAILY_CAP &&
                cfg.isRewardedEnabled && ConsentManager.canRequestAds(activity)
            ) {
                rewardedRetryAttempt = 0
                rewardedRetryRunnable?.let { mainHandler.removeCallbacks(it) }
                rewardedRetryRunnable = null
                preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
            }
            onUnavailable(reason ?: RewardedUnavailableReason.NOT_LOADED_YET)
            return
        }

        rewardedAd = null
        _isRewardedAdReady.value = false
        var rewardGranted = false
        var settled = false

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                _isFullscreenAdShowing.value = true
                // Counts toward cooldown + daily cap only once actually shown.
                persistRewardedShown(activity.applicationContext)
            }

            override fun onAdDismissedFullScreenContent() {
                _isFullscreenAdShowing.value = false
                preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
                if (settled) return
                settled = true
                if (rewardGranted) {
                    // Clear before granting: exactly one grant, whether
                    // it happens here or via consumePendingReward after
                    // a process death.
                    if (rewardKey != null) clearPendingReward(activity.applicationContext)
                    onRewardEarned()
                } else {
                    // Closed early: say so instead of silent nothing.
                    onDismissedWithoutReward()
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                recordAdLoadError(AdPlacement.REWARDED, adError.code, adError.message)
                Log.w(TAG, "Rewarded ad failed to show: code=${adError.code}, msg=${adError.message}")
                _isFullscreenAdShowing.value = false
                preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
                if (settled) return
                settled = true
                onUnavailable(RewardedUnavailableReason.SHOW_FAILED)
            }
        }

        runCatching {
            ad.show(
                activity,
                OnUserEarnedRewardListener {
                    rewardGranted = true
                    if (rewardKey != null) {
                        persistPendingReward(activity.applicationContext, rewardKey)
                    }
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "Exception showing Rewarded ad: ${err.message}")
            _isFullscreenAdShowing.value = false
            preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
            if (!settled) {
                settled = true
                onUnavailable(RewardedUnavailableReason.SHOW_FAILED)
            }
        }
    }
}
