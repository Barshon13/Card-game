package com.barshon.dak.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DakPureEngineTest {
    private fun card(id: String, suit: Suit, rank: Int) = Card(id, suit, rank)

    private fun success(state: PureGameState, action: EngineAction): PureGameState =
        (DakPureEngine.reduce(state, action) as EngineResult.Success).newState

    private fun start(dealer: Int = 0, target: Int = 50): PureGameState =
        success(
            PureGameState(),
            EngineAction.StartRound(seed = 1234L, dealerSeat = dealer, targetScore = target),
        )

    private fun playedTrick() = listOf(
        PlayedCard(0, card("s-2", Suit.SPADES, 2)),
        PlayedCard(1, card("s-3", Suit.SPADES, 3)),
        PlayedCard(2, card("s-4", Suit.SPADES, 4)),
        PlayedCard(3, card("s-5", Suit.SPADES, 5)),
    )

    private fun finalTrickState(
        tricksWon: Pair<Int, Int>,
        scores: Pair<Int, Int> = 0 to 0,
        target: Int = 50,
    ) = PureGameState(
        phase = PureGamePhase.TRICK_COMPLETE,
        dealerSeat = 0,
        highestBidderSeat = 0,
        highestBid = 7,
        trumpSuit = Suit.HEARTS,
        trickNumber = 13,
        currentTrick = playedTrick(),
        trickWinnerSeat = 0,
        tricksWon = tricksWon,
        teamScores = scores,
        targetScore = target,
    )

    @Test
    fun deterministicShuffleRepeatsForSameSeed() {
        assertEquals(
            DeckEngine.createDeterministicUnbiasedDeck(19L),
            DeckEngine.createDeterministicUnbiasedDeck(19L),
        )
    }

    @Test
    fun shuffledDeckContainsAll52UniqueCards() {
        val deck = DeckEngine.createDeterministicUnbiasedDeck(19L)
        assertEquals(52, deck.size)
        assertEquals(52, deck.map { it.id }.toSet().size)
    }

    @Test
    fun dealOrderBeginsToTheRightOfDealer() {
        assertEquals(listOf(1, 2, 3, 0), PureGameState.dealOrderFromDealer(0))
        assertEquals(listOf(0, 1, 2, 3), PureGameState.dealOrderFromDealer(3))
    }

    @Test
    fun seatsMapToOpposingTeamsAndClockwiseOrder() {
        assertEquals(listOf(0, 1, 0, 1), (0..3).map { PureGameState.teamOfSeat(it) })
        assertEquals(0, PureGameState.nextCounterClockwiseSeat(3))
    }

    @Test
    fun emptyTrickHasNoWinner() {
        assertNull(DakPureEngine.evaluateTrickWinner(emptyList(), Suit.HEARTS))
    }

    @Test
    fun highestLeadSuitCardWinsWhenNoTrumpIsActive() {
        val winner = DakPureEngine.evaluateTrickWinner(playedTrick(), null)
        assertEquals(3, winner?.seat)
        assertEquals(5, winner?.card?.rank)
    }

    @Test
    fun offSuitCardCannotBeatLeadSuitWithoutTrump() {
        val trick = listOf(
            PlayedCard(0, card("s-a", Suit.SPADES, 14)),
            PlayedCard(1, card("h-a", Suit.HEARTS, 14)),
            PlayedCard(2, card("s-k", Suit.SPADES, 13)),
        )
        assertEquals(0, DakPureEngine.evaluateTrickWinner(trick, null)?.seat)
    }

    @Test
    fun activeTrumpBeatsHigherLeadSuit() {
        val trick = playedTrick().dropLast(1) + PlayedCard(3, card("h-2", Suit.HEARTS, 2))
        assertEquals(1, DakPureEngine.evaluateTrickWinner(trick, Suit.HEARTS)?.seat)
    }

    @Test
    fun highestTrumpWinsAmongTrumpCards() {
        val trick = listOf(
            PlayedCard(0, card("s-a", Suit.SPADES, 14)),
            PlayedCard(1, card("h-k", Suit.HEARTS, 13)),
            PlayedCard(2, card("h-a", Suit.HEARTS, 14)),
        )
        assertEquals(2, DakPureEngine.evaluateTrickWinner(trick, Suit.HEARTS)?.seat)
    }

    @Test
    fun leadingPlayerMayPlayAnyCardAndInvalidSeatHasNoMoves() {
        val hand = listOf(card("s-2", Suit.SPADES, 2), card("h-3", Suit.HEARTS, 3))
        val state = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(0 to hand),
            currentTurnSeat = 0,
        )
        assertEquals(hand, DakPureEngine.getLegalPlayableCards(state, 0))
        assertTrue(DakPureEngine.getLegalMoves(state, 4).isEmpty())
    }

    @Test
    fun legalMovesRequireFollowingLeadSuit() {
        val spade = card("s-2", Suit.SPADES, 2)
        val hand = listOf(spade, card("h-3", Suit.HEARTS, 3))
        val state = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(1 to hand),
            currentTurnSeat = 1,
            leadSuit = Suit.SPADES,
            currentTrick = listOf(PlayedCard(0, card("s-a", Suit.SPADES, 14))),
        )
        assertEquals(listOf(spade), DakPureEngine.getLegalPlayableCards(state, 1))
        val played = success(state, EngineAction.PlayCard(1, spade))
        assertEquals(2, played.currentTurnSeat)
        assertEquals(spade, played.currentTrick.last().card)
    }

    @Test
    fun playingOffSuitWhileHoldingLeadSuitIsRejected() {
        val offSuit = card("h-3", Suit.HEARTS, 3)
        val state = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(1 to listOf(card("s-2", Suit.SPADES, 2), offSuit)),
            currentTurnSeat = 1,
            leadSuit = Suit.SPADES,
        )
        assertTrue(DakPureEngine.reduce(state, EngineAction.PlayCard(1, offSuit)) is EngineResult.Rejected)
    }

    @Test
    fun bidderCannotPlayHiddenTrumpWhileVoidWithoutRevealing() {
        val trump = card("h-3", Suit.HEARTS, 3)
        val state = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(0 to listOf(trump, card("c-4", Suit.CLUBS, 4))),
            highestBidderSeat = 0,
            trumpSuit = Suit.HEARTS,
            currentTurnSeat = 0,
            leadSuit = Suit.SPADES,
        )
        assertFalse(DakPureEngine.getLegalPlayableCards(state, 0).any { it.id == trump.id })
    }

    @Test
    fun onlyCurrentPlayerVoidInLeadSuitCanRevealTrump() {
        val base = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(0 to listOf(card("s-2", Suit.SPADES, 2)), 1 to emptyList()),
            highestBidderSeat = 0,
            hiddenTrumpCard = card("h-a", Suit.HEARTS, 14),
            currentTurnSeat = 1,
            leadSuit = Suit.SPADES,
        )
        assertTrue(DakPureEngine.canRevealTrump(base, 1))
        assertFalse(DakPureEngine.canRevealTrump(base.copy(currentTurnSeat = 0), 0))
        assertFalse(DakPureEngine.canRevealTrump(base.copy(phase = PureGamePhase.BIDDING), 1))
    }

    @Test
    fun revealingTrumpReturnsHiddenCardToBidder() {
        val hidden = card("h-a", Suit.HEARTS, 14)
        val state = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(0 to emptyList(), 1 to listOf(card("c-3", Suit.CLUBS, 3))),
            highestBidderSeat = 0,
            hiddenTrumpCard = hidden,
            trumpSuit = Suit.HEARTS,
            currentTurnSeat = 1,
            trickNumber = 2,
            leadSuit = Suit.SPADES,
        )
        val updated = success(state, EngineAction.RevealTrump(1))
        assertTrue(updated.isTrumpRevealed)
        assertTrue(updated.hands[0].orEmpty().contains(hidden))
        assertEquals(1, updated.mustPlayTrumpSeat)
    }

    @Test
    fun revealTrumpLegalMovesRequireTrumpWhenAvailable() {
        val trump = card("h-3", Suit.HEARTS, 3)
        val other = card("c-4", Suit.CLUBS, 4)
        val state = PureGameState(
            phase = PureGamePhase.PLAYING,
            hands = mapOf(1 to listOf(trump, other)),
            currentTurnSeat = 1,
            leadSuit = Suit.SPADES,
            trumpSuit = Suit.HEARTS,
            isTrumpRevealed = true,
            mustPlayTrumpSeat = 1,
        )
        assertEquals(listOf(EngineAction.PlayCard(1, trump)), DakPureEngine.getLegalMoves(state, 1))
    }

    @Test
    fun startingRoundDealsFiveAndStartsWithSeatRightOfDealer() {
        val state = start(dealer = 0)
        assertEquals(PureGamePhase.BIDDING, state.phase)
        assertEquals(1, state.biddingTurnSeat)
        assertTrue((0..3).all { state.hands[it].orEmpty().size == 5 })
        assertEquals(32, state.deckQueue.size)
    }

    @Test
    fun invalidDealerSeatIsRejected() {
        assertTrue(
            DakPureEngine.reduce(PureGameState(), EngineAction.StartRound(1L, 4)) is EngineResult.Rejected,
        )
    }

    @Test
    fun biddingRejectsOutOfTurnAndOutOfRangeBids() {
        val state = start()
        assertTrue(DakPureEngine.reduce(state, EngineAction.PlaceBid(0, 7)) is EngineResult.Rejected)
        assertTrue(DakPureEngine.reduce(state, EngineAction.PlaceBid(1, 6)) is EngineResult.Rejected)
        assertTrue(DakPureEngine.reduce(state, EngineAction.PlaceBid(1, 14)) is EngineResult.Rejected)
    }

    @Test
    fun biddingOrderAndMinimumBidAdvanceCorrectly() {
        val first = start()
        val afterBid = success(first, EngineAction.PlaceBid(1, 8))
        assertEquals(2, afterBid.biddingTurnSeat)
        assertTrue(DakPureEngine.getLegalMoves(afterBid, 2).contains(EngineAction.PlaceBid(2, 9)))
        assertFalse(DakPureEngine.getLegalMoves(afterBid, 2).contains(EngineAction.PlaceBid(2, 8)))
    }

    @Test
    fun allPassAutomaticallyAssignsDealerSeven() {
        var state = start()
        state = success(state, EngineAction.PassBid(1))
        state = success(state, EngineAction.PassBid(2))
        state = success(state, EngineAction.PassBid(3))
        state = success(state, EngineAction.PassBid(0))
        assertEquals(PureGamePhase.SELECT_TRUMP, state.phase)
        assertEquals(7, state.highestBid)
        assertEquals(0, state.highestBidderSeat)
        assertTrue(state.bidsBySeat[0]?.isForcedSeven == true)
    }

    @Test
    fun forcedDealerSevenDoesNotOfferPass() {
        var state = start()
        state = success(state, EngineAction.PassBid(1))
        state = success(state, EngineAction.PassBid(2))
        state = success(state, EngineAction.PassBid(3))
        assertTrue(DakPureEngine.isDealerForcedSeven(state, 0))
        assertFalse(DakPureEngine.getLegalMoves(state, 0).any { it is EngineAction.PassBid })
    }

    @Test
    fun selectingTrumpCompletesRemainingDealAndStartsPlay() {
        val bidding = success(start(), EngineAction.PlaceBid(1, 7))
            .let { success(it, EngineAction.PassBid(2)) }
            .let { success(it, EngineAction.PassBid(3)) }
            .let { success(it, EngineAction.PassBid(0)) }
        val chosen = bidding.hands[1]!!.first()
        val state = success(
            bidding,
            EngineAction.SelectTrump(1, chosen.suit, chosen.id),
        )
        assertEquals(PureGamePhase.PLAYING, state.phase)
        assertEquals(chosen.suit, state.trumpSuit)
        assertEquals(1, state.currentTurnSeat)
        assertEquals(0, state.deckQueue.size)
        assertEquals(12, state.hands[1]!!.size)
        assertTrue((0..3).filter { it != 1 }.all { state.hands[it]!!.size == 13 })
    }

    @Test
    fun scoringAppliesBidVsFiveOutcomesAndMatchTarget() {
        val failedBid = success(finalTrickState(6 to 7), EngineAction.CollectTrick)
        assertEquals(-7 to 5, failedBid.teamScores)

        val successfulBid = success(finalTrickState(7 to 4), EngineAction.CollectTrick)
        assertEquals(7 to -5, successfulBid.teamScores)

        val bothSucceeded = success(finalTrickState(7 to 6), EngineAction.CollectTrick)
        assertEquals(7 to 5, bothSucceeded.teamScores)

        val matchEnded = success(finalTrickState(7 to 6, 8 to 0, target = 15), EngineAction.CollectTrick)
        assertEquals(PureGamePhase.MATCH_OVER, matchEnded.phase)
        assertEquals(0, matchEnded.winnerTeam)

        val tiedAtTarget = success(finalTrickState(7 to 6, 8 to 10, target = 15), EngineAction.CollectTrick)
        assertEquals(PureGamePhase.ROUND_OVER, tiedAtTarget.phase)
        assertNull(tiedAtTarget.winnerTeam)
    }

    @Test
    fun replayReconstructsTheSameStateFromRecordedActions() {
        val startAction = EngineAction.StartRound(seed = 77L, dealerSeat = 0)
        val initial = success(PureGameState(), startAction)
        val bidderCard = initial.hands[1]!!.first()
        val actions = listOf(
            startAction,
            EngineAction.PlaceBid(1, 7),
            EngineAction.PassBid(2),
            EngineAction.PassBid(3),
            EngineAction.PassBid(0),
            EngineAction.SelectTrump(1, bidderCard.suit, bidderCard.id),
        )
        val replayed = DakPureEngine.replay(actions = actions) as EngineResult.Success
        var reduced = PureGameState()
        actions.forEach { reduced = success(reduced, it) }
        assertEquals(reduced, replayed.newState)
        assertNotNull(replayed.domainEvents)
    }
}
