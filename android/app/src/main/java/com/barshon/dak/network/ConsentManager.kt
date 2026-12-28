package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Consent gate after AdMob/UMP removal (v48).
 *
 * Google UMP was tied to the rejected AdMob app, so the UMP SDK is
 * removed with play-services-ads. Unity Ads presents its own privacy
 * consent flow where required (EEA) when no consent state is set, and
 * Liftoff/Vungle serves limited/non-personalized ads until a consent
 * status is provided — so this gate no longer blocks ad requests and
 * there is no UMP privacy-options form to show (Settings row hidden).
 * API surface is kept so call sites do not change. If a CMP is added
 * later, wire its result into [canRequestAds] and forward consent to
 * Unity (MetaData "gdpr.consent") and Vungle (setConsentStatus).
 * See docs/DIRECT_ADS_V48.md for the GDPR/Data-safety notes.
 */
object ConsentManager {

    private val _canRequestAdsState = MutableStateFlow(true)
    val canRequestAdsState: StateFlow<Boolean> = _canRequestAdsState.asStateFlow()

    private val _isPrivacyOptionsRequiredState = MutableStateFlow(false)
    val isPrivacyOptionsRequiredState: StateFlow<Boolean> =
        _isPrivacyOptionsRequiredState.asStateFlow()

    fun canRequestAds(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        _canRequestAdsState.value = true
        return true
    }

    fun isPrivacyOptionsRequired(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        _isPrivacyOptionsRequiredState.value = false
        return false
    }

    /** True only when a loaded config enables at least one placement. */
    fun adsActuallyEnabled(): Boolean =
        RemoteAdsManager.configLoaded.value &&
            RemoteAdsManager.config.value.anyAdMobPlacementEnabled

    /**
     * No consent form to gather without UMP: initialize the direct
     * networks (still fail-closed on remote config) and report allowed.
     */
    fun gatherConsent(
        activity: Activity,
        onConsentGathered: (canRequestAds: Boolean) -> Unit = {},
    ) {
        if (!activity.isFinishing && !activity.isDestroyed && adsActuallyEnabled()) {
            AdManager.initializeIfAllowed(activity.applicationContext)
        }
        onConsentGathered(true)
    }

    /** No UMP privacy-options form exists anymore; just dismiss. */
    fun showPrivacyOptionsForm(
        @Suppress("UNUSED_PARAMETER") activity: Activity,
        onDismissed: () -> Unit = {},
    ) {
        onDismissed()
    }
}
