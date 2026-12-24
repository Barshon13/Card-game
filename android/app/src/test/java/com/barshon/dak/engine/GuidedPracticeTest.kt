package com.barshon.dak.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v41 guided practice: the scripted hand teaches the settled rules. */
class GuidedPracticeTest {

    @Test
    fun openingHandTeachesBidSevenWithSpadeTrump() {
        assertEquals(5, GuidedPractice.openingHand.size)
        assertTrue(GuidedPractice.isTeachingBid(7))
        assertFalse(GuidedPractice.isTeachingBid(8))
        assertFalse(GuidedPractice.isTeachingBid(null))
        val spades = GuidedPractice.openingHand.filter { it.suit == Suit.SPADES }
        assertEquals(4, spades.size)
        assertTrue(spades.any { it.rank == 14 })
        // Ideal hidden trump is the low spade, keeping honors in hand.
        val lowSpade = spades.minByOrNull { it.rank }!!
        assertTrue(GuidedPractice.isIdealHiddenTrump(lowSpade))
        assertTrue(GuidedPractice.isCorrectHiddenTrump(spades.first()))
        assertFalse(
            GuidedPractice.isCorrectHiddenTrump(
                GuidedPractice.openingHand.first { it.suit != Suit.SPADES }
            )
        )
    }

    @Test
    fun followSuitStepRequiresLedSuit() {
        assertTrue(GuidedPractice.followSuitHand.any { it.suit == Suit.HEARTS })
        assertTrue(
            GuidedPractice.isCorrectFollowSuit(
                GuidedPractice.followSuitHand.first { it.suit == Suit.HEARTS }
            )
        )
        assertFalse(
            GuidedPractice.isCorrectFollowSuit(
                GuidedPractice.followSuitHand.first { it.suit != Suit.HEARTS }
            )
        )
    }

    @Test
    fun showTrumpStepIsVoidInLeadAndMustPlayTrump() {
        assertTrue(GuidedPractice.isVoidInShowTrumpLead())
        assertEquals(Suit.DIAMONDS, GuidedPractice.showTrumpTable.first().card.suit)
        assertTrue(
            GuidedPractice.isCorrectTrumpPlay(
                GuidedPractice.showTrumpHand.first { it.suit == Suit.SPADES }
            )
        )
        assertFalse(
            GuidedPractice.isCorrectTrumpPlay(
                GuidedPractice.showTrumpHand.first { it.suit != Suit.SPADES }
            )
        )
    }

    @Test
    fun partnerSignalStepReadsHighLeadAsStrong() {
        assertEquals(SeatId.NORTH, GuidedPractice.partnerSignalLead.seat)
        assertEquals(
            DakBotAi.PartnerSignal.STRONG,
            GuidedPractice.signalForLead(GuidedPractice.partnerSignalLead.card),
        )
        assertTrue(GuidedPractice.isCorrectSignalReading(DakBotAi.PartnerSignal.STRONG))
        assertFalse(GuidedPractice.isCorrectSignalReading(DakBotAi.PartnerSignal.WEAK))
    }

    @Test
    fun stepsRunInTeachingOrderAndEndAtDone() {
        assertEquals(GuidedPracticeStep.WELCOME, GuidedPractice.steps.first())
        assertEquals(GuidedPracticeStep.DONE, GuidedPractice.steps.last())
        assertEquals(
            GuidedPracticeStep.BIDDING,
            GuidedPractice.nextStep(GuidedPracticeStep.WELCOME),
        )
        assertNull(GuidedPractice.nextStep(GuidedPracticeStep.DONE))
    }
}
