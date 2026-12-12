package com.barshon.dak.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.Suit
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.LocalDakStrings
import kotlin.math.abs
import kotlin.math.sin

private data class PipSpec(
    val x: Float,
    val y: Float,
    val inverted: Boolean = false,
)

private const val PIP_LEFT = 0.375f
private const val PIP_CENTER = 0.500f
private const val PIP_RIGHT = 0.625f

private val PIP_LAYOUTS: Map<Int, List<PipSpec>> = mapOf(
    2 to listOf(
        PipSpec(PIP_CENTER, 0.24f, inverted = false),
        PipSpec(PIP_CENTER, 0.76f, inverted = true),
    ),
    3 to listOf(
        PipSpec(PIP_CENTER, 0.22f, inverted = false),
        PipSpec(PIP_CENTER, 0.50f, inverted = false),
        PipSpec(PIP_CENTER, 0.78f, inverted = true),
    ),
    4 to listOf(
        PipSpec(PIP_LEFT, 0.24f, inverted = false),
        PipSpec(PIP_RIGHT, 0.24f, inverted = false),
        PipSpec(PIP_LEFT, 0.76f, inverted = true),
        PipSpec(PIP_RIGHT, 0.76f, inverted = true),
    ),
    5 to listOf(
        PipSpec(PIP_LEFT, 0.24f, inverted = false),
        PipSpec(PIP_RIGHT, 0.24f, inverted = false),
        PipSpec(PIP_CENTER, 0.50f, inverted = false),
        PipSpec(PIP_LEFT, 0.76f, inverted = true),
        PipSpec(PIP_RIGHT, 0.76f, inverted = true),
    ),
    6 to listOf(
        PipSpec(PIP_LEFT, 0.22f, inverted = false),
        PipSpec(PIP_RIGHT, 0.22f, inverted = false),
        PipSpec(PIP_LEFT, 0.50f, inverted = false),
        PipSpec(PIP_RIGHT, 0.50f, inverted = false),
        PipSpec(PIP_LEFT, 0.78f, inverted = true),
        PipSpec(PIP_RIGHT, 0.78f, inverted = true),
    ),
    7 to listOf(
        PipSpec(PIP_LEFT, 0.22f, inverted = false),
        PipSpec(PIP_RIGHT, 0.22f, inverted = false),
        PipSpec(PIP_CENTER, 0.36f, inverted = false),
        PipSpec(PIP_LEFT, 0.50f, inverted = false),
        PipSpec(PIP_RIGHT, 0.50f, inverted = false),
        PipSpec(PIP_LEFT, 0.78f, inverted = true),
        PipSpec(PIP_RIGHT, 0.78f, inverted = true),
    ),
    8 to listOf(
        PipSpec(PIP_LEFT, 0.22f, inverted = false),
        PipSpec(PIP_RIGHT, 0.22f, inverted = false),
        PipSpec(PIP_CENTER, 0.36f, inverted = false),
        PipSpec(PIP_LEFT, 0.50f, inverted = false),
        PipSpec(PIP_RIGHT, 0.50f, inverted = false),
        PipSpec(PIP_CENTER, 0.64f, inverted = true),
        PipSpec(PIP_LEFT, 0.78f, inverted = true),
        PipSpec(PIP_RIGHT, 0.78f, inverted = true),
    ),
    9 to listOf(
        PipSpec(PIP_LEFT, 0.21f, inverted = false),
        PipSpec(PIP_RIGHT, 0.21f, inverted = false),
        PipSpec(PIP_LEFT, 0.405f, inverted = false),
        PipSpec(PIP_RIGHT, 0.405f, inverted = false),
        PipSpec(PIP_CENTER, 0.50f, inverted = false),
        PipSpec(PIP_LEFT, 0.595f, inverted = true),
        PipSpec(PIP_RIGHT, 0.595f, inverted = true),
        PipSpec(PIP_LEFT, 0.79f, inverted = true),
        PipSpec(PIP_RIGHT, 0.79f, inverted = true),
    ),
    10 to listOf(
        PipSpec(PIP_LEFT, 0.21f, inverted = false),
        PipSpec(PIP_RIGHT, 0.21f, inverted = false),
        PipSpec(PIP_CENTER, 0.308f, inverted = false),
        PipSpec(PIP_LEFT, 0.405f, inverted = false),
        PipSpec(PIP_RIGHT, 0.405f, inverted = false),
        PipSpec(PIP_LEFT, 0.595f, inverted = true),
        PipSpec(PIP_RIGHT, 0.595f, inverted = true),
        PipSpec(PIP_CENTER, 0.692f, inverted = true),
        PipSpec(PIP_LEFT, 0.79f, inverted = true),
        PipSpec(PIP_RIGHT, 0.79f, inverted = true),
    ),
)

