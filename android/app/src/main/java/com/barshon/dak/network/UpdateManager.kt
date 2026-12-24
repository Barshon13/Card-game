package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import com.barshon.dak.BuildConfig
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

@Immutable
data class UpdateConfig(
    val admobEnabled: Boolean = false,
    val bannerEnabled: Boolean = false,
    val interstitialCooldownSec: Int = RemoteAdConfig.DEFAULT_INTERSTITIAL_COOLDOWN_SEC,
    val rewardedThemeEnabled: Boolean = false,
    val minRequiredVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val updateTitle: String = RemoteAdConfig.DEFAULT_UPDATE_TITLE,
    val updateMessage: String = RemoteAdConfig.DEFAULT_UPDATE_MESSAGE,
) {
    val currentVersionCode: Int
        get() = BuildConfig.VERSION_CODE

    val isForceUpdateRequired: Boolean
        get() = BuildConfig.VERSION_CODE < minRequiredVersionCode

    val isSoftUpdateAvailable: Boolean
        get() = !isForceUpdateRequired && BuildConfig.VERSION_CODE < latestVersionCode
}

/**
 * True while a dismissed soft update stays snoozed: same (or older)
 * [latestVersionCode] than the one dismissed, and the snooze window has
 * not expired. A newer release than the dismissed one always re-prompts.
 */
fun isSoftUpdateSnoozed(
    snoozedUntilMs: Long,
    snoozedLatestVersionCode: Int,
    latestVersionCode: Int,
    nowMs: Long,
): Boolean =
    snoozedUntilMs > nowMs && latestVersionCode <= snoozedLatestVersionCode

/**
 * In-App Update & Version Control Manager (`UpdateManager`):
 * - Fetches `admobEnabled`, `bannerEnabled`, `interstitialCooldownSec`, `rewardedThemeEnabled`,
 *   `minRequiredVersionCode`, `latestVersionCode`, `updateTitle`, and `updateMessage`
 *   from `remote-ads.json` with Firebase Remote Config fallback.
 * - If `BuildConfig.VERSION_CODE < minRequiredVersionCode`, triggers a non-dismissible
 *   Force Update dialog (`AppUpdateType.IMMEDIATE` + fallback to `market://details?id=com.barshon.dak`).
 * - If `BuildConfig.VERSION_CODE < latestVersionCode`, triggers a dismissible
 *   Soft Update dialog (`AppUpdateType.FLEXIBLE` + fallback to `market://details?id=com.barshon.dak`).
 */
object UpdateManager {

    private const val PACKAGE_ID = "com.barshon.dak"
    private const val MARKET_URI = "market://details?id=$PACKAGE_ID"
    private const val WEB_PLAY_STORE_URI = "https://play.google.com/store/apps/details?id=$PACKAGE_ID"
    private const val REQUEST_CODE_IMMEDIATE_UPDATE = 4101
    private const val REQUEST_CODE_FLEXIBLE_UPDATE = 4102

    private val _config = MutableStateFlow(UpdateConfig())
    val config: StateFlow<UpdateConfig> = _config.asStateFlow()

    private val _softUpdateDismissed = MutableStateFlow(false)
    val softUpdateDismissed: StateFlow<Boolean> = _softUpdateDismissed.asStateFlow()

    private var flexibleInstallListener: InstallStateUpdatedListener? = null

    /**
     * True while a match is live (set from MainActivity on every phase
     * change). A downloaded flexible update must never auto-restart the
     * app mid-match; completion waits for Home / match-over.
     */
    @Volatile
    var isMatchActive: Boolean = false

    private const val PREFS_NAME = "dak_update_state"
    private const val PREF_KEY_SOFT_SNOOZED_UNTIL_MS = "soft_update_snoozed_until_ms"
    private const val PREF_KEY_SOFT_SNOOZED_LATEST = "soft_update_snoozed_latest_version"
    private const val SOFT_UPDATE_SNOOZE_MS = 3L * 24 * 60 * 60 * 1000

    @Volatile
    private var softSnoozedUntilMs: Long = 0L

    @Volatile
    private var softSnoozedLatestVersionCode: Int = 0

    @Volatile
    private var softSnoozeLoaded: Boolean = false

