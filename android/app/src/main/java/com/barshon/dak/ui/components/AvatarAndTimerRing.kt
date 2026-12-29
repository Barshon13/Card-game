package com.barshon.dak.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barshon.dak.data.AvatarStorage
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.ActiveTurnTimer
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.BidEntry
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.SeatReaction
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.ThemePanelColors
import com.barshon.dak.ui.theme.tableThemePanelColors
import com.barshon.dak.ui.theme.DakTabularStyle
import com.barshon.dak.ui.theme.LocalDakStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sin

/**
 * Isolated 20-second circular countdown ring driven purely by `Animatable` inside `Canvas`.
 * Reads `progress.value` only inside the draw phase so the 13-card hand NEVER recomposes.
 * Colors: Bright emerald (>50%) -> Golden amber (25%-50%) -> Pulsing crimson red (<25%).
 */
@Composable
fun IsolatedTurnTimerRing(
    timer: ActiveTurnTimer?,
    ringSize: Dp,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (timer == null) return

    val totalMs = (timer.totalSeconds.coerceIn(1, 20)) * 1000L
    val initialProgress = remember(timer.turnKey) {
        if (timer.turnDeadlineEpochMs > 0L) {
            ((timer.turnDeadlineEpochMs - System.currentTimeMillis()).coerceIn(0L, totalMs).toFloat() / totalMs.toFloat())
                .coerceIn(0f, 1f)
        } else {
            1f
        }
    }
    val progress = remember(timer.turnKey) { Animatable(initialProgress) }
    LaunchedEffect(timer.turnKey, isPaused) {
        if (isPaused) {
            progress.stop()
        } else {
            val remainingMs = if (timer.turnDeadlineEpochMs > 0L) {
                (timer.turnDeadlineEpochMs - System.currentTimeMillis()).coerceIn(1L, totalMs)
            } else {
                (totalMs * progress.value).toLong().coerceAtLeast(1L)
            }
            val startFrac = minOf(
                progress.value,
                (remainingMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f),
            )
            progress.snapTo(startFrac)
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = remainingMs.toInt().coerceAtLeast(1),
                    easing = LinearEasing,
                ),
            )
        }
    }

    Canvas(modifier = modifier.size(ringSize)) {
        val strokePx = 3.2.dp.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(size.width - strokePx, size.height - strokePx)
        val topLeft = Offset(inset, inset)
        val remaining = progress.value.coerceIn(0f, 1f)

        val ringColor = when {
            remaining > 0.50f -> DakColors.TimerGreen
            remaining >= 0.25f -> DakColors.TimerAmber
            else -> DakColors.TimerRed
        }
        val pulseAlpha = if (remaining < 0.25f) {
            0.52f + 0.48f * abs(sin(remaining * 72f))
        } else {
            1f
        }

        // Dark track ring
        drawArc(
            color = Color.Black.copy(alpha = 0.50f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx),
        )

        // Clockwise remaining countdown arc starting at 12 o'clock (-90 deg)
        val elapsedSweep = 360f * (1f - remaining)
        val remainingSweep = 360f * remaining
        if (remainingSweep > 0.5f) {
            drawArc(
                color = ringColor.copy(alpha = pulseAlpha),
                startAngle = -90f + elapsedSweep,
                sweepAngle = remainingSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * Custom Canvas circular portrait avatar with golden active border and isolated countdown ring.
 */
@Composable
fun AvatarPortrait(
    seat: SeatId,
    avatarIndex: Int = 0,
    avatarBase64: String? = null,
    customBitmap: Bitmap? = null,
    isActiveTurn: Boolean = false,
    size: Dp = 32.dp,
    turnTimer: ActiveTurnTimer? = null,
    isPaused: Boolean = false,
    showDealerBadge: Boolean = false,
    isOnline: Boolean? = null,
    pingMs: Int? = null,
    modifier: Modifier = Modifier,
) {
    // Cached avatar shows instantly; a cache miss decodes on
    // Dispatchers.Default, never on the composition/main thread (a remote
    // avatar arriving mid-match must not jank the table). Until decode
    // lands the drawn placeholder below shows.
    var decodedBitmap by remember(customBitmap, avatarBase64) {
        mutableStateOf(
            (customBitmap ?: AvatarStorage.peekCachedAvatarBase64(avatarBase64))
                ?.takeIf { !it.isRecycled },
        )
    }
    LaunchedEffect(customBitmap, avatarBase64) {
        if (customBitmap != null || avatarBase64.isNullOrBlank()) {
            decodedBitmap = customBitmap?.takeIf { !it.isRecycled }
        } else if (decodedBitmap == null) {
            decodedBitmap = withContext(Dispatchers.Default) {
                AvatarStorage.decodeAvatarBase64(avatarBase64)
            }?.takeIf { !it.isRecycled }
        }
    }
    val resolvedBitmap = remember(decodedBitmap) {
        decodedBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val palette = remember(seat, avatarIndex) {
        if (seat == SeatId.SOUTH) {
            when (avatarIndex % 6) {
                0 -> Triple(Color(0xFF0E683C), Color(0xFF042B18), DakColors.AccentYellow)
                1 -> Triple(Color(0xFF1D4ED8), Color(0xFF0F265C), DakColors.InfoBlueSoft)
                2 -> Triple(Color(0xFF9A3412), Color(0xFF431407), Color(0xFFFDBA74))
                3 -> Triple(Color(0xFF6D28D9), Color(0xFF2E1065), Color(0xFFD8B4FE))
                4 -> Triple(Color(0xFFBE123C), Color(0xFF4C0519), Color(0xFFFDA4AF))
                else -> Triple(Color(0xFF0F766E), Color(0xFF042F2E), Color(0xFF5EEAD4))
            }
        } else {
            when (seat) {
                SeatId.NORTH -> Triple(Color(0xFF1E5B70), Color(0xFF0E2E3B), Color(0xFFE2B443))
                SeatId.WEST -> Triple(Color(0xFF6E2634), Color(0xFF3B1019), Color(0xFFF87171))
                SeatId.EAST -> Triple(Color(0xFF4C3375), Color(0xFF23143D), Color(0xFFFBBF24))
                SeatId.SOUTH -> Triple(Color(0xFF0E683C), Color(0xFF042B18), DakColors.AccentYellow)
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size + 8.dp),
    ) {
        // Isolated 20s Countdown Ring wrapping directly around circular avatar border
        IsolatedTurnTimerRing(
            timer = turnTimer,
            ringSize = size + 7.dp,
            isPaused = isPaused,
        )

        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .border(
                    width = 1.6.dp,
                    color = if (isActiveTurn) DakColors.GoldBright else DakColors.GoldWarm.copy(alpha = 0.85f),
                    shape = CircleShape,
                ),
        ) {
            if (resolvedBitmap != null) {
                Image(
                    bitmap = resolvedBitmap,
                    contentDescription = LocalDakStrings.current.playerProfile,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(palette.first, palette.second),
                            center = Offset(this.size.width * 0.35f, this.size.height * 0.28f),
                        )
                    )
                    val cx = this.size.width / 2f
                    val h = this.size.height
                    // Shoulders
                    drawCircle(
                        color = palette.third,
                        radius = this.size.width * 0.38f,
                        center = Offset(cx, h * 0.95f),
                    )
                    // Head
                    drawCircle(
                        color = Color(0xFFD8A076),
                        radius = this.size.width * 0.22f,
                        center = Offset(cx, h * 0.42f),
                    )
                    // Hair cap
                    drawArc(
                        color = Color(0xFF1E1916),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(cx - this.size.width * 0.23f, h * 0.17f),
                        size = Size(this.size.width * 0.46f, this.size.width * 0.32f),
                    )
                }
            }
        }

        if (showDealerBadge) {
            DealerBadge(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp),
            )
        }

        if (isOnline != null) {
            NetworkSignalDot(
                isOnline = isOnline,
                pingMs = pingMs ?: 60,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 1.dp, y = 1.dp),
            )
        }
    }
}

