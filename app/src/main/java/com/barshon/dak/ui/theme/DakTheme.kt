package com.barshon.dak.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object DakColors {
    val BgDeepWood = Color(0xFF03120B)
    val FeltCenter = Color(0xFF146B43)
    val FeltMid = Color(0xFF0E5233)
    val FeltEdge = Color(0xFF0A3D26)
    val MahoganyOuter = Color(0xFF4A2511)
    val MahoganyMid = Color(0xFF6B371B)
    val MahoganyDark = Color(0xFF281207)
    val GoldBright = Color(0xFFFACC15)
    val GoldSoft = Color(0xFFFDE047)
    val GoldWarm = Color(0xFFD4AF37)
    val GoldDeep = Color(0xFFB45309)
    val PanelDark = Color(0xFF071710)
    val PanelDarkAlpha = Color(0xD9071710)
    val ScoreBlueHeader = Color(0xFF1D4ED8)
    val ScoreBlueSurface = Color(0xFF0F2B6B)
    val ScoreBlueDeep = Color(0xFF091B48)
    val CardIvory = Color(0xFFFDFDFB)
    val SuitRed = Color(0xFFDC2626)
    val SuitBlack = Color(0xFF111827)
    val CardBackBlueLight = Color(0xFF1E40AF)
    val CardBackBlueDark = Color(0xFF0F1E4A)
    val CardBackRedLight = Color(0xFF1D3B8B)
    val CardBackRedDark = Color(0xFF0A173B)
    val TimerGreen = Color(0xFF22C55E)
    val TimerAmber = Color(0xFFF59E0B)
    val TimerRed = Color(0xFFEF4444)
    val PositiveGreen = Color(0xFF4ADE80)
    val NegativeRed = Color(0xFFF87171)
}

/**
 * Tabular numeral text style (`tnum`) so scores, bids, trick chips, and timers never jitter horizontally.
 */
val DakTabularStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum",
)

val DakTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        letterSpacing = 6.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        letterSpacing = 0.5.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.sp,
        fontFeatureSettings = "tnum",
    ),
)

/**
 * Hardware-accelerated tactile press-scale micro-interaction (`0.95f`) using `graphicsLayer`.
 */
fun Modifier.dakPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.95f,
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dak_press_scale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

private val DakDarkColorScheme = darkColorScheme(
    primary = DakColors.GoldBright,
    onPrimary = Color(0xFF241302),
    secondary = DakColors.FeltCenter,
    onSecondary = Color.White,
    background = DakColors.BgDeepWood,
    onBackground = Color(0xFFF5F2E9),
    surface = DakColors.PanelDark,
    onSurface = Color(0xFFF5F2E9),
)

@Composable
fun DakTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DakDarkColorScheme,
        typography = DakTypography,
        content = content,
    )
}
