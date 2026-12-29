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
    // Modern casino palette (v41, from the approved home mockup v2):
    // deep emerald felt, gold-foil accents, warm cream text, glass panels.
    val BgDeepWood = Color(0xFF02120B)
    val FeltCenter = Color(0xFF0E5139)
    val FeltMid = Color(0xFF093A29)
    val FeltEdge = Color(0xFF05261A)
    // Gold foil ramp + cream ink + glass, shared by Home/Admin-style panels.
    val GoldFoilLight = Color(0xFFFFF7D6)
    val GoldFoil = Color(0xFFE8C974)
    val GoldFoilMid = Color(0xFFD4AF37)
    val GoldFoilDeep = Color(0xFF8A6414)
    val CreamText = Color(0xFFF3EAD2)
    val CreamMuted = Color(0xFFD6C48C)
    val GlassFill = Color.White.copy(alpha = 0.10f)
    val GlassBorder = Color(0xFFE8C974).copy(alpha = 0.45f)
    val MahoganyOuter = Color(0xFF542A15)
    val MahoganyMid = Color(0xFF7A4020)
    val MahoganyDark = Color(0xFF2C1508)
    val GoldBright = Color(0xFFE8C974)
    val GoldSoft = Color(0xFFF3D98B)
    val GoldWarm = Color(0xFFD4AF37)
    val GoldDeep = Color(0xFF9A6B1F)
    val PanelDark = Color(0xFF05261A)
    val PanelDarkAlpha = Color(0xD905261A)
    val ScoreBlueHeader = Color(0xFF2A4E9E)
    val ScoreBlueSurface = Color(0xFF122A5E)
    val ScoreBlueDeep = Color(0xFF0B1C46)
    val CardIvory = Color(0xFFFAF5E9)
    // Suit colours stay the v20 spec values (deep crimson / near-black).
    val SuitRed = Color(0xFFD91C1C)
    val SuitBlack = Color(0xFF141414)
    val CardBackBlueLight = Color(0xFF27418C)
    val CardBackBlueDark = Color(0xFF101F4E)
    val CardBackRedLight = Color(0xFF2C4470)
    val CardBackRedDark = Color(0xFF0D1B42)
    val TimerGreen = Color(0xFF22C55E)
    val TimerAmber = Color(0xFFF59E0B)
    val TimerRed = Color(0xFFEF4444)
    val PositiveGreen = Color(0xFF4ADE80)
    val NegativeRed = Color(0xFFF87171)
    val OnGoldText = Color(0xFF261403)
    val MintMuted = Color(0xFFA8CCB9)
    val MintSoft = Color(0xFF9ED0B6)
    val DangerSoft = Color(0xFFFCA5A5)
    val MintCream = Color(0xFFE5F2EB)
    val PanelMid = Color(0xFF153426)
    val SageMuted = Color(0xFF9FB8AA)
    val DangerDeep = Color(0xFF7F1D1D)
    val InfoBlue = Color(0xFF60A5FA)
    val BgPanel = Color(0xFF061B12)
    val BgPanelDeep = Color(0xFF051B11)
    val SuccessSoft = Color(0xFF86EFAC)
    val BgInk = Color(0xFF051810)
    val AccentYellow = Color(0xFFFACC15)
    val PanelSage = Color(0xFF1A2E24)
    val BgFeltDeep = Color(0xFF061E13)
    val InfoBlueSoft = Color(0xFF93C5FD)
}

/**
 * Shared Table Theme palette — single source of truth for the table renderer,
 * the theme modal swatches, and the live preview card, so all three always agree.
 * Four stops per theme: the extra deep edge stop feeds the vignette so the felt
 * reads worn at the rim, not like a flat three-stop radial. Original themes use
 * the warmed hand-picked values; the five premium themes keep their spec colours.
 */