@Composable
private fun NetworkSignalDot(
    isOnline: Boolean,
    pingMs: Int,
    modifier: Modifier = Modifier,
) {
    val isLagOrReconnecting = !isOnline || pingMs > 800
    val isAmber = !isLagOrReconnecting && pingMs >= 250
    val dotColor = when {
        isLagOrReconnecting -> DakColors.TimerRed
        isAmber -> DakColors.TimerAmber
        else -> DakColors.TimerGreen
    }

    val pulseTransition = rememberInfiniteTransition(label = "signal_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "signal_scale",
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "signal_alpha",
    )

    Box(
        modifier = modifier
            .size(9.dp)
            .graphicsLayer {
                if (isLagOrReconnecting) {
                    scaleX = pulseScale
                    scaleY = pulseScale
                    alpha = pulseAlpha
                }
            }
            .clip(CircleShape)
            .background(dotColor)
            .border(1.5.dp, Color(0xFF04140D), CircleShape),
    )
}

@Composable
fun DealerBadge(modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(17.dp)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(listOf(Color(0xFFFEF08A), Color(0xFFEAB308)))
            )
            .border(1.dp, Color(0xFFFFF8D6), CircleShape),
    ) {
        Text(
            text = "D",
            color = Color(0xFF2C1602),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 9.sp,
            maxLines = 1,
        )
    }
}

