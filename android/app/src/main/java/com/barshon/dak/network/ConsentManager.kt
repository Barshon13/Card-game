package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Google User Messaging Platform (UMP) Consent Manager (`ConsentManager`):
 * - Calls `requestConsentInfoUpdate` + `loadAndShowConsentFormIfRequired` on startup.
 * - Exposes reactive `canRequestAdsState` and `isPrivacyOptionsRequiredState`.
 * - Initializes `MobileAds` via `AdManager.initializeIfAllowed` ONLY when `canRequestAds()`
 *   and `admobEnabled` are both true.
 * - Provides `showPrivacyOptionsForm` for the "Privacy & Ad Settings" row in Settings when required.
 */
object ConsentManager {

    private const val TAG = "DakConsent"

    private val _canRequestAdsState = MutableStateFlow(false)
    val canRequestAdsState: StateFlow<Boolean> = _canRequestAdsState.asStateFlow()

    private val _isPrivacyOptionsRequiredState = MutableStateFlow(false)
    val isPrivacyOptionsRequiredState: StateFlow<Boolean> = _isPrivacyOptionsRequiredState.asStateFlow()

    fun canRequestAds(context: Context): Boolean {
        val allowed = runCatching {
            UserMessagingPlatform.getConsentInformation(context.applicationContext).canRequestAds()
        }.getOrDefault(false)
        _canRequestAdsState.value = allowed
        return allowed
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean {
        val required = runCatching {
            val info = UserMessagingPlatform.getConsentInformation(context.applicationContext)
            info.privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        }.getOrDefault(false)
        _isPrivacyOptionsRequiredState.value = required
        return required
    }

    /** True once a consent gather ran while ads were actually enabled. */
    @Volatile
    private var gatherAttemptedForEnabledAds: Boolean = false

    /**
     * True only when a loaded config enables at least one AdMob placement.
     * No UMP form (consent or privacy options) may show while ads are
     * disabled — there is nothing to consent to.
     */
    fun adsActuallyEnabled(): Boolean =
        RemoteAdsManager.configLoaded.value &&
            RemoteAdsManager.config.value.anyAdMobPlacementEnabled

    private fun refreshStates(context: Context) {
        val appContext = context.applicationContext
        val canRequest = canRequestAds(appContext)
        isPrivacyOptionsRequired(appContext)
        // P0-5: cached consent alone must not start MobileAds before the
        // remote config (cache or fetch) has resolved and enabled ads.
        if (canRequest &&
            RemoteAdsManager.configLoaded.value &&
            RemoteAdsManager.config.value.anyAdMobPlacementEnabled
        ) {
            AdManager.initializeIfAllowed(appContext)
        }
    }

    /**
     * Requests UMP consent info update and loads/shows the consent form if required.
     * Immediately checks `canRequestAds()` before and after the UMP flow so returning users
     * with cached consent can initialize `MobileAds` without delay.
     */
    fun gatherConsent(
        activity: Activity,
        onConsentGathered: (canRequestAds: Boolean) -> Unit = {},
    ) {
        val appContext = activity.applicationContext
        // Ads disabled (or config not resolved yet): never show a consent
        // form for ads that will not load. Callers re-invoke this when the
        // config resolves with ads enabled; the flag below only latches
        // after a gather that actually ran for enabled ads.
        if (!adsActuallyEnabled() || activity.isFinishing || activity.isDestroyed) {
            onConsentGathered(_canRequestAdsState.value)
            return
        }
        if (gatherAttemptedForEnabledAds) {
            refreshStates(appContext)
            onConsentGathered(_canRequestAdsState.value)
            return
        }
        gatherAttemptedForEnabledAds = true
        refreshStates(appContext)

        runCatching {
            val params = ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent(false)
                .build()
            val consentInformation = UserMessagingPlatform.getConsentInformation(appContext)

            consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                {
                    // The activity may have finished while UMP was updating;
                    // never ask the SDK to show a form on a dead activity.
                    if (activity.isFinishing || activity.isDestroyed) {
                        refreshStates(appContext)
                        onConsentGathered(_canRequestAdsState.value)
                    } else {
                        runCatching {
                            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                                if (formError != null) {
                                    Log.w(TAG, "UMP consent form warning: ${formError.errorCode} - ${formError.message}")
                                }
                                refreshStates(appContext)
                                onConsentGathered(_canRequestAdsState.value)
                            }
                        }.onFailure { err ->
                            Log.w(TAG, "UMP consent form failed: ${err.message}")
                            refreshStates(appContext)
                            onConsentGathered(_canRequestAdsState.value)
                        }
                    }
                },
                { requestError ->
                    Log.w(TAG, "UMP consent info update error: ${requestError.errorCode} - ${requestError.message}")
                    refreshStates(appContext)
                    onConsentGathered(_canRequestAdsState.value)
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "UMP gatherConsent error: ${err.message}")
            refreshStates(appContext)
            onConsentGathered(_canRequestAdsState.value)
        }
    }

    /**
     * Opens the UMP privacy options form when "Privacy & Ad Settings" is tapped in Settings.
     */
    fun showPrivacyOptionsForm(
        activity: Activity,
        onDismissed: () -> Unit = {},
    ) {
        if (!adsActuallyEnabled() || activity.isFinishing || activity.isDestroyed) {
            onDismissed()
            return
        }
        runCatching {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
                if (formError != null) {
                    Log.w(TAG, "UMP privacy options form error: ${formError.errorCode} - ${formError.message}")
                }
                refreshStates(activity.applicationContext)
                onDismissed()
            }
        }.onFailure {
            onDismissed()
        }
    }
}
