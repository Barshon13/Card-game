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

    private fun startWithSeed(seed: Long, dealer: Int = 0): PureGameState =
        success(
            PureGameState(),
            EngineAction.StartRound(seed = seed, dealerSeat = dealer, targetScore = 50),
        )

    /** Drives a round through bidding (first bidder 7, rest pass) and trump selection. */
    private fun dealFullHands(seed: Long, dealer: Int): Triple<PureGameState, Int, Suit> {
        var state = startWithSeed(seed, dealer)
        val bidder = (dealer + 1) and 3
        state = success(state, EngineAction.PlaceBid(bidder, 7))
        state = success(state, EngineAction.PassBid((bidder + 1) and 3))
        state = success(state, EngineAction.PassBid((bidder + 2) and 3))
        state = success(state, EngineAction.PassBid((bidder + 3) and 3))
        val chosen = state.hands[bidder]!!.first()
        state = success(state, EngineAction.SelectTrump(bidder, chosen.suit, chosen.id))
        return Triple(state, bidder, chosen.suit)
    }

    @Test
    fun selectTrumpRejectsCorruptDealInsteadOfDealingDuplicates() {
        // H4: escrow-loss states (reconstructed ~47-card deck, short or
        // duplicate hands) must never deal waves 2/3.
        var state = start()
        val bidder = 1
        state = success(state, EngineAction.PlaceBid(bidder, 7))
        state = success(state, EngineAction.PassBid(2))
        state = success(state, EngineAction.PassBid(3))
        state = success(state, EngineAction.PassBid(0))
        assertEquals(32, state.deckQueue.size)
        val chosen = state.hands[bidder]!!.first()
        val action = EngineAction.SelectTrump(bidder, chosen.suit, chosen.id)

        val oversizedDeck = state.copy(
            deckQueue = state.deckQueue + state.hands.values.flatten().take(15),
        )
        assertTrue(DakPureEngine.reduce(oversizedDeck, action) is EngineResult.Rejected)

        val shortDeck = state.copy(deckQueue = state.deckQueue.drop(1))
        assertTrue(DakPureEngine.reduce(shortDeck, action) is EngineResult.Rejected)

        val shortHand = state.copy(
            hands = state.hands + (2 to state.hands[2]!!.drop(1)),
        )
        assertTrue(DakPureEngine.reduce(shortHand, action) is EngineResult.Rejected)

        val duplicate = state.copy(
            deckQueue = state.deckQueue.drop(1) + chosen,
        )
        assertTrue(DakPureEngine.reduce(duplicate, action) is EngineResult.Rejected)

        // The intact deal still selects trump and deals 13/12+hidden.
        val dealt = success(state, action)
        assertEquals(0, dealt.deckQueue.size)
        assertEquals(12, dealt.hands[bidder]!!.size)
    }

    /** Final 13-card hands: the bidder's 12 dealt cards + the hidden trump card. */
    private fun fullThirteenHands(state: PureGameState, bidder: Int): Map<Int, List<Card>> =
        (0..3).associateWith { seat ->
            val base = state.hands[seat].orEmpty()
            if (seat == bidder) base + state.hiddenTrumpCard!! else base
        }

    private fun hcp(hand: List<Card>): Int =
        hand.sumOf { card ->
            val points: Int = when (card.rank) {
                14 -> 4
                13 -> 3
                12 -> 2
                11 -> 1
                else -> 0
            }
            points
        }

    private fun botBid(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean = false,
    ) = DakBotAi.computeBidDecision(hand, highestBid, mustAutoSeven)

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
        assertEquals(3, DakPureEngine.evaluateTrickWinner(trick, Suit.HEARTS)?.seat)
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
        assertEquals(2, state.currentTurnSeat)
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

    // ---- TASK 2c: two-stage fair deal ----

    @Test
    fun firstFiveDealGivesEverySeatAnHonorAndNeverThreeAces() {
        for (seed in 1L..40L) {
            val state = startWithSeed(seed, (seed % 4).toInt())
            for (seat in 0..3) {
                val hand = state.hands[seat].orEmpty()
                assertEquals(5, hand.size)
                assertTrue(
                    "seed $seed seat $seat has no honor/point card in first 5",
                    hand.any { it.rank >= 10 },
                )
                assertTrue(
                    "seed $seed seat $seat has 3+ Aces in first 5",
                    hand.count { it.rank == 14 } < 3,
                )
            }
            assertEquals(32, state.deckQueue.size)
        }
    }

    @Test
    fun fairFirstFiveDealFindsAValidDealAcrossSeeds() {
        for (seed in 1L..40L) {
            val deal = DeckEngine.dealFairFirstFiveHands(seed, (seed % 4).toInt())
            assertTrue("seed $seed should find a valid first-five deal", deal.isValid)
            assertEquals(32, deal.remaining32.size)
            assertEquals(52, deal.wave1Hands.values.sumOf { it.size } + deal.remaining32.size)
        }
    }

    @Test
    fun thirteenCardHandsAlwaysContainATrumpWithBalancedTeamsAndEnoughHcp() {
        for (seed in 1L..12L) {
            val dealer = (seed % 4).toInt()
            val (state, bidder, trump) = dealFullHands(seed, dealer)
            val fullHands = fullThirteenHands(state, bidder)
            for (seat in 0..3) {
                val hand = fullHands[seat].orEmpty()
                assertEquals("seed $seed seat $seat should hold 13 cards", 13, hand.size)
                assertTrue(
                    "seed $seed seat $seat has no trump in 13 cards",
                    hand.any { it.suit == trump },
                )
                assertTrue(
                    "seed $seed seat $seat HCP ${hcp(hand)} < 5",
                    hcp(hand) >= 5,
                )
            }
            assertTrue(
                "seed $seed full hands fail Stage-2 fairness (team trumps / HCP)",
                DeckEngine.validateFullHandsAfterDeal(fullHands, trump, bidder),
            )
        }
    }

    @Test
    fun noPlayerEverHoldsMoreThanThreeAcesInFullHand() {
        // Barshon (2026-12-14): highest 3 Aces per player in 13 cards.
        for (seed in 1L..300L) {
            val dealer = (seed % 4).toInt()
            val (state, bidder, _) = dealFullHands(seed, dealer)
            val fullHands = fullThirteenHands(state, bidder)
            for (seat in 0..3) {
                val aces = fullHands[seat].orEmpty().count { it.rank == 14 }
                assertTrue(
                    "seed $seed seat $seat holds $aces Aces (> 3)",
                    aces <= DeckEngine.MAX_ACES_PER_HAND,
                )
            }
        }
    }

    @Test
    fun firstFiveAceCapRepairSwapsFourthAceIntoUndealtPool() {
        // Theoretical hole: least-violating Stage-1 fallback with 4 Aces
        // in one opening 5 could never be repaired later. The swap must
        // cap that seat at 3 Aces, keep the 52-card set identical, and
        // leave every other opening hand untouched.
        fun deckCard(suit: Suit, rank: Int) =
            card("${suit.name.lowercase()}-$rank", suit, rank)
        val offender = listOf(
            deckCard(Suit.SPADES, 14), deckCard(Suit.HEARTS, 14),
            deckCard(Suit.CLUBS, 14), deckCard(Suit.DIAMONDS, 14),
            deckCard(Suit.SPADES, 2),
        )
        val others = mapOf(
            1 to (3..7).map { deckCard(Suit.HEARTS, it) },
            2 to (3..7).map { deckCard(Suit.CLUBS, it) },
            3 to (3..7).map { deckCard(Suit.DIAMONDS, it) },
        )
        val usedIds = (listOf(offender) + others.values).flatten().map { it.id }.toSet()
        val remaining = Suit.entries.flatMap { suit -> (2..14).map { deckCard(suit, it) } }
            .filter { it.id !in usedIds }
        assertEquals(32, remaining.size)
        val deal = DeckEngine.FairFirstFiveDeal(
            wave1Hands = mapOf(0 to offender) + others,
            remaining32 = remaining,
            attemptsUsed = 30,
            isValid = false,
        )
        val repaired = DeckEngine.repairFirstFiveAceCap(deal)
        assertEquals(3, repaired.wave1Hands[0]!!.count { it.rank == 14 })
        assertEquals(5, repaired.wave1Hands[0]!!.size)
        assertEquals(32, repaired.remaining32.size)
        assertEquals(1, repaired.remaining32.count { it.rank == 14 })
        for (seat in 1..3) assertEquals(others[seat], repaired.wave1Hands[seat])
        val allIds = (repaired.wave1Hands.values.flatten() + repaired.remaining32)
            .map { it.id }
        assertEquals(52, allIds.distinct().size)
        // Idempotent on an already-capped deal.
        assertEquals(repaired, DeckEngine.repairFirstFiveAceCap(repaired))
    }

    @Test
    fun aceCapRepairFixesFourAceFallbackCandidate() {
        // Force the fallback path (single attempt, first candidate deals
        // the bidder both remaining Aces on top of 2 in the first 5):
        // the deterministic swap repair must still honour the cap.
        fun deckCard(suit: Suit, rank: Int) =
            card("${suit.name.lowercase()}-$rank", suit, rank)
        val initialHands = mapOf(
            1 to listOf(
                deckCard(Suit.HEARTS, 14), deckCard(Suit.DIAMONDS, 14),
                deckCard(Suit.HEARTS, 2), deckCard(Suit.HEARTS, 3), deckCard(Suit.HEARTS, 4),
            ),
            2 to (2..6).map { deckCard(Suit.CLUBS, it) },
            3 to (2..6).map { deckCard(Suit.DIAMONDS, it) },
            0 to (7..11).map { deckCard(Suit.HEARTS, it) },
        )
        val usedIds = initialHands.values.flatten().map { it.id }.toSet()
        val rest = Suit.entries.flatMap { suit -> (2..14).map { deckCard(suit, it) } }
            .filter { it.id !in usedIds }
        val acesFirst = listOf(deckCard(Suit.CLUBS, 14), deckCard(Suit.SPADES, 14))
        val undealt32 = acesFirst + rest.filter { it.id !in acesFirst.map { a -> a.id }.toSet() }
        assertEquals(32, undealt32.size)

        val guarded = DeckEngine.dealRemaining32WithFairTrumpGuardDeterministic(
            seed = 42L,
            undealt32Cards = undealt32,
            initialHandsWithHiddenIncluded = initialHands,
            bidderSeat = 1,
            dealerSeat = 0,
            trumpSuit = Suit.SPADES,
            maxAttempts = 1,
        )
        assertEquals(32, guarded.size)
        assertEquals(undealt32.map { it.id }.toSet(), guarded.map { it.id }.toSet())
        // Packet deal: wave 2 positions 0..15, wave 3 positions 16..31,
        // four per seat in deal order 1,2,3,0.
        val dealOrder = listOf(1, 2, 3, 0)
        val addedBySeat = (0..3).associate { p ->
            dealOrder[p] to (guarded.subList(p * 4, p * 4 + 4) +
                guarded.subList(16 + p * 4, 16 + p * 4 + 4))
        }
        for (seat in 0..3) {
            val aces = (initialHands[seat].orEmpty() + addedBySeat[seat].orEmpty())
                .count { it.rank == 14 }
            assertTrue("seat $seat holds $aces Aces (> 3) after repair", aces <= 3)
        }
    }

    @Test
    fun neitherTeamHoldsMoreThanEightTrumpsAndDefendingTeamHoldsAtLeastFive() {
        for (seed in 1L..12L) {
            val dealer = (seed % 4).toInt()
            val (state, bidder, trump) = dealFullHands(seed, dealer)
            val fullHands = fullThirteenHands(state, bidder)
            val callingTeam = PureGameState.teamOfSeat(bidder)
            for (team in 0..1) {
                val teamTrumps = (0..3)
                    .filter { PureGameState.teamOfSeat(it) == team }
                    .sumOf { seat -> fullHands[seat].orEmpty().count { it.suit == trump } }
                assertTrue("seed $seed team $team holds $teamTrumps trumps (> 8)", teamTrumps <= 8)
                if (team != callingTeam) {
                    assertTrue(
                        "seed $seed defending team holds $teamTrumps trumps (< 5)",
                        teamTrumps >= 5,
                    )
                }
            }
        }
    }

    @Test
    fun teamHcpTotalsAreBalancedWithinCapAcrossSeeds() {
        for (seed in 1L..60L) {
            val dealer = (seed % 4).toInt()
            val (state, bidder, trump) = dealFullHands(seed, dealer)
            val fullHands = fullThirteenHands(state, bidder)
            val diff = DeckEngine.teamHcpDifference(fullHands)
            assertTrue(
                "seed $seed team HCP difference $diff exceeds cap ${DeckEngine.MAX_TEAM_HCP_DIFF}",
                diff <= DeckEngine.MAX_TEAM_HCP_DIFF,
            )
            assertTrue(
                "seed $seed full hands fail Stage-2 fairness (team balance)",
                DeckEngine.validateFullHandsAfterDeal(fullHands, trump, bidder),
            )
        }
    }

    // ---- TASK 2a: dynamic minAllowedBid + Auto-7 dealer rule ----

    @Test
    fun minAllowedBidAscendsStrictlyAfterEachBid() {
        assertEquals(7, DakPureEngine.minAllowedBid(null))
        assertEquals(8, DakPureEngine.minAllowedBid(7))
        assertEquals(13, DakPureEngine.minAllowedBid(12))

        val first = start()
        val afterBid = success(first, EngineAction.PlaceBid(1, 7))
        assertFalse(DakPureEngine.getLegalMoves(afterBid, 2).contains(EngineAction.PlaceBid(2, 7)))
        assertTrue(DakPureEngine.getLegalMoves(afterBid, 2).contains(EngineAction.PlaceBid(2, 8)))
        assertTrue(DakPureEngine.reduce(afterBid, EngineAction.PlaceBid(2, 7)) is EngineResult.Rejected)

        val afterSecond = success(afterBid, EngineAction.PlaceBid(2, 8))
        assertFalse(DakPureEngine.getLegalMoves(afterSecond, 3).contains(EngineAction.PlaceBid(3, 8)))
        assertTrue(DakPureEngine.getLegalMoves(afterSecond, 3).contains(EngineAction.PlaceBid(3, 9)))
        assertTrue(DakPureEngine.reduce(afterSecond, EngineAction.PlaceBid(3, 8)) is EngineResult.Rejected)
    }

    @Test
    fun forcedDealerCannotBidBelowSevenAndPassConvertsToSeven() {
        var state = start()
        state = success(state, EngineAction.PassBid(1))
        state = success(state, EngineAction.PassBid(2))
        state = success(state, EngineAction.PassBid(3))
        assertTrue(DakPureEngine.isDealerForcedSeven(state, 0))
        assertTrue(DakPureEngine.reduce(state, EngineAction.PlaceBid(0, 6)) is EngineResult.Rejected)
        // A forced dealer's Pass is auto-converted to the forced 7 bid.
        assertTrue(DakPureEngine.reduce(state, EngineAction.PassBid(0)) is EngineResult.Success)
        val forced = success(state, EngineAction.PlaceBid(0, 7))
        assertEquals(PureGamePhase.SELECT_TRUMP, forced.phase)
        assertEquals(7, forced.highestBid)
        assertEquals(0, forced.highestBidderSeat)
        assertTrue(forced.bidsBySeat[0]?.isForcedSeven == true)
    }

    // ---- TASK 2b: bot 5-card bidding ----

    @Test
    fun botMustBidSevenWithThreeCardSuitAndAce() {
        val hand = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("spades-13", Suit.SPADES, 13),
            card("spades-5", Suit.SPADES, 5),
            card("hearts-7", Suit.HEARTS, 7),
            card("clubs-9", Suit.CLUBS, 9),
        )
        val decision = botBid(hand, null)
        assertEquals(BidActionType.BID, decision.action)
        // Batch 2 open-at-strength: A/K spades + shortness scores this
        // very strong, so the bot opens 8 (cap stays 10), not a bare 7.
        assertEquals(8, decision.amount)
    }

    @Test
    fun botMustBidSevenWithTwoAcesOrKingsOverall() {
        val hand = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("hearts-13", Suit.HEARTS, 13),
            card("clubs-3", Suit.CLUBS, 3),
            card("diamonds-7", Suit.DIAMONDS, 7),
            card("spades-9", Suit.SPADES, 9),
        )
        val decision = botBid(hand, null)
        assertEquals(BidActionType.BID, decision.action)
        assertEquals(7, decision.amount)
    }

    @Test
    fun botPassesWeakHandAtMinSeven() {
        val hand = listOf(
            card("spades-2", Suit.SPADES, 2),
            card("spades-10", Suit.SPADES, 10),
            card("hearts-4", Suit.HEARTS, 4),
            card("clubs-6", Suit.CLUBS, 6),
            card("diamonds-8", Suit.DIAMONDS, 8),
        )
        assertEquals(BidActionType.PASS, botBid(hand, null).action)
    }

    @Test
    fun botOpensNineWithExceptionalHandAtMinSeven() {
        val hand = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("spades-13", Suit.SPADES, 13),
            card("spades-12", Suit.SPADES, 12),
            card("spades-11", Suit.SPADES, 11),
            card("hearts-14", Suit.HEARTS, 14),
        )
        val decision = botBid(hand, null)
        assertEquals(BidActionType.BID, decision.action)
        // PR82 simulation: jump openings are -EV (opening 9 with a
        // safe-9 hand makes ~17-23%, EV -4.8 vs +5.0 opening 7), so
        // even an exceptional safe-10 hand opens 9, never 10. The
        // absolute cap of 10 is reached only by overcalling a 9.
        assertEquals(9, decision.amount)
    }

    @Test
    fun botOutbidsAtEightWithMarginEvenWithoutExceptionalShape() {
        // A-K-Q + length + shortness evaluates safe-10, a two-trick margin
        // over the minimum 8: overcall instead of surrendering the contract.
        val hand = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("spades-13", Suit.SPADES, 13),
            card("spades-12", Suit.SPADES, 12),
            card("spades-5", Suit.SPADES, 5),
            card("hearts-7", Suit.HEARTS, 7),
        )
        val decision = botBid(hand, 7)
        assertEquals(BidActionType.BID, decision.action)
        assertEquals(8, decision.amount)
    }

    @Test
    fun botOutbidsAtEightWithFourCardAceKingSuitAndSideAce() {
        val hand = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("spades-13", Suit.SPADES, 13),
            card("spades-5", Suit.SPADES, 5),
            card("spades-7", Suit.SPADES, 7),
            card("hearts-14", Suit.HEARTS, 14),
        )
        val decision = botBid(hand, 7)
        assertEquals(BidActionType.BID, decision.action)
        assertEquals(8, decision.amount)
    }

    @Test
    fun botOutbidsAtEightWithThreeHonorsAndTwoSideAces() {
        val hand = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("spades-13", Suit.SPADES, 13),
            card("spades-12", Suit.SPADES, 12),
            card("hearts-14", Suit.HEARTS, 14),
            card("diamonds-14", Suit.DIAMONDS, 14),
        )
        val decision = botBid(hand, 7)
        assertEquals(BidActionType.BID, decision.action)
        assertEquals(8, decision.amount)
    }

    @Test
    fun botNeverBidsAboveTen() {
        val strongest = listOf(
            card("spades-14", Suit.SPADES, 14),
            card("spades-13", Suit.SPADES, 13),
            card("spades-12", Suit.SPADES, 12),
            card("spades-11", Suit.SPADES, 11),
            card("hearts-14", Suit.HEARTS, 14),
        )
        // Opening is capped at 9 by the PR82 calibration (jump
        // openings are -EV); 10 itself is still biddable as an
        // overcall, and nothing above 10 ever is.
        assertEquals(9, botBid(strongest, null).amount)
        val atNine = botBid(strongest, 9)
        assertEquals(BidActionType.BID, atNine.action)
        assertEquals(10, atNine.amount)
        assertEquals(BidActionType.PASS, botBid(strongest, 10).action)
        assertEquals(BidActionType.PASS, botBid(strongest, 12).action)
    }
}
