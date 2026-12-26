package com.barshon.dak.ui.screens

import android.graphics.Bitmap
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.DailyChallengeState
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.minutesLeft
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.barshon.dak.network.DakMessagingService
import com.barshon.dak.network.RemoteAdsManager
import com.barshon.dak.network.RemoteSponsorAd
import com.barshon.dak.ui.components.AdMobBannerBar
import com.barshon.dak.ui.components.AvatarPortrait
import com.barshon.dak.ui.components.MiniTableThemeSwatch
import com.barshon.dak.ui.components.SponsorAdBanner
import com.barshon.dak.ui.components.rememberHomeBannerSlotHeightDp
import com.barshon.dak.ui.components.drawSuitPath
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import com.barshon.dak.ui.theme.ThemePanelColors
import com.barshon.dak.ui.theme.tableThemePanelColors
import com.barshon.dak.ui.theme.dakPressScale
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
    matchTargetScore: Int = 50,
    activeTableTheme: TableTheme = TableTheme.LIQUID_GLASS,
    unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    dailyChallenge: DailyChallengeState = DailyChallengeState(),
    remoteAd: RemoteSponsorAd = RemoteSponsorAd(),
    remoteAdBitmap: Bitmap? = null,
    // True while any modal overlay covers Home. The Home banner (the only
    // banner placement) is removed from composition then, so its AdView is
    // destroyed instead of refreshing/impressing obscured under the modal.
    modalOverlayOpen: Boolean = false,
    onOpenProfile: () -> Unit,
    onOpenTargetPoints: () -> Unit = {},
    onOpenRules: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenTableThemes: () -> Unit = {},
    onOpenLeaderboard: () -> Unit = {},
    onOpenDailyChallenge: () -> Unit = {},
    onOpenHowToPlay: () -> Unit = {},
    onSelectPrivate: () -> Unit,
    onSelectOffline: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalDakStrings.current
    // v21: home panels follow the active table theme's panel colours.
    val panelColors = tableThemePanelColors(activeTableTheme)
    // v41 modern casino home (mockup v2) applies to the default theme;
    // other table themes keep their own panel treatment.
    val isModernCasino = activeTableTheme == TableTheme.LIQUID_GLASS
    val isDesignTheme = activeTableTheme == TableTheme.LIQUID_GLASS ||
        activeTableTheme == TableTheme.CASINO_ROYALE ||
        activeTableTheme == TableTheme.MINIMAL_LIGHT ||
        activeTableTheme == TableTheme.NEON_NIGHT ||
        activeTableTheme == TableTheme.HERITAGE
    // Notification permission is contextual (Settings opt-in), never
    // auto-asked on Home (audit P1-28). Topic subscription is harmless
    // without the permission; notifications simply do not display.
    LaunchedEffect(Unit) {
        DakMessagingService.subscribeToAllPlayersTopic(context)
    }

    val profileInteraction = remember { MutableInteractionSource() }
    val remoteConfigLoaded by RemoteAdsManager.configLoaded.collectAsStateWithLifecycle()
    // Banner is Home-only and gated by showBannerOnHome; while a modal
    // covers Home neither the AdMob banner nor the sponsor fallback is
    // composed (no obscured impressions, no second banner anywhere).
    val showAdMobBanner = !modalOverlayOpen && remoteConfigLoaded &&
        remoteAd.isBannerEnabled &&
        remoteAd.showBannerOnHome
    val showSponsorFallback = !modalOverlayOpen && !showAdMobBanner &&
        remoteAd.isDisplayable && remoteAd.showOnHome
    // Reserve the banner slot whenever a banner MAY show (item 4):
    // before the remote config resolves (real ads are ON, so assume a
    // banner is coming), while consent/init/load is pending or after a
    // load failure, and while a modal covers Home (the banner itself is
    // not composed then). Only a resolved config that disables every
    // Home placement releases the space, so content does not jump when
    // the banner appears/fails or a modal opens/closes. Exactly one of
    // AdMob / sponsor is ever composed (no double banner).
    val reserveHomeAdSlot = !remoteConfigLoaded ||
        (remoteAd.isBannerEnabled && remoteAd.showBannerOnHome) ||
        (remoteAd.isDisplayable && remoteAd.showOnHome)
    val showHomeAd = reserveHomeAdSlot
    val homeAdSlotHeight = rememberHomeBannerSlotHeightDp()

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
            // Warm gold lamp glow over the logo (mockup v2 hero light)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFD678).copy(alpha = 0.20f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width / 2f, size.height * 0.30f),
                    radius = size.width * 0.55f,
                )
            )
            // Vignette: edges fall to near-black emerald
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                    center = Offset(size.width / 2f, size.height * 0.42f),
                    radius = size.width * 0.72f,
                )
            )
        }
        // Thin gold-foil frame inset (mockup v2), purely decorative.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
                .border(1.dp, DakColors.GoldFoil.copy(alpha = 0.40f), RoundedCornerShape(24.dp)),
        )

        // Safe-inset interactive foreground container
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val isCompactHeight = maxHeight < 340.dp
            // Small-window guard: the three cards always fit the actual
            // width (2 x 35.5% + 29% + gaps = 100%) instead of forcing a
            // 360dp row that overlaps/clips in split-screen.
            val availableRowWidth = (maxWidth - 36.dp).coerceAtLeast(240.dp)
            val cardWidth = ((availableRowWidth - 28.dp) * 0.355f).coerceAtMost(186.dp)
            val themeCardWidth = ((availableRowWidth - 28.dp) * 0.29f).coerceAtMost(162.dp)
            val cardHeight = if (showHomeAd || isCompactHeight) {
                (maxHeight * 0.255f).coerceIn(84.dp, 102.dp)
            } else {
                (maxHeight * 0.30f).coerceIn(94.dp, 114.dp)
            }
            val titleFontSize = if (isCompactHeight || showHomeAd) 30.sp else 38.sp
            val nowMs = System.currentTimeMillis()
            val activeThemeExpMs = unlockedThemeExpiresAtEpochMs[activeTableTheme] ?: 0L
            val activeThemeMinutesLeft = if (activeTableTheme.isPremium) {
                minutesLeft(activeThemeExpMs, nowMs)
            } else {
                0
            }

            // Top-Left: Profile Avatar + Score & Target Points Quick Selector Pill.
            // zIndex: the centre scroll Column below is fillMaxSize and
            // composed AFTER these HUD rows, so without an explicit zIndex
            // it sits on top and swallows every HUD tap (only the cards
            // inside the column stayed tappable).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .zIndex(2f)
                    .padding(start = 16.dp, top = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .dakPressScale(profileInteraction, pressedScale = 0.96f)
                        .clip(RoundedCornerShape(50))
                        .background(panelColors.fill)
                        .border(1.dp, panelColors.border, RoundedCornerShape(50))
                        .clickable(
                            interactionSource = profileInteraction,
                            indication = null,
                            onClick = onOpenProfile,
                        )
                        .heightIn(min = 44.dp)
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
                            color = panelColors.ink,
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 120.dp),
                        )
                        Text(
                            text = "${strings.scorePrefix}: ${strings.num(savedScore)}",
                            color = panelColors.muted,
                            style = DakTabularStyle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val targetInteraction = remember { MutableInteractionSource() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .dakPressScale(targetInteraction, pressedScale = 0.96f)
                        .height(44.dp)
                        .shadow(6.dp, RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .background(panelColors.fill)
                        .border(1.dp, panelColors.border, RoundedCornerShape(50))
                        .clickable(
                            interactionSource = targetInteraction,
                            indication = null,
                            onClick = onOpenTargetPoints,
                        )
                        .padding(horizontal = 11.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Flag,
                        contentDescription = strings.matchTargetScore,
                        tint = panelColors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "${strings.targetShortLabel}: ${strings.num(matchTargetScore.coerceIn(15, 500))}",
                        color = panelColors.ink,
                        style = DakTabularStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }
            }

            // Top-Right: How to Play, Leaderboard, Rules & Settings buttons
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(2f)
                    .padding(end = 16.dp, top = 10.dp),
            ) {
                val guideInteraction = remember { MutableInteractionSource() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .dakPressScale(guideInteraction, pressedScale = 0.96f)
                        .height(44.dp)
                        .shadow(6.dp, RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .background(panelColors.fill)
                        .border(1.dp, panelColors.border, RoundedCornerShape(50))
                        .clickable(
                            interactionSource = guideInteraction,
                            indication = null,
                            onClick = onOpenHowToPlay,
                        )
                        .padding(horizontal = 11.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MenuBook,
                        contentDescription = strings.howToPlayBtn,
                        tint = panelColors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = strings.howToPlayBtn,
                        color = panelColors.ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                HudCircleButton(
                    icon = Icons.Rounded.EmojiEvents,
                    contentDescription = strings.leaderboardTitle,
                    onClick = onOpenLeaderboard,
                    panelColors = panelColors,
                )
                HudCircleButton(
                    icon = Icons.Rounded.Info,
                    contentDescription = strings.rules,
                    onClick = onOpenRules,
                    panelColors = panelColors,
                )
                HudCircleButton(
                    icon = Icons.Rounded.Settings,
                    contentDescription = strings.settings,
                    onClick = onOpenSettings,
                    panelColors = panelColors,
                )
            }

            // Center Content: Animated Welcome Back Banner + Vector 4-Suit Crest + Golden DAK Wordmark + Staggered Mode Cards.
            // Small-height / split-screen guard: the column scrolls between
            // the top HUD row and the bottom ad instead of overlapping them;
            // the inner min-height keeps it optically centred when it fits.
            // Capture BoxWithConstraints maxHeight: inside Column's content
            // lambda the implicit receiver is ColumnScope, so maxHeight
            // cannot be referenced there directly.
            val homeMaxHeight = maxHeight
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 58.dp, bottom = if (showHomeAd) homeAdSlotHeight else 12.dp),
            ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = (homeMaxHeight - 70.dp - (if (showHomeAd) homeAdSlotHeight else 12.dp)).coerceAtLeast(0.dp)),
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
                            text = strings.welcomeBack(playerName),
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
                    // Hand-set crest pips: slightly uneven sizes and heights so
                    // the row stops looking stamped out by a machine
                    val crestRadii = listOf(6f, 7f, 5.5f, 6f)
                    val crestLift = listOf(0f, -1f, 0.5f, 0f)
                    val step = size.width / 4f
                    suits.forEachIndexed { i, suit ->
                        val tint = if (suit.isRed) DakColors.GoldSoft else DakColors.GoldWarm
                        drawSuitPath(
                            suit = suit,
                            center = Offset(step * i + step / 2f, size.height / 2f + crestLift[i].dp.toPx()),
                            radius = crestRadii[i].dp.toPx(),
                            color = tint,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "DAK",
                    fontFamily = FontFamily.Serif,
                    fontSize = titleFontSize,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 10.sp,
                    style = TextStyle(
                        brush = Brush.verticalGradient(
                            listOf(
                                DakColors.GoldFoilLight,
                                DakColors.GoldSoft,
                                DakColors.GoldWarm,
                                DakColors.GoldFoilDeep,
                                DakColors.GoldFoil,
                            )
                        ),
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.65f),
                            offset = Offset(0f, 3f),
                            blurRadius = 10f,
                        ),
                    ),
                    maxLines = 1,
                )
                // Gold rule + tagline under the wordmark (mockup v2)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, DakColors.GoldWarm)
                                )
                            ),
                    )
                    Text(
                        text = "2 v 2 · HIDDEN TRUMP",
                        color = DakColors.CreamMuted,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp,
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(DakColors.GoldWarm, Color.Transparent)
                                )
                            ),
                    )
                }
                Spacer(modifier = Modifier.height(if (showHomeAd || isCompactHeight) 8.dp else 12.dp))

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
                            title = strings.privateTitle,
                            subtitle = strings.privateSubtitle,
                            icon = Icons.Rounded.Groups,
                            cardWidth = cardWidth,
                            cardHeight = cardHeight,
                            accentBrush = when {
                                isModernCasino -> Brush.linearGradient(
                                    listOf(
                                        DakColors.GoldWarm.copy(alpha = 0.30f),
                                        Color.White.copy(alpha = 0.06f),
                                        Color.Black.copy(alpha = 0.24f),
                                    )
                                )
                                isDesignTheme ->
                                    Brush.verticalGradient(listOf(panelColors.fill, panelColors.fill))
                                else -> Brush.verticalGradient(
                                    listOf(Color(0xFF27468C), Color(0xFF0D1C46))
                                )
                            },
                            sheenBrush = if (isDesignTheme) {
                                Brush.linearGradient(
                                    listOf(
                                        DakColors.GoldFoil.copy(alpha = 0.85f),
                                        DakColors.GoldWarm.copy(alpha = 0.40f),
                                        DakColors.GoldFoil.copy(alpha = 0.75f),
                                    )
                                )
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        Color(0xFFA9C6EA).copy(alpha = 0.85f),
                                        Color(0xFF4A7DD4).copy(alpha = 0.45f),
                                        Color(0xFFA9C6EA).copy(alpha = 0.75f),
                                    )
                                )
                            },
                            iconRingColor = if (isDesignTheme) panelColors.border else Color(0xFFA9C6EA),
                            panelColors = panelColors,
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
                            title = strings.offlineTitle,
                            subtitle = strings.offlineSubtitle,
                            icon = Icons.Rounded.SmartToy,
                            cardWidth = cardWidth,
                            cardHeight = cardHeight,
                            accentBrush = when {
                                isModernCasino -> Brush.linearGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.14f),
                                        Color.White.copy(alpha = 0.035f),
                                        Color.Black.copy(alpha = 0.24f),
                                    )
                                )
                                isDesignTheme ->
                                    Brush.verticalGradient(listOf(panelColors.fill, panelColors.fill))
                                else -> Brush.verticalGradient(
                                    listOf(Color(0xFF1C6E48), Color(0xFF0A3524))
                                )
                            },
                            sheenBrush = if (isDesignTheme) {
                                Brush.linearGradient(
                                    listOf(
                                        DakColors.GoldFoil.copy(alpha = 0.60f),
                                        DakColors.GoldWarm.copy(alpha = 0.32f),
                                        DakColors.GoldFoil.copy(alpha = 0.55f),
                                    )
                                )
                            } else {
                                Brush.linearGradient(
                                    listOf(
                                        DakColors.GoldSoft.copy(alpha = 0.90f),
                                        DakColors.GoldWarm.copy(alpha = 0.48f),
                                        DakColors.GoldBright.copy(alpha = 0.85f),
                                    )
                                )
                            },
                            iconRingColor = if (isDesignTheme) panelColors.border else DakColors.GoldBright,
                            panelColors = panelColors,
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
                            activeVipMinutesLeft = activeThemeMinutesLeft,
                            cardWidth = themeCardWidth,
                            cardHeight = cardHeight,
                            onClick = onOpenTableThemes,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (showHomeAd || isCompactHeight) 7.dp else 10.dp))

                DailyChallengeHomeCard(
                    panelColors = panelColors,
                    dailyChallenge = dailyChallenge,
                    maxWidthDp = (cardWidth * 2f + themeCardWidth + 28.dp),
                    onClick = onOpenDailyChallenge,
                )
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
    panelColors: ThemePanelColors = tableThemePanelColors(TableTheme.LIQUID_GLASS),
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .dakPressScale(interactionSource, pressedScale = 0.96f)
            .size(44.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(panelColors.fill)
            .border(1.dp, panelColors.border, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = panelColors.ink,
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
    panelColors: ThemePanelColors,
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
            .shadow(14.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(accentBrush)
            .border(1.2.dp, sheenBrush, RoundedCornerShape(24.dp))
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
                    .background(panelColors.muted.copy(alpha = 0.18f))
                    .border(1.dp, iconRingColor.copy(alpha = 0.65f), CircleShape),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = panelColors.ink,
                    modifier = Modifier.size(if (compactCard) 20.dp else 24.dp),
                )
            }
            Spacer(modifier = Modifier.height(if (compactCard) 5.dp else 8.dp))
            Text(
                text = title,
                color = panelColors.ink,
                fontFamily = FontFamily.SansSerif,
                fontSize = if (compactCard) 14.5.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = panelColors.muted,
                fontFamily = FontFamily.SansSerif,
                fontSize = 11.5.sp,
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
    activeVipMinutesLeft: Int,
    cardWidth: Dp,
    cardHeight: Dp,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalDakStrings.current
    val compactCard = cardHeight < 112.dp
    val isVipActive = activeTheme.isPremium && activeVipMinutesLeft > 0
    val badgeLabel = when {
        isVipActive -> "VIP • ${strings.num(activeVipMinutesLeft)}m"
        else -> "VIP 🎬"
    }

    Box(
        modifier = Modifier
            .dakPressScale(interactionSource, pressedScale = 0.96f)
            .width(cardWidth)
            .height(cardHeight)
            .shadow(14.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF4A2A0C), Color(0xFF221004))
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
        // Subtle VIP / 1h Timer Pill at top-right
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
                fontSize = 9.5.sp,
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
                text = strings.tableThemesTitle,
                color = DakColors.GoldBright,
                fontFamily = FontFamily.SansSerif,
                fontSize = if (compactCard) 11.5.sp else 12.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = strings.tableThemeName(activeTheme),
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

@Composable
private fun DailyChallengeHomeCard(
    panelColors: ThemePanelColors,
    dailyChallenge: DailyChallengeState,
    maxWidthDp: Dp,
    onClick: () -> Unit,
) {
    val strings = LocalDakStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    val challengeTitle = if (strings.language == AppLanguage.BENGALI) {
        dailyChallenge.challenge.titleBn
    } else {
        dailyChallenge.challenge.titleEn
    }
    val rewardTitle = if (strings.language == AppLanguage.BENGALI) {
        dailyChallenge.challenge.rewardBadgeBn
    } else {
        dailyChallenge.challenge.rewardBadgeEn
    }
    val progressFraction = if (dailyChallenge.target > 0) {
        (dailyChallenge.clampedProgress.toFloat() / dailyChallenge.target.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .dakPressScale(interactionSource, pressedScale = 0.98f)
            .widthIn(min = minOf(300.dp, maxWidthDp), max = maxWidthDp.coerceAtLeast(240.dp))
            .shadow(8.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(panelColors.fill)
            .border(
                width = 1.dp,
                color = if (dailyChallenge.isCompleted) {
                    DakColors.PositiveGreen.copy(alpha = 0.80f)
                } else {
                    panelColors.border
                },
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    if (dailyChallenge.isCompleted) {
                        DakColors.PositiveGreen.copy(alpha = 0.22f)
                    } else {
                        panelColors.accent.copy(alpha = 0.16f)
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (dailyChallenge.isCompleted) DakColors.PositiveGreen else panelColors.accent,
                    shape = CircleShape,
                ),
        ) {
            Icon(
                imageVector = if (dailyChallenge.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.EmojiEvents,
                contentDescription = strings.dailyChallengeLabel,
                tint = if (dailyChallenge.isCompleted) panelColors.positive else panelColors.accent,
                modifier = Modifier.size(16.dp),
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = strings.dailyChallengeLabel,
                    color = if (dailyChallenge.isCompleted) panelColors.positive else panelColors.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                )
                if (dailyChallenge.completedStreak > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x55F59E0B))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = strings.dailyStreakLabel(dailyChallenge.completedStreak),
                            color = panelColors.accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                text = challengeTitle,
                color = panelColors.ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (dailyChallenge.isCompleted) {
            Column(horizontalAlignment = Alignment.End) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(DakColors.PositiveGreen.copy(alpha = 0.24f))
                        .border(0.9.dp, DakColors.PositiveGreen.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "✓ ${strings.dailyCompletedBadge}",
                        color = panelColors.positive,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "🏅 $rewardTitle",
                    color = panelColors.muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        } else {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.width(68.dp),
            ) {
                Text(
                    text = "${strings.num(dailyChallenge.clampedProgress)}/${strings.num(dailyChallenge.target)}",
                    color = panelColors.accent,
                    style = DakTabularStyle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(panelColors.muted.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction.coerceAtLeast(0.06f))
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(panelColors.accent),
                    )
                }
            }
        }
    }
}

