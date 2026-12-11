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

/**
 * Upgraded AdMob & Unity Mediation Manager (`AdManager`):
 * - Initializes `MobileAds` ONLY when the remote config has loaded
 *   (`RemoteAdsManager.configLoaded`, cache or fetch — P0-5 fail-closed),
 *   `ConsentManager.canRequestAds(context)` and `admobEnabled` are all true.
 * - Adaptive Banner helper (`getAdaptiveBannerAdSize`) used ONLY at the bottom of Home Screen and Multiplayer Lobby
 *   (strictly hidden on `GameTableScreen`).
 * - Preloaded Interstitial ONLY at `MATCH_OVER` ("Play Again" / "Home") respecting the 180s (`interstitialCooldownSec`) cooldown.
 * - Preloaded Rewarded Video Ad (`RewardedAd`) to unlock premium Table Themes and background songs
 *   for 1 hour (max 2 ads per hour per item) and 1-time Offline single-player "Undo".
 */
object AdManager {

    private const val TAG = "DakAdManager"
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isInitializing = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoadingInterstitial = false

    @Volatile
    private var lastInterstitialShownElapsedMs: Long = 0L

    @Volatile
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var isLoadingRewarded = false

    private val _isRewardedAdReady = MutableStateFlow(false)
    val isRewardedAdReady: StateFlow<Boolean> = _isRewardedAdReady.asStateFlow()

    /**
     * Initializes `MobileAds` ONLY when both `ConsentManager.canRequestAds(context)` and `cfg.admobEnabled` are true.
     */
    fun initializeIfAllowed(context: Context) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        if (!RemoteAdsManager.configLoaded.value ||
            (!cfg.enabled || !cfg.admobEnabled) || !ConsentManager.canRequestAds(appContext)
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

        runCatching {
            MobileAds.initialize(appContext) {
                isInitializing = false
                isInitialized = true
                Log.d(TAG, "MobileAds initialized with UMP consent & mediation")
                preloadInterstitial(appContext, RemoteAdsManager.config.value.interstitialAdUnitId)
                preloadRewardedAd(appContext, RemoteAdsManager.config.value.rewardedAdUnitId)
            }
        }.onFailure { err ->
            isInitializing = false
            Log.w(TAG, "MobileAds initialization error: ${err.message}")
        }
    }

    fun initialize(context: Context) {
        initializeIfAllowed(context)
    }

    /**
     * Computes an anchored Adaptive Banner `AdSize` for the bottom of Home Screen and Multiplayer Lobby.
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
    ): Boolean {
        val lastShown = lastInterstitialShownElapsedMs
        if (lastShown <= 0L) return true
        val elapsedMs = SystemClock.elapsedRealtime() - lastShown
        return elapsedMs >= cooldownSec.coerceAtLeast(0) * 1000L
    }

    fun preloadInterstitial(
        context: Context,
        adUnitId: String = RemoteAdsManager.config.value.interstitialAdUnitId,
    ) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        if (!RemoteAdsManager.configLoaded.value ||
            (!cfg.enabled || !cfg.admobEnabled) || !cfg.showInterstitialAfterMatch || adUnitId.isBlank()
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
                            Log.d(TAG, "Interstitial ad preloaded for $adUnitId")
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            interstitialAd = null
                            isLoadingInterstitial = false
                            Log.w(
                                TAG,
                                "Interstitial failed to load: code=${loadAdError.code}, msg=${loadAdError.message}",
                            )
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
     * Shows the preloaded Interstitial ONLY at `MATCH_OVER` ("Play Again" / "Home")
     * if UMP consent is granted, `admobEnabled` is true, and the 180s (`interstitialCooldownSec`) cooldown has elapsed.
     */
    fun showInterstitialIfReady(
        activity: Activity?,
        onContinue: () -> Unit,
    ) {
        val cfg = RemoteAdsManager.config.value
        val ad = interstitialAd
        if (activity == null || activity.isFinishing || activity.isDestroyed ||
            !RemoteAdsManager.configLoaded.value ||
            (!cfg.enabled || !cfg.admobEnabled) || !cfg.showInterstitialAfterMatch ||
            !ConsentManager.canRequestAds(activity) ||
            !isInterstitialCooldownElapsed(cfg.interstitialCooldownSec) ||
            ad == null
        ) {
            if (activity != null && RemoteAdsManager.configLoaded.value && cfg.enabled && cfg.admobEnabled && ConsentManager.canRequestAds(activity)) {
                preloadInterstitial(activity.applicationContext, cfg.interstitialAdUnitId)
            }
            onContinue()
            return
        }

        interstitialAd = null
        var handled = false
        fun finishOnce() {
            if (!handled) {
                handled = true
                onContinue()
            }
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                lastInterstitialShownElapsedMs = SystemClock.elapsedRealtime()
            }

            override fun onAdDismissedFullScreenContent() {
                Log.d(TAG, "Interstitial dismissed")
                finishOnce()
                preloadInterstitial(activity.applicationContext, cfg.interstitialAdUnitId)
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                Log.w(TAG, "Interstitial failed to show: code=${adError.code}, msg=${adError.message}")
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
        if (!RemoteAdsManager.configLoaded.value ||
            (!cfg.enabled || !cfg.admobEnabled) || !cfg.rewardedThemeEnabled || adUnitId.isBlank()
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
                            _isRewardedAdReady.value = true
                            Log.d(TAG, "Rewarded video ad preloaded for $adUnitId")
                        }

                        override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                            rewardedAd = null
                            isLoadingRewarded = false
                            _isRewardedAdReady.value = false
                            Log.w(
                                TAG,
                                "Rewarded ad failed to load: code=${loadAdError.code}, msg=${loadAdError.message}",
                            )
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
     * Displays the preloaded Rewarded Video Ad to unlock a premium Table Theme / background song for 1 hour
     * or trigger the 1-time Offline single-player "Undo".
     */
    fun showRewardedAd(
        activity: Activity?,
        onRewardEarned: () -> Unit,
        onUnavailable: () -> Unit = {},
    ) {
        val cfg = RemoteAdsManager.config.value
        val ad = rewardedAd
        if (activity == null || activity.isFinishing || activity.isDestroyed ||
            !RemoteAdsManager.configLoaded.value ||
            (!cfg.enabled || !cfg.admobEnabled) || !cfg.rewardedThemeEnabled ||
            !ConsentManager.canRequestAds(activity) || ad == null
        ) {
            if (activity != null && RemoteAdsManager.configLoaded.value && cfg.enabled && cfg.admobEnabled && ConsentManager.canRequestAds(activity)) {
                preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
            }
            onUnavailable()
            return
        }

        rewardedAd = null
        _isRewardedAdReady.value = false
        var rewardGranted = false

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
                if (rewardGranted) {
                    onRewardEarned()
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                Log.w(TAG, "Rewarded ad failed to show: code=${adError.code}, msg=${adError.message}")
                preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
                onUnavailable()
            }
        }

        runCatching {
            ad.show(
                activity,
                OnUserEarnedRewardListener {
                    rewardGranted = true
                },
            )
        }.onFailure { err ->
            Log.w(TAG, "Exception showing Rewarded ad: ${err.message}")
            preloadRewardedAd(activity.applicationContext, cfg.rewardedAdUnitId)
            onUnavailable()
        }
    }
}