/**
 * High-DPI Jetpack Compose Canvas playing card renderer.
 * - Crisp `#FDFDFB` ivory card stock, always 100% opaque (never bleeds through when 13 cards overlap).
 * - Ultra-sharp top-left & rotated bottom-right corner rank + vector suit indices.
 * - Refined vector royal emblems for Jack, Queen, King, and Ace.
 * - Royal blue-and-gold geometric lattice card backs.
 */
@Composable
fun PlayingCardCanvas(
    card: Card? = null,
    faceDown: Boolean = false,
    blueLocked: Boolean = false,
    highlightGold: Boolean = false,
    dimmed: Boolean = false,
    /** A legal, tappable card: crisp gold hairline border (TASK 1c). */
    playable: Boolean = false,
    /** TalkBack selected state (hand card lifted for play). */
    selected: Boolean = false,
    /** Announce playable/not-playable (hand cards only, not center trick). */
    announcePlayable: Boolean = false,
    compact: Boolean = false,
    width: Dp = 54.dp,
    height: Dp = 76.dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val strings = LocalDakStrings.current
    val showBack = faceDown || card == null
    // TalkBack: Canvas pips are invisible to accessibility services, so the
    // card announces rank + suit + playable/selected state explicitly.
    val cardLabel = if (showBack) {
        strings.faceDownCard
    } else {
        strings.cardDescription(
            card = card!!,
            playable = if (announcePlayable) playable else null,
            selected = selected,
        )
    }
    val shape = RoundedCornerShape(if (compact) 7.dp else 10.dp)
    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                contentDescription = cardLabel
                if (onClick != null) role = Role.Button
                if (selected) this.selected = true
                if (!showBack && announcePlayable) {
                    stateDescription = if (playable) strings.playableLabel else strings.notPlayableLabel
                }
            }
            .size(width = width, height = height)
            .shadow(
                elevation = if (highlightGold) 11.dp else 6.dp,
                shape = shape,
                ambientColor = if (highlightGold) DakColors.GoldBright else Color.Black,
                spotColor = if (highlightGold) DakColors.GoldBright else Color.Black,
            )
            .clip(shape)
            .then(clickMod),
    ) {
        if (showBack) {
            CardBackCanvas(blueLocked = blueLocked, highlightGold = highlightGold)
        } else {
            val resolvedCard = card!!
            // TASK 1c: an unplayable card keeps its full ivory stock and
            // full-strength rank/suit ink — it is dimmed ONLY by the subtle
            // light-cool overlay below, never by a heavy grey wash, so the
            // rank and suit stay legible.
            val baseSuitColor = if (resolvedCard.suit.isRed) DakColors.SuitRed else DakColors.SuitBlack
            val suitColor = baseSuitColor
            val cardBgColor = DakColors.CardIvory
            val borderColor = when {
                highlightGold -> DakColors.GoldBright
                playable -> DakColors.GoldWarm
                else -> Color(0xFFB7A67F)
            }
            val showBottomRightIndex = width >= 38.dp

            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.width * 0.12f
                // Crisp 10.dp outer corners (7.dp compact) — matches the Box clip shape
                val cornerR = if (compact) 7.dp.toPx() else 10.dp.toPx()
                // 100% Opaque Ivory Stock
                drawRoundRect(
                    color = cardBgColor,
                    cornerRadius = CornerRadius(cornerR, cornerR),
                )

                // Soft diagonal linen sheen (light falls from the top-left, like
                // a real card under a lamp) instead of a perfect vertical gloss.
                // Same sheen on dimmed cards — the overlay below does the dimming.
                run {
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.50f),
                                Color.Transparent,
                                Color(0xFFEFE6D2).copy(alpha = 0.30f),
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width * 0.35f, size.height),
                        ),
                        cornerRadius = CornerRadius(cornerR, cornerR),
                    )
                    // Warm paper-core hairline just inside the edge
                    drawRoundRect(
                        color = Color(0xFFE9DFC6).copy(alpha = 0.80f),
                        topLeft = Offset(2.5f, 2.5f),
                        size = Size(size.width - 5f, size.height - 5f),
                        cornerRadius = CornerRadius((r - 2.5f).coerceAtLeast(0f), (r - 2.5f).coerceAtLeast(0f)),
                        style = Stroke(width = 0.8f),
                    )
                }

                val center = Offset(size.width * 0.50f, size.height * 0.50f)
                when {
                    resolvedCard.rank == 14 -> {
                        val isAceSpades = resolvedCard.suit == Suit.SPADES
                        val ringColor = if (isAceSpades) {
                            DakColors.GoldWarm.copy(alpha = 0.78f)
                        } else {
                            suitColor.copy(alpha = 0.24f)
                        }
                        drawCircle(
                            color = ringColor,
                            radius = size.width * 0.25f,
                            center = center,
                            style = Stroke(width = size.width * 0.020f),
                        )
                        drawCircle(
                            color = ringColor.copy(alpha = ringColor.alpha * 0.55f),
                            radius = size.width * 0.29f,
                            center = center,
                            style = Stroke(width = size.width * 0.010f),
                        )
                        drawSuitPathInk(
                            suit = resolvedCard.suit,
                            center = center,
                            radius = size.width * 0.20f,
                            color = suitColor,
                        )
                    }
                    resolvedCard.rank in 11..13 -> {
                        val frameW = size.width * 0.44f
                        val frameH = size.height * 0.48f
                        val topLeft = Offset(center.x - frameW / 2f, center.y - frameH / 2f)
                        drawRoundRect(
                            color = Color(0xFFF6F0DF),
                            topLeft = topLeft,
                            size = Size(frameW, frameH),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                        drawRoundRect(
                            color = DakColors.GoldWarm,
                            topLeft = topLeft,
                            size = Size(frameW, frameH),
                            cornerRadius = CornerRadius(4f, 4f),
                            style = Stroke(width = size.width * 0.020f),
                        )
                        val emblemGold = DakColors.GoldWarm
                        // TASK 1c: emblems fill the frame (K 0.72 / Q 0.68 /
                        // J 0.54 of frameW) and sit high enough that the
                        // crown / shield / coronet clears the suit pip below
                        // with room to spare — previously the Jack shield's
                        // thick outer stroke grazed the pip.
                        when (resolvedCard.rank) {
                            13 -> drawKingCrownEmblem(
                                center = Offset(center.x, center.y - frameH * 0.20f),
                                width = frameW * 0.72f,
                                gold = emblemGold,
                                accent = suitColor,
                            )
                            12 -> drawQueenCoronetEmblem(
                                center = Offset(center.x, center.y - frameH * 0.20f),
                                width = frameW * 0.68f,
                                gold = emblemGold,
                                accent = suitColor,
                            )
                            else -> drawJackShieldEmblem(
                                center = Offset(center.x, center.y - frameH * 0.19f),
                                width = frameW * 0.54f,
                                gold = emblemGold,
                                accent = suitColor,
                            )
                        }
                        drawSuitPathInk(
                            suit = resolvedCard.suit,
                            center = Offset(center.x, center.y + frameH * 0.22f),
                            radius = size.width * 0.12f,
                            color = suitColor,
                        )
                    }
                    else -> {
                        val pips = PIP_LAYOUTS[resolvedCard.rank]
                        if (pips != null) {
                            val pipRadius = when (resolvedCard.rank) {
                                2, 3 -> size.width * 0.092f
                                4, 5 -> size.width * 0.078f
                                6, 7, 8 -> size.width * 0.068f
                                else -> size.width * 0.058f
                            }
                            for (i in pips.indices) {
                                val pip = pips[i]
                                val pipCenter = Offset(size.width * pip.x, size.height * pip.y)
                                if (pip.inverted) {
                                    rotate(degrees = 180f, pivot = pipCenter) {
                                        drawSuitPathInk(
                                            suit = resolvedCard.suit,
                                            center = pipCenter,
                                            radius = pipRadius,
                                            color = suitColor,
                                        )
                                    }
                                } else {
                                    drawSuitPathInk(
                                        suit = resolvedCard.suit,
                                        center = pipCenter,
                                        radius = pipRadius,
                                        color = suitColor,
                                    )
                                }
                            }
                        } else {
                            drawSuitPath(
                                suit = resolvedCard.suit,
                                center = center,
                                radius = size.width * 0.185f,
                                color = suitColor,
                            )
                        }
                    }
                }

                // Crisp outer border: selected card keeps its thick warm-gold
                // border; a playable card gets a crisp gold hairline (1.2.dp).
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(
                        width = when {
                            highlightGold -> size.width * 0.052f
                            playable -> 1.2.dp.toPx()
                            else -> size.width * 0.026f
                        },
                    ),
                )
            }

            // Ultra-sharp Top-Left Corner Rank + Vector Suit Pip
            CornerCardIndex(
                rankLabel = resolvedCard.rankLabel,
                isTen = resolvedCard.rank == 10,
                suit = resolvedCard.suit,
                suitColor = suitColor,
                compact = compact,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = if (compact) 3.5.dp else 4.5.dp, top = if (compact) 2.5.dp else 3.dp),
            )

            // Rotated Bottom-Right Corner Rank + Vector Suit Pip
            if (showBottomRightIndex) {
                CornerCardIndex(
                    rankLabel = resolvedCard.rankLabel,
                    isTen = resolvedCard.rank == 10,
                    suit = resolvedCard.suit,
                    suitColor = suitColor,
                    compact = compact,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = if (compact) 3.5.dp else 4.5.dp, bottom = if (compact) 2.5.dp else 3.dp)
                        .graphicsLayer { rotationZ = 180f },
                )
            }

            // Subtle light-cool overlay on unplayable cards (TASK 1c): a
            // 22%-alpha cool wash that keeps the rank/suit legible instead
            // of a heavy dark-grey scrim. Keeps the card 100% opaque to
            // cards behind it.
            if (dimmed) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.width * 0.12f
                    drawRoundRect(
                        color = Color(0x38101820),
                        cornerRadius = CornerRadius(r, r),
                    )
                }
            }
        }
    }
}

