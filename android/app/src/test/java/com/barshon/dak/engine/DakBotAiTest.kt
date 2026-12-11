package com.barshon.dak.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bot card-play decisions must account for everything the previous players
 * have done: who is winning the current trick, the bot's seat position
 * (2nd/3rd/4th to act), voids deduced from earlier tricks, and which
 * honors/trumps are already gone.
 */
class DakBotAiTest {

    private fun card(suit: Suit, rank: Int) = Card("${suit.name}-$rank", suit, rank)

    private fun decide(
        seat: SeatId,
        hand: List<Card>,
        plays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        callingTeam: TeamId? = TeamId.X,
        bidAmount: Int? = 8,
        roundTricksWon: Map<TeamId, Int> = mapOf(TeamId.X to 3, TeamId.Y to 3),
        trickNumber: Int = 6,
    ): DakRulesAndAi.AiTrickDecision = DakBotAi.computeTrickDecision(
        seat = seat,
        hand = hand,
        currentTrickPlays = plays,
        leadSuit = leadSuit,
        trump = trump,
        callingTeam = callingTeam,
        trickNumber = trickNumber,
        memory = memory,
        bidAmount = bidAmount,
        bidderSeat = SeatId.SOUTH,
        roundTricksWon = roundTricksWon,
    )

    private fun playedCard(decision: DakRulesAndAi.AiTrickDecision): Card {
        assertTrue(decision is DakRulesAndAi.AiTrickDecision.PlayCard)
        return (decision as DakRulesAndAi.AiTrickDecision.PlayCard).card
    }

    private fun revealedTrump(suit: Suit) = TrumpState(
        isRevealed = true,
        suit = suit,
        hiddenBy = SeatId.SOUTH,
        currentTrickNumber = 6,
    )

