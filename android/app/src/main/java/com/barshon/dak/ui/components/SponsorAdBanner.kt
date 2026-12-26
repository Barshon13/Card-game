package com.barshon.dak.ui.components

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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barshon.dak.network.AdManager
import com.barshon.dak.network.AdPlacement
import com.barshon.dak.network.ConsentManager
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.RemoteSponsorAd
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.dakPressScale
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

/**
 * Anchored Adaptive Google AdMob Banner (`AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize`)
 * rendered ONLY at the bottom of the Home Screen (banner is Home-only: never
 * in the lobby, never on `GameTableScreen`). The caller removes this from
 * composition while any modal overlay covers Home, so the [AdView] is
 * destroyed rather than refreshing/impressing obscured.
 * Gated by UMP `ConsentManager.canRequestAdsState`, the remote banner
 * switches, and completed `MobileAds` initialization: the first load is
 * only issued after `AdManager.isInitializedState` is true, never racing
 * SDK init. A failed load retries with backoff (5s/10s/20s/40s, then
 * capped at 60s) for as long as the banner stays composed on Home
 * (v46 — previously the retry budget ran out after 4 attempts and the
 * slot stayed dead). While loading/failed the reserved slot shows a
 * visible "Ad loading…" placeholder (with the AdMob error code after a
 * failure) instead of an invisible blank, so a no-fill is obvious.
 */

/**
 * Height Home must reserve at the bottom for the banner slot (item 4):
 * the adaptive banner height (coerced exactly as [AdMobBannerBar]
 * renders it) plus its bottom padding, with a 64dp floor that also
 * covers the sponsor fallback (42–56dp + padding). Home reserves this
 * whenever a banner *may* show — before the remote config resolves,
 * while consent/init is pending, while the ad loads or after it fails,
 * and while a modal covers Home (banner not composed then) — so Home
 * content never shifts or gets covered when the banner appears,
 * fails, or is removed under a modal.
 */
@Composable
fun rememberHomeBannerSlotHeightDp(maxWidthDp: Int = 360): androidx.compose.ui.unit.Dp {
    val context = LocalContext.current
    return remember(context, maxWidthDp) {
        val adaptiveHeight = AdManager.getAdaptiveBannerAdSize(context, maxWidthDp)
            .height.coerceIn(50, 90)
        maxOf(64, adaptiveHeight + 8).dp
    }
}