@Composable
private fun CornerCardIndex(
    rankLabel: String,
    isTen: Boolean,
    suit: Suit,
    suitColor: Color,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val fontSize = when {
        compact && isTen -> 9.5.sp
        compact -> 11.sp
        isTen -> 11.5.sp
        else -> 13.sp
    }
    val pipDp = if (compact) 7.5.dp else 9.dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Text(
            text = rankLabel,
            color = suitColor,
            fontFamily = FontFamily.SansSerif,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            lineHeight = fontSize,
            letterSpacing = if (isTen) (-0.8).sp else 0.sp,
        )
        Spacer(modifier = Modifier.height(1.dp))
        Canvas(modifier = Modifier.size(pipDp)) {
            drawSuitPath(
                suit = suit,
                center = Offset(size.width / 2f, size.height / 2f),
                radius = size.minDimension * 0.44f,
                color = suitColor,
            )
        }
    }
}

@Composable
private fun CardBackCanvas(blueLocked: Boolean, highlightGold: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val r = size.width * 0.12f
        // Crisp ivory card rim
        drawRoundRect(
            color = DakColors.CardIvory,
            cornerRadius = CornerRadius(r, r),
        )
        drawRoundRect(
            color = if (highlightGold) DakColors.GoldBright else Color(0xFFD4CBB6),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(width = size.width * 0.032f),
        )

        val pad = size.width * 0.08f
        val innerW = size.width - pad * 2
        val innerH = size.height - pad * 2
        val innerBrush = if (blueLocked) {
            Brush.linearGradient(listOf(DakColors.CardBackBlueLight, DakColors.CardBackBlueDark))
        } else {
            Brush.linearGradient(listOf(DakColors.CardBackRedLight, DakColors.CardBackRedDark))
        }
        drawRoundRect(
            brush = innerBrush,
            topLeft = Offset(pad, pad),
            size = Size(innerW, innerH),
            cornerRadius = CornerRadius(r * 0.58f, r * 0.58f),
        )

        // Subtle royal gold geometric diamond lattice inside back face
        val latticePad = pad + size.width * 0.055f
        val latLeft = latticePad
        val latTop = latticePad
        val latRight = size.width - latticePad
        val latBottom = size.height - latticePad
        val strokePx = size.width * 0.012f
        val cols = 4
        val rows = 6
        val dx = (latRight - latLeft) / cols
        val dy = (latBottom - latTop) / rows
        for (c in 0 until cols) {
            for (row in 0 until rows) {
                val x0 = latLeft + c * dx
                val y0 = latTop + row * dy
                val mx = x0 + dx / 2f
                val my = y0 + dy / 2f
                val diamondCell = Path().apply {
                    moveTo(mx, y0)
                    lineTo(x0 + dx, my)
                    lineTo(mx, y0 + dy)
                    lineTo(x0, my)
                    close()
                }
                // Alternate the lattice alpha cell by cell so the back stops
                // looking like a machine-stamped grid
                val cellColor = DakColors.GoldWarm.copy(alpha = if ((c + row) % 2 == 0) 0.22f else 0.12f)
                drawPath(diamondCell, color = cellColor, style = Stroke(width = strokePx))
            }
        }

        // Inner ornamental gold frame
        val innerPad = size.width * 0.13f
        val accent = if (blueLocked) DakColors.GoldBright else DakColors.GoldWarm
        drawRoundRect(
            color = accent.copy(alpha = 0.88f),
            topLeft = Offset(innerPad, innerPad),
            size = Size(size.width - innerPad * 2, size.height - innerPad * 2),
            cornerRadius = CornerRadius(r * 0.36f, r * 0.36f),
            style = Stroke(width = size.width * 0.020f),
        )

        val cx = size.width / 2f
        val cy = size.height / 2f

        if (blueLocked) {
            // Circular medallion + metallic gold padlock vector icon
            val medR = size.width * 0.24f
            drawCircle(color = Color(0xFF0A173B), radius = medR, center = Offset(cx, cy))
            drawCircle(
                color = DakColors.GoldBright,
                radius = medR,
                center = Offset(cx, cy),
                style = Stroke(width = size.width * 0.026f),
            )
            // Padlock shackle
            drawArc(
                color = DakColors.GoldSoft,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - medR * 0.34f, cy - medR * 0.56f),
                size = Size(medR * 0.68f, medR * 0.68f),
                style = Stroke(width = size.width * 0.036f),
            )
            // Padlock body
            drawRoundRect(
                color = DakColors.GoldBright,
                topLeft = Offset(cx - medR * 0.48f, cy - medR * 0.12f),
                size = Size(medR * 0.96f, medR * 0.68f),
                cornerRadius = CornerRadius(3f, 3f),
            )
            drawCircle(
                color = DakColors.CardBackBlueDark,
                radius = medR * 0.11f,
                center = Offset(cx, cy + medR * 0.22f),
            )
        } else {
            // Royal blue & gold compass diamond medallion for dealing deck cards
            val dh = size.height * 0.18f
            val dw = size.width * 0.20f
            val diamond = Path().apply {
                moveTo(cx, cy - dh)
                lineTo(cx + dw, cy)
                lineTo(cx, cy + dh)
                lineTo(cx - dw, cy)
                close()
            }
            drawPath(path = diamond, color = DakColors.CardBackBlueDark)
            drawPath(path = diamond, color = DakColors.GoldBright, style = Stroke(width = size.width * 0.022f))
            drawCircle(color = DakColors.GoldSoft, radius = size.width * 0.068f, center = Offset(cx, cy))
        }
    }
}

