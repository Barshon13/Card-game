package com.barshon.dak.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v41 partner signalling: early high lead = strong suit, early low lead =
 * weak / trump saved. Bots both send and read these signals using only
 * public plays — never a partner's hidden hand.
 */
class DakBotSignallingTest {

    private fun card(suit: Suit, rank: Int) = Card("${suit.name}-$rank", suit, rank)

    private fun revealedTrump(suit: Suit) = TrumpState(
        isRevealed = true,
        suit = suit,
        hiddenBy = SeatId.SOUTH,
        currentTrickNumber = 6,
    )

    private fun leadCard(
        hand: List<Card>,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        trickNumber: Int = 6,
    ): Card {
        val decision = DakBotAi.computeTrickDecision(
            seat = SeatId.SOUTH,
            hand = hand,
            currentTrickPlays = emptyList(),
            leadSuit = null,
            trump = revealedTrump(Suit.SPADES),
            callingTeam = TeamId.X,
            trickNumber = trickNumber,
            memory = memory,
            bidAmount = 8,
            bidderSeat = SeatId.SOUTH,
            roundTricksWon = mapOf(TeamId.X to 2, TeamId.Y to 2),
        )
        assertTrue(decision is DakRulesAndAi.AiTrickDecision.PlayCard)
        return (decision as DakRulesAndAi.AiTrickDecision.PlayCard).card
    }

    private fun memoryWithPartnerLead(lead: Card): CardMemorySnapshot {
        // Trick 1: partner (North) leads, everyone else follows low.
        val plays = listOf(
            SeatId.NORTH to lead,
            SeatId.WEST to card(lead.suit, 2),
            SeatId.SOUTH to card(lead.suit, 3),
            SeatId.EAST to card(lead.suit, 4),
        )
        return CardMemorySnapshot(
            playedRanksBySuit = Suit.entries.associateWith { suit ->
                plays.filter { it.second.suit == suit }.map { it.second.rank }.toSet()
            },
            seatLedSuits = mapOf(SeatId.NORTH to setOf(lead.suit)),
            orderedPlays = plays,
        )
    }

    @Test
    fun signalFromLeadReadsHighStrongLowWeakMidNone() {
        assertEquals(DakBotAi.PartnerSignal.STRONG, DakBotAi.signalFromLead(card(Suit.CLUBS, 13)))
        assertEquals(DakBotAi.PartnerSignal.STRONG, DakBotAi.signalFromLead(card(Suit.CLUBS, 11)))
        assertEquals(DakBotAi.PartnerSignal.WEAK, DakBotAi.signalFromLead(card(Suit.CLUBS, 7)))
        assertEquals(DakBotAi.PartnerSignal.WEAK, DakBotAi.signalFromLead(card(Suit.CLUBS, 3)))
        assertNull(DakBotAi.signalFromLead(card(Suit.CLUBS, 9)))
    }

    @Test
    fun partnerSignalsUsesFirstEarlyLeadOnly() {
        val plays = mutableListOf<Pair<SeatId, Card>>()
        // Trick 1 partner leads K♣ (strong), trick 2 partner leads 3♣.
        plays += SeatId.NORTH to card(Suit.CLUBS, 13)
        plays += SeatId.WEST to card(Suit.CLUBS, 2)
        plays += SeatId.SOUTH to card(Suit.CLUBS, 5)
        plays += SeatId.EAST to card(Suit.CLUBS, 6)
        plays += SeatId.NORTH to card(Suit.CLUBS, 3)
        plays += SeatId.WEST to card(Suit.CLUBS, 4)
        plays += SeatId.SOUTH to card(Suit.CLUBS, 7)
        plays += SeatId.EAST to card(Suit.CLUBS, 8)
        val memory = CardMemorySnapshot(orderedPlays = plays)
        assertEquals(
            DakBotAi.PartnerSignal.STRONG,
            DakBotAi.partnerSignals(memory, SeatId.NORTH)[Suit.CLUBS],
        )
        // Opponent leads are not partner signals.
        assertTrue(DakBotAi.partnerSignals(memory, SeatId.EAST).isEmpty())
    }

