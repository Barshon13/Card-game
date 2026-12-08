package com.barshon.dak.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.network.DakMessagingService
import com.barshon.dak.network.RemoteSponsorAd
import com.barshon.dak.ui.components.AdMobBannerBar
import com.barshon.dak.ui.components.AvatarPortrait
import com.barshon.dak.ui.components.MiniTableThemeSwatch
import com.barshon.dak.ui.components.SponsorAdBanner
import com.barshon.dak.ui.components.drawSuitPath
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.dakPressScale
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Luxury Home Screen with:
 * - Top-left Profile Avatar + DataStore saved score pill (`tnum`)
 * - Top-right `i` (Rules) & `⚙` (Settings) circular buttons
 * - Warm animated Returning Player Greeting Banner (`Welcome back, [Username]!`) with circular photo + golden shimmer
 * - Crisp vector 4-suit crest + Golden DAK emblem + staggered spring entrance on 2 mode cards (`PRIVATE` & `OFFLINE`)
 * - Safe display-cutout insets & optional remote sponsor banner
 */
@Composable
fun HomeScreen(
    playerName: String,
    avatarIndex: Int,
    localAvatarBase64: String? = null,
    savedScore: Int,
    activeTableTheme: TableTheme = TableTheme.EMERALD,
    unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    remoteAd: RemoteSponsorAd = RemoteSponsorAd(),
    remoteAdBitmap: Bitmap? = null,
    onOpenProfile: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTableThemes: () -> Unit = {},
    onSelectPrivate: () -> Unit,
    onSelectOffline: () -> Unit,
) {
    val context = LocalContext.current
    var hasRequestedNotificationPermission by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        DakMessagingService.subscribeToAllPlayersTopic(context)
    }

    LaunchedEffect(Unit) {
        DakMessagingService.subscribeToAllPlayersTopic(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasRequestedNotificationPermission) {
            val isGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!isGranted) {
                hasRequestedNotificationPermission = true
                delay(650L)
                runCatching {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    val profileInteraction = remember { MutableInteractionSource() }
    val showAdMobBanner = remoteAd.admobEnabled &&
        remoteAd.bannerEnabled &&
        remoteAd.showBannerOnHome &&
        remoteAd.bannerAdUnitId.isNotBlank()
    val showSponsorFallback = !showAdMobBanner && remoteAd.isDisplayable && remoteAd.showOnHome
    val showHomeAd = showAdMobBanner || showSponsorFallback

    // Staggered spring entrance animations for greeting banner and mode cards
    val bannerAnim = remember { Animatable(0f) }
    val card1Anim = remember { Animatable(0f) }
    val card2Anim = remember { Animatable(0f) }
    val card3Anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch {
            delay(30L)
            bannerAnim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            delay(100L)
            card1Anim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            delay(175L)
            card2Anim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        }
        launch {
            delay(245L)
            card3Anim.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    val shimmerTransition = rememberInfiniteTransition(label = "welcome_shimmer")
    val shimmerOffset by shimmerTransition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "welcome_shimmer_x",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DakColors.BgDeepWood),
    ) {
        // Subtle radial emerald table glow (full-bleed behind display cutouts)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        DakColors.FeltCenter.copy(alpha = 0.55f),
                        DakColors.FeltEdge.copy(alpha = 0.88f),
                        DakColors.BgDeepWood,
                    ),
                    center = Offset(size.width / 2f, size.height * 0.45f),
                    radius = size.width * 0.65f,
                )
            )
        }

        // Safe-inset interactive foreground container
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val isCompactHeight = maxHeight < 340.dp
            val availableRowWidth = (maxWidth - 36.dp).coerceAtLeast(360.dp)
            val cardWidth = ((availableRowWidth - 28.dp) * 0.355f).coerceIn(124.dp, 186.dp)
            val themeCardWidth = ((availableRowWidth - 28.dp) * 0.29f).coerceIn(114.dp, 162.dp)
            val cardHeight = if (showHomeAd || isCompactHeight) {
                (maxHeight * 0.29f).coerceIn(92.dp, 114.dp)
            } else {
                (maxHeight * 0.34f).coerceIn(104.dp, 124.dp)
            }
            val titleFontSize = if (isCompactHeight || showHomeAd) 34.sp else 42.sp
            val nowMs = System.currentTimeMillis()
            val activeThemeExpMs = unlockedThemeExpiresAtEpochMs[activeTableTheme] ?: 0L
            val activeThemeHoursLeft = if (activeTableTheme.isPremium && activeThemeExpMs > nowMs) {
                ((activeThemeExpMs - nowMs) / (3600_000.0)).let { ceil(it).toInt().coerceAtLeast(1) }
            } else {
                0
            }

            // Top-Left: Profile Avatar + Score (persisted via DataStore)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, top = 10.dp)
                    .dakPressScale(profileInteraction, pressedScale = 0.96f)
                    .clip(RoundedCornerShape(50))
                    .background(DakColors.PanelDarkAlpha)
                    .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.65f), RoundedCornerShape(50))
                    .clickable(
                        interactionSource = profileInteraction,
                        indication = null,
                        onClick = onOpenProfile,
                    )
                    .padding(start = 4.dp, end = 14.dp, top = 3.dp, bottom = 3.dp),
            ) {
                AvatarPortrait(
                    seat = SeatId.SOUTH,
                    avatarIndex = avatarIndex,
                    avatarBase64 = localAvatarBase64,
                    size = 32.dp,
                )
                Column {
                    Text(
                        text = playerName,
                        color = Color(0xFFFFF6DC),
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 132.dp),
                    )
                    Text(
                        text = "Score: $savedScore",
                        color = DakColors.GoldSoft,
                        style = DakTabularStyle,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Top-Right: Rules & Settings circular vector buttons
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp, top = 10.dp),
            ) {
                HudCircleButton(
                    icon = Icons.Rounded.Info,
                    contentDescription = "Rules",
                    onClick = onOpenRules,
                )
                HudCircleButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    onClick = onOpenSettings,
                )
            }

            // Center Content: Animated Welcome Back Banner + Vector 4-Suit Crest + Golden DAK Wordmark + Staggered Mode Cards
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = if (showHomeAd) 56.dp else 0.dp),
            ) {
                if (playerName.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .graphicsLayer {
                                val p = bannerAnim.value
                                alpha = p.coerceIn(0f, 1f)
                                translationY = (1f - p) * -14.dp.toPx()
                            }
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0f to Color(0xCC062114),
                                        shimmerOffset.coerceIn(0.05f, 0.90f) to Color(0xCC13472B),
                                        (shimmerOffset + 0.14f).coerceIn(0.10f, 0.98f) to Color(0xCC062114),
                                        1f to Color(0xCC062114),
                                    )
                                )
                            )
                            .border(
                                width = 1.dp,
                                brush = Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0f to DakColors.GoldWarm.copy(alpha = 0.45f),
                                        shimmerOffset.coerceIn(0.05f, 0.90f) to DakColors.GoldBright.copy(alpha = 0.95f),
                                        (shimmerOffset + 0.18f).coerceIn(0.12f, 0.98f) to DakColors.GoldWarm.copy(alpha = 0.45f),
                                        1f to DakColors.GoldWarm.copy(alpha = 0.45f),
                                    )
                                ),
                                shape = RoundedCornerShape(50),
                            )
                            .padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
                    ) {
                        AvatarPortrait(
                            seat = SeatId.SOUTH,
                            avatarIndex = avatarIndex,
                            avatarBase64 = localAvatarBase64,
                            isActiveTurn = true,
                            size = 20.dp,
                        )
                        Text(
                            text = "Welcome back, $playerName!",
                            color = DakColors.GoldSoft,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(if (isCompactHeight || showHomeAd) 4.dp else 7.dp))
                }

                // Crisp Compose Vector 4-Suit Crest (Spade, Heart, Club, Diamond)
                Canvas(
                    modifier = Modifier
                        .width(96.dp)
                        .height(16.dp),
                ) {
                    val suits = listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS)
                    val step = size.width / 4f
                    suits.forEachIndexed { i, suit ->
                        val tint = if (suit.isRed) DakColors.GoldSoft else DakColors.GoldWarm
                        drawSuitPath(
                            suit = suit,
                            center = Offset(step * i + step / 2f, size.height / 2f),
                            radius = 6.dp.toPx(),
                            color = tint,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "DAK",
                    color = DakColors.GoldBright,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = titleFontSize,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 8.sp,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(if (showHomeAd || isCompactHeight) 10.dp else 14.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            val p = card1Anim.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * 22.dp.toPx()
                            val s = 0.92f + 0.08f * p
                            scaleX = s
                            scaleY = s
                        }
                    ) {
                        ModeSelectCard(
                            title = "PRIVATE",
                            subtitle = "Play with Friends",
                            icon = Icons.Rounded.Groups,
                            cardWidth = cardWidth,
                            cardHeight = cardHeight,
                            accentBrush = Brush.verticalGradient(
                                listOf(Color(0xFF1E3A8A), Color(0xFF0E1E4F))
                            ),
                            sheenBrush = Brush.linearGradient(
                                listOf(
                                    Color(0xFF93C5FD).copy(alpha = 0.85f),
                                    Color(0xFF3B82F6).copy(alpha = 0.45f),
                                    Color(0xFF93C5FD).copy(alpha = 0.75f),
                                )
                            ),
                            iconRingColor = Color(0xFF93C5FD),
                            onClick = onSelectPrivate,
                        )
                    }
                    Box(
                        modifier = Modifier.graphicsLayer {
                            val p = card2Anim.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * 22.dp.toPx()
                            val s = 0.92f + 0.08f * p
                            scaleX = s
                            scaleY = s
                        }
                    ) {
                        ModeSelectCard(
                            title = "OFFLINE",
                            subtitle = "Solo vs Smart Bots",
                            icon = Icons.Rounded.SmartToy,
                            cardWidth = cardWidth,
                            cardHeight = cardHeight,
                            accentBrush = Brush.verticalGradient(
                                listOf(Color(0xFF146B43), Color(0xFF07311D))
                            ),
                            sheenBrush = Brush.linearGradient(
                                listOf(
                                    DakColors.GoldSoft.copy(alpha = 0.90f),
                                    DakColors.GoldWarm.copy(alpha = 0.48f),
                                    DakColors.GoldBright.copy(alpha = 0.85f),
                                )
                            ),
                            iconRingColor = DakColors.GoldBright,
                            onClick = onSelectOffline,
                        )
                    }
                    Box(
                        modifier = Modifier.graphicsLayer {
                            val p = card3Anim.value
                            alpha = p.coerceIn(0f, 1f)
                            translationY = (1f - p) * 22.dp.toPx()
                            val s = 0.92f + 0.08f * p
                            scaleX = s
                            scaleY = s
                        }
                    ) {
                        TableThemeQuickCard(
                            activeTheme = activeTableTheme,
                            activeVipHoursLeft = activeThemeHoursLeft,
                            cardWidth = themeCardWidth,
                            cardHeight = cardHeight,
                            onClick = onOpenTableThemes,
                        )
                    }
                }
            }

            if (showAdMobBanner) {
                AdMobBannerBar(
                    adUnitId = remoteAd.bannerAdUnitId,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp),
                )
            } else if (showSponsorFallback) {
                SponsorAdBanner(
                    ad = remoteAd,
                    adBitmap = remoteAdBitmap,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
fun HudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .dakPressScale(interactionSource, pressedScale = 0.96f)
            .size(36.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(DakColors.PanelDarkAlpha)
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.72f), CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = DakColors.GoldSoft,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun ModeSelectCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    cardWidth: Dp,
    cardHeight: Dp,
    accentBrush: Brush,
    sheenBrush: Brush,
    iconRingColor: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val compactCard = cardHeight < 112.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .dakPressScale(interactionSource, pressedScale = 0.96f)
            .width(cardWidth)
            .height(cardHeight)
            .shadow(14.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(accentBrush)
            .border(1.6.dp, sheenBrush, RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (compactCard) 36.dp else 44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(1.dp, iconRingColor.copy(alpha = 0.65f), CircleShape),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = Color.White,
                    modifier = Modifier.size(if (compactCard) 20.dp else 24.dp),
                )
            }
            Spacer(modifier = Modifier.height(if (compactCard) 5.dp else 8.dp))
            Text(
                text = title,
                color = Color.White,
                fontFamily = FontFamily.SansSerif,
                fontSize = if (compactCard) 14.5.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.80f),
                fontFamily = FontFamily.SansSerif,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TableThemeQuickCard(
    activeTheme: TableTheme,
    activeVipHoursLeft: Int,
    cardWidth: Dp,
    cardHeight: Dp,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val compactCard = cardHeight < 112.dp
    val isVipActive = activeTheme.isPremium && activeVipHoursLeft > 0
    val badgeLabel = if (isVipActive) "VIP • ${activeVipHoursLeft}h" else "VIP 🎬"

    Box(
        modifier = Modifier
            .dakPressScale(interactionSource, pressedScale = 0.96f)
            .width(cardWidth)
            .height(cardHeight)
            .shadow(14.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF4B2809), Color(0xFF231104))
                )
            )
            .border(
                width = 1.6.dp,
                brush = Brush.linearGradient(
                    listOf(
                        DakColors.GoldBright.copy(alpha = 0.95f),
                        DakColors.GoldWarm.copy(alpha = 0.65f),
                        DakColors.GoldSoft.copy(alpha = 0.92f),
                    )
                ),
                shape = RoundedCornerShape(22.dp),
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        // Subtle VIP / 24h Timer Pill at top-right
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isVipActive) Color(0xCC064E3B) else Color(0xCC1E1004))
                .border(
                    width = 0.9.dp,
                    color = if (isVipActive) DakColors.PositiveGreen.copy(alpha = 0.85f) else DakColors.GoldBright.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = badgeLabel,
                color = if (isVipActive) Color(0xFF86EFAC) else DakColors.GoldBright,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = if (compactCard) 8.dp else 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (compactCard) 34.dp else 40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.30f))
                    .border(1.1.dp, DakColors.GoldBright.copy(alpha = 0.78f), CircleShape),
            ) {
                MiniTableThemeSwatch(theme = activeTheme)
            }
            Spacer(modifier = Modifier.height(if (compactCard) 4.dp else 6.dp))
            Text(
                text = "TABLE THEMES",
                color = DakColors.GoldBright,
                fontFamily = FontFamily.SansSerif,
                fontSize = if (compactCard) 11.5.sp else 12.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = activeTheme.displayName,
                color = Color(0xFFFFF6DC).copy(alpha = 0.88f),
                fontFamily = FontFamily.SansSerif,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
