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
import com.barshon.dak.engine.TableTheme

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
    val SuitRed = Color(0xFFD91C1C)
    val SuitBlack = Color(0xFF141414)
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
 * Shared Table Theme palette — single source of truth for the table renderer,
 * the theme modal swatches, and the live preview card, so all three always agree.
 */
fun tableThemeFeltColors(theme: TableTheme): List<Color> = when (theme) {
    TableTheme.EMERALD -> listOf(DakColors.FeltCenter, DakColors.FeltMid, DakColors.FeltEdge)
    TableTheme.ROYAL_BLUE -> listOf(Color(0xFF1D4ED8), Color(0xFF1E3A8A), Color(0xFF0F172A))
    TableTheme.CLASSIC_MAROON -> listOf(Color(0xFF991B1B), Color(0xFF7F1D1D), Color(0xFF450A0A))
    TableTheme.GOLDEN_VIP -> listOf(Color(0xFFB45309), Color(0xFF78350F), Color(0xFF3B1706))
    TableTheme.ROYAL_CRIMSON_VELVET -> listOf(Color(0xFF6B0F1A), Color(0xFF4A0A12), Color(0xFF2E0409))
    TableTheme.MIDNIGHT_SAPPHIRE_VIP -> listOf(Color(0xFF0A2E5C), Color(0xFF071F3D), Color(0xFF041329))
    TableTheme.OBSIDIAN_GOLD -> listOf(Color(0xFF1C1F22), Color(0xFF121417), Color(0xFF0B0C0E))
    TableTheme.IMPERIAL_AMETHYST -> listOf(Color(0xFF3B1259), Color(0xFF280C40), Color(0xFF190629))
    TableTheme.EMERALD_GRANDMASTER -> listOf(Color(0xFF0D6B43), Color(0xFF084D30), Color(0xFF052E1C))
}

/** Metallic / wood rail gradient for the sculpted table rail, per theme. */
fun tableThemeRailColors(theme: TableTheme): List<Color> = when (theme) {
    TableTheme.EMERALD,
    TableTheme.ROYAL_BLUE,
    TableTheme.CLASSIC_MAROON -> listOf(DakColors.MahoganyMid, DakColors.MahoganyOuter, DakColors.MahoganyDark)
    TableTheme.GOLDEN_VIP -> listOf(Color(0xFF8A6D1B), Color(0xFF6B5312), Color(0xFF3D2E08))
    TableTheme.ROYAL_CRIMSON_VELVET -> listOf(Color(0xFFD4AF37), Color(0xFFB8860B), Color(0xFF8B6914))
    TableTheme.MIDNIGHT_SAPPHIRE_VIP -> listOf(Color(0xFFC0C0C8), Color(0xFF8A8F98), Color(0xFFD4AF37))
    TableTheme.OBSIDIAN_GOLD -> listOf(Color(0xFFE8C97A), Color(0xFFC9A227), Color(0xFF8A6D1B))
    TableTheme.IMPERIAL_AMETHYST -> listOf(Color(0xFFE0A899), Color(0xFFB76E79), Color(0xFF8C4A5A))
    TableTheme.EMERALD_GRANDMASTER -> listOf(Color(0xFF5A2E14), Color(0xFF3A1F0D), Color(0xFFB08D3C))
}

/** Gold / metallic trim + HUD accent colour for the theme. */
fun tableThemeTrimColor(theme: TableTheme): Color = when (theme) {
    TableTheme.GOLDEN_VIP -> DakColors.GoldBright
    TableTheme.ROYAL_CRIMSON_VELVET -> DakColors.GoldBright
    TableTheme.MIDNIGHT_SAPPHIRE_VIP -> Color(0xFFC0C0C8)
    TableTheme.OBSIDIAN_GOLD -> Color(0xFFE8C97A)
    TableTheme.IMPERIAL_AMETHYST -> Color(0xFFE0A899)
    TableTheme.EMERALD_GRANDMASTER -> Color(0xFFB08D3C)
    else -> DakColors.GoldWarm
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
