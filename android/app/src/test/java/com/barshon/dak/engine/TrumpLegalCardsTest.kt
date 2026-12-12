package com.barshon.dak.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Barshon 2026-12-12: "player trump show krleu ami dite parci na" — after
 * Show Trump, a void player must be able to play trump. The old rule 4b
 * blocked the revealer's partner on the same trick; it is removed.
 * Screenshot scenario: trump 2♦, trick 8♥ 8♠ 9♥, hand 7♠ 2♦ 5♣ 4♣.
 */
class TrumpLegalCardsTest {
    private val hand = listOf(
        Card("spades-7", Suit.SPADES, 7),
        Card("diamonds-2", Suit.DIAMONDS, 2),
        Card("clubs-5", Suit.CLUBS, 5),
        Card("clubs-4", Suit.CLUBS, 4),
    )

    private fun legal(
        seat: Int,
        revealedBy: Int?,
        revealedOnTrick: Int?,
        currentTrick: Int,
        isRevealed: Boolean = true,
        bidder: Int? = null,
        mustPlay: Int? = null,
    ) = DakPureEngine.computeLegalPlayableCardsForHand(
        hand = hand,
        seat = seat,
        leadSuit = Suit.HEARTS,
        trumpSuit = Suit.DIAMONDS,
        isTrumpRevealed = isRevealed,
        highestBidderSeat = bidder,
        trumpRevealedBySeat = revealedBy,
        trumpRevealedOnTrick = revealedOnTrick,
        mustPlayTrumpSeat = mustPlay,
        currentTrickNumber = currentTrick,
    )

    @Test
    fun `partner reveals trump this trick - void player can trump`() {
        // Seat 0 (South), partner seat 2 (North) revealed on trick 5.
        val legal = legal(seat = 0, revealedBy = 2, revealedOnTrick = 5, currentTrick = 5)
        assertTrue(legal.any { it.id == "diamonds-2" })
    }

    @Test
    fun `trump revealed on earlier trick - void player can trump later`() {
        val legal = legal(seat = 0, revealedBy = 2, revealedOnTrick = 3, currentTrick = 5)
        assertTrue(legal.any { it.id == "diamonds-2" })
    }

    @Test
    fun `opponent reveals trump this trick - void player can trump`() {
        val legal = legal(seat = 0, revealedBy = 1, revealedOnTrick = 5, currentTrick = 5)
        assertTrue(legal.any { it.id == "diamonds-2" })
    }

    @Test
    fun `bidder still cannot play hidden trump before reveal`() {
        val legal = legal(
            seat = 0, revealedBy = null, revealedOnTrick = null,
            currentTrick = 5, isRevealed = false, bidder = 0,
        )
        assertFalse(legal.any { it.id == "diamonds-2" })
    }

    @Test
    fun `must follow lead suit when holding it`() {
        val withHeart = hand + Card("hearts-3", Suit.HEARTS, 3)
        val legal = DakPureEngine.computeLegalPlayableCardsForHand(
            hand = withHeart, seat = 0, leadSuit = Suit.HEARTS,
            trumpSuit = Suit.DIAMONDS, isTrumpRevealed = true,
            trumpRevealedBySeat = 2, trumpRevealedOnTrick = 5,
            currentTrickNumber = 5,
        )
        assertTrue(legal.all { it.suit == Suit.HEARTS })
    }
}