/** Partner (emerald) vs Opponent (rose) identity chip (v46). */
@Composable
private fun TeamIdentityChip(isPartner: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (isPartner) Color(0xFF065F46) else Color(0xFF881337))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(
            text = if (isPartner) "Partner" else "Opponent",
            color = if (isPartner) Color(0xFFA7F3D0) else Color(0xFFFECDD3),
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
    }
}

@Composable
fun OpponentSeatBadge(
    seat: SeatId,
    playerName: String,
    avatarBase64: String? = null,
    isDealer: Boolean,
    isActiveTurn: Boolean,
    teamTricksWon: Int,
    teamTarget: Int?,
    bidEntry: BidEntry?,
    showBidBubble: Boolean,
    turnTimer: ActiveTurnTimer?,
    reaction: SeatReaction?,
    isOnline: Boolean? = null,
    reconnectDeadlineMs: Long = 0L,
    pingMs: Int? = null,
    isPaused: Boolean = false,
    showPlusOneBadge: Boolean = false,
    /** v46 team identity: true = Partner (emerald), false = Opponent (rose). */
    isPartner: Boolean = false,
    isTopSeat: Boolean = seat == SeatId.NORTH,
    isLeftSeat: Boolean = seat == SeatId.WEST,
    panelColors: ThemePanelColors = tableThemePanelColors(TableTheme.LIQUID_GLASS),
    modifier: Modifier = Modifier,
) {
    val borderColor = if (isActiveTurn) panelColors.accent else panelColors.border

    if (isTopSeat) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = modifier,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                ChatReactionPill(reaction = reaction)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .shadow(if (isActiveTurn) 10.dp else 5.dp, RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .background(panelColors.fill)
                        .border(1.dp, borderColor, RoundedCornerShape(50))
                        .padding(start = 2.dp, end = 9.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    AvatarPortrait(
                        seat = seat,
                        avatarBase64 = avatarBase64,
                        isActiveTurn = isActiveTurn,
                        size = 28.dp,
                        turnTimer = turnTimer,
                        isPaused = isPaused,
                        showDealerBadge = isDealer,
                        isOnline = isOnline,
                        pingMs = pingMs,
                    )
                    Text(
                        text = playerName,
                        color = panelColors.ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 96.dp),
                    )
                    TeamIdentityChip(isPartner = isPartner)
                    if (teamTarget != null) {
                        TrickTargetChip(won = teamTricksWon, target = teamTarget)
                    }
                }
                PlusOneTrickBadge(visible = showPlusOneBadge)
            }
            if (isOnline == false) {
                Spacer(modifier = Modifier.height(2.dp))
                ReconnectingPill(deadlineMs = reconnectDeadlineMs)
            } else {
                AnimatedBidStatusPill(
                    bidEntry = if (showBidBubble) bidEntry else null,
                    topSpacer = true,
                )
            }
        }
    } else {
        val isLeft = isLeftSeat
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = modifier,
        ) {
            if (!isLeft && showPlusOneBadge) {
                PlusOneTrickBadge(visible = true)
            }
            if (!isLeft) {
                AnimatedBidStatusPill(bidEntry = if (showBidBubble) bidEntry else null)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ChatReactionPill(reaction = reaction)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .shadow(if (isActiveTurn) 10.dp else 5.dp, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .background(panelColors.fill)
                        .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    AvatarPortrait(
                        seat = seat,
                        avatarBase64 = avatarBase64,
                        isActiveTurn = isActiveTurn,
                        size = 30.dp,
                        turnTimer = turnTimer,
                        isPaused = isPaused,
                        showDealerBadge = isDealer,
                        isOnline = isOnline,
                        pingMs = pingMs,
                    )
                    Text(
                        text = playerName,
                        color = panelColors.ink,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 60.dp),
                    )
                    TeamIdentityChip(isPartner = isPartner)
                    if (teamTarget != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        TrickTargetChip(won = teamTricksWon, target = teamTarget)
                    }
                }
                if (isOnline == false) {
                    Spacer(modifier = Modifier.height(2.dp))
                    ReconnectingPill(deadlineMs = reconnectDeadlineMs)
                }
            }
            if (isLeft) {
                AnimatedBidStatusPill(bidEntry = if (showBidBubble) bidEntry else null)
            }
            if (isLeft && showPlusOneBadge) {
                PlusOneTrickBadge(visible = true)
            }
        }
    }
}

