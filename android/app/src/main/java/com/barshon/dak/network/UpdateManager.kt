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
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

@Immutable
data class UpdateConfig(
    val admobEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val interstitialCooldownSec: Int = RemoteAdConfig.DEFAULT_INTERSTITIAL_COOLDOWN_SEC,
    val rewardedThemeEnabled: Boolean = true,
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
    private const val REMOTE_ADS_URL =
        "https://raw.githubusercontent.com/Barshon13/Card-game/main/remote-ads.json"
    private const val MARKET_URI = "market://details?id=$PACKAGE_ID"
    private const val WEB_PLAY_STORE_URI = "https://play.google.com/store/apps/details?id=$PACKAGE_ID"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 5_000
    private const val REQUEST_CODE_IMMEDIATE_UPDATE = 4101
    private const val REQUEST_CODE_FLEXIBLE_UPDATE = 4102

    private val _config = MutableStateFlow(UpdateConfig())
    val config: StateFlow<UpdateConfig> = _config.asStateFlow()

    private val _softUpdateDismissed = MutableStateFlow(false)
    val softUpdateDismissed: StateFlow<Boolean> = _softUpdateDismissed.asStateFlow()

    private var flexibleInstallListener: InstallStateUpdatedListener? = null

    fun dismissSoftUpdate() {
        _softUpdateDismissed.value = true
    }

    internal fun syncFromRemoteAdConfig(adConfig: RemoteAdConfig) {
        _config.value = UpdateConfig(
            admobEnabled = adConfig.admobEnabled,
            bannerEnabled = adConfig.bannerEnabled,
            interstitialCooldownSec = adConfig.interstitialCooldownSec,
            rewardedThemeEnabled = adConfig.rewardedThemeEnabled,
            minRequiredVersionCode = adConfig.minRequiredVersionCode,
            latestVersionCode = adConfig.latestVersionCode,
            updateTitle = adConfig.updateTitle,
            updateMessage = adConfig.updateMessage,
        )
    }

    /**
     * Fetches remote version & AdMob configuration from `remote-ads.json` first,
     * falling back to Firebase Remote Config if GitHub JSON is unreachable or fails.
     */
    suspend fun fetchUpdateConfig(context: Context? = null): UpdateConfig = withContext(Dispatchers.IO) {
        if (context != null) {
            runCatching {
                if (FirebaseApp.getApps(context).isEmpty()) {
                    FirebaseApp.initializeApp(context)
                }
            }
        }

        val jsonFetchResult = runCatching {
            val cacheBustedUrl = "$REMOTE_ADS_URL?t=${System.currentTimeMillis()}"
            val conn = (URL(cacheBustedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) {
                    error("HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                RemoteAdsManager.parseJson(body)
            } finally {
                conn.disconnect()
            }
        }

        val resolvedAdConfig = jsonFetchResult.getOrNull()
            ?: fetchFirebaseRemoteConfigFallback(RemoteAdsManager.config.value)

        RemoteAdsManager.updateConfigInternal(resolvedAdConfig)
        val updateCfg = UpdateConfig(
            admobEnabled = resolvedAdConfig.admobEnabled,
            bannerEnabled = resolvedAdConfig.bannerEnabled,
            interstitialCooldownSec = resolvedAdConfig.interstitialCooldownSec,
            rewardedThemeEnabled = resolvedAdConfig.rewardedThemeEnabled,
            minRequiredVersionCode = resolvedAdConfig.minRequiredVersionCode,
            latestVersionCode = resolvedAdConfig.latestVersionCode,
            updateTitle = resolvedAdConfig.updateTitle,
            updateMessage = resolvedAdConfig.updateMessage,
        )
        _config.value = updateCfg
        if (context != null && resolvedAdConfig.admobEnabled && ConsentManager.canRequestAds(context)) {
            AdManager.initializeIfAllowed(context)
        }
        updateCfg
    }

    /**
     * Fallback to Firebase Remote Config when `remote-ads.json` cannot be reached.
     */
    internal suspend fun fetchFirebaseRemoteConfigFallback(base: RemoteAdConfig): RemoteAdConfig =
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

                val cooldownSec = when {
                    rc.getValue("interstitialCooldownSec").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getLong("interstitialCooldownSec").toInt()
                    rc.getValue("interstitial_cooldown_sec").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getLong("interstitial_cooldown_sec").toInt()
                    else -> seed.interstitialCooldownSec
                }.coerceIn(0, 3600)

                val rewardedThemeEnabled = when {
                    rc.getValue("rewardedThemeEnabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("rewardedThemeEnabled")
                    rc.getValue("rewarded_theme_enabled").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getBoolean("rewarded_theme_enabled")
                    else -> seed.rewardedThemeEnabled
                }

                val minReqRaw = when {
                    rc.getValue("minRequiredVersionCode").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getLong("minRequiredVersionCode").toInt()
                    rc.getValue("min_required_version_code").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getLong("min_required_version_code").toInt()
                    else -> seed.minRequiredVersionCode
                }.coerceAtLeast(1)

                val latestRaw = when {
                    rc.getValue("latestVersionCode").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getLong("latestVersionCode").toInt()
                    rc.getValue("latest_version_code").source != FirebaseRemoteConfig.VALUE_SOURCE_STATIC ->
                        rc.getLong("latest_version_code").toInt()
                    else -> seed.latestVersionCode
                }.coerceAtLeast(minReqRaw)

                val titleRaw = rc.getString("updateTitle").trim().ifBlank {
                    rc.getString("update_title").trim()
                }.ifBlank { seed.updateTitle }.take(80)

                val msgRaw = rc.getString("updateMessage").trim().ifBlank {
                    rc.getString("update_message").trim()
                }.ifBlank { seed.updateMessage }.take(240)

                seed.copy(
                    admobEnabled = admobEnabled,
                    bannerEnabled = bannerEnabled,
                    interstitialCooldownSec = cooldownSec,
                    rewardedThemeEnabled = rewardedThemeEnabled,
                    minRequiredVersionCode = minReqRaw,
                    latestVersionCode = latestRaw,
                    updateTitle = titleRaw,
                    updateMessage = msgRaw,
                )
            }.getOrDefault(base)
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
        runCatching {
            val appUpdateManager = AppUpdateManagerFactory.create(activity.applicationContext)
            appUpdateManager.appUpdateInfo.addOnSuccessListener { info ->
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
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
            if (state.installStatus() == InstallStatus.DOWNLOADED) {
                runCatching { appUpdateManager.completeUpdate() }
            }
        }
        flexibleInstallListener = listener
        runCatching { appUpdateManager.registerListener(listener) }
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