@Composable
fun AdMobBannerBar(
    adUnitId: String,
    maxWidthDp: Int = 360,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val canRequestAds by ConsentManager.canRequestAdsState.collectAsStateWithLifecycle()
    val remoteCfg by RemoteAdsManager.config.collectAsStateWithLifecycle()
    val configLoaded by RemoteAdsManager.configLoaded.collectAsStateWithLifecycle()
    val isAdsInitialized by AdManager.isInitializedState.collectAsStateWithLifecycle()
    val eligible = configLoaded && adUnitId.isNotBlank() &&
        remoteCfg.isBannerEnabled && canRequestAds

    // Kick off (or re-check) MobileAds init, but do NOT load the banner
    // until the init callback has completed — loading into an
    // uninitialized SDK was a first-load failure with no retry.
    LaunchedEffect(eligible, isAdsInitialized) {
        if (eligible && !isAdsInitialized) {
            AdManager.initializeIfAllowed(context)
        }
        if (eligible) {
            // Kill-switch recheck while the banner sits on Home.
            RemoteAdsManager.refreshIfStaleAsync(context)
        }
    }
    if (!eligible) {
        return
    }

    val adaptiveSize = remember(context, maxWidthDp) {
        AdManager.getAdaptiveBannerAdSize(context, maxWidthDp)
    }
    val bannerWidthDp = remember(adaptiveSize) { adaptiveSize.width.coerceIn(280, 520).dp }
    val bannerHeightDp = remember(adaptiveSize) { adaptiveSize.height.coerceIn(50, 90).dp }

    if (!isAdsInitialized) {
        // Reserve the banner slot while init completes so Home content
        // does not jump when the ad view appears. Visible placeholder
        // (v46) instead of an invisible blank.
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .width(bannerWidthDp)
                .height(bannerHeightDp),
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
    // State holders (not delegated vars) so the AdListener captured at
    // AdView creation always reads/writes the current values.
    val consecutiveFailures = remember(adUnitId) { mutableIntStateOf(0) }
    val bannerLoaded = remember(adUnitId) { mutableStateOf(false) }
    val lastAdErrors by AdManager.lastAdLoadErrors.collectAsStateWithLifecycle()
    val pendingRetry = remember(adUnitId) { arrayOfNulls<Runnable>(1) }

    val adView = remember(context, adUnitId, adaptiveSize) {
        val view = AdView(context).apply {
            setAdSize(adaptiveSize)
            this.adUnitId = adUnitId
        }
        view.adListener = object : AdListener() {
            override fun onAdLoaded() {
                consecutiveFailures.intValue = 0
                bannerLoaded.value = true
                AdManager.recordAdLoadSuccess(AdPlacement.BANNER)
                pendingRetry[0]?.let { retryHandler.removeCallbacks(it) }
                pendingRetry[0] = null
                Log.d("DakAdManager", "Adaptive Banner ad loaded ($adUnitId)")
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                val attempt = consecutiveFailures.intValue + 1
                consecutiveFailures.intValue = attempt
                bannerLoaded.value = false
                AdManager.recordAdLoadError(AdPlacement.BANNER, adError.code, adError.message)
                Log.w(
                    "DakAdManager",
                    "Adaptive Banner failed to load ($adUnitId): code=${adError.code}, " +
                        "msg=${adError.message}, consecutiveFailures=$attempt",
                )
                pendingRetry[0]?.let { retryHandler.removeCallbacks(it) }
                // Cap the shift too: retries now continue indefinitely.
                val delayMs = minOf(5_000L shl minOf(attempt - 1, 4), 60_000L)
                val retry = Runnable {
                    pendingRetry[0] = null
                    // Re-check every gate at fire time: consent/config may
                    // have been revoked while the backoff was pending.
                    if (AdManager.isInitializedState.value &&
                        ConsentManager.canRequestAdsState.value &&
                        RemoteAdsManager.configLoaded.value &&
                        RemoteAdsManager.config.value.isBannerEnabled
                    ) {
                        view.loadAd(AdRequest.Builder().build())
                    }
                }
                pendingRetry[0] = retry
                retryHandler.postDelayed(retry, delayMs)
            }
        }
        view
    }

    LaunchedEffect(adView, canRequestAds, isAdsInitialized) {
        if (canRequestAds && isAdsInitialized) {
            adView.loadAd(AdRequest.Builder().build())
        }
    }

    // Banner lifecycle: pause/resume with the host lifecycle so the
    // AdView does not refresh while backgrounded.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(adView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { adView.pause() }
                Lifecycle.Event.ON_RESUME -> runCatching { adView.resume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(adView) {
        onDispose {
            pendingRetry[0]?.let { retryHandler.removeCallbacks(it) }
            pendingRetry[0] = null
            runCatching { adView.destroy() }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(bannerWidthDp)
            .height(bannerHeightDp),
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
        AndroidView(
            factory = { adView },
            modifier = Modifier
                .width(bannerWidthDp)
                .height(bannerHeightDp),
        )
    }
}

/**
 * Compact luxury emerald-and-gold remote sponsor banner driven by GitHub `remote-ads.json`.
 * Never renders when `ad.enabled == false` or AdMob is handling the slot.
 */
@Composable
fun SponsorAdBanner(
    ad: RemoteSponsorAd,
    adBitmap: Bitmap?,
    modifier: Modifier = Modifier,
) {
    if (!ad.isDisplayable) return

    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val clickable = ad.hasValidClickUrl

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .heightIn(min = 42.dp, max = 56.dp)
            .dakPressScale(interactionSource, enabled = clickable)
            .shadow(8.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xF0072318), Color(0xF00B3322))
                )
            )
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.60f), RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = clickable,
            ) {
                RemoteAdsManager.openSponsorLink(context, ad.clickUrl)
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        if (adBitmap != null) {
            Image(
                bitmap = adBitmap.asImageBitmap(),
                contentDescription = ad.title.ifBlank { "Sponsor" },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.45f), RoundedCornerShape(8.dp)),
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(DakColors.GoldBright.copy(alpha = 0.18f))
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "AD",
                    color = DakColors.GoldSoft,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
            }
        }

        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f),
        ) {
            if (ad.title.isNotBlank()) {
                Text(
                    text = ad.title,
                    color = Color(0xFFFFF6DC),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (ad.subtitle.isNotBlank()) {
                Text(
                    text = ad.subtitle,
                    color = Color(0xFFA8CCB9),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (clickable) {
            Icon(
                imageVector = Icons.Rounded.OpenInNew,
                contentDescription = "Open Sponsor Link",
                tint = DakColors.GoldSoft,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