fun tableThemeFeltColors(theme: TableTheme): List<Color> = when (theme) {
    TableTheme.LIQUID_GLASS -> listOf(Color(0xFF0E5139), Color(0xFF093A29), Color(0xFF05261A), Color(0xFF02120B))
    TableTheme.CASINO_ROYALE -> listOf(Color(0xFF5C1220), Color(0xFF430B16), Color(0xFF2A060D), Color(0xFF1A0409))
    TableTheme.MINIMAL_LIGHT -> listOf(Color(0xFFEDF3E6), Color(0xFFE4EED8), Color(0xFFDFEAD2), Color(0xFFD2E0BE))
    TableTheme.NEON_NIGHT -> listOf(Color(0xFF101C52), Color(0xFF0B1440), Color(0xFF070D2E), Color(0xFF04071F))
    TableTheme.HERITAGE -> listOf(Color(0xFF256B43), Color(0xFF1C5636), Color(0xFF123A24), Color(0xFF0A2417))
    TableTheme.EMERALD -> listOf(DakColors.FeltCenter, DakColors.FeltMid, DakColors.FeltEdge, Color(0xFF082E1E))
    TableTheme.ROYAL_BLUE -> listOf(Color(0xFF274690), Color(0xFF1B3168), Color(0xFF101E42), Color(0xFF0A1328))
    TableTheme.CLASSIC_MAROON -> listOf(Color(0xFF8E2422), Color(0xFF6E1B1C), Color(0xFF3D0E0E), Color(0xFF2E0707))
    TableTheme.GOLDEN_VIP -> listOf(Color(0xFFA85A12), Color(0xFF6E3A0E), Color(0xFF341A05), Color(0xFF261203))
    TableTheme.ROYAL_CRIMSON_VELVET -> listOf(Color(0xFF6B0F1A), Color(0xFF4A0A12), Color(0xFF2E0409), Color(0xFF1E0206))
    TableTheme.MIDNIGHT_SAPPHIRE_VIP -> listOf(Color(0xFF0A2E5C), Color(0xFF071F3D), Color(0xFF041329), Color(0xFF020A18))
    TableTheme.OBSIDIAN_GOLD -> listOf(Color(0xFF1C1F22), Color(0xFF121417), Color(0xFF0B0C0E), Color(0xFF050606))
    TableTheme.IMPERIAL_AMETHYST -> listOf(Color(0xFF3B1259), Color(0xFF280C40), Color(0xFF190629), Color(0xFF0E0318))
    TableTheme.EMERALD_GRANDMASTER -> listOf(Color(0xFF0D6B43), Color(0xFF084D30), Color(0xFF052E1C), Color(0xFF031A10))
}

/** Metallic / wood rail gradient for the sculpted table rail, per theme. */
fun tableThemeRailColors(theme: TableTheme): List<Color> = when (theme) {
    TableTheme.LIQUID_GLASS -> listOf(Color(0xFF7A4020), Color(0xFF542A15), Color(0xFF2C1508))
    TableTheme.CASINO_ROYALE -> listOf(Color(0xFF191920), Color(0xFF101014), Color(0xFF060607))
    TableTheme.MINIMAL_LIGHT -> listOf(Color(0xFFC9BFA6), Color(0xFFB7A888), Color(0xFFA99B7C))
    TableTheme.NEON_NIGHT -> listOf(Color(0xFF0A1030), Color(0xFF070C26), Color(0xFF04061A))
    TableTheme.HERITAGE -> listOf(Color(0xFF6B0F1A), Color(0xFF560C15), Color(0xFF3E0810))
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
    TableTheme.LIQUID_GLASS -> DakColors.GoldBright
    TableTheme.CASINO_ROYALE -> Color(0xFFC9A227)
    TableTheme.MINIMAL_LIGHT -> Color(0xFF1C6E48)
    TableTheme.NEON_NIGHT -> Color(0xFF22D3EE)
    TableTheme.HERITAGE -> Color(0xFFD9A441)
    TableTheme.GOLDEN_VIP -> DakColors.GoldBright
    TableTheme.ROYAL_CRIMSON_VELVET -> DakColors.GoldBright
    TableTheme.MIDNIGHT_SAPPHIRE_VIP -> Color(0xFFC0C0C8)
    TableTheme.OBSIDIAN_GOLD -> Color(0xFFE8C97A)
    TableTheme.IMPERIAL_AMETHYST -> Color(0xFFE0A899)
    TableTheme.EMERALD_GRANDMASTER -> Color(0xFFB08D3C)
    else -> DakColors.GoldWarm
}