@Composable
fun PlusOneTrickBadge(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val strings = LocalDakStrings.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.55f),
        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.75f),
        modifier = modifier,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .shadow(8.dp, RoundedCornerShape(50), ambientColor = DakColors.GoldBright)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.verticalGradient(listOf(DakColors.GoldSoft, DakColors.GoldWarm))
                )
                .border(1.dp, Color(0xFFFFF8D6), RoundedCornerShape(50))
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text = "+${strings.num(1)}",
                color = DakColors.OnGoldText,
                style = DakTabularStyle,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ReconnectingPill(deadlineMs: Long = 0L) {
    var nowMs by remember(deadlineMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadlineMs) {
        if (deadlineMs > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                if (nowMs >= deadlineMs) break
                delay(500L)
            }
        }
    }
    val remSec = if (deadlineMs > 0L) {
        ((deadlineMs - nowMs).coerceAtLeast(0L) / 1000L).toInt().coerceIn(0, 45)
    } else {
        null
    }
    val label = LocalDakStrings.current.reconnectingLabel(remSec)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xD93B1111))
            .border(1.dp, DakColors.DangerSoft.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = label,
            color = Color(0xFFFECACA),
            style = DakTabularStyle,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun TrickTargetChip(won: Int, target: Int) {
    val strings = LocalDakStrings.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF071811))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text = "${strings.num(won)}/${strings.num(target)}",
            color = Color(0xFFE8F3EC),
            style = DakTabularStyle,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AnimatedBidStatusPill(
    bidEntry: BidEntry?,
    topSpacer: Boolean = false,
    bottomSpacer: Boolean = false,
) {
    var cached by remember { mutableStateOf<BidEntry?>(null) }
    if (bidEntry != null) {
        cached = bidEntry
    }
    AnimatedVisibility(
        visible = bidEntry != null,
        enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.78f),
        exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.84f),
    ) {
        cached?.let { entry ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (topSpacer) Spacer(modifier = Modifier.height(3.dp))
                BidStatusPill(bidEntry = entry)
                if (bottomSpacer) Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
fun BidStatusPill(bidEntry: BidEntry) {
    val strings = LocalDakStrings.current
    val isBid = bidEntry.action == BidActionType.BID
    val text = when {
        !isBid -> strings.passPlain
        bidEntry.isAutoSeven -> strings.bidAmountLabel(7)
        else -> strings.bidAmountLabel(bidEntry.amount ?: 7)
    }
    Box(
        modifier = Modifier
            .shadow(6.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(if (isBid) Color(0xF50B2E1F) else Color(0xEB2A1416))
            .border(
                width = if (isBid) 1.3.dp else 1.dp,
                color = if (isBid) DakColors.GoldBright else DakColors.TimerRed.copy(alpha = 0.65f),
                shape = RoundedCornerShape(50),
            )
            .padding(horizontal = 9.dp, vertical = 2.5.dp),
    ) {
        Text(
            text = text,
            color = if (isBid) DakColors.GoldSoft else Color(0xFFFECACA),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ChatReactionPill(reaction: SeatReaction?) {
    AnimatedVisibility(
        visible = reaction != null,
        enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.72f),
        exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.80f),
    ) {
        if (reaction != null) {
            Box(
                modifier = Modifier
                    .padding(bottom = 2.dp)
                    .widthIn(max = 176.dp)
                    .shadow(6.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF7FFFFFF))
                    .border(1.dp, DakColors.GoldWarm, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = reaction.text,
                    color = Color(0xFF062114),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
