package com.barshon.dak.network

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

/**
 * Lifecycle-safe Google AdMob helper handling SDK initialization, Interstitial preloading on Main thread,
 * and reliable post-match Interstitial display with clean fallback callbacks.
 */
object AdMobManager {

    private const val TAG = "DakAdMob"
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isInitializing = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoadingInterstitial = false

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        if (isInitialized) {
            preloadInterstitial(appContext)
            return
        }
        if (isInitializing) return
        isInitializing = true

        runCatching {
            MobileAds.initialize(appContext) {
                isInitializing = false
                isInitialized = true
                Log.d(TAG, "MobileAds initialized cleanly")
                preloadInterstitial(appContext)
            }
        }.onFailure { err ->
            isInitializing = false
            Log.w(TAG, "MobileAds initialization error: ${err.message}")
        }
    }

    fun preloadInterstitial(
        context: Context,
        adUnitId: String = RemoteAdsManager.config.value.interstitialAdUnitId,
    ) {
        val appContext = context.applicationContext
        val cfg = RemoteAdsManager.config.value
        if (!cfg.admobEnabled || !cfg.showInterstitialAfterMatch || adUnitId.isBlank()) {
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
                            Log.d(TAG, "Interstitial ad loaded for $adUnitId")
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

    fun showInterstitialIfReady(
        activity: Activity?,
        onContinue: () -> Unit,
    ) {
        val cfg = RemoteAdsManager.config.value
        val ad = interstitialAd
        if (activity == null || activity.isFinishing || activity.isDestroyed ||
            !cfg.admobEnabled || !cfg.showInterstitialAfterMatch || ad == null
        ) {
            if (activity != null) {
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
}