/**
 * Hardware-accelerated 3D Y-axis flipping card (`graphicsLayer { rotationY }`)
 * with `cameraDistance = 12f * density`, dynamic scale lift during mid-flip, and
 * an optional golden burst ring when revealed.
 */
@Composable
fun FlippingTrumpCard(
    card: Card,
    isFaceUp: Boolean,
    width: Dp,
    height: Dp,
    showRevealBurst: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current.density
    val rotation by animateFloatAsState(
        targetValue = if (isFaceUp) 180f else 0f,
        animationSpec = tween(durationMillis = 440, easing = FastOutSlowInEasing),
        label = "trump_flip_y",
    )
    val midFlipLift = 1f + 0.16f * sin((rotation / 180f) * Math.PI.toFloat())

    val burstProgress = remember(card.id) { Animatable(0f) }
    LaunchedEffect(showRevealBurst, isFaceUp) {
        if (showRevealBurst && isFaceUp) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 540, easing = FastOutSlowInEasing),
            )
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(width = width, height = height),
    ) {
        if (showRevealBurst && burstProgress.value in 0.01f..0.99f) {
            val bp = burstProgress.value
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.maxDimension * (0.48f + 0.44f * bp)
                drawCircle(
                    color = DakColors.GoldBright.copy(alpha = (1f - bp) * 0.85f),
                    radius = radius,
                    style = Stroke(width = (3.dp.toPx() * (1f - bp * 0.6f)).coerceAtLeast(1f)),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(width = width, height = height)
                .graphicsLayer {
                    rotationY = rotation
                    scaleX = midFlipLift
                    scaleY = midFlipLift
                    cameraDistance = 12f * density
                },
        ) {
            if (abs(rotation) <= 90f) {
                PlayingCardCanvas(
                    faceDown = true,
                    blueLocked = true,
                    highlightGold = true,
                    compact = true,
                    width = width,
                    height = height,
                    onClick = onClick,
                )
            } else {
                Box(modifier = Modifier.graphicsLayer { rotationY = 180f }) {
                    PlayingCardCanvas(
                        card = card,
                        highlightGold = true,
                        compact = true,
                        width = width,
                        height = height,
                        onClick = onClick,
                    )
                }
            }
        }
    }
}