/**
 * Floating-panel colours per theme (v21): HUD pills, seat name pills, bid
 * panel, trump chip, home mode/daily cards. [fill] is the panel surface,
 * [border] its hairline, [ink] primary text/icons on it, [muted] secondary
 * text, [accent] the single emphasis colour (selected chip, active turn).
 * Liquid Glass uses a translucent white fill + bright hairline so the felt
 * grain shows through — the frosted-glass approximation without backdrop
 * blur. The nine pre-v21 themes keep the exact dark-panel look they had.
 */
data class ThemePanelColors(
    val fill: Color,
    val border: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    /** Text-safe "completed / positive" colour on [fill] (Daily card etc.). */
    val positive: Color = DakColors.PositiveGreen,
)

fun tableThemePanelColors(theme: TableTheme): ThemePanelColors = when (theme) {
    // Contrast (Batch 4): accent/muted are TEXT colours here, so they are
    // picked against the panel composited over the brightest felt stop.
    // Liquid Glass fill white@12% over #17603F ~= #337356: pale-gold accent
    // #FFE9A8 is 4.69:1 and white@88% muted is 4.78:1 (was ~2.9:1 / ~3.5:1).
    TableTheme.LIQUID_GLASS -> ThemePanelColors(
        // Modern casino glass: translucent fill, gold-foil hairline, cream ink.
        fill = Color.White.copy(alpha = 0.10f),
        border = Color(0xFFE8C974).copy(alpha = 0.45f),
        ink = Color(0xFFF3EAD2),
        // Pale gold, AA on glass-over-brightest-felt (muted 4.79:1, accent 5.16:1).
        muted = Color(0xFFE5D29A),
        accent = Color(0xFFF3D98B),
        positive = Color(0xFFBBF7D0),
    )
    TableTheme.CASINO_ROYALE -> ThemePanelColors(
        fill = Color.Black.copy(alpha = 0.62f),
        border = Color(0xFFC9A227).copy(alpha = 0.55f),
        ink = Color(0xFFF5EEDD),
        muted = Color(0xFFF5EEDD).copy(alpha = 0.78f),
        accent = Color(0xFFC9A227),
    )
    TableTheme.MINIMAL_LIGHT -> ThemePanelColors(
        fill = Color.White,
        border = Color(0xFFE2DCCB),
        ink = Color(0xFF1C1E24),
        muted = Color(0xFF565E50),
        accent = Color(0xFF14532D),
        positive = Color(0xFF166534),
    )
    TableTheme.NEON_NIGHT -> ThemePanelColors(
        fill = Color(0xFF0A1030).copy(alpha = 0.66f),
        border = Color(0xFF22D3EE).copy(alpha = 0.50f),
        ink = Color(0xFFEAF7FF),
        muted = Color(0xFFEAF7FF).copy(alpha = 0.78f),
        accent = Color(0xFF22D3EE),
    )
    // Heritage accent is deep brass #8A5A12 (5.06:1 on the ivory panel);
    // the bright #D9A441 stays only as decorative trim/border (1.93:1 as text).
    TableTheme.HERITAGE -> ThemePanelColors(
        fill = Color(0xFFFAF5E9).copy(alpha = 0.95f),
        border = Color(0xFF8A5A12).copy(alpha = 0.65f),
        ink = Color(0xFF2A1E0E),
        muted = Color(0xFF57462A),
        accent = Color(0xFF8A5A12),
        positive = Color(0xFF166534),
    )
    else -> ThemePanelColors(
        fill = DakColors.PanelDarkAlpha,
        border = DakColors.GoldWarm.copy(alpha = 0.65f),
        ink = Color.White,
        muted = Color.White.copy(alpha = 0.72f),
        accent = DakColors.GoldBright,
    )
}

/**
 * Tabular numeral text style (`tnum`) so scores, bids, trick chips, and timers never jitter horizontally.
 */
val DakTabularStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum",
)

/** Serif display face for the DAK wordmark and headings (modern casino). */
val DakSerifFont: FontFamily = FontFamily.Serif

val DakTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = DakSerifFont,
        fontWeight = FontWeight.Black,
        fontSize = 44.sp,
        letterSpacing = 6.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = DakSerifFont,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = 1.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = DakSerifFont,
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
        fontSize = 14.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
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
    onBackground = DakColors.CreamText,
    surface = DakColors.PanelDark,
    onSurface = DakColors.CreamText,
)

@Composable
fun DakTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DakDarkColorScheme,
        typography = DakTypography,
        content = content,
    )
}
