package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.unity3d.ads.IUnityAdsInitializationListener
import com.unity3d.ads.IUnityAdsLoadListener
import com.unity3d.ads.IUnityAdsShowListener
import com.unity3d.ads.UnityAds
import com.unity3d.ads.UnityAdsShowOptions
import com.vungle.ads.AdConfig
import com.vungle.ads.BaseAd
import com.vungle.ads.InitializationListener
import com.vungle.ads.InterstitialAdListener
import com.vungle.ads.RewardedAdListener
import com.vungle.ads.VungleAds
import com.vungle.ads.VungleError
import com.vungle.ads.InterstitialAd as VungleInterstitialAd
import com.vungle.ads.RewardedAd as VungleRewardedAd

/**
 * Why a rewarded ad cannot be shown right now (honest UI, no eternal
 * "loading"). There is no consent-denied case: since v48 there is no
 * UMP/CMP/ConsentManager in the app and no consent status is forwarded
 * to Unity/Vungle (see docs/DIRECT_ADS_V48.md), so nothing here may
 * claim consent was asked or denied.
 */
enum class RewardedUnavailableReason {
    ADS_DISABLED,
    BLANK_UNIT_ID,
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
    RewardedUnavailableReason.NOT_LOADED_YET -> strings.adNotReadyToast
    RewardedUnavailableReason.LOAD_FAILED,
    RewardedUnavailableReason.SHOW_FAILED,
    -> strings.adLoadFailToast
    RewardedUnavailableReason.COOLDOWN -> strings.adCooldownToast
    RewardedUnavailableReason.DAILY_CAP -> strings.adDailyCapToast
}.let { base ->
    // Diagnostics (v46): a load/show failure toast carries the exact
    // network error code (Unity/Vungle) so it can be reported as-is.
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

/** Last Unity/Vungle load/show error for one placement (diagnostics, v46/v48). */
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
 * Direct-network ads manager (v48). AdMob's application was rejected
 * (load error code 3, no fill), so the Google Mobile Ads SDK, UMP and
 * both AdMob mediation adapters are gone. Unity Ads and Liftoff/Vungle
 * now run DIRECT with a code-level waterfall per placement.
 * Banner: Unity first, Vungle fallback. Fullscreen (v50):
 * Vungle first (Unity rewarded ran up to ~180s), Unity fallback,
 * remote-flippable via `fullscreenVungleFirst`. On both failing, the
 * error (network + code) is recorded for Settings/toast/placeholder
 * diagnostics and a backoff retry is scheduled (30s/60s/120s cap).
 *
 * Placement rules are unchanged: banner Home-only (SponsorAdBanner),
 * interstitial ONLY at match-over (armed by [noteMatchOver], 180s
 * cooldown), rewarded for theme/song/hint (900s cooldown, daily cap 8).
 * Remote config still gates everything fail-closed: no init/load until
 * [RemoteAdsManager.configLoaded] and the master/per-placement flags
 * are explicitly on. The legacy `admobEnabled` JSON field is now the
 * direct-networks master switch (name kept for Admin/RTDB compat).
 * Real ads only: Unity testMode=false, no test placements.
 */
object AdManager {

    private const val TAG = "DakAdManager"
    private val mainHandler = Handler(Looper.getMainLooper())

    // Unity Ads (direct). Placements created for AdMob bidding may need
    // switching to waterfall/regular in the Unity dashboard to fill
    // direct requests — see docs/DIRECT_ADS_V48.md.
    const val UNITY_GAME_ID = "800560219"
    const val UNITY_BANNER_PLACEMENT = "BP_BANNER"
    const val UNITY_INTERSTITIAL_PLACEMENT = "BP_INTERSTITIAL"
    const val UNITY_REWARDED_PLACEMENT = "BP_Rewarded"

    // v49: placement IDs are remote-overridable (remote-ads.json / Admin
    // RTDB) so a dashboard rename needs no new build; blank/invalid
    // remote values fall back to the compiled dashboard IDs above.
    fun unityGameId(): String =
        RemoteAdsManager.config.value.unityGameId.ifBlank { UNITY_GAME_ID }
    fun vungleAppId(): String =
        RemoteAdsManager.config.value.vungleAppId.ifBlank { VUNGLE_APP_ID }
    fun unityBannerPlacement(): String =
        RemoteAdsManager.config.value.unityBannerPlacement.ifBlank { UNITY_BANNER_PLACEMENT }
    fun unityInterstitialPlacement(): String =
        RemoteAdsManager.config.value.unityInterstitialPlacement.ifBlank { UNITY_INTERSTITIAL_PLACEMENT }
    fun unityRewardedPlacement(): String =
        RemoteAdsManager.config.value.unityRewardedPlacement.ifBlank { UNITY_REWARDED_PLACEMENT }

    // Liftoff Monetize / Vungle (direct). Same bidding caveat: turn
    // In-App Bidding OFF for these placements or direct loads fail.
    const val VUNGLE_APP_ID = "6b2feed39f50059c6e7f4ab8"
    const val VUNGLE_BANNER_PLACEMENT = "DAK_BANNER-2382960"
    const val VUNGLE_INTERSTITIAL_PLACEMENT = "DAK_INTERSTITIAL-8998352"
    const val VUNGLE_REWARDED_PLACEMENT = "DAK_REWARDED-8122290"

    fun vungleBannerPlacement(): String =
        RemoteAdsManager.config.value.vungleBannerPlacement.ifBlank { VUNGLE_BANNER_PLACEMENT }
    fun vungleInterstitialPlacement(): String =
        RemoteAdsManager.config.value.vungleInterstitialPlacement.ifBlank { VUNGLE_INTERSTITIAL_PLACEMENT }
    fun vungleRewardedPlacement(): String =
        RemoteAdsManager.config.value.vungleRewardedPlacement.ifBlank { VUNGLE_REWARDED_PLACEMENT }

    @Volatile private var unityInitialized = false
    @Volatile private var vungleInitialized = false
    @Volatile private var unityInitializing = false
    @Volatile private var vungleInitializing = false

    // Init/load timeouts: an SDK that never calls back must not wedge
    // its initializing/isLoading flag (and with it every future init or
    // preload) for the whole process. Attempt counters stop a stale
    // attempt's timeout/callback resetting a newer attempt.
    private const val INIT_TIMEOUT_MS = 30_000L
    private const val LOAD_TIMEOUT_MS = 30_000L
    private val unityInitAttempt = AtomicInteger(0)
    private val vungleInitAttempt = AtomicInteger(0)

    /**
     * Exactly-once settle guard for one fullscreen load. The timeout
     * settles as a failure (waterfall/retry proceeds); a late SDK
     * callback after that is ignored instead of marking a second
     * network ready behind the waterfall's back.
     */
    private class LoadGuard(
        private val handler: Handler,
        timeoutMs: Long,
        onTimeout: () -> Unit,
    ) {
        private val settled = AtomicBoolean(false)
        private val timeout = Runnable {
            if (settled.compareAndSet(false, true)) onTimeout()
        }

        init {
            handler.postDelayed(timeout, timeoutMs)
        }

        fun settle(): Boolean {
            val won = settled.compareAndSet(false, true)
            if (won) handler.removeCallbacks(timeout)
            return won
        }
    }

    private val _isInitializedState = MutableStateFlow(false)

    /** True once at least one network initialized. Banner loads gate on this. */
    val isInitializedState: StateFlow<Boolean> = _isInitializedState.asStateFlow()

    val isUnityInitialized: Boolean get() = unityInitialized
    val isVungleInitialized: Boolean get() = vungleInitialized

    private val interstitialShowInFlight = AtomicBoolean(false)
    private val rewardedShowInFlight = AtomicBoolean(false)

    // Single-flight show guards (v51): a fullscreen SDK that never calls
    // back must not wedge the placement (and the caller's continuation)
    // for the whole process. The settled timeout below fires the same
    // exactly-once terminal path as a real close/failure and resets
    // every in-flight flag; a late SDK callback then no-ops on the
    // settled guard. Timeouts are generous (Unity rewarded ran ~180s).
    private const val INTERSTITIAL_SHOW_TIMEOUT_MS = 180_000L
    private const val REWARDED_SHOW_TIMEOUT_MS = 240_000L

    /** Guards [interstitialShowInFlight] claim + pending continuations. */
    private val interstitialShowLock = Any()
    private val pendingInterstitialContinuations = mutableListOf<() -> Unit>()

    /** One interstitial opportunity per finished match; see v46 notes. */
    @Volatile private var matchOverArmed: Boolean = false

    fun noteMatchOver() { matchOverArmed = true }
    fun clearMatchOverArm() { matchOverArmed = false }

    @Volatile private var appContextRef: Context? = null

    // Loaded fullscreen ads: at most one network holds each placement.
    // The placement ID each ready ad was loaded under is kept beside
    // it: a remote placement rename must invalidate the stale ready
    // ad instead of showing it under (or as) the new placement.
    @Volatile private var unityInterstitialReady = false
    @Volatile private var unityInterstitialPlacementId: String? = null
    @Volatile private var vungleInterstitial: VungleInterstitialAd? = null
    @Volatile private var vungleInterstitialPlacementId: String? = null
    @Volatile private var isLoadingInterstitial = false
    @Volatile private var unityRewardedReady = false
    @Volatile private var unityRewardedPlacementId: String? = null
    @Volatile private var vungleRewarded: VungleRewardedAd? = null
    @Volatile private var vungleRewardedPlacementId: String? = null
    @Volatile private var isLoadingRewarded = false

    /** Drops ready ads loaded under a placement ID that is no longer current. */
    private fun invalidateStaleReadyAds() {
        val cfg = RemoteAdsManager.config.value
        if (!cfg.unityEnabled) {
            unityInterstitialReady = false; unityInterstitialPlacementId = null
            unityRewardedReady = false; unityRewardedPlacementId = null
        }
        if (!cfg.vungleEnabled) {
            vungleInterstitial = null; vungleInterstitialPlacementId = null
            vungleRewarded = null; vungleRewardedPlacementId = null
        }
        if (unityInterstitialReady &&
            unityInterstitialPlacementId != unityInterstitialPlacement()
        ) {
            unityInterstitialReady = false
            unityInterstitialPlacementId = null
        }
        if (vungleInterstitial != null &&
            vungleInterstitialPlacementId != vungleInterstitialPlacement()
        ) {
            vungleInterstitial = null
            vungleInterstitialPlacementId = null
        }
        if (unityRewardedReady &&
            unityRewardedPlacementId != unityRewardedPlacement()
        ) {
            unityRewardedReady = false
            unityRewardedPlacementId = null
        }
        if (vungleRewarded != null &&
            vungleRewardedPlacementId != vungleRewardedPlacement()
        ) {
            vungleRewarded = null
            vungleRewardedPlacementId = null
        }
    }

    @Volatile private var lastInterstitialShownElapsedMs: Long = 0L
    @Volatile private var lastInterstitialShownWallMs: Long = 0L
    @Volatile private var cooldownLoadedFromPrefs: Boolean = false
    @Volatile private var pendingRewardEarnedThisProcess: Boolean = false
    @Volatile private var lastRewardedShownWallMs: Long = 0L
    @Volatile private var lastRewardedShownElapsedMs: Long = 0L
    @Volatile private var rewardedDayKeyStored: String? = null
    @Volatile private var rewardedDayCount: Int = 0
    @Volatile private var rewardedStateLoadedFromPrefs: Boolean = false

    private const val PREFS_NAME = "dak_ad_state"
    private const val PREF_KEY_LAST_INTERSTITIAL_WALL_MS = "last_interstitial_shown_wall_ms"
    private const val PREF_KEY_LAST_INTERSTITIAL_ELAPSED_MS = "last_interstitial_shown_elapsed_ms"
    private const val PREF_KEY_LAST_REWARDED_WALL_MS = "last_rewarded_shown_wall_ms"
    private const val PREF_KEY_LAST_REWARDED_ELAPSED_MS = "last_rewarded_shown_elapsed_ms"
    private const val PREF_KEY_REWARDED_DAY_KEY = "rewarded_shown_day_key"
    private const val PREF_KEY_REWARDED_DAY_COUNT = "rewarded_shown_day_count"
    private const val PREF_KEY_PENDING_REWARD = "pending_reward_key"


    private val _isFullscreenAdShowing = MutableStateFlow(false)
    val isFullscreenAdShowing: StateFlow<Boolean> = _isFullscreenAdShowing.asStateFlow()

    @Volatile private var rewardedLoadFailed: Boolean = false
    @Volatile private var rewardedRetryAttempt: Int = 0
    @Volatile private var interstitialRetryAttempt: Int = 0
    @Volatile private var interstitialRetryRunnable: Runnable? = null
    @Volatile private var rewardedRetryRunnable: Runnable? = null

    private val _lastAdLoadErrors =
        MutableStateFlow<Map<AdPlacement, AdLoadErrorInfo>>(emptyMap())

    /**
     * Last load/show error per placement (message is network-prefixed,
     * e.g. "Vungle: ..."), shown in Settings and as a toast suffix.
     * Cleared per placement on the next successful load.
     */
    val lastAdLoadErrors: StateFlow<Map<AdPlacement, AdLoadErrorInfo>> =
        _lastAdLoadErrors.asStateFlow()

    fun recordAdLoadError(placement: AdPlacement, code: Int, message: String) {
        _lastAdLoadErrors.value = _lastAdLoadErrors.value +
            (placement to AdLoadErrorInfo(placement, code, message.take(160)))
    }

    fun recordAdLoadSuccess(placement: AdPlacement) {
        if (placement in _lastAdLoadErrors.value) {
            _lastAdLoadErrors.value = _lastAdLoadErrors.value - placement
        }
    }

    private fun adsAllowed(): Boolean =
        RemoteAdsManager.configLoaded.value &&
            RemoteAdsManager.config.value.anyPlacementEnabled

    /**
     * Initializes Unity + Vungle ONLY when the remote config has loaded
     * and enables at least one placement (fail-closed, as before).
     * Each network initializes independently; one failing never blocks
     * the other, and preloads start as soon as either is ready.
     */
    fun initializeIfAllowed(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext
        loadPersistedInterstitialCooldown(appContext)
        loadPersistedRewardedState(appContext)
        if (!adsAllowed()) return
        if (unityInitialized || vungleInitialized) {
            preloadInterstitial(appContext)
            preloadRewardedAd(appContext)
        }
        val cfg = RemoteAdsManager.config.value
        if (cfg.unityEnabled && !unityInitialized && !unityInitializing) {
            unityInitializing = true
            val attempt = unityInitAttempt.incrementAndGet()
            // No callback within the window: reset the flag so a later
            // initializeIfAllowed can retry, and release preloads to
            // the other network instead of waiting forever.
            val initTimeout = Runnable {
                if (attempt == unityInitAttempt.get() &&
                    !unityInitialized && unityInitializing
                ) {
                    unityInitializing = false
                    Log.w(TAG, "Unity init timed out; reset for retry")
                    recordAdLoadError(
                        AdPlacement.INTERSTITIAL, -3,
                        "Unity init timed out with no SDK callback; reset",
                    )
                    preloadInterstitial(appContext)
                    preloadRewardedAd(appContext)
                }
            }
            mainHandler.postDelayed(initTimeout, INIT_TIMEOUT_MS)
            runCatching {
                UnityAds.initialize(
                    appContext, unityGameId(), false,
                    object : IUnityAdsInitializationListener {
                        override fun onInitializationComplete() {
                            mainHandler.removeCallbacks(initTimeout)
                            if (attempt == unityInitAttempt.get()) {
                                unityInitializing = false
                            }
                            unityInitialized = true
                            _isInitializedState.value = true
                            Log.d(TAG, "Unity Ads initialized (direct, real ads)")
                            preloadInterstitial(appContext)
                            preloadRewardedAd(appContext)
                        }

                        override fun onInitializationFailed(
                            error: UnityAds.UnityAdsInitializationError,
                            message: String,
                        ) {
                            mainHandler.removeCallbacks(initTimeout)
                            // A stale attempt's failure must not clear
                            // a newer attempt's in-flight flag.
                            if (attempt != unityInitAttempt.get() || unityInitialized) return
                            unityInitializing = false
                            Log.w(TAG, "Unity init failed: $error $message")
                            recordAdLoadError(
                                AdPlacement.INTERSTITIAL, error.ordinal,
                                "Unity init $error: $message",
                            )
                            // Waterfall: Vungle may already be up.
                            preloadInterstitial(appContext)
                            preloadRewardedAd(appContext)
                        }
                    },
                )
            }.onFailure {
                mainHandler.removeCallbacks(initTimeout)
                if (attempt == unityInitAttempt.get()) unityInitializing = false
                Log.w(TAG, "Unity init exception: ${it.message}")
            }
        }
        if (cfg.vungleEnabled && !vungleInitialized && !vungleInitializing) {
            vungleInitializing = true
            val attempt = vungleInitAttempt.incrementAndGet()
            val initTimeout = Runnable {
                if (attempt == vungleInitAttempt.get() &&
                    !vungleInitialized && vungleInitializing
                ) {
                    vungleInitializing = false
                    Log.w(TAG, "Vungle init timed out; reset for retry")
                    recordAdLoadError(
                        AdPlacement.INTERSTITIAL, -3,
                        "Vungle init timed out with no SDK callback; reset",
                    )
                    // Release preloads waiting for Vungle-first:
                    // they now fall through to Unity.
                    preloadInterstitial(appContext, forceUnityFirst = true)
                    preloadRewardedAd(appContext, forceUnityFirst = true)
                }
            }
            mainHandler.postDelayed(initTimeout, INIT_TIMEOUT_MS)
            runCatching {
                VungleAds.init(appContext, vungleAppId(), object : InitializationListener {
                    override fun onSuccess() {
                        mainHandler.removeCallbacks(initTimeout)
                        if (attempt == vungleInitAttempt.get()) {
                            vungleInitializing = false
                        }
                        vungleInitialized = true
                        _isInitializedState.value = true
                        Log.d(TAG, "Vungle initialized (direct, real ads)")
                        preloadInterstitial(appContext)
                        preloadRewardedAd(appContext)
                    }

                    override fun onError(vungleError: VungleError) {
                        mainHandler.removeCallbacks(initTimeout)
                        if (attempt != vungleInitAttempt.get() || vungleInitialized) return
                        vungleInitializing = false
                        Log.w(TAG, "Vungle init failed: ${vungleError.localizedMessage}")
                        recordAdLoadError(
                            AdPlacement.INTERSTITIAL, vungleError.code,
                            "Vungle init: ${vungleError.localizedMessage}",
                        )
                        // Release preloads waiting for Vungle-first:
                        // they now fall through to Unity.
                        preloadInterstitial(appContext)
                        preloadRewardedAd(appContext)
                    }
                })
            }.onFailure {
                mainHandler.removeCallbacks(initTimeout)
                if (attempt == vungleInitAttempt.get()) vungleInitializing = false
                Log.w(TAG, "Vungle init exception: ${it.message}")
            }
        }
    }

    fun initialize(context: Context) = initializeIfAllowed(context)

    fun isInterstitialCooldownElapsed(
        cooldownSec: Int = RemoteAdsManager.config.value.interstitialCooldownSec,
    ): Boolean = interstitialCooldownRemainingMs(
        lastShownWallMs = lastInterstitialShownWallMs,
        lastShownElapsedMs = lastInterstitialShownElapsedMs,
        nowWallMs = System.currentTimeMillis(),
        nowElapsedMs = SystemClock.elapsedRealtime(),
        cooldownSec = cooldownSec,
    ) == 0L

    private fun loadPersistedInterstitialCooldown(context: Context) {
        if (cooldownLoadedFromPrefs) return
        cooldownLoadedFromPrefs = true
        runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            lastInterstitialShownWallMs = prefs.getLong(PREF_KEY_LAST_INTERSTITIAL_WALL_MS, 0L)
            lastInterstitialShownElapsedMs = prefs.getLong(PREF_KEY_LAST_INTERSTITIAL_ELAPSED_MS, 0L)
        }
    }

    private fun persistInterstitialShown(context: Context) {
        lastInterstitialShownWallMs = System.currentTimeMillis()
        lastInterstitialShownElapsedMs = SystemClock.elapsedRealtime()
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(PREF_KEY_LAST_INTERSTITIAL_WALL_MS, lastInterstitialShownWallMs)
                .putLong(PREF_KEY_LAST_INTERSTITIAL_ELAPSED_MS, lastInterstitialShownElapsedMs)
                .commit()
        }
    }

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

    private fun persistRewardedShown(context: Context) {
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
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(PREF_KEY_LAST_REWARDED_WALL_MS, lastRewardedShownWallMs)
                .putLong(PREF_KEY_LAST_REWARDED_ELAPSED_MS, lastRewardedShownElapsedMs)
                .putString(PREF_KEY_REWARDED_DAY_KEY, dayKey)
                .putInt(PREF_KEY_REWARDED_DAY_COUNT, count)
                .commit()
        }
    }

    private fun persistPendingReward(context: Context, rewardKey: String) {
        pendingRewardEarnedThisProcess = true
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(PREF_KEY_PENDING_REWARD, rewardKey).commit()
        }
    }

    private fun clearPendingReward(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().remove(PREF_KEY_PENDING_REWARD).commit()
        }
    }

    /** See v46: consumes a reward earned before process death, exactly once. */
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

    private fun interstitialReady(): Boolean {
        invalidateStaleReadyAds()
        return unityInterstitialReady || (vungleInterstitial?.canPlayAd() == true)
    }

    private fun rewardedReady(): Boolean {
        invalidateStaleReadyAds()
        return unityRewardedReady || (vungleRewarded?.canPlayAd() == true)
    }

    /**
     * Waterfall preload. Order (v50): Vungle first for fullscreen
     * (shorter ads; Unity rewarded ran ~180s), Unity fallback —
     * remote-flippable via `fullscreenVungleFirst`. [adUnitId] is the
     * legacy AdMob unit ID from remote config and is ignored.
     * [forceUnityFirst] is the internal escape hatch when Vungle init
     * hangs: after 8s waiting, Unity loads instead of no ad at all.
     */
    fun preloadInterstitial(
        context: Context,
        forceUnityFirst: Boolean = false,
    ) {
        val appContext = context.applicationContext
        appContextRef = appContext
        loadPersistedInterstitialCooldown(appContext)
        if (!RemoteAdsManager.configLoaded.value ||
            !RemoteAdsManager.config.value.isInterstitialEnabled
        ) return
        if (!unityInitialized && !vungleInitialized) {
            initializeIfAllowed(appContext)
            return
        }
        if (interstitialReady() || isLoadingInterstitial) return
        val cfg = RemoteAdsManager.config.value
        if (!cfg.unityEnabled && !cfg.vungleEnabled) return
        val vungleFirst = cfg.vungleEnabled &&
            (!cfg.unityEnabled || (!forceUnityFirst && cfg.fullscreenVungleFirst))
        if (vungleFirst && !vungleInitialized && vungleInitializing) {
            // Wait for Vungle init (its callback re-preloads), but
            // never forever: fall back to Unity after 8s.
            mainHandler.postDelayed({
                if (!vungleInitialized && !interstitialReady() && !isLoadingInterstitial) {
                    preloadInterstitial(appContext, forceUnityFirst = true)
                }
            }, 8_000L)
            return
        }
        isLoadingInterstitial = true
        if (vungleFirst && vungleInitialized) {
            loadVungleInterstitial(appContext) { vCode, vMsg ->
                if (cfg.unityEnabled && unityInitialized) {
                    Log.w(TAG, "Vungle interstitial failed: $vMsg; trying Unity")
                    loadUnityInterstitial(appContext) { uCode, uMsg ->
                        failInterstitialLoad(uCode, "$uMsg (after $vMsg)")
                    }
                } else failInterstitialLoad(vCode, vMsg)
            }
        } else {
            loadUnityInterstitial(appContext) { uCode, uMsg ->
                if (cfg.vungleEnabled && vungleInitialized) {
                    Log.w(TAG, "Unity interstitial failed: $uMsg; trying Vungle")
                    loadVungleInterstitial(appContext) { vCode, vMsg ->
                        failInterstitialLoad(vCode, "$vMsg (after $uMsg)")
                    }
                } else {
                    failInterstitialLoad(uCode, uMsg)
                }
            }
        }
    }

    private fun failInterstitialLoad(code: Int, message: String) {
        isLoadingInterstitial = false
        recordAdLoadError(AdPlacement.INTERSTITIAL, code, message)
        scheduleInterstitialRetry()
    }

    private fun loadUnityInterstitial(
        context: Context,
        onFail: (Int, String) -> Unit,
    ) {
        if (!unityInitialized) {
            onFail(-1, "Unity not initialized")
            return
        }
        val placementId = unityInterstitialPlacement()
        val guard = LoadGuard(mainHandler, LOAD_TIMEOUT_MS) {
            onFail(-3, "Unity interstitial load timed out; reset")
        }
        runCatching {
            UnityAds.load(placementId, object : IUnityAdsLoadListener {
                override fun onUnityAdsAdLoaded(placementId: String) {
                    if (!guard.settle()) return
                    unityInterstitialReady = true
                    unityInterstitialPlacementId = placementId
                    isLoadingInterstitial = false
                    interstitialRetryAttempt = 0
                    recordAdLoadSuccess(AdPlacement.INTERSTITIAL)
                    Log.d(TAG, "Unity interstitial loaded")
                    // Placement renamed mid-load: drop the stale ad
                    // and load under the current placement instead.
                    if (placementId != unityInterstitialPlacement()) {
                        invalidateStaleReadyAds()
                        preloadInterstitial(context)
                    }
                }

                override fun onUnityAdsFailedToLoad(
                    placementId: String,
                    error: UnityAds.UnityAdsLoadError,
                    message: String,
                ) {
                    if (guard.settle()) onFail(error.ordinal, "Unity $error: $message")
                }
            })
        }.onFailure {
            if (guard.settle()) onFail(-1, "Unity exception: ${it.message}")
        }
    }

    private fun loadVungleInterstitial(
        context: Context,
        onFail: (Int, String) -> Unit,
    ) {
        if (!vungleInitialized) {
            onFail(-1, "Vungle not initialized")
            return
        }
        val placementId = vungleInterstitialPlacement()
        val guard = LoadGuard(mainHandler, LOAD_TIMEOUT_MS) {
            onFail(-3, "Vungle interstitial load timed out; reset")
        }
        runCatching {
            val ad = VungleInterstitialAd(context, placementId, AdConfig())
            ad.adListener = object : InterstitialAdListener {
                override fun onAdLoaded(baseAd: BaseAd) {
                    if (!guard.settle()) return
                    vungleInterstitial = ad
                    vungleInterstitialPlacementId = placementId
                    isLoadingInterstitial = false
                    interstitialRetryAttempt = 0
                    recordAdLoadSuccess(AdPlacement.INTERSTITIAL)
                    Log.d(TAG, "Vungle interstitial loaded")
                    if (placementId != vungleInterstitialPlacement()) {
                        invalidateStaleReadyAds()
                        preloadInterstitial(context)
                    }
                }

                override fun onAdFailedToLoad(baseAd: BaseAd, adError: VungleError) {
                    if (!guard.settle()) return
                    if (vungleInterstitial === ad) {
                        vungleInterstitial = null
                        vungleInterstitialPlacementId = null
                    }
                    Log.w(TAG, "Vungle interstitial failed: ${adError.code} ${adError.localizedMessage}")
                    onFail(adError.code, "Vungle: ${adError.localizedMessage}")
                }

                override fun onAdStart(baseAd: BaseAd) {}
                override fun onAdImpression(baseAd: BaseAd) {}
                override fun onAdEnd(baseAd: BaseAd) {}
                override fun onAdClicked(baseAd: BaseAd) {}
                override fun onAdLeftApplication(baseAd: BaseAd) {}
                override fun onAdFailedToPlay(baseAd: BaseAd, adError: VungleError) {}
            }
            ad.load()
        }.onFailure {
            if (guard.settle()) onFail(-1, "Vungle exception: ${it.message}")
        }
    }

    private fun scheduleInterstitialRetry() {
        val context = appContextRef ?: return
        interstitialRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        val delayMs = adRetryDelayMs(interstitialRetryAttempt)
        interstitialRetryAttempt++
        val retry = Runnable {
            interstitialRetryRunnable = null
            if (RemoteAdsManager.configLoaded.value &&
                RemoteAdsManager.config.value.isInterstitialEnabled
            ) preloadInterstitial(context)
        }
        interstitialRetryRunnable = retry
        mainHandler.postDelayed(retry, delayMs)
    }

    /**
     * Shows the preloaded interstitial ONLY at match-over, respecting
     * the remote cooldown. Exactly one [onContinue] fires.
     */
    fun showInterstitialIfReady(activity: Activity?, onContinue: () -> Unit) {
        // Single-flight: a duplicate call joins the in-flight show; its
        // continuation fires exactly once when that show settles (close,
        // failure or timeout) instead of being dropped (caller hang) or
        // starting a second fullscreen ad.
        synchronized(interstitialShowLock) {
            if (interstitialShowInFlight.get()) {
                pendingInterstitialContinuations.add(onContinue)
                return
            }
        }
        if (!matchOverArmed) {
            onContinue()
            return
        }
        matchOverArmed = false
        val cfg = RemoteAdsManager.config.value
        if (activity != null) {
            loadPersistedInterstitialCooldown(activity)
            RemoteAdsManager.refreshIfStaleAsync(activity.applicationContext)
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed ||
            !RemoteAdsManager.configLoaded.value || !cfg.isInterstitialEnabled ||
            !isInterstitialCooldownElapsed(cfg.interstitialCooldownSec) ||
            !interstitialReady()
        ) {
            if (activity != null && RemoteAdsManager.configLoaded.value && cfg.isInterstitialEnabled) {
                preloadInterstitial(activity.applicationContext)
            }
            onContinue()
            return
        }
        synchronized(interstitialShowLock) {
            if (!interstitialShowInFlight.compareAndSet(false, true)) {
                pendingInterstitialContinuations.add(onContinue)
                return
            }
        }
        var handled = false
        var showTimeout: Runnable? = null
        fun finishOnce() {
            val continuations: List<() -> Unit>
            synchronized(interstitialShowLock) {
                if (handled) return
                handled = true
                interstitialShowInFlight.set(false)
                continuations = listOf(onContinue) + pendingInterstitialContinuations
                pendingInterstitialContinuations.clear()
            }
            showTimeout?.let { mainHandler.removeCallbacks(it) }
            _isFullscreenAdShowing.value = false
            continuations.forEach { runCatching { it() } }
            preloadInterstitial(activity.applicationContext)
        }
        showTimeout = Runnable {
            recordAdLoadError(
                AdPlacement.INTERSTITIAL, -2,
                "Interstitial show timed out with no SDK callback; reset",
            )
            finishOnce()
        }.also { mainHandler.postDelayed(it, INTERSTITIAL_SHOW_TIMEOUT_MS) }
        var shownPersisted = false
        fun onInterstitialShown() {
            if (shownPersisted) return
            shownPersisted = true
            _isFullscreenAdShowing.value = true
            persistInterstitialShown(activity.applicationContext)
        }
        if (unityInterstitialReady) {
            unityInterstitialReady = false
            // Show under the ID the ad was loaded with, even if the
            // remote placement flipped after the ready check.
            val loadedPlacementId = unityInterstitialPlacementId
                ?: unityInterstitialPlacement()
            unityInterstitialPlacementId = null
            runCatching {
                UnityAds.show(
                    activity, loadedPlacementId, UnityAdsShowOptions(),
                    object : IUnityAdsShowListener {
                        override fun onUnityAdsShowStart(placementId: String) =
                            onInterstitialShown()

                        override fun onUnityAdsShowClick(placementId: String) {}

                        override fun onUnityAdsShowComplete(
                            placementId: String,
                            state: UnityAds.UnityAdsShowCompletionState,
                        ) = finishOnce()

                        override fun onUnityAdsShowFailure(
                            placementId: String,
                            error: UnityAds.UnityAdsShowError,
                            message: String,
                        ) {
                            recordAdLoadError(
                                AdPlacement.INTERSTITIAL, error.ordinal,
                                "Unity show $error: $message",
                            )
                            finishOnce()
                        }
                    },
                )
            }.onFailure {
                recordAdLoadError(AdPlacement.INTERSTITIAL, -1, "Unity show exception: ${it.message}")
                finishOnce()
            }
        } else {
            val ad = vungleInterstitial
            vungleInterstitial = null
            vungleInterstitialPlacementId = null
            if (ad == null) {
                finishOnce()
                return
            }
            ad.adListener = object : InterstitialAdListener {
                override fun onAdLoaded(baseAd: BaseAd) {}
                override fun onAdStart(baseAd: BaseAd) = onInterstitialShown()

                override fun onAdImpression(baseAd: BaseAd) {}
                override fun onAdEnd(baseAd: BaseAd) = finishOnce()
                override fun onAdClicked(baseAd: BaseAd) {}
                override fun onAdLeftApplication(baseAd: BaseAd) {}
                override fun onAdFailedToLoad(baseAd: BaseAd, adError: VungleError) {}
                override fun onAdFailedToPlay(baseAd: BaseAd, adError: VungleError) {
                    recordAdLoadError(
                        AdPlacement.INTERSTITIAL, adError.code,
                        "Vungle show: ${adError.localizedMessage}",
                    )
                    finishOnce()
                }
            }
            runCatching { ad.play() }.onFailure {
                recordAdLoadError(AdPlacement.INTERSTITIAL, -1, "Vungle show exception: ${it.message}")
                finishOnce()
            }
        }
    }

    /**
     * Waterfall rewarded preload; order as [preloadInterstitial]
     * (v50 Vungle first, Unity fallback, remote-flippable).
     * [adUnitId] legacy/ignored, see above.
     */
    fun preloadRewardedAd(
        context: Context,
        forceUnityFirst: Boolean = false,
    ) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        appContextRef = appContext
        loadPersistedRewardedState(appContext)
        RemoteAdsManager.refreshIfStaleAsync(appContext)
        if (!RemoteAdsManager.configLoaded.value || !cfg.isRewardedEnabled) return
        if (rewardedDailyCapReached(
                storedDayKey = rewardedDayKeyStored,
                storedCount = rewardedDayCount,
                todayKey = rewardedDayKey(
                    effectiveRewardedNowMs(
                        lastRewardedShownWallMs, lastRewardedShownElapsedMs,
                        System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                    ),
                ),
                dailyCap = cfg.rewardedDailyCap,
            )
        ) return
        if (!unityInitialized && !vungleInitialized) {
            initializeIfAllowed(appContext)
            return
        }
        if (rewardedReady() || isLoadingRewarded) {
            return
        }
        if (!cfg.unityEnabled && !cfg.vungleEnabled) return
        val vungleFirst = cfg.vungleEnabled &&
            (!cfg.unityEnabled || (!forceUnityFirst && cfg.fullscreenVungleFirst))
        if (vungleFirst && !vungleInitialized && vungleInitializing) {
            mainHandler.postDelayed({
                if (!vungleInitialized && !rewardedReady() && !isLoadingRewarded) {
                    preloadRewardedAd(appContext, forceUnityFirst = true)
                }
            }, 8_000L)
            return
        }
        isLoadingRewarded = true
        if (vungleFirst && vungleInitialized) {
            loadVungleRewarded(appContext) { vCode, vMsg ->
                if (cfg.unityEnabled && unityInitialized) {
                    Log.w(TAG, "Vungle rewarded failed: $vMsg; trying Unity")
                    loadUnityRewarded(appContext) { uCode, uMsg ->
                        failRewardedLoad(uCode, "$uMsg (after $vMsg)")
                    }
                } else failRewardedLoad(vCode, vMsg)
            }
        } else {
            loadUnityRewarded(appContext) { uCode, uMsg ->
                if (cfg.vungleEnabled && vungleInitialized) {
                    Log.w(TAG, "Unity rewarded failed: $uMsg; trying Vungle")
                    loadVungleRewarded(appContext) { vCode, vMsg ->
                        failRewardedLoad(vCode, "$vMsg (after $uMsg)")
                    }
                } else {
                    failRewardedLoad(uCode, uMsg)
                }
            }
        }
    }

    private fun failRewardedLoad(code: Int, message: String) {
        isLoadingRewarded = false
        rewardedLoadFailed = true
        recordAdLoadError(AdPlacement.REWARDED, code, message)
        scheduleRewardedRetry()
    }

    private fun loadUnityRewarded(
        context: Context,
        onFail: (Int, String) -> Unit,
    ) {
        if (!unityInitialized) {
            onFail(-1, "Unity not initialized")
            return
        }
        val placementId = unityRewardedPlacement()
        val guard = LoadGuard(mainHandler, LOAD_TIMEOUT_MS) {
            onFail(-3, "Unity rewarded load timed out; reset")
        }
        runCatching {
            UnityAds.load(placementId, object : IUnityAdsLoadListener {
                override fun onUnityAdsAdLoaded(placementId: String) {
                    if (!guard.settle()) return
                    unityRewardedReady = true
                    unityRewardedPlacementId = placementId
                    isLoadingRewarded = false
                    rewardedLoadFailed = false
                    rewardedRetryAttempt = 0
                    recordAdLoadSuccess(AdPlacement.REWARDED)
                    Log.d(TAG, "Unity rewarded loaded")
                    if (placementId != unityRewardedPlacement()) {
                        invalidateStaleReadyAds()
                        preloadRewardedAd(context)
                    }
                }

                override fun onUnityAdsFailedToLoad(
                    placementId: String,
                    error: UnityAds.UnityAdsLoadError,
                    message: String,
                ) {
                    if (guard.settle()) onFail(error.ordinal, "Unity $error: $message")
                }
            })
        }.onFailure {
            if (guard.settle()) onFail(-1, "Unity exception: ${it.message}")
        }
    }

    private fun loadVungleRewarded(
        context: Context,
        onFail: (Int, String) -> Unit,
    ) {
        if (!vungleInitialized) {
            onFail(-1, "Vungle not initialized")
            return
        }
        val placementId = vungleRewardedPlacement()
        val guard = LoadGuard(mainHandler, LOAD_TIMEOUT_MS) {
            onFail(-3, "Vungle rewarded load timed out; reset")
        }
        runCatching {
            val ad = VungleRewardedAd(context, placementId, AdConfig())
            ad.adListener = object : RewardedAdListener {
                override fun onAdLoaded(baseAd: BaseAd) {
                    if (!guard.settle()) return
                    vungleRewarded = ad
                    vungleRewardedPlacementId = placementId
                    isLoadingRewarded = false
                    rewardedLoadFailed = false
                    rewardedRetryAttempt = 0
                    recordAdLoadSuccess(AdPlacement.REWARDED)
                    Log.d(TAG, "Vungle rewarded loaded")
                    if (placementId != vungleRewardedPlacement()) {
                        invalidateStaleReadyAds()
                        preloadRewardedAd(context)
                    }
                }

                override fun onAdFailedToLoad(baseAd: BaseAd, adError: VungleError) {
                    if (!guard.settle()) return
                    if (vungleRewarded === ad) {
                        vungleRewarded = null
                        vungleRewardedPlacementId = null
                    }
                    Log.w(TAG, "Vungle rewarded failed: ${adError.code} ${adError.localizedMessage}")
                    onFail(adError.code, "Vungle: ${adError.localizedMessage}")
                }

                override fun onAdStart(baseAd: BaseAd) {}
                override fun onAdImpression(baseAd: BaseAd) {}
                override fun onAdEnd(baseAd: BaseAd) {}
                override fun onAdClicked(baseAd: BaseAd) {}
                override fun onAdLeftApplication(baseAd: BaseAd) {}
                override fun onAdRewarded(baseAd: BaseAd) {}
                override fun onAdFailedToPlay(baseAd: BaseAd, adError: VungleError) {}
            }
            ad.load()
        }.onFailure {
            if (guard.settle()) onFail(-1, "Vungle exception: ${it.message}")
        }
    }

    private fun scheduleRewardedRetry() {
        val context = appContextRef ?: return
        rewardedRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        val delayMs = adRetryDelayMs(rewardedRetryAttempt)
        rewardedRetryAttempt++
        val retry = Runnable {
            rewardedRetryRunnable = null
            if (RemoteAdsManager.configLoaded.value &&
                RemoteAdsManager.config.value.isRewardedEnabled
            ) preloadRewardedAd(context)
        }
        rewardedRetryRunnable = retry
        mainHandler.postDelayed(retry, delayMs)
    }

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
            !RemoteAdsManager.configLoaded.value || !cfg.isDirectAdsEnabled ||
                !cfg.rewardedThemeEnabled -> RewardedUnavailableReason.ADS_DISABLED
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
            rewardedReady() -> null
            rewardedLoadFailed -> RewardedUnavailableReason.LOAD_FAILED
            else -> RewardedUnavailableReason.NOT_LOADED_YET
        }
    }

    fun showRewardedAd(
        activity: Activity?,
        onRewardEarned: () -> Unit,
        onUnavailable: (RewardedUnavailableReason) -> Unit = {},
        onDismissedWithoutReward: () -> Unit = {},
        rewardKey: String? = null,
    ) {
        val cfg = RemoteAdsManager.config.value
        if (activity != null) {
            RemoteAdsManager.refreshIfStaleAsync(activity.applicationContext)
        }
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onUnavailable(RewardedUnavailableReason.NO_ACTIVITY)
            return
        }
        val reason = rewardedUnavailableReason(activity)
        if (reason != null || !rewardedReady()) {
            if (reason != RewardedUnavailableReason.COOLDOWN &&
                reason != RewardedUnavailableReason.DAILY_CAP &&
                cfg.isRewardedEnabled
            ) {
                rewardedRetryAttempt = 0
                rewardedRetryRunnable?.let { mainHandler.removeCallbacks(it) }
                rewardedRetryRunnable = null
                preloadRewardedAd(activity.applicationContext)
            }
            onUnavailable(reason ?: RewardedUnavailableReason.NOT_LOADED_YET)
            return
        }

        // Single-flight: claim before touching the SDK so a double-tap
        // can never show (or grant) twice. The duplicate call still gets
        // exactly one terminal callback.
        if (!rewardedShowInFlight.compareAndSet(false, true)) {
            onUnavailable(RewardedUnavailableReason.SHOW_FAILED)
            return
        }
        var rewardGranted = false
        var settled = false
        var shownPersisted = false
        var showTimeout: Runnable? = null
        fun settleOnce(): Boolean {
            if (settled) return false
            settled = true
            showTimeout?.let { mainHandler.removeCallbacks(it) }
            rewardedShowInFlight.set(false)
            _isFullscreenAdShowing.value = false
            return true
        }
        fun onShown() {
            if (shownPersisted) return
            shownPersisted = true
            _isFullscreenAdShowing.value = true
            persistRewardedShown(activity.applicationContext)
        }
        fun onClosed() {
            if (!settleOnce()) return
            preloadRewardedAd(activity.applicationContext)
            if (rewardGranted) {
                if (rewardKey != null) clearPendingReward(activity.applicationContext)
                onRewardEarned()
            } else {
                onDismissedWithoutReward()
            }
        }
        fun onShowFailed(code: Int, message: String) {
            if (!settleOnce()) return
            recordAdLoadError(AdPlacement.REWARDED, code, message)
            preloadRewardedAd(activity.applicationContext)
            onUnavailable(RewardedUnavailableReason.SHOW_FAILED)
        }
        // Settled timeout/reset: no terminal SDK callback within the
        // window settles as a close (granting if the reward already
        // landed) and frees the flight; late callbacks no-op above,
        // except a late grantReward still persists the pending reward.
        showTimeout = Runnable {
            recordAdLoadError(
                AdPlacement.REWARDED, -2,
                "Rewarded show timed out with no SDK callback; reset",
            )
            onClosed()
        }.also { mainHandler.postDelayed(it, REWARDED_SHOW_TIMEOUT_MS) }
        fun grantReward() {
            rewardGranted = true
            if (rewardKey != null) persistPendingReward(activity.applicationContext, rewardKey)
        }

        if (unityRewardedReady) {
            unityRewardedReady = false
            val loadedPlacementId = unityRewardedPlacementId
                ?: unityRewardedPlacement()
            unityRewardedPlacementId = null
            runCatching {
                UnityAds.show(
                    activity, loadedPlacementId, UnityAdsShowOptions(),
                    object : IUnityAdsShowListener {
                        override fun onUnityAdsShowStart(placementId: String) = onShown()
                        override fun onUnityAdsShowClick(placementId: String) {}
                        override fun onUnityAdsShowComplete(
                            placementId: String,
                            state: UnityAds.UnityAdsShowCompletionState,
                        ) {
                            if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                                grantReward()
                            }
                            onClosed()
                        }

                        override fun onUnityAdsShowFailure(
                            placementId: String,
                            error: UnityAds.UnityAdsShowError,
                            message: String,
                        ) = onShowFailed(error.ordinal, "Unity show $error: $message")
                    },
                )
            }.onFailure { onShowFailed(-1, "Unity show exception: ${it.message}") }
        } else {
            val ad = vungleRewarded
            vungleRewarded = null
            vungleRewardedPlacementId = null
            if (ad == null) {
                if (settleOnce()) {
                    onUnavailable(RewardedUnavailableReason.NOT_LOADED_YET)
                }
                return
            }
            ad.adListener = object : RewardedAdListener {
                override fun onAdLoaded(baseAd: BaseAd) {}
                override fun onAdStart(baseAd: BaseAd) = onShown()
                override fun onAdImpression(baseAd: BaseAd) {}
                override fun onAdEnd(baseAd: BaseAd) = onClosed()
                override fun onAdClicked(baseAd: BaseAd) {}
                override fun onAdLeftApplication(baseAd: BaseAd) {}
                override fun onAdRewarded(baseAd: BaseAd) = grantReward()
                override fun onAdFailedToLoad(baseAd: BaseAd, adError: VungleError) {}
                override fun onAdFailedToPlay(baseAd: BaseAd, adError: VungleError) =
                    onShowFailed(adError.code, "Vungle show: ${adError.localizedMessage}")
            }
            runCatching { ad.play() }
                .onFailure { onShowFailed(-1, "Vungle show exception: ${it.message}") }
        }
    }
}