/**
 * Reusable crisp 5-point metallic gold crown vector drawn on Compose Canvas.
 */
internal fun DrawScope.drawKingCrownEmblem(
    center: Offset,
    width: Float,
    gold: Color = DakColors.GoldBright,
    accent: Color = DakColors.GoldDeep,
) {
    val halfW = width / 2f
    val h = width * 0.54f
    val path = Path().apply {
        moveTo(center.x - halfW * 0.85f, center.y + h * 0.42f)
        lineTo(center.x - halfW, center.y - h * 0.46f)
        lineTo(center.x - halfW * 0.36f, center.y + h * 0.04f)
        lineTo(center.x, center.y - h * 0.68f)
        lineTo(center.x + halfW * 0.36f, center.y + h * 0.04f)
        lineTo(center.x + halfW, center.y - h * 0.46f)
        lineTo(center.x + halfW * 0.85f, center.y + h * 0.42f)
        close()
    }
    drawPath(path = path, color = gold)
    // Base band: same width as the crown's bottom edge (±0.85·halfW) so its
    // sides continue the crown silhouette instead of stepping in, tucked
    // 0.04·h into the crown so no hairline seam shows, with softly rounded
    // corners instead of a clipped-looking square box.
    drawRoundRect(
        color = accent,
        topLeft = Offset(center.x - halfW * 0.85f, center.y + h * 0.38f),
        size = Size(width * 0.85f, h * 0.24f),
        cornerRadius = CornerRadius(width * 0.03f, width * 0.03f),
    )
    drawCircle(color = gold, radius = width * 0.065f, center = Offset(center.x, center.y - h * 0.72f))
}