    @Test
    fun botReturnsSuitPartnerSignalledStrong() {
        val hand = listOf(
            card(Suit.CLUBS, 8), card(Suit.CLUBS, 4),
            card(Suit.DIAMONDS, 9), card(Suit.DIAMONDS, 6), card(Suit.DIAMONDS, 3),
            card(Suit.HEARTS, 5),
        )
        val chosen = leadCard(hand, memoryWithPartnerLead(card(Suit.CLUBS, 13)))
        assertEquals(Suit.CLUBS, chosen.suit)
    }

    @Test
    fun easyBotIgnoresPartnerStrongSignal() {
        // Same position as botReturnsSuitPartnerSignalledStrong: HARD
        // returns partner's clubs, EASY (memory stripped to played
        // ranks, no signals) just leads its longest suit, diamonds.
        val hand = listOf(
            card(Suit.CLUBS, 8), card(Suit.CLUBS, 4),
            card(Suit.DIAMONDS, 9), card(Suit.DIAMONDS, 6), card(Suit.DIAMONDS, 3),
            card(Suit.HEARTS, 5),
        )
        val memory = memoryWithPartnerLead(card(Suit.CLUBS, 13))
        assertEquals(Suit.CLUBS, leadCard(hand, memory).suit)
        val easyDecision = DakBotAi.computeTrickDecision(
            seat = SeatId.SOUTH,
            hand = hand,
            currentTrickPlays = emptyList(),
            leadSuit = null,
            trump = revealedTrump(Suit.SPADES),
            callingTeam = TeamId.X,
            trickNumber = 6,
            memory = memory,
            bidAmount = 8,
            bidderSeat = SeatId.SOUTH,
            roundTricksWon = mapOf(TeamId.X to 2, TeamId.Y to 2),
            difficulty = BotDifficulty.EASY,
        )
        assertTrue(easyDecision is DakRulesAndAi.AiTrickDecision.PlayCard)
        assertEquals(
            Suit.DIAMONDS,
            (easyDecision as DakRulesAndAi.AiTrickDecision.PlayCard).card.suit,
        )
    }

    @Test
    fun botAvoidsReturningSuitPartnerSignalledWeak() {
        val hand = listOf(
            card(Suit.CLUBS, 9), card(Suit.CLUBS, 6), card(Suit.CLUBS, 4),
            card(Suit.DIAMONDS, 8), card(Suit.DIAMONDS, 5), card(Suit.DIAMONDS, 3),
        )
        // Partner's 3♣ is not in hand/memory clash: memory plays use
        // 3♣ as the lead, so swap the follow cards via a custom memory.
        val memory = CardMemorySnapshot(
            playedRanksBySuit = mapOf(Suit.CLUBS to setOf(3, 2, 7, 10)),
            seatLedSuits = mapOf(SeatId.NORTH to setOf(Suit.CLUBS)),
            orderedPlays = listOf(
                SeatId.NORTH to card(Suit.CLUBS, 3),
                SeatId.WEST to card(Suit.CLUBS, 2),
                SeatId.SOUTH to card(Suit.CLUBS, 7),
                SeatId.EAST to card(Suit.CLUBS, 10),
            ),
        )
        val chosen = leadCard(hand, memory)
        assertEquals(Suit.DIAMONDS, chosen.suit)
    }

    @Test
    fun botSendsStrongSignalWithEarlyHighLeadFromStrongSuit() {
        val hand = listOf(
            card(Suit.CLUBS, 13), card(Suit.CLUBS, 10),
            card(Suit.CLUBS, 4), card(Suit.CLUBS, 2),
            card(Suit.DIAMONDS, 5), card(Suit.HEARTS, 6),
        )
        val chosen = leadCard(hand, trickNumber = 2)
        assertEquals(card(Suit.CLUBS, 13), chosen)
        assertEquals(DakBotAi.PartnerSignal.STRONG, DakBotAi.signalFromLead(chosen))
    }

