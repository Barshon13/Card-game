package com.barshon.dak.ui.theme

import androidx.compose.ui.graphics.Color
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TableTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Batch 4 guards: theme panel text contrast (WCAG AA for small text) and
 * Bengali string/digit completeness for the surfaces routed through
 * [DakStrings] (HUD, scoreboard, result, theme modal, profile, toasts).
 */
class DakUiStringsContrastTest {

    private fun luminance(c: Color): Double {
        fun channel(v: Float): Double {
            val x = v.toDouble()
            return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    /** Alpha-composite [fg] over opaque [bg], as the renderer would. */
    private fun over(fg: Color, bg: Color): Color = Color(
        red = fg.red * fg.alpha + bg.red * (1f - fg.alpha),
        green = fg.green * fg.alpha + bg.green * (1f - fg.alpha),
        blue = fg.blue * fg.alpha + bg.blue * (1f - fg.alpha),
        alpha = 1f,
    )

    @Test
    fun `panel text meets AA contrast on every theme`() {
        for (theme in TableTheme.entries) {
            val panel = tableThemePanelColors(theme)
            // Worst case: panel composited over the theme's brightest felt stop.
            val brightestFelt = tableThemeFeltColors(theme).maxByOrNull { luminance(it) }!!
            val surface = over(panel.fill, brightestFelt)
            for ((name, color) in listOf(
                "ink" to panel.ink,
                "muted" to panel.muted,
                "accent" to panel.accent,
                "positive" to panel.positive,
            )) {
                val ratio = contrast(over(color, surface), surface)
                assertTrue(
                    "$theme $name contrast $ratio < 4.5",
                    ratio >= 4.5,
                )
            }
        }
    }

    @Test
    fun `bengali digits convert and english stays latin`() {
        assertEquals("১২৩৪৫৬৭৮৯০", BengaliDakStrings.num("1234567890"))
        assertEquals("ডাক ৭", BengaliDakStrings.bidAmountLabel(7))
        assertEquals("123", EnglishDakStrings.num(123))
        assertEquals("-৫", BengaliDakStrings.num(-5))
    }

    @Test
    fun `bengali surfaces are translated not english fallbacks`() {
        val bn = BengaliDakStrings
        val en = EnglishDakStrings
        val pairs = listOf(
            bn.yourBid to en.yourBid,
            bn.passLabel to en.passLabel,
            bn.yourTurn to en.yourTurn,
            bn.trumpLabel to en.trumpLabel,
            bn.selectTrumpLabel to en.selectTrumpLabel,
            bn.roundCol to en.roundCol,
            bn.totalLabel to en.totalLabel,
            bn.waitingForHost to en.waitingForHost,
            bn.careerStats to en.careerStats,
            bn.favoritePartnerLabel to en.favoritePartnerLabel,
            bn.displayNameLabel to en.displayNameLabel,
            bn.tableThemesPlain to en.tableThemesPlain,
            bn.themeHintNoAds to en.themeHintNoAds,
            bn.selectedExpiredLabel to en.selectedExpiredLabel,
            bn.rulesTitle to en.rulesTitle,
            bn.victoryLabel to en.victoryLabel,
            bn.defeatLabel to en.defeatLabel,
            bn.backToHomeFull to en.backToHomeFull,
            bn.adUnavailable to en.adUnavailable,
            bn.adClosedNoUnlock to en.adClosedNoUnlock,
            bn.updateAvailable to en.updateAvailable,
            bn.faceDownCard to en.faceDownCard,
        )
        for ((b, e) in pairs) {
            assertTrue("BN string still English: $b", b != e && b.isNotBlank())
        }
        assertTrue(bn.rulesBody.contains("তুরুপ"))
        // Only Liquid Glass is the default; Classic Emerald is merely free.
        assertTrue(bn.defaultThemeLabel != bn.freeThemeLabel)
    }

    @Test
    fun `card talkback label names rank suit and state`() {
        val ace = Card(id = "AS", suit = Suit.SPADES, rank = 14)
        assertEquals(
            "Ace of Spades, playable, selected",
            EnglishDakStrings.cardDescription(ace, playable = true, selected = true),
        )
        val bn = BengaliDakStrings.cardDescription(ace, playable = false)
        assertTrue(bn.contains("টেক্কা"))
        assertTrue(bn.contains(BengaliDakStrings.notPlayableLabel))
    }
}