private fun DrawScope.drawQueenCoronetEmblem(
    center: Offset,
    width: Float,
    gold: Color,
    accent: Color,
) {
    val halfW = width / 2f
    val h = width * 0.50f
    val path = Path().apply {
        moveTo(center.x - halfW * 0.82f, center.y + h * 0.40f)
        lineTo(center.x - halfW * 0.90f, center.y - h * 0.28f)
        lineTo(center.x - halfW * 0.38f, center.y + h * 0.05f)
        lineTo(center.x, center.y - h * 0.65f)
        lineTo(center.x + halfW * 0.38f, center.y + h * 0.05f)
        lineTo(center.x + halfW * 0.90f, center.y - h * 0.28f)
        lineTo(center.x + halfW * 0.82f, center.y + h * 0.40f)
        close()
    }
    drawPath(path = path, color = gold)
    drawCircle(color = accent, radius = width * 0.075f, center = Offset(center.x, center.y - h * 0.05f))
}

private fun DrawScope.drawJackShieldEmblem(
    center: Offset,
    width: Float,
    gold: Color,
    accent: Color,
) {
    val halfW = width / 2f
    // Slimmer shield (halfH 0.52·w) with a thinner outline stroke (0.08·w):
    // the old 0.12·w stroke bled 0.06·w outside the shield on every side and
    // grazed the suit pip below the frame.
    val halfH = width * 0.52f
    val shield = Path().apply {
        moveTo(center.x - halfW, center.y - halfH)
        lineTo(center.x + halfW, center.y - halfH)
        lineTo(center.x + halfW, center.y + halfH * 0.12f)
        lineTo(center.x, center.y + halfH)
        lineTo(center.x - halfW, center.y + halfH * 0.12f)
        close()
    }
    drawPath(path = shield, color = accent.copy(alpha = 0.18f))
    drawPath(path = shield, color = gold, style = Stroke(width = width * 0.08f))
    drawCircle(color = gold, radius = width * 0.13f, center = Offset(center.x, center.y - halfH * 0.16f))
}

