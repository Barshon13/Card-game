package com.barshon.dak.ui.components

import android.graphics.Bitmap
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
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.RemoteSponsorAd
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.dakPressScale
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

/**
 * Stable Home Screen Google AdMob Banner (`AdSize.BANNER`, `320x50.dp` container).
 * Remembers the `AdView` instance across recompositions, loads once per `adUnitId`,
 * logs load/failure error codes, and destroys cleanly on disposal.
 */
@Composable
fun AdMobBannerBar(
    adUnitId: String,
    modifier: Modifier = Modifier,
) {
    if (adUnitId.isBlank()) return
    val context = LocalContext.current
    val adView = remember(adUnitId) {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            this.adUnitId = adUnitId
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    Log.d("DakAdMob", "Banner ad loaded ($adUnitId)")
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(
                        "DakAdMob",
                        "Banner failed to load ($adUnitId): code=${adError.code}, msg=${adError.message}",
                    )
                }
            }
        }
    }

    LaunchedEffect(adView) {
        adView.loadAd(AdRequest.Builder().build())
    }

    DisposableEffect(adView) {
        onDispose {
            runCatching { adView.destroy() }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .width(320.dp)
            .height(50.dp),
    ) {
        AndroidView(
            factory = { adView },
            modifier = Modifier
                .width(320.dp)
                .height(50.dp),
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
                    fontSize = 8.5.sp,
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
