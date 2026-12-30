package com.barshon.dak.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.AdPlacement
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.RemoteAdConfig
import com.barshon.dak.ui.theme.DakColors
import com.unity3d.services.banners.BannerErrorInfo
import com.unity3d.services.banners.BannerView
import com.unity3d.services.banners.UnityBannerSize
import com.vungle.ads.BannerAdListener
import com.vungle.ads.BaseAd
import com.vungle.ads.VungleAdSize
import com.vungle.ads.VungleBannerView
import com.vungle.ads.VungleError

/**
 * Direct-network banner (v48, Home-only): Unity BannerView first; on
 * Unity load failure the slot swaps to a Liftoff/Vungle banner; on
 * both failing it retries Unity with backoff (5s/10s/20s/40s, capped
 * 60s) while composed. The caller removes this from composition while
 * any modal covers Home, so no obscured impressions. While
 * loading/failed the reserved 320x50 slot shows "Ad loading…" with
 * the last network error code (v46 diagnostics, kept).
 */

/**
 * Height Home must reserve at the bottom for the banner slot: the
 * 320x50 banner plus bottom padding, with a 64dp floor that also
 * covers the sponsor fallback, so Home content never shifts.
 */
@Composable
fun rememberHomeBannerSlotHeightDp(): androidx.compose.ui.unit.Dp = 64.dp

private enum class BannerNetwork { UNITY, VUNGLE }