private fun DrawScope.drawSuitPathInk(suit: Suit, center: Offset, radius: Float, color: Color) {
    // Faint printed-ink offset under the pip so faces stop looking flat
    drawSuitPath(suit, center + Offset(0f, radius * 0.07f), radius, Color.Black.copy(alpha = 0.10f))
    drawSuitPath(suit, center, radius, color)
}

internal fun DrawScope.drawSuitPath(suit: Suit, center: Offset, radius: Float, color: Color) {
    val cx = center.x
    val cy = center.y
    val r = radius
    when (suit) {
        Suit.DIAMONDS -> {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.12f)
                lineTo(cx + r * 0.88f, cy)
                lineTo(cx, cy + r * 1.12f)
                lineTo(cx - r * 0.88f, cy)
                close()
            }
            drawPath(p, color)
        }
        Suit.HEARTS -> {
            val p = Path().apply {
                moveTo(cx, cy + r * 1.05f)
                cubicTo(cx - r * 1.1f, cy + r * 0.28f, cx - r * 1.05f, cy - r * 0.85f, cx - r * 0.38f, cy - r * 0.92f)
                cubicTo(cx - r * 0.12f, cy - r * 0.92f, cx, cy - r * 0.68f, cx, cy - r * 0.56f)
                cubicTo(cx, cy - r * 0.68f, cx + r * 0.12f, cy - r * 0.92f, cx + r * 0.38f, cy - r * 0.92f)
                cubicTo(cx + r * 1.05f, cy - r * 0.85f, cx + r * 1.1f, cy + r * 0.28f, cx, cy + r * 1.05f)
                close()
            }
            drawPath(p, color)
        }
        Suit.SPADES -> {
            val p = Path().apply {
                moveTo(cx, cy - r * 1.08f)
                cubicTo(cx - r * 0.5f, cy - r * 0.45f, cx - r * 1.02f, cy - r * 0.02f, cx - r * 0.98f, cy + r * 0.42f)
                cubicTo(cx - r * 0.92f, cy + r * 0.82f, cx - r * 0.42f, cy + r * 0.88f, cx - r * 0.08f, cy + r * 0.62f)
                lineTo(cx - r * 0.30f, cy + r * 1.08f)
                lineTo(cx + r * 0.30f, cy + r * 1.08f)
                lineTo(cx + r * 0.08f, cy + r * 0.62f)
                cubicTo(cx + r * 0.42f, cy + r * 0.88f, cx + r * 0.92f, cy + r * 0.82f, cx + r * 0.98f, cy + r * 0.42f)
                cubicTo(cx + r * 1.02f, cy - r * 0.02f, cx + r * 0.5f, cy - r * 0.45f, cx, cy - r * 1.08f)
                close()
            }
            drawPath(p, color)
        }
        Suit.CLUBS -> {
            drawCircle(color = color, radius = r * 0.44f, center = Offset(cx, cy - r * 0.46f))
            drawCircle(color = color, radius = r * 0.44f, center = Offset(cx - r * 0.48f, cy + r * 0.14f))
            drawCircle(color = color, radius = r * 0.44f, center = Offset(cx + r * 0.48f, cy + r * 0.14f))
            val stem = Path().apply {
                moveTo(cx, cy + r * 0.15f)
                lineTo(cx - r * 0.30f, cy + r * 1.06f)
                lineTo(cx + r * 0.30f, cy + r * 1.06f)
                close()
            }
            drawPath(stem, color)
        }
    }
}