    @Test
    fun botSendsWeakSignalWithEarlyLowLeadFromWeakSuit() {
        val hand = listOf(
            card(Suit.CLUBS, 9), card(Suit.CLUBS, 6), card(Suit.CLUBS, 3),
            card(Suit.DIAMONDS, 8), card(Suit.HEARTS, 7), card(Suit.DIAMONDS, 4),
        )
        val chosen = leadCard(hand, trickNumber = 2)
        assertEquals(Suit.CLUBS, chosen.suit)
        assertEquals(DakBotAi.PartnerSignal.WEAK, DakBotAi.signalFromLead(chosen))
    }

    @Test
    fun botTrustsPartnerStrongSignalAndDucksSecondSeat() {
        // Partner signalled strong hearts (K♥ lead trick 1) and acts last;
        // opponent West is winning with Q♥. Bot holds the master A♥:
        // a master is never ducked on a stale signal (K already spent).
        val memory = CardMemorySnapshot(
            playedRanksBySuit = mapOf(Suit.HEARTS to setOf(13, 2, 3, 4)),
            seatLedSuits = mapOf(SeatId.NORTH to setOf(Suit.HEARTS)),
            orderedPlays = listOf(
                SeatId.NORTH to card(Suit.HEARTS, 13),
                SeatId.WEST to card(Suit.HEARTS, 2),
                SeatId.SOUTH to card(Suit.HEARTS, 3),
                SeatId.EAST to card(Suit.HEARTS, 4),
            ),
        )
        val hand = listOf(
            card(Suit.HEARTS, 14), card(Suit.HEARTS, 5),
            card(Suit.DIAMONDS, 8), card(Suit.DIAMONDS, 6),
            card(Suit.CLUBS, 9),
        )
        val decision = DakBotAi.computeTrickDecision(
            seat = SeatId.SOUTH,
            hand = hand,
            currentTrickPlays = listOf(TrickPlay(SeatId.WEST, card(Suit.HEARTS, 12))),
            leadSuit = Suit.HEARTS,
            trump = revealedTrump(Suit.SPADES),
            callingTeam = TeamId.X,
            trickNumber = 3,
            memory = memory,
            bidAmount = 8,
            bidderSeat = SeatId.SOUTH,
            roundTricksWon = mapOf(TeamId.X to 1, TeamId.Y to 1),
        )
        assertTrue(decision is DakRulesAndAi.AiTrickDecision.PlayCard)
        assertEquals(
            card(Suit.HEARTS, 14),
            (decision as DakRulesAndAi.AiTrickDecision.PlayCard).card,
        )
    }

    @Test
    fun botDoesNotWasteJackTenDoubletonAsStrongSignal() {
        val hand = listOf(
            card(Suit.CLUBS, 11), card(Suit.CLUBS, 10),
            card(Suit.DIAMONDS, 9), card(Suit.DIAMONDS, 6), card(Suit.DIAMONDS, 3),
            card(Suit.HEARTS, 5),
        )
        val chosen = leadCard(hand, trickNumber = 2)
        assertTrue(chosen != card(Suit.CLUBS, 11))
    }

    @Test
    fun partnerRaiseAtSafeLevelAndLastSeatOpensSeven() {
        // Safe hand: partner holds 7, raise to 8 with support.
        val strong = listOf(
            card(Suit.SPADES, 14), card(Suit.SPADES, 13), card(Suit.SPADES, 12),
            card(Suit.HEARTS, 14), card(Suit.CLUBS, 13),
        )
        val raise = DakBotAi.computeBidDecision(
            hand = strong, highestBid = 7, mustAutoSeven = false,
            mySeat = SeatId.SOUTH, highestBidderSeat = SeatId.NORTH, bidTurnIndex = 2,
        )
        assertEquals(BidActionType.BID, raise.action)
        assertTrue((raise.amount ?: 0) in 8..10)
        val opening = DakBotAi.computeBidDecision(
            hand = strong, highestBid = null, mustAutoSeven = false,
            mySeat = SeatId.SOUTH, bidTurnIndex = 3,
        )
        assertEquals(7, opening.amount)
    }
}