    @Test
    fun fourthSeatWinsWithCheapestSufficientCard() {
        // Opponent (South) is winning with Q; bot (West) is last to act and
        // holds K, A and a low heart — win with the King, keep the Ace.
        val hand = listOf(
            card(Suit.HEARTS, 13), card(Suit.HEARTS, 14), card(Suit.HEARTS, 2),
            card(Suit.DIAMONDS, 3), card(Suit.DIAMONDS, 4),
            card(Suit.CLUBS, 5), card(Suit.CLUBS, 6),
        )
        val plays = listOf(
            TrickPlay(SeatId.SOUTH, card(Suit.HEARTS, 12)),
            TrickPlay(SeatId.EAST, card(Suit.HEARTS, 4)),
            TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 10)),
        )
        val chosen = playedCard(
            decide(SeatId.WEST, hand, plays, Suit.HEARTS, revealedTrump(Suit.CLUBS))
        )
        assertEquals(card(Suit.HEARTS, 13), chosen)
    }

    @Test
    fun doesNotOvertakePartnersMasterCard() {
        // Partner (North) led the Ace — a master. Bot (South) plays low and
        // keeps the King, even though an opponent is still to act.
        val hand = listOf(
            card(Suit.HEARTS, 13), card(Suit.HEARTS, 2),
            card(Suit.DIAMONDS, 3), card(Suit.DIAMONDS, 4),
            card(Suit.CLUBS, 5), card(Suit.CLUBS, 6), card(Suit.CLUBS, 7),
        )
        val plays = listOf(
            TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 14)),
            TrickPlay(SeatId.WEST, card(Suit.HEARTS, 4)),
        )
        val chosen = playedCard(
            decide(SeatId.SOUTH, hand, plays, Suit.HEARTS, revealedTrump(Suit.CLUBS))
        )
        assertEquals(card(Suit.HEARTS, 2), chosen)
    }

    @Test
    fun securesPartnersVulnerableWinnerWithMaster() {
        // Partner (North) is winning with Q, but the King is still unseen and
        // an opponent is still to act behind bot (South). Bot holds the Ace
        // (master) — secure the trick instead of ducking and losing it.
        val hand = listOf(
            card(Suit.HEARTS, 14), card(Suit.HEARTS, 2),
            card(Suit.DIAMONDS, 3), card(Suit.DIAMONDS, 4),
            card(Suit.CLUBS, 5), card(Suit.CLUBS, 6), card(Suit.CLUBS, 7),
        )
        val plays = listOf(
            TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 12)),
            TrickPlay(SeatId.WEST, card(Suit.HEARTS, 4)),
        )
        val chosen = playedCard(
            decide(SeatId.SOUTH, hand, plays, Suit.HEARTS, revealedTrump(Suit.CLUBS))
        )
        assertEquals(card(Suit.HEARTS, 14), chosen)
    }

    @Test
    fun trumpsInWithCheapestTrumpWhenOpponentsHoldHonorTrickAndBotIsVoid() {
        // Opponents hold the trick with the King of spades; bot (West, last
        // to act) is void in spades — ruff with the cheapest trump.
        val hand = listOf(
            card(Suit.HEARTS, 3), card(Suit.HEARTS, 9),
            card(Suit.DIAMONDS, 2), card(Suit.DIAMONDS, 3),
            card(Suit.CLUBS, 4), card(Suit.CLUBS, 5), card(Suit.CLUBS, 6),
        )
        val plays = listOf(
            TrickPlay(SeatId.SOUTH, card(Suit.SPADES, 13)),
            TrickPlay(SeatId.EAST, card(Suit.SPADES, 4)),
            TrickPlay(SeatId.NORTH, card(Suit.SPADES, 10)),
        )
        val chosen = playedCard(
            decide(SeatId.WEST, hand, plays, Suit.SPADES, revealedTrump(Suit.HEARTS))
        )
        assertEquals(card(Suit.HEARTS, 3), chosen)
    }

    @Test
    fun doesNotBurnHonorTrumpOnLowTrickWhilePartnerStillToAct() {
        // South led a low spade; bot (East) is void but its cheapest trump is
        // the Queen and partner (West) is still to act — discard instead.
        val hand = listOf(
            card(Suit.HEARTS, 12), card(Suit.HEARTS, 13),
            card(Suit.DIAMONDS, 2), card(Suit.DIAMONDS, 7),
            card(Suit.CLUBS, 3), card(Suit.CLUBS, 8), card(Suit.CLUBS, 9),
        )
        val plays = listOf(TrickPlay(SeatId.SOUTH, card(Suit.SPADES, 5)))
        val chosen = playedCard(
            decide(SeatId.EAST, hand, plays, Suit.SPADES, revealedTrump(Suit.HEARTS))
        )
        assertEquals(card(Suit.DIAMONDS, 2), chosen)
    }

    @Test
    fun doesNotRuffLowTrickWhenOpponentBehindIsKnownVoidAndCanOverRuff() {
        // North (behind bot) failed to follow spades in an earlier trick, so
        // North is known void and can over-ruff bot's small trump. The trick
        // is low — discard and keep the trump.
        val hand = listOf(
            card(Suit.HEARTS, 4), card(Suit.HEARTS, 8),
            card(Suit.DIAMONDS, 2), card(Suit.DIAMONDS, 7),
            card(Suit.CLUBS, 3), card(Suit.CLUBS, 8), card(Suit.CLUBS, 9),
        )
        val plays = listOf(TrickPlay(SeatId.SOUTH, card(Suit.SPADES, 6)))
        val memory = CardMemorySnapshot(
            voidSeatsBySuit = mapOf(Suit.SPADES to setOf(SeatId.NORTH)),
        )
        val chosen = playedCard(
            decide(SeatId.EAST, hand, plays, Suit.SPADES, revealedTrump(Suit.HEARTS), memory)
        )
        assertEquals(card(Suit.DIAMONDS, 2), chosen)
    }

    @Test
    fun doesNotRevealHiddenTrumpForCheapTrickWhilePartnerStillToAct() {
        // Trump (hearts) is still hidden; South led a low spade and partner
        // (West) may still win it — do not expose the trump suit yet.
        val hand = listOf(
            card(Suit.DIAMONDS, 2), card(Suit.HEARTS, 9), card(Suit.HEARTS, 11),
            card(Suit.DIAMONDS, 8), card(Suit.CLUBS, 3),
            card(Suit.CLUBS, 7), card(Suit.CLUBS, 10),
        )
        val plays = listOf(TrickPlay(SeatId.SOUTH, card(Suit.SPADES, 6)))
        val trump = TrumpState(
            hiddenCard = card(Suit.HEARTS, 2),
            hiddenBy = SeatId.WEST,
            isRevealed = false,
            suit = Suit.HEARTS,
            currentTrickNumber = 3,
        )
        val decision = decide(
            SeatId.EAST, hand, plays, Suit.SPADES, trump, trickNumber = 3,
        )
        assertTrue(decision is DakRulesAndAi.AiTrickDecision.PlayCard)
    }

    @Test
    fun revealsHiddenTrumpWhenHonorIsAtStake() {
        // South led the King of spades; bot (East) is void and holds trumps —
        // an honor is at stake, so reveal and cut.
        val hand = listOf(
            card(Suit.DIAMONDS, 2), card(Suit.HEARTS, 9), card(Suit.HEARTS, 11),
            card(Suit.DIAMONDS, 8), card(Suit.CLUBS, 3),
            card(Suit.CLUBS, 7), card(Suit.CLUBS, 10),
        )
        val plays = listOf(TrickPlay(SeatId.SOUTH, card(Suit.SPADES, 13)))
        val trump = TrumpState(
            hiddenCard = card(Suit.HEARTS, 2),
            hiddenBy = SeatId.WEST,
            isRevealed = false,
            suit = Suit.HEARTS,
            currentTrickNumber = 3,
        )
        val decision = decide(
            SeatId.EAST, hand, plays, Suit.SPADES, trump, trickNumber = 3,
        )
        assertTrue(decision is DakRulesAndAi.AiTrickDecision.ShowTrump)
    }

    @Test
    fun secondSeatFightsForTrickWhenEveryRemainingTrickDecidesContract() {
        // Bot team (Y) called 7 and needs all 7 remaining tricks. South led
        // the 10 of spades; bot (East, 2nd to act) normally ducks, but with
        // the contract on the line it takes the trick with the Queen.
        val hand = listOf(
            card(Suit.SPADES, 12), card(Suit.SPADES, 2),
            card(Suit.DIAMONDS, 3), card(Suit.DIAMONDS, 4),
            card(Suit.CLUBS, 5), card(Suit.CLUBS, 6), card(Suit.CLUBS, 7),
        )
        val plays = listOf(TrickPlay(SeatId.SOUTH, card(Suit.SPADES, 10)))
        val chosen = playedCard(
            decide(
                SeatId.EAST, hand, plays, Suit.SPADES, revealedTrump(Suit.HEARTS),
                callingTeam = TeamId.Y,
                bidAmount = 7,
                roundTricksWon = mapOf(TeamId.X to 6, TeamId.Y to 0),
            )
        )
        assertEquals(card(Suit.SPADES, 12), chosen)
    }

    @Test
    fun doesNotLeadAceIntoKnownOpponentVoid() {
        // East failed to follow spades earlier and trumps (hearts) are still
        // out — leading the spade Ace would just get it ruffed. Lead a club.
        val hand = listOf(
            card(Suit.SPADES, 14),
            card(Suit.DIAMONDS, 2), card(Suit.DIAMONDS, 3), card(Suit.DIAMONDS, 4),
            card(Suit.CLUBS, 5), card(Suit.CLUBS, 6), card(Suit.CLUBS, 7),
        )
        val memory = CardMemorySnapshot(
            voidSeatsBySuit = mapOf(Suit.SPADES to setOf(SeatId.EAST)),
        )
        val chosen = playedCard(
            decide(
                SeatId.SOUTH, hand, emptyList(), null, revealedTrump(Suit.HEARTS),
                memory, callingTeam = TeamId.Y,
            )
        )
        assertEquals(Suit.CLUBS, chosen.suit)
    }

    @Test
    fun endgameSolverRuffsToWinTheTrick() {
        // Two cards left, trump (hearts) revealed, complete played-card
        // memory: West is winning the trick with a small trump; bot (North,
        // last to act, void in diamonds) must ruff in with the 9 of hearts.
        val hand = listOf(card(Suit.HEARTS, 9), card(Suit.CLUBS, 2))
        val plays = listOf(
            TrickPlay(SeatId.EAST, card(Suit.DIAMONDS, 14)),
            TrickPlay(SeatId.SOUTH, card(Suit.DIAMONDS, 13)),
            TrickPlay(SeatId.WEST, card(Suit.HEARTS, 5)),
        )
        val unseen = listOf(
            card(Suit.CLUBS, 14), card(Suit.CLUBS, 13), card(Suit.CLUBS, 12),
        )
        val excluded = (hand + plays.map { it.card } + unseen)
            .map { it.suit to it.rank }.toSet()
        val memory = CardMemorySnapshot(
            playedRanksBySuit = Suit.entries.associateWith { suit ->
                (2..14).filter { rank -> (suit to rank) !in excluded }.toSet()
            },
        )
        val chosen = playedCard(
            decide(
                SeatId.NORTH, hand, plays, Suit.DIAMONDS, revealedTrump(Suit.HEARTS),
                memory, trickNumber = 12,
            )
        )
        assertEquals(card(Suit.HEARTS, 9), chosen)
    }
}