    /** Restores the persisted soft-update snooze once per process. */
    fun loadSoftUpdateSnooze(context: Context) {
        if (softSnoozeLoaded) return
        softSnoozeLoaded = true
        runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            softSnoozedUntilMs = prefs.getLong(PREF_KEY_SOFT_SNOOZED_UNTIL_MS, 0L)
            softSnoozedLatestVersionCode = prefs.getInt(PREF_KEY_SOFT_SNOOZED_LATEST, 0)
        }
        refreshSoftDismissed()
    }

    private fun refreshSoftDismissed() {
        _softUpdateDismissed.value = isSoftUpdateSnoozed(
            snoozedUntilMs = softSnoozedUntilMs,
            snoozedLatestVersionCode = softSnoozedLatestVersionCode,
            latestVersionCode = _config.value.latestVersionCode,
            nowMs = System.currentTimeMillis(),
        )
    }

    /**
     * Dismissing a soft update snoozes it for 3 days (persisted, so it
     * no longer nags on every cold start), unless a newer release than
     * the dismissed one appears first. Force updates are never snoozed.
     */
    fun dismissSoftUpdate(context: Context? = null) {
        softSnoozedUntilMs = System.currentTimeMillis() + SOFT_UPDATE_SNOOZE_MS
        softSnoozedLatestVersionCode = _config.value.latestVersionCode
        _softUpdateDismissed.value = true
        if (context != null) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(PREF_KEY_SOFT_SNOOZED_UNTIL_MS, softSnoozedUntilMs)
                    .putInt(PREF_KEY_SOFT_SNOOZED_LATEST, softSnoozedLatestVersionCode)
                    .commit()
            }
        }
    }

    internal fun syncFromRemoteAdConfig(adConfig: RemoteAdConfig) {
        // Derived gates, so the master `enabled=false` switch is honored
        // by every consumer of this config too.
        _config.value = UpdateConfig(
            admobEnabled = adConfig.isAdMobEnabled,
            bannerEnabled = adConfig.isBannerEnabled,
            interstitialCooldownSec = adConfig.interstitialCooldownSec,
            rewardedThemeEnabled = adConfig.isRewardedEnabled,
            minRequiredVersionCode = adConfig.minRequiredVersionCode,
            latestVersionCode = adConfig.latestVersionCode,
            updateTitle = adConfig.updateTitle,
            updateMessage = adConfig.updateMessage,
        )
        // A newer latestVersionCode than the snoozed one re-prompts.
        if (softSnoozeLoaded) refreshSoftDismissed()
    }

    /**
     * Fetches remote version & AdMob configuration. Delegates to
     * [RemoteAdsManager.fetchConfig], the single-flight fetch shared with
     * the sponsor-ad load, so `remote-ads.json` is downloaded once instead
     * of twice racing each other. Fail-closed: until that config resolves
     * (cache or fetch) and explicitly enables ads, nothing initializes.
     */
    suspend fun fetchUpdateConfig(context: Context? = null): UpdateConfig {
        if (context != null) {
            loadSoftUpdateSnooze(context)
            runCatching {
                if (FirebaseApp.getApps(context).isEmpty()) {
                    FirebaseApp.initializeApp(context)
                }
            }
        }
        val resolvedAdConfig = RemoteAdsManager.fetchConfig(context)
        // fetchConfig already synced _config via syncFromRemoteAdConfig.
        if (context != null &&
            RemoteAdsManager.configLoaded.value &&
            resolvedAdConfig.anyAdMobPlacementEnabled &&
            ConsentManager.canRequestAds(context)
        ) {
            AdManager.initializeIfAllowed(context)
        }
        return _config.value
    }

    /**
     * Fallback to Firebase Remote Config when `remote-ads.json` cannot be reached.
     */
    /**
     * Bounded at ~5s: the two Remote Config task awaits below have no
     * timeout of their own, and an unbounded hang here would hold
     * RemoteAdsManager's fetch mutex (kill-switch/force-update config)
     * for the whole process. On timeout the [base] config is kept.
     */
    internal suspend fun fetchFirebaseRemoteConfigFallback(base: RemoteAdConfig): RemoteAdConfig =
        withTimeoutOrNull(5_000L) {
            fetchFirebaseRemoteConfigFallbackBounded(base)
        } ?: base

    private suspend fun fetchFirebaseRemoteConfigFallbackBounded(
        base: RemoteAdConfig,
    ): RemoteAdConfig =
        withContext(Dispatchers.IO) {
            runCatching {
                val rc = FirebaseRemoteConfig.getInstance()
                val settings = FirebaseRemoteConfigSettings.Builder()
                    .setMinimumFetchIntervalInSeconds(0L)
                    .build()
                suspendCancellableCoroutine { cont ->
                    rc.setConfigSettingsAsync(settings)
                        .addOnCompleteListener {
                            if (cont.isActive) {
                                cont.resume(Unit)
                            }
                        }
                }
                rc.setDefaultsAsync(
                    mapOf(
                        "admobEnabled" to base.admobEnabled,
                        "bannerEnabled" to base.bannerEnabled,
                        "interstitialCooldownSec" to base.interstitialCooldownSec.toLong(),
                        "rewardedThemeEnabled" to base.rewardedThemeEnabled,
                        "minRequiredVersionCode" to base.minRequiredVersionCode.toLong(),
                        "latestVersionCode" to base.latestVersionCode.toLong(),
                        "updateTitle" to base.updateTitle,
                        "updateMessage" to base.updateMessage,
                    )
                )

                suspendCancellableCoroutine { cont ->
                    rc.fetchAndActivate()
                        .addOnCompleteListener {
                            if (cont.isActive) {
                                cont.resume(Unit)
                            }
                        }
                }

                // If full JSON is stored in Firebase Remote Config under "remote_ads_json", parse it first
                val rawJsonParam = rc.getString("remote_ads_json").trim()
                val parsedFromJson = if (rawJsonParam.startsWith("{")) {
                    runCatching { RemoteAdsManager.parseJson(rawJsonParam) }.getOrNull()
                } else {
                    null
                }
                val seed = parsedFromJson ?: base

                val admobEnabled = when {
                    rc.getValue("admobEnabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("admobEnabled")
                    rc.getValue("admob_enabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("admob_enabled")
                    else -> seed.admobEnabled
                }

                val bannerEnabled = when {
                    rc.getValue("bannerEnabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("bannerEnabled")
                    rc.getValue("banner_enabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("banner_enabled")
                    else -> seed.bannerEnabled
                }

                val cooldownSec = readRemoteLong(
                    rc,
                    "interstitialCooldownSec",
                    "interstitial_cooldown_sec",
                )
                    ?.coerceIn(15L, 600L)
                    ?.toInt()
                    ?: seed.interstitialCooldownSec.coerceIn(15, 600)

                val rewardedThemeEnabled = when {
                    rc.getValue("rewardedThemeEnabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("rewardedThemeEnabled")
                    rc.getValue("rewarded_theme_enabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("rewarded_theme_enabled")
                    else -> seed.rewardedThemeEnabled
                }

                val minReqRaw = readRemoteLong(
                    rc,
                    "minRequiredVersionCode",
                    "min_required_version_code",
                )
                    ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                    ?.toInt()
                    ?: seed.minRequiredVersionCode

                val latestRaw = readRemoteLong(rc, "latestVersionCode", "latest_version_code")
                    ?.takeIf { it in 1L..Int.MAX_VALUE.toLong() }
                    ?.toInt()
                    ?: seed.latestVersionCode

                // Same anti-brick sanity bound as the JSON path (P0-5).
                val (minReq, latest) = RemoteAdConfig.sanitizeVersionCodes(
                    minRequiredRaw = minReqRaw,
                    latestRaw = latestRaw,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                )

                val titleRaw = rc.getString("updateTitle").trim().ifBlank {
                    rc.getString("update_title").trim()
                }.ifBlank { seed.updateTitle }.take(80)

                val msgRaw = rc.getString("updateMessage").trim().ifBlank {
                    rc.getString("update_message").trim()
                }.ifBlank { seed.updateMessage }.take(240)

                // GitHub remote-ads.json is authoritative for ads: Remote
                // Config can only turn ads further off, never on over the
                // kill-switch, and unit IDs always come from the base.
                // Only the (sanity-clamped) update-version fields above may
                // be supplied by Remote Config. Caller never persists this.
                RemoteAdConfig.mergeRemoteConfigFallback(
                    base = base,
                    candidate = seed.copy(
                        admobEnabled = admobEnabled,
                        bannerEnabled = bannerEnabled,
                        interstitialCooldownSec = cooldownSec,
                        rewardedThemeEnabled = rewardedThemeEnabled,
                        minRequiredVersionCode = minReq,
                        latestVersionCode = latest,
                        updateTitle = titleRaw,
                        updateMessage = msgRaw,
                    ),
                )
            }.getOrDefault(base)
        }

    private fun readRemoteLong(
        rc: FirebaseRemoteConfig,
        vararg keys: String,
    ): Long? {
        for (key in keys) {
            val value = rc.getValue(key)
            if (value.source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC) {
                value.asString().trim().toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    /**
     * Initiates Google Play In-App Update (`AppUpdateType.IMMEDIATE` for Force Update,
     * `AppUpdateType.FLEXIBLE` for Soft Update) and falls back cleanly to
     * `market://details?id=com.barshon.dak` if Play In-App Update is unavailable on the device.
     */
    fun startUpdateFlowOrOpenStore(activity: Activity, isForceUpdate: Boolean) {
        val updateType = if (isForceUpdate) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val requestCode = if (isForceUpdate) REQUEST_CODE_IMMEDIATE_UPDATE else REQUEST_CODE_FLEXIBLE_UPDATE

        runCatching {
            val appUpdateManager = AppUpdateManagerFactory.create(activity.applicationContext)
            appUpdateManager.appUpdateInfo
                .addOnSuccessListener { appUpdateInfo ->
                    val availability = appUpdateInfo.updateAvailability()
                    val isAvailable = availability == UpdateAvailability.UPDATE_AVAILABLE ||
                        availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS

                    if (isAvailable && appUpdateInfo.isUpdateTypeAllowed(updateType)) {
                        if (updateType == AppUpdateType.FLEXIBLE) {
                            registerFlexibleInstallListener(appUpdateManager)
                        }
                        val started = runCatching {
                            appUpdateManager.startUpdateFlowForResult(
                                appUpdateInfo,
                                activity,
                                AppUpdateOptions.newBuilder(updateType).build(),
                                requestCode,
                            )
                        }.getOrDefault(false)
                        if (!started) {
                            openPlayStore(activity)
                        }
                    } else if (isAvailable && isForceUpdate && appUpdateInfo.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) {
                        registerFlexibleInstallListener(appUpdateManager)
                        val started = runCatching {
                            appUpdateManager.startUpdateFlowForResult(
                                appUpdateInfo,
                                activity,
                                AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(),
                                REQUEST_CODE_FLEXIBLE_UPDATE,
                            )
                        }.getOrDefault(false)
                        if (!started) {
                            openPlayStore(activity)
                        }
                    } else {
                        openPlayStore(activity)
                    }
                }
                .addOnFailureListener {
                    openPlayStore(activity)
                }
        }.onFailure {
            openPlayStore(activity)
        }
    }

    /**
     * Called from `MainActivity.onResume()` to complete downloaded flexible updates
     * or resume an interrupted immediate update flow.
     */
    fun onActivityResumed(activity: Activity) {
        // Never auto-restart (flexible complete) or re-enter an immediate
        // flow over a live match; both wait for Home / match-over. The
        // force-update prompt itself is entry-gated in MainActivity.
        if (isMatchActive) return
        runCatching {
            val appUpdateManager = AppUpdateManagerFactory.create(activity.applicationContext)
            appUpdateManager.appUpdateInfo.addOnSuccessListener { info ->
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    unregisterFlexibleInstallListener(appUpdateManager)
                    appUpdateManager.completeUpdate()
                } else if (
                    info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS &&
                    info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
                ) {
                    runCatching {
                        appUpdateManager.startUpdateFlowForResult(
                            info,
                            activity,
                            AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(),
                            REQUEST_CODE_IMMEDIATE_UPDATE,
                        )
                    }
                }
            }
        }
    }

    private fun registerFlexibleInstallListener(
        appUpdateManager: com.google.android.play.core.appupdate.AppUpdateManager,
    ) {
        flexibleInstallListener?.let { old ->
            runCatching { appUpdateManager.unregisterListener(old) }
        }
        val listener = InstallStateUpdatedListener { state ->
            when (state.installStatus()) {
                InstallStatus.DOWNLOADED -> {
                    // Mid-match: leave the downloaded update pending;
                    // onActivityResumed completes it at Home/match-over.
                    if (!isMatchActive) {
                        unregisterFlexibleInstallListener(appUpdateManager)
                        runCatching { appUpdateManager.completeUpdate() }
                    }
                }
                InstallStatus.FAILED, InstallStatus.CANCELED ->
                    unregisterFlexibleInstallListener(appUpdateManager)
                else -> Unit
            }
        }
        flexibleInstallListener = listener
        runCatching { appUpdateManager.registerListener(listener) }
    }

    /** Removes the flexible-install listener so it cannot leak/accumulate. */
    private fun unregisterFlexibleInstallListener(
        appUpdateManager: com.google.android.play.core.appupdate.AppUpdateManager,
    ) {
        flexibleInstallListener?.let { listener ->
            flexibleInstallListener = null
            runCatching { appUpdateManager.unregisterListener(listener) }
        }
    }

    /**
     * Opens Google Play Store directly at `market://details?id=com.barshon.dak`
     * with HTTPS Play Store browser fallback.
     */
    fun openPlayStore(context: Context) {
        runCatching {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse(MARKET_URI)).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (marketIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(marketIntent)
            } else {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(MARKET_URI)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(WEB_PLAY_STORE_URI)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }
}