@Composable
fun DirectBannerBar(
    maxWidthDp: Int = 360,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val remoteCfg by RemoteAdsManager.config.collectAsStateWithLifecycle()
    val configLoaded by RemoteAdsManager.configLoaded.collectAsStateWithLifecycle()
    val isAdsInitialized by AdManager.isInitializedState.collectAsStateWithLifecycle()
    val eligible = configLoaded && remoteCfg.isBannerEnabled &&
        (remoteCfg.unityEnabled || remoteCfg.vungleEnabled)

    LaunchedEffect(eligible, isAdsInitialized, remoteCfg.unityEnabled, remoteCfg.vungleEnabled) {
        if (eligible) {
            AdManager.initializeIfAllowed(context)
        }
        if (eligible) {
            RemoteAdsManager.refreshIfStaleAsync(context)
        }
    }
    if (!eligible) return

    val bannerWidthDp = minOf(maxWidthDp, 360).coerceIn(320, 360).dp
    val bannerHeightDp = 50.dp

    if (!isAdsInitialized) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.width(bannerWidthDp).height(bannerHeightDp),
        ) {
            Text(
                text = "Ad loading…",
                color = DakColors.GoldSoft.copy(alpha = 0.75f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }

    val retryHandler = remember { Handler(Looper.getMainLooper()) }
    val network = remember(remoteCfg.unityEnabled, remoteCfg.vungleEnabled) {
        mutableStateOf(
            if (remoteCfg.unityEnabled) BannerNetwork.UNITY else BannerNetwork.VUNGLE,
        )
    }
    val attempt = remember { mutableIntStateOf(0) }
    val consecutiveFailures = remember { mutableIntStateOf(0) }
    val bannerLoaded = remember { mutableStateOf(false) }
    val lastAdErrors by AdManager.lastAdLoadErrors.collectAsStateWithLifecycle()

    fun scheduleRetry(next: BannerNetwork) {
        val failures = consecutiveFailures.intValue + 1
        consecutiveFailures.intValue = failures
        val delayMs = minOf(5_000L shl minOf(failures - 1, 4), 60_000L)
        retryHandler.postDelayed({
            if (RemoteAdsManager.configLoaded.value &&
                RemoteAdsManager.config.value.isBannerEnabled
            ) {
                bannerLoaded.value = false
                network.value = next
                attempt.intValue++
            }
        }, delayMs)
    }

    // Current placement IDs, derived from the collected config: a
    // remote rename changes these keys, so the stale banner view is
    // disposed and a fresh one loads under the new placement.
    val unityBannerPlacement = remoteCfg.unityBannerPlacement
        .ifBlank { AdManager.UNITY_BANNER_PLACEMENT }
    val vungleBannerPlacement = remoteCfg.vungleBannerPlacement
        .ifBlank { AdManager.VUNGLE_BANNER_PLACEMENT }

    // Load timeout: a banner SDK that never calls back must waterfall
    // (Unity -> Vungle) / retry instead of parking "Ad loading…".
    LaunchedEffect(network.value, attempt.intValue, unityBannerPlacement, vungleBannerPlacement) {
        delay(15_000L)
        if (!bannerLoaded.value) {
            AdManager.recordAdLoadError(
                AdPlacement.BANNER, -3,
                "${network.value} banner load timed out; reset",
            )
            bannerLoaded.value = false
            if (network.value == BannerNetwork.UNITY && remoteCfg.vungleEnabled) {
                network.value = BannerNetwork.VUNGLE
                attempt.intValue++
            } else {
                scheduleRetry(
                    if (remoteCfg.unityEnabled) BannerNetwork.UNITY else BannerNetwork.VUNGLE,
                )
            }
        }
    }

    // One banner view per (network, attempt, placement); destroyed on dispose/swap.
    val bannerView = remember(
        network.value, attempt.intValue, unityBannerPlacement, vungleBannerPlacement,
    ) {
        bannerLoaded.value = false
        when (network.value) {
            BannerNetwork.UNITY -> {
                if (!remoteCfg.unityEnabled || !AdManager.isUnityInitialized) {
                    // Unity off/init failed: go straight to Vungle if enabled.
                    if (remoteCfg.vungleEnabled) network.value = BannerNetwork.VUNGLE
                    else scheduleRetry(BannerNetwork.UNITY)
                    null
                } else {
                    BannerView(
                        context.findActivity() ?: return@remember null,
                        unityBannerPlacement,
                        UnityBannerSize(320, 50),
                    ).apply {
                        setListener(object : BannerView.IListener {
                            override fun onBannerLoaded(bannerAdView: BannerView) {
                                consecutiveFailures.intValue = 0
                                bannerLoaded.value = true
                                AdManager.recordAdLoadSuccess(AdPlacement.BANNER)
                                Log.d("DakAdManager", "Unity banner loaded")
                            }

                            override fun onBannerShown(bannerAdView: BannerView) {}
                            override fun onBannerClick(bannerAdView: BannerView) {}
                            override fun onBannerLeftApplication(bannerAdView: BannerView) {}

                            override fun onBannerFailedToLoad(
                                bannerAdView: BannerView,
                                errorInfo: BannerErrorInfo,
                            ) {
                                Log.w(
                                    "DakAdManager",
                                    "Unity banner failed: ${errorInfo.errorCode} " +
                                        "${errorInfo.errorMessage}; trying Vungle",
                                )
                                AdManager.recordAdLoadError(
                                    AdPlacement.BANNER,
                                    errorInfo.errorCode.ordinal,
                                    "Unity banner ${errorInfo.errorCode}: ${errorInfo.errorMessage}",
                                )
                                // Waterfall: swap to Vungle immediately.
                                bannerLoaded.value = false
                                if (remoteCfg.vungleEnabled) {
                                    network.value = BannerNetwork.VUNGLE
                                    attempt.intValue++
                                } else scheduleRetry(BannerNetwork.UNITY)
                            }
                        })
                        load()
                    }
                }
            }
            BannerNetwork.VUNGLE -> {
                if (!remoteCfg.vungleEnabled || !AdManager.isVungleInitialized) {
                    scheduleRetry(
                        if (remoteCfg.unityEnabled) BannerNetwork.UNITY else BannerNetwork.VUNGLE,
                    )
                    null
                } else {
                    VungleBannerView(
                        context,
                        vungleBannerPlacement,
                        VungleAdSize.BANNER,
                    ).apply {
                        adListener = object : BannerAdListener {
                            override fun onAdLoaded(baseAd: BaseAd) {
                                consecutiveFailures.intValue = 0
                                bannerLoaded.value = true
                                AdManager.recordAdLoadSuccess(AdPlacement.BANNER)
                                Log.d("DakAdManager", "Vungle banner loaded")
                            }

                            override fun onAdStart(baseAd: BaseAd) {}
                            override fun onAdImpression(baseAd: BaseAd) {}
                            override fun onAdEnd(baseAd: BaseAd) {}
                            override fun onAdClicked(baseAd: BaseAd) {}
                            override fun onAdLeftApplication(baseAd: BaseAd) {}

                            override fun onAdFailedToLoad(baseAd: BaseAd, adError: VungleError) {
                                Log.w(
                                    "DakAdManager",
                                    "Vungle banner failed: ${adError.code} ${adError.localizedMessage}",
                                )
                                AdManager.recordAdLoadError(
                                    AdPlacement.BANNER, adError.code,
                                    "Vungle banner: ${adError.localizedMessage}",
                                )
                                bannerLoaded.value = false
                                scheduleRetry(
                                    if (remoteCfg.unityEnabled) BannerNetwork.UNITY else BannerNetwork.VUNGLE,
                                )
                            }

                            override fun onAdFailedToPlay(baseAd: BaseAd, adError: VungleError) {
                                AdManager.recordAdLoadError(
                                    AdPlacement.BANNER, adError.code,
                                    "Vungle banner show: ${adError.localizedMessage}",
                                )
                                bannerLoaded.value = false
                                scheduleRetry(
                                    if (remoteCfg.unityEnabled) BannerNetwork.UNITY else BannerNetwork.VUNGLE,
                                )
                            }
                        }
                        load()
                    }
                }
            }
        }
    }

    DisposableEffect(bannerView) {
        onDispose {
            when (bannerView) {
                is BannerView -> runCatching { bannerView.destroy() }
                is VungleBannerView -> runCatching {
                    bannerView.finishAd()
                    bannerView.adListener = null
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { retryHandler.removeCallbacksAndMessages(null) }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.width(bannerWidthDp).height(bannerHeightDp),
    ) {
        if (!bannerLoaded.value) {
            val bannerError = lastAdErrors[AdPlacement.BANNER]
            Text(
                text = if (bannerError != null) {
                    "Ad loading… (code ${bannerError.code})"
                } else {
                    "Ad loading…"
                },
                color = DakColors.GoldSoft.copy(alpha = 0.75f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        if (bannerView != null) {
            AndroidView(
                factory = { bannerView },
                modifier = Modifier.width(320.dp).height(bannerHeightDp),
            )
        }
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** Sponsor fallback banner (remote config creative), Home/after-match. */
@Composable
fun SponsorAdBanner(
    ad: RemoteAdConfig,
    adBitmap: Bitmap? = null,
    modifier: Modifier = Modifier,
) {
    if (!ad.isDisplayable) return
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(DakColors.PanelDark.copy(alpha = 0.92f))
            .border(1.dp, DakColors.GoldSoft.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                // Click-time revalidation lives in openSponsorLink; never
                // open ad.clickUrl directly from here.
                RemoteAdsManager.openSponsorLink(context, ad.clickUrl)
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        if (adBitmap != null) {
            Image(
                bitmap = adBitmap.asImageBitmap(),
                contentDescription = ad.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (ad.title.isNotBlank()) {
                Text(ad.title, color = DakColors.GoldSoft, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            if (ad.subtitle.isNotBlank()) {
                Text(ad.subtitle, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Rounded.OpenInNew, contentDescription = null,
            tint = DakColors.GoldSoft, modifier = Modifier.size(16.dp))
    }
}
