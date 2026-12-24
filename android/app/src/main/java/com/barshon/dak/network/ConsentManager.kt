package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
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

    /** True while a gather's async UMP callbacks are still outstanding. */
    @Volatile
    private var gatherInFlight: Boolean = false

    /** Consecutive failed gathers, for bounded retry backoff. */
    @Volatile
    private var gatherRetryAttempt: Int = 0

    @Volatile
    private var gatherRetryScheduled: Boolean = false

    private val retryHandler = Handler(Looper.getMainLooper())

    private const val MAX_GATHER_RETRIES = 3
    private val GATHER_RETRY_DELAYS_MS = longArrayOf(10_000L, 30_000L, 90_000L)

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
     * A gather finished without error: keep the latch (no re-gather this
     * process), clear retry state, and report the refreshed consent state.
     */
    private fun onGatherSucceeded(
        activity: Activity,
        onConsentGathered: (canRequestAds: Boolean) -> Unit,
    ) {
        if (!gatherInFlight) return
        gatherInFlight = false
        gatherRetryAttempt = 0
        refreshStates(activity.applicationContext)
        onConsentGathered(_canRequestAdsState.value)
    }

    /**
     * A gather failed (info-update error, form error, or a dead activity
     * before the form could show). Previously the latch stayed set for the
     * whole process, so a first-launch offline EEA user never gathered
     * consent — and no ads ever loaded — until an app restart. Now: if
     * cached consent already allows ads, keep the latch and carry on;
     * otherwise RESET the latch and retry with bounded backoff
     * (10s/30s/90s, max [MAX_GATHER_RETRIES] retries). After the retries
     * are exhausted the latch stays reset, so a later caller (config
     * resolving, next resume/recomposition trigger) can gather again with
     * a fresh bounded cycle. The callback is deferred to the retry's
     * outcome so it still fires exactly once.
     */
    private fun onGatherFailed(
        activity: Activity,
        onConsentGathered: (canRequestAds: Boolean) -> Unit,
    ) {
        if (!gatherInFlight) return
        gatherInFlight = false
        refreshStates(activity.applicationContext)
        if (_canRequestAdsState.value) {
            gatherRetryAttempt = 0
            onConsentGathered(_canRequestAdsState.value)
            return
        }
        gatherAttemptedForEnabledAds = false
        if (activity.isFinishing || activity.isDestroyed ||
            !adsActuallyEnabled() || gatherRetryScheduled
        ) {
            onConsentGathered(_canRequestAdsState.value)
            return
        }
        if (gatherRetryAttempt >= MAX_GATHER_RETRIES) {
            gatherRetryAttempt = 0
            onConsentGathered(_canRequestAdsState.value)
            return
        }
        val delayMs = GATHER_RETRY_DELAYS_MS[
            gatherRetryAttempt.coerceIn(0, GATHER_RETRY_DELAYS_MS.lastIndex)
        ]
        gatherRetryAttempt++
        gatherRetryScheduled = true
        Log.w(TAG, "UMP gather failed; retry $gatherRetryAttempt/$MAX_GATHER_RETRIES in ${delayMs}ms")
        retryHandler.postDelayed(
            {
                gatherRetryScheduled = false
                if (activity.isFinishing || activity.isDestroyed || !adsActuallyEnabled()) {
                    gatherRetryAttempt = 0
                    onConsentGathered(_canRequestAdsState.value)
                } else {
                    gatherConsent(activity, onConsentGathered)
                }
            },
            delayMs,
        )
    }

    /**
     * Requests UMP consent info update and loads/shows the consent form if required.
     * Immediately checks `canRequestAds()` before and after the UMP flow so returning users
     * with cached consent can initialize `MobileAds` without delay.
     * A failed gather resets the latch and retries with bounded backoff
     * (see [onGatherFailed]) instead of latching for the whole process.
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
        if (gatherInFlight || gatherAttemptedForEnabledAds) {
            refreshStates(appContext)
            onConsentGathered(_canRequestAdsState.value)
            return
        }
        gatherAttemptedForEnabledAds = true
        gatherInFlight = true
        refreshStates(appContext)

        runCatching {
            val params = ConsentRequestParameters.Builder()
                // Dak's Play target audience is 18+ only, so users are
                // NOT under the age of consent: false is the correct tag.
                // (If the target audience ever includes minors, this and
                // the AdMob child-directed settings must change together.)
                .setTagForUnderAgeOfConsent(false)
                .build()
            val consentInformation = UserMessagingPlatform.getConsentInformation(appContext)

            consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                {
                    // The activity may have finished while UMP was updating;
                    // never ask the SDK to show a form on a dead activity.
                    // That is an incomplete gather, not a success: reset the
                    // latch so a live activity can gather again.
                    if (activity.isFinishing || activity.isDestroyed) {
                        onGatherFailed(activity, onConsentGathered)
                    } else {
                        runCatching {
                            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                                if (formError != null) {
                                    Log.w(TAG, "UMP consent form warning: ${formError.errorCode} - ${formError.message}")
                                    onGatherFailed(activity, onConsentGathered)
                                } else {
                                    onGatherSucceeded(activity, onConsentGathered)
                                }
                            }
                        }.onFailure { err ->
                            Log.w(TAG, "UMP consent form failed: ${err.message}")
                            onGatherFailed(activity, onConsentGathered)
                        }
                    }
                },
                { requestError ->
                    Log.w(TAG, "UMP consent info update error: ${requestError.errorCode} - ${requestError.message}")
                    onGatherFailed(activity, onConsentGathered)
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "UMP gatherConsent error: ${err.message}")
            onGatherFailed(activity, onConsentGathered)
        }
    }

    /**
     * Opens the UMP privacy options form when "Privacy & Ad Settings" is tapped in Settings.
     */
    fun showPrivacyOptionsForm(
        activity: Activity,
        onDismissed: () -> Unit = {},
    ) {
        // Consent stays manageable even when ads are remotely OFF: a user
        // who consented while ads were on must still be able to change
        // it after the kill-switch. Only UMP's own requirement status
        // gates the form (no status = nothing gathered = nothing to show).
        if (activity.isFinishing || activity.isDestroyed ||
            !isPrivacyOptionsRequired(activity.applicationContext)
        ) {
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
