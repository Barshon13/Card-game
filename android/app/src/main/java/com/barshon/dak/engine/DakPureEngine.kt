package com.barshon.dak.engine

/**
 * 100% Pure, Deterministic, UI-Independent Kotlin Game Engine for DAK 2v2.
 * Zero `android.*`, `androidx.compose.*`, `firebase.*`, or coroutine `delay()` dependencies.
 */
object DakPureEngine {

    private const val OPPOSITE_TEAM_FIXED_TARGET = 5

    private fun normalizeTargetScore(score: Int): Int =
        (((score.coerceIn(15, 500) + 2) / 5) * 5).coerceIn(15, 500)

    /**
     * Pure deterministic state reducer:
     * Validates `action` against `state` and returns either `EngineResult.Success(newState, domainEvents)`
     * or `EngineResult.Rejected(reason)`.
     */
    fun reduce(state: PureGameState, action: EngineAction): EngineResult {
        return when (action) {
            is EngineAction.StartRound -> reduceStartRound(state, action)
            is EngineAction.PlaceBid -> reducePlaceBid(state, action)
            is EngineAction.PassBid -> reducePassBid(state, action)
            is EngineAction.SelectTrump -> reduceSelectTrump(state, action)
            is EngineAction.RevealTrump -> reduceRevealTrump(state, action)
            is EngineAction.PlayCard -> reducePlayCard(state, action)
            is EngineAction.CollectTrick -> reduceCollectTrick(state, action)
        }
    }

    /**
     * Reconstructs exact game state from a sequence of `EngineAction`s in `< 1ms`.
     * Used for 45-second reconnects, background resume, and desync recovery.
     */
    fun replay(
        initialState: PureGameState = PureGameState(),
        actions: List<EngineAction>,
    ): EngineResult {
        var current = initialState
        val allEvents = ArrayList<DomainEvent>(actions.size * 2)
        for (action in actions) {
            when (val res = reduce(current, action)) {
                is EngineResult.Success -> {
                    current = res.newState
                    allEvents.addAll(res.domainEvents)
                }
                is EngineResult.Rejected -> return res
            }
        }
        return EngineResult.Success(newState = current, domainEvents = allEvents)
    }

    /**
     * Returns all legal `EngineAction`s available for `seat` (`0..3`) in `state`.
     * Guarantees `DakBotAi` can never generate an illegal move.
     */
    fun getLegalMoves(state: PureGameState, seat: Int): List<EngineAction> {
        if (seat !in 0..3) return emptyList()
        return when (state.phase) {
            PureGamePhase.DEAL_5,
            PureGamePhase.DEAL_8,
            PureGamePhase.ROUND_OVER,
            PureGamePhase.MATCH_OVER -> emptyList()

            PureGamePhase.BIDDING -> {
                if (state.biddingTurnSeat != seat) return emptyList()
                val isDealerForcedSeven = isDealerForcedSeven(state, seat)
                val minBid = minAllowedBid(state.highestBid)
                val bidActions = if (minBid <= 13) {
                    (minBid..13).map { amt -> EngineAction.PlaceBid(seat = seat, bidAmount = amt) }
                } else {
                    emptyList()
                }
                if (isDealerForcedSeven) {
                    bidActions
                } else {
                    bidActions + EngineAction.PassBid(seat = seat)
                }
            }

            PureGamePhase.SELECT_TRUMP -> {
                if (state.highestBidderSeat != seat) return emptyList()
                val hand = state.hands[seat].orEmpty()
                hand.map { card ->
                    EngineAction.SelectTrump(seat = seat, suit = card.suit, cardId = card.id)
                }
            }

            PureGamePhase.PLAYING -> {
                if (state.currentTurnSeat != seat) return emptyList()
                val moves = ArrayList<EngineAction>()
                if (canRevealTrump(state, seat)) {
                    moves.add(EngineAction.RevealTrump(seat = seat))
                }
                val playableCards = getLegalPlayableCards(state, seat)
                for (card in playableCards) {
                    moves.add(EngineAction.PlayCard(seat = seat, card = card))
                }
                moves
            }

            PureGamePhase.TRICK_COMPLETE -> listOf(EngineAction.CollectTrick)
        }
    }

    /**
     * Dynamic minimum legal bid (TASK 2a): 7 while nobody has bid; after
     * a bid B (7..13) the next bidder may ONLY Pass or bid >= B + 1.
     * Enforced by [reducePlaceBid] / [getLegalMoves] and mirrored by
     * the YOUR BID panel, which disables every chip <= the current bid.
     */
    fun minAllowedBid(highestBid: Int?): Int =
        if (highestBid == null) 7 else highestBid + 1

    /**
     * True iff `seat` is currently on turn during `BIDDING` as the 4th bidder (Dealer)
     * and the first 3 players all passed (`Forced: 7`).
     */
    fun isDealerForcedSeven(state: PureGameState, seat: Int): Boolean {
        return state.phase == PureGamePhase.BIDDING &&
            state.biddingTurnSeat == seat &&
            seat == state.dealerSeat &&
            state.bidTurnIndex == 3 &&
            state.highestBid == null &&
            state.passedSeats.size >= 3
    }

    /**
     * True iff `seat` can legally trigger `RevealTrump(seat)` right now:
     * - Phase is `PLAYING` and `currentTurnSeat == seat`
     * - Trump is currently hidden (`!isTrumpRevealed` and `hiddenTrumpCard != null`)
     * - A lead suit exists on the current trick (`leadSuit != null`)
     * - Player is void in `leadSuit` (`hands[seat].none { it.suit == leadSuit }`)
     */
    fun canRevealTrump(state: PureGameState, seat: Int): Boolean {
        if (state.phase != PureGamePhase.PLAYING) return false
        if (state.currentTurnSeat != seat) return false
        if (state.isTrumpRevealed || state.hiddenTrumpCard == null) return false
        val lead = state.leadSuit ?: return false
        val hand = state.hands[seat].orEmpty()
        return hand.none { it.suit == lead }
    }

    /**
     * Computes all legal playable cards for `seat` in `state`.
     */
    fun getLegalPlayableCards(state: PureGameState, seat: Int): List<Card> {
        val hand = state.hands[seat].orEmpty()
        return computeLegalPlayableCardsForHand(
            hand = hand,
            seat = seat,
            leadSuit = state.leadSuit,
            trumpSuit = state.trumpSuit ?: state.hiddenTrumpCard?.suit,
            isTrumpRevealed = state.isTrumpRevealed,
            highestBidderSeat = state.highestBidderSeat,
            trumpRevealedBySeat = state.trumpRevealedBySeat,
            trumpRevealedOnTrick = state.trumpRevealedOnTrick,
            mustPlayTrumpSeat = state.mustPlayTrumpSeat,
            currentTrickNumber = state.trickNumber,
        )
    }

    /**
     * Shared pure rule validator for card legality:
     * 1. Same-turn Show-Trump rule (`isTrumpRevealed && mustPlayTrumpSeat == seat`):
     *    - The player who revealed trump on this turn MUST immediately play a card of `trumpSuit`
     *      if they hold at least one card of `trumpSuit`.
     *    - If they hold no cards of `trumpSuit`, all cards in their hand are legal.
     * 2. Strict Follow-Suit rule (`leadSuit != null`):
     *    - If the player holds any card of `leadSuit`, they MUST play `leadSuit` (all other suits rejected).
     * 3. Void in `leadSuit`:
     *    - If `!isTrumpRevealed` and `seat == highestBidderSeat` (the bidder who knows the hidden trump suit):
     *      cannot play `trumpSuit` without calling `RevealTrump(seat)` first (unless holding only `trumpSuit`).
     *    - Once trump is revealed — by anyone, on any trick including this
     *      one — a void player may play trump or slough any card.
     *      (Barshon 2026-12-12: the old same-trick partner restriction was
     *      removed; after Show Trump, trump must be playable.)
     */
    fun computeLegalPlayableCardsForHand(
        hand: List<Card>,
        seat: Int?,
        leadSuit: Suit?,
        trumpSuit: Suit?,
        isTrumpRevealed: Boolean,
        highestBidderSeat: Int? = null,
        trumpRevealedBySeat: Int? = null,
        trumpRevealedOnTrick: Int? = null,
        mustPlayTrumpSeat: Int? = null,
        currentTrickNumber: Int = 1,
    ): List<Card> {
        if (hand.isEmpty()) return emptyList()

        // 1. Unified Show-Trump immediate play obligation
        if (isTrumpRevealed && seat != null && mustPlayTrumpSeat == seat && trumpSuit != null) {
            val trumpCards = hand.filter { it.suit == trumpSuit }
            return if (trumpCards.isNotEmpty()) trumpCards else hand
        }

        // 2. Leading the trick: all cards in hand are legal
        if (leadSuit == null) return hand

        // 3. Must follow leadSuit if holding any card of leadSuit
        val following = hand.filter { it.suit == leadSuit }
        if (following.isNotEmpty()) return following

        // 4. Void in leadSuit
        if (seat != null && trumpSuit != null) {
            // 4a. Bidder cannot play hidden trumpSuit while unrevealed without calling RevealTrump(seat) first
            if (!isTrumpRevealed && highestBidderSeat != null && seat == highestBidderSeat) {
                val nonTrump = hand.filter { it.suit != trumpSuit }
                if (nonTrump.isNotEmpty()) return nonTrump
            }
            // Revealed trump is playable by any void player, including the
            // revealer's partner on the same trick (Barshon 2026-12-12).
        }

        return hand
    }

    /**
     * Pure deterministic trick-winner evaluation.
     * Note: Unrevealed trump NEVER wins a trick as trump (`activeTrumpSuit` is null until `isTrumpRevealed == true`).
     */
    fun evaluateTrickWinner(trick: List<PlayedCard>, activeTrumpSuit: Suit?): PlayedCard? {
        if (trick.isEmpty()) return null
        val leadSuit = trick.first().card.suit
        var winning = trick.first()

        for (i in 1 until trick.size) {
            val cand = trick[i]
            val winIsTrump = activeTrumpSuit != null && winning.card.suit == activeTrumpSuit
            val candIsTrump = activeTrumpSuit != null && cand.card.suit == activeTrumpSuit

            when {
                candIsTrump && !winIsTrump -> winning = cand
                candIsTrump && winIsTrump -> if (cand.card.rank > winning.card.rank) winning = cand
                !winIsTrump && cand.card.suit == leadSuit -> if (cand.card.rank > winning.card.rank) winning = cand
            }
        }
        return winning
    }

    private fun reduceStartRound(
        state: PureGameState,
        action: EngineAction.StartRound,
    ): EngineResult {
        if (action.dealerSeat !in 0..3) {
            return EngineResult.Rejected("Invalid dealerSeat: ${action.dealerSeat}")
        }
        // TASK 2c Stage 1 — fair first-five deal: every seat gets >= 1
        // honor/point card and nobody gets 3+ Aces in the first 5 (up to
        // 30 deterministic reshuffles derived from the round seed, so
        // replays reconstruct the exact same hands).
        val fairFirstFive = DeckEngine.dealFairFirstFiveHands(
            seed = action.seed,
            dealerSeat = action.dealerSeat,
        )
        val wave1Hands = fairFirstFive.wave1Hands
        val remaining32 = fairFirstFive.remaining32
        val firstBidder = PureGameState.nextCounterClockwiseSeat(action.dealerSeat)

        val baseScores = action.initialTeamScores
            ?: if (action.keepHistory) state.teamScores else (0 to 0)
        val baseHistory = if (action.keepHistory) state.roundHistory else emptyList()
        val rawTarget = if (action.targetScore > 0) action.targetScore else state.targetScore
        val target = if (rawTarget > 0) normalizeTargetScore(rawTarget) else 50

        val newState = PureGameState(
            roundNumber = action.roundNumber.coerceAtLeast(1),
            dealerSeat = action.dealerSeat,
            phase = PureGamePhase.BIDDING,
            hands = mapOf(
                0 to wave1Hands[0].orEmpty(),
                1 to wave1Hands[1].orEmpty(),
                2 to wave1Hands[2].orEmpty(),
                3 to wave1Hands[3].orEmpty(),
            ),
            biddingTurnSeat = firstBidder,
            bidTurnIndex = 0,
            highestBid = null,
            highestBidderSeat = null,
            passedSeats = emptySet(),
            bidsBySeat = emptyMap(),
            trumpSuit = null,
            hiddenTrumpCard = null,
            isTrumpRevealed = false,
            trumpRevealedBySeat = null,
            trumpRevealedOnTrick = null,
            mustPlayTrumpSeat = null,
            currentTurnSeat = firstBidder,
            trickNumber = 0,
            leadSuit = null,
            currentTrick = emptyList(),
            trickWinnerSeat = null,
            lastCompletedTrick = null,
            tricksWon = 0 to 0,
            teamScores = baseScores,
            targetScore = target,
            winnerTeam = null,
            roundSeed = action.seed,
            deckQueue = remaining32,
            lastRoundSummary = null,
            roundHistory = baseHistory,
            moveHistory = listOf(action),
        )

        val event = DomainEvent.RoundStarted(
            roundNumber = newState.roundNumber,
            seed = action.seed,
            dealerSeat = action.dealerSeat,
            firstBidderSeat = firstBidder,
            wave1Hands = wave1Hands,
            remainingDeckCount = remaining32.size,
        )
        return EngineResult.Success(newState = newState, domainEvents = listOf(event))
    }

    private fun reducePlaceBid(
        state: PureGameState,
        action: EngineAction.PlaceBid,
    ): EngineResult {
        if (state.phase != PureGamePhase.BIDDING) {
            return EngineResult.Rejected("Cannot place bid in phase ${state.phase}")
        }
        if (state.bidTurnIndex !in 0..3) {
            return EngineResult.Rejected("Bidding already completed (bidTurnIndex=${state.bidTurnIndex})")
        }
        val expectedSeat = (state.dealerSeat + 1 + state.bidTurnIndex) and 3
        if (state.biddingTurnSeat != expectedSeat || action.seat != expectedSeat) {
            return EngineResult.Rejected("Out of turn bid by seat ${action.seat}; expected $expectedSeat")
        }
        val currentMinBid = minAllowedBid(state.highestBid)
        if (action.bidAmount !in currentMinBid..13) {
            return EngineResult.Rejected("Bid amount ${action.bidAmount} must be in $currentMinBid..13")
        }

        val isForced7 = isDealerForcedSeven(state, action.seat) && action.bidAmount == 7
        val record = PureBidRecord(
            seat = action.seat,
            isPass = false,
            amount = action.bidAmount,
            isForcedSeven = isForced7,
        )
        val updatedBids = state.bidsBySeat + (action.seat to record)
        val nextIndex = state.bidTurnIndex + 1

        return if (nextIndex >= 4) {
            val winnerSeat = action.seat
            val finalBid = action.bidAmount
            val newState = state.copy(
                phase = PureGamePhase.SELECT_TRUMP,
                biddingTurnSeat = null,
                bidTurnIndex = 4,
                highestBid = finalBid,
                highestBidderSeat = winnerSeat,
                bidsBySeat = updatedBids,
                currentTurnSeat = winnerSeat,
                moveHistory = state.moveHistory + action,
            )
            EngineResult.Success(
                newState = newState,
                domainEvents = listOf(
                    DomainEvent.BidPlaced(
                        seat = action.seat,
                        bidAmount = action.bidAmount,
                        isForcedSeven = isForced7,
                        nextBidderSeat = null,
                    ),
                    DomainEvent.BiddingCompleted(
                        highestBidderSeat = winnerSeat,
                        highestBid = finalBid,
                    ),
                ),
            )
        } else {
            val nextSeat = (state.dealerSeat + 1 + nextIndex) and 3
            val newState = state.copy(
                biddingTurnSeat = nextSeat,
                bidTurnIndex = nextIndex,
                highestBid = action.bidAmount,
                highestBidderSeat = action.seat,
                bidsBySeat = updatedBids,
                currentTurnSeat = nextSeat,
                moveHistory = state.moveHistory + action,
            )
            EngineResult.Success(
                newState = newState,
                domainEvents = listOf(
                    DomainEvent.BidPlaced(
                        seat = action.seat,
                        bidAmount = action.bidAmount,
                        isForcedSeven = isForced7,
                        nextBidderSeat = nextSeat,
                    ),
                ),
            )
        }
    }

    private fun reducePassBid(
        state: PureGameState,
        action: EngineAction.PassBid,
    ): EngineResult {
        if (state.phase != PureGamePhase.BIDDING) {
            return EngineResult.Rejected("Cannot pass bid in phase ${state.phase}")
        }
        if (state.bidTurnIndex !in 0..3) {
            return EngineResult.Rejected("Bidding already completed (bidTurnIndex=${state.bidTurnIndex})")
        }
        val expectedSeat = (state.dealerSeat + 1 + state.bidTurnIndex) and 3
        if (state.biddingTurnSeat != expectedSeat || action.seat != expectedSeat) {
            return EngineResult.Rejected("Out of turn pass by seat ${action.seat}; expected $expectedSeat")
        }
        // All-Pass Rule: if first 3 players passed and Dealer tries to pass, auto-assign minimum bid of 7
        // so bidding can never stall or soft-lock.
        if (isDealerForcedSeven(state, action.seat)) {
            return reducePlaceBid(state, EngineAction.PlaceBid(seat = action.seat, bidAmount = 7))
        }

        val record = PureBidRecord(
            seat = action.seat,
            isPass = true,
            amount = null,
            isForcedSeven = false,
        )
        val updatedBids = state.bidsBySeat + (action.seat to record)
        val updatedPassed = state.passedSeats + action.seat
        val nextIndex = state.bidTurnIndex + 1

        return if (nextIndex >= 4) {
            val winnerSeat = state.highestBidderSeat ?: state.dealerSeat
            val finalBid = state.highestBid ?: 7
            val newState = state.copy(
                phase = PureGamePhase.SELECT_TRUMP,
                biddingTurnSeat = null,
                bidTurnIndex = 4,
                highestBid = finalBid,
                highestBidderSeat = winnerSeat,
                passedSeats = updatedPassed,
                bidsBySeat = updatedBids,
                currentTurnSeat = winnerSeat,
                moveHistory = state.moveHistory + action,
            )
            EngineResult.Success(
                newState = newState,
                domainEvents = listOf(
                    DomainEvent.BidPassed(
                        seat = action.seat,
                        nextBidderSeat = null,
                    ),
                    DomainEvent.BiddingCompleted(
                        highestBidderSeat = winnerSeat,
                        highestBid = finalBid,
                    ),
                ),
            )
        } else {
            val nextSeat = (state.dealerSeat + 1 + nextIndex) and 3
            val newState = state.copy(
                biddingTurnSeat = nextSeat,
                bidTurnIndex = nextIndex,
                passedSeats = updatedPassed,
                bidsBySeat = updatedBids,
                currentTurnSeat = nextSeat,
                moveHistory = state.moveHistory + action,
            )
            EngineResult.Success(
                newState = newState,
                domainEvents = listOf(
                    DomainEvent.BidPassed(
                        seat = action.seat,
                        nextBidderSeat = nextSeat,
                    ),
                ),
            )
        }
    }

    private fun reduceSelectTrump(
        state: PureGameState,
        action: EngineAction.SelectTrump,
    ): EngineResult {
        if (state.phase != PureGamePhase.SELECT_TRUMP) {
            return EngineResult.Rejected("Cannot select trump in phase ${state.phase}")
        }
        val bidderSeat = state.highestBidderSeat
            ?: return EngineResult.Rejected("No highest bidder seat to select trump")
        if (action.seat != bidderSeat) {
            return EngineResult.Rejected("Seat ${action.seat} is not the highest bidder ($bidderSeat)")
        }

        // H4: waves 2/3 are only dealt from an exactly consistent deal —
        // 5 cards in every hand plus exactly the 32 undealt, no duplicate
        // card anywhere. Anything else is corrupt authoritative state
        // (e.g. escrow loss); reject instead of dealing duplicate/short
        // hands that freeze the round.
        val allDealCards = (0..3).flatMap { state.hands[it].orEmpty() } + state.deckQueue
        if (state.deckQueue.size != 32 ||
            (0..3).any { state.hands[it].orEmpty().size != 5 } ||
            allDealCards.map { it.id }.toSet().size != allDealCards.size
        ) {
            return EngineResult.Rejected(
                "Authoritative deal is incomplete (deck=${state.deckQueue.size}, " +
                    "hands=${(0..3).map { state.hands[it].orEmpty().size }})",
            )
        }

        val bidderHand = state.hands[bidderSeat].orEmpty()
        val chosenCard = if (!action.cardId.isNullOrBlank()) {
            bidderHand.firstOrNull { it.id == action.cardId && it.suit == action.suit }
                ?: bidderHand.firstOrNull { it.id == action.cardId }
        } else {
            bidderHand.filter { it.suit == action.suit }.minByOrNull { it.rank }
        } ?: return EngineResult.Rejected("Selected trump card not found in bidder hand")

        val chosenSuit = chosenCard.suit
        val guarded32 = DeckEngine.dealRemaining32WithFairTrumpGuardDeterministic(
            seed = state.roundSeed,
            undealt32Cards = state.deckQueue,
            initialHandsWithHiddenIncluded = state.hands,
            bidderSeat = bidderSeat,
            dealerSeat = state.dealerSeat,
            trumpSuit = chosenSuit,
        )

        val dealOrder = PureGameState.dealOrderFromDealer(state.dealerSeat)
        val wave2BySeat = LinkedHashMap<Int, List<Card>>(4)
        val wave3BySeat = LinkedHashMap<Int, List<Card>>(4)
        var cursor = 0
        for (seat in dealOrder) {
            val take = (cursor + 4).coerceAtMost(guarded32.size)
            wave2BySeat[seat] = if (cursor < take) guarded32.subList(cursor, take).toList() else emptyList()
            cursor = take
        }
        for (seat in dealOrder) {
            val take = (cursor + 4).coerceAtMost(guarded32.size)
            wave3BySeat[seat] = if (cursor < take) guarded32.subList(cursor, take).toList() else emptyList()
            cursor = take
        }

        val updatedHands = HashMap<Int, List<Card>>(4)
        for (seat in 0..3) {
            val baseHand = if (seat == bidderSeat) {
                bidderHand.filterNot { it.id == chosenCard.id }
            } else {
                state.hands[seat].orEmpty()
            }
            updatedHands[seat] = baseHand + wave2BySeat[seat].orEmpty() + wave3BySeat[seat].orEmpty()
        }

        val firstLeader = PureGameState.nextCounterClockwiseSeat(bidderSeat)
        val normalizedAction = EngineAction.SelectTrump(
            seat = bidderSeat,
            suit = chosenSuit,
            cardId = chosenCard.id,
        )

        val newState = state.copy(
            phase = PureGamePhase.PLAYING,
            hands = updatedHands,
            trumpSuit = chosenSuit,
            hiddenTrumpCard = chosenCard,
            isTrumpRevealed = false,
            trumpRevealedBySeat = null,
            trumpRevealedOnTrick = null,
            mustPlayTrumpSeat = null,
            currentTurnSeat = firstLeader,
            trickNumber = 1,
            leadSuit = null,
            currentTrick = emptyList(),
            trickWinnerSeat = null,
            deckQueue = emptyList(),
            moveHistory = state.moveHistory + normalizedAction,
        )

        val event = DomainEvent.TrumpSelected(
            bidderSeat = bidderSeat,
            trumpSuit = chosenSuit,
            hiddenCard = chosenCard,
            wave2And3Cards = guarded32,
            wave2BySeat = wave2BySeat,
            wave3BySeat = wave3BySeat,
            firstLeaderSeat = firstLeader,
        )
        return EngineResult.Success(newState = newState, domainEvents = listOf(event))
    }

    private fun reduceRevealTrump(
        state: PureGameState,
        action: EngineAction.RevealTrump,
    ): EngineResult {
        if (state.phase != PureGamePhase.PLAYING) {
            return EngineResult.Rejected("Cannot reveal trump in phase ${state.phase}")
        }
        if (state.currentTurnSeat != action.seat) {
            return EngineResult.Rejected("Cannot reveal trump out of turn (seat=${action.seat}, turn=${state.currentTurnSeat})")
        }
        if (state.isTrumpRevealed) {
            return EngineResult.Rejected("Trump is already revealed")
        }
        val hiddenCard = state.hiddenTrumpCard
            ?: return EngineResult.Rejected("No hidden trump card exists")
        val bidderSeat = state.highestBidderSeat
            ?: return EngineResult.Rejected("No highest bidder seat recorded")
        val lead = state.leadSuit
            ?: return EngineResult.Rejected("Cannot reveal trump when leading a trick")
        val revealerHand = state.hands[action.seat].orEmpty()
        if (revealerHand.any { it.suit == lead }) {
            return EngineResult.Rejected("Cannot reveal trump while holding lead suit $lead")
        }

        val bidderHand = state.hands[bidderSeat].orEmpty()
        val updatedBidderHand = if (bidderHand.any { it.id == hiddenCard.id }) {
            bidderHand
        } else {
            bidderHand + hiddenCard
        }
        val resolvedSuit = state.trumpSuit ?: hiddenCard.suit
        val newState = state.copy(
            hands = state.hands + (bidderSeat to updatedBidderHand),
            trumpSuit = resolvedSuit,
            isTrumpRevealed = true,
            trumpRevealedBySeat = action.seat,
            trumpRevealedOnTrick = state.trickNumber,
            mustPlayTrumpSeat = action.seat,
            moveHistory = state.moveHistory + action,
        )

        val event = DomainEvent.TrumpRevealed(
            revealedBySeat = action.seat,
            bidderSeat = bidderSeat,
            hiddenCard = hiddenCard,
            trumpSuit = resolvedSuit,
            trickNumber = state.trickNumber,
            isAutoTrick13 = false,
        )
        return EngineResult.Success(newState = newState, domainEvents = listOf(event))
    }

    private fun reducePlayCard(
        state: PureGameState,
        action: EngineAction.PlayCard,
    ): EngineResult {
        if (state.phase != PureGamePhase.PLAYING) {
            return EngineResult.Rejected("Cannot play card in phase ${state.phase}")
        }
        if (state.currentTurnSeat != action.seat) {
            return EngineResult.Rejected("Out of turn card play by seat ${action.seat}; expected ${state.currentTurnSeat}")
        }
        val seatHand = state.hands[action.seat].orEmpty()
        val cardInHand = seatHand.firstOrNull { it.id == action.card.id }
            ?: return EngineResult.Rejected("Card ${action.card.id} is not in seat ${action.seat}'s hand")

        val legalCards = getLegalPlayableCards(state, action.seat)
        if (legalCards.none { it.id == cardInHand.id }) {
            val reason = when {
                state.isTrumpRevealed && state.mustPlayTrumpSeat == action.seat ->
                    "Must play revealed trump suit (${state.trumpSuit}) immediately after calling Show Trump"
                state.leadSuit != null && seatHand.any { it.suit == state.leadSuit } ->
                    "Must follow lead suit (${state.leadSuit})"
                !state.isTrumpRevealed && state.highestBidderSeat == action.seat && cardInHand.suit == state.trumpSuit ->
                    "Must reveal trump before playing hidden trump suit when void in lead suit"
                else ->
                    "Card is not legal on this trick"
            }
            return EngineResult.Rejected(reason)
        }

        val updatedSeatHand = seatHand.filterNot { it.id == cardInHand.id }
        val updatedHands = state.hands + (action.seat to updatedSeatHand)
        val resolvedLeadSuit = state.leadSuit ?: cardInHand.suit
        val updatedTrick = state.currentTrick + PlayedCard(seat = action.seat, card = cardInHand)
        val normalizedAction = EngineAction.PlayCard(seat = action.seat, card = cardInHand)

        if (updatedTrick.size < 4) {
            val nextTurn = PureGameState.nextCounterClockwiseSeat(action.seat)
            val newState = state.copy(
                hands = updatedHands,
                leadSuit = resolvedLeadSuit,
                currentTrick = updatedTrick,
                currentTurnSeat = nextTurn,
                mustPlayTrumpSeat = null,
                moveHistory = state.moveHistory + normalizedAction,
            )
            return EngineResult.Success(
                newState = newState,
                domainEvents = listOf(
                    DomainEvent.CardPlayed(
                        seat = action.seat,
                        card = cardInHand,
                        leadSuit = resolvedLeadSuit,
                        nextTurnSeat = nextTurn,
                    ),
                ),
            )
        }

        // 4th card played -> evaluate trick winner deterministically
        val activeTrumpSuit = if (state.isTrumpRevealed) (state.trumpSuit ?: state.hiddenTrumpCard?.suit) else null
        val winningPlay = evaluateTrickWinner(updatedTrick, activeTrumpSuit) ?: updatedTrick.first()
        val winningTeam = PureGameState.teamOfSeat(winningPlay.seat)
        val updatedTricksWon = if (winningTeam == 0) {
            (state.tricksWon.first + 1) to state.tricksWon.second
        } else {
            state.tricksWon.first to (state.tricksWon.second + 1)
        }

        val newState = state.copy(
            phase = PureGamePhase.TRICK_COMPLETE,
            hands = updatedHands,
            leadSuit = resolvedLeadSuit,
            currentTrick = updatedTrick,
            currentTurnSeat = null,
            trickWinnerSeat = winningPlay.seat,
            tricksWon = updatedTricksWon,
            mustPlayTrumpSeat = null,
            moveHistory = state.moveHistory + normalizedAction,
        )

        return EngineResult.Success(
            newState = newState,
            domainEvents = listOf(
                DomainEvent.CardPlayed(
                    seat = action.seat,
                    card = cardInHand,
                    leadSuit = resolvedLeadSuit,
                    nextTurnSeat = null,
                ),
                DomainEvent.TrickCompleted(
                    trickNumber = state.trickNumber,
                    trickCards = updatedTrick,
                    winnerSeat = winningPlay.seat,
                    winningTeam = winningTeam,
                    tricksWon = updatedTricksWon,
                ),
            ),
        )
    }

    private fun reduceCollectTrick(
        state: PureGameState,
        action: EngineAction.CollectTrick,
    ): EngineResult {
        if (state.phase != PureGamePhase.TRICK_COMPLETE) {
            return EngineResult.Rejected("Cannot collect trick in phase ${state.phase}")
        }
        val winnerSeat = state.trickWinnerSeat
            ?: evaluateTrickWinner(
                trick = state.currentTrick,
                activeTrumpSuit = if (state.isTrumpRevealed) (state.trumpSuit ?: state.hiddenTrumpCard?.suit) else null,
            )?.seat
            ?: return EngineResult.Rejected("No trick winner available to collect trick")

        val winningTeam = PureGameState.teamOfSeat(winnerSeat)
        val completedTrick = PureCompletedTrick(
            trickNumber = state.trickNumber,
            cards = state.currentTrick,
            winnerSeat = winnerSeat,
            winningTeam = winningTeam,
        )

        if (state.trickNumber < 13) {
            val nextTrickNumber = state.trickNumber + 1
            var updatedHands = state.hands
            var updatedIsRevealed = state.isTrumpRevealed
            var updatedRevealedBy = state.trumpRevealedBySeat
            var updatedRevealedOnTrick = state.trumpRevealedOnTrick
            val events = ArrayList<DomainEvent>(2)

            events.add(
                DomainEvent.TrickCollected(
                    completedTrickNumber = state.trickNumber,
                    winnerSeat = winnerSeat,
                    nextTrickNumber = nextTrickNumber,
                    isRoundOver = false,
                ),
            )

            // Trick 13 auto-reveal: if hidden trump was never revealed in Tricks 1..12, return it to bidder before Trick 13 lead
            val hiddenCard = state.hiddenTrumpCard
            val bidderSeat = state.highestBidderSeat
            if (nextTrickNumber == 13 && !state.isTrumpRevealed && hiddenCard != null && bidderSeat != null) {
                val bidderHand = updatedHands[bidderSeat].orEmpty()
                if (bidderHand.none { it.id == hiddenCard.id }) {
                    updatedHands = updatedHands + (bidderSeat to (bidderHand + hiddenCard))
                }
                updatedIsRevealed = true
                updatedRevealedBy = bidderSeat
                updatedRevealedOnTrick = 13
                events.add(
                    DomainEvent.TrumpRevealed(
                        revealedBySeat = bidderSeat,
                        bidderSeat = bidderSeat,
                        hiddenCard = hiddenCard,
                        trumpSuit = state.trumpSuit ?: hiddenCard.suit,
                        trickNumber = 13,
                        isAutoTrick13 = true,
                    ),
                )
            }

            val newState = state.copy(
                phase = PureGamePhase.PLAYING,
                hands = updatedHands,
                isTrumpRevealed = updatedIsRevealed,
                trumpRevealedBySeat = updatedRevealedBy,
                trumpRevealedOnTrick = updatedRevealedOnTrick,
                mustPlayTrumpSeat = null,
                currentTurnSeat = winnerSeat,
                trickNumber = nextTrickNumber,
                leadSuit = null,
                currentTrick = emptyList(),
                trickWinnerSeat = null,
                lastCompletedTrick = completedTrick,
                moveHistory = state.moveHistory + action,
            )
            return EngineResult.Success(newState = newState, domainEvents = events)
        }

        // All 13 tricks complete -> deterministic Bid-vs-5 round scoring & dealer rotation
        val bidderSeat = state.highestBidderSeat ?: state.dealerSeat
        val callingTeam = PureGameState.teamOfSeat(bidderSeat)
        val oppositeTeam = 1 - callingTeam
        val bid = state.highestBid ?: 7
        val tricks0 = state.tricksWon.first
        val tricks1 = state.tricksWon.second
        val callingTricks = if (callingTeam == 0) tricks0 else tricks1
        val oppositeTricks = if (oppositeTeam == 0) tricks0 else tricks1

        val callingDelta: Int
        val oppositeDelta: Int
        when {
            callingTricks < bid -> {
                callingDelta = -bid
                oppositeDelta = +OPPOSITE_TEAM_FIXED_TARGET
            }
            oppositeTricks < OPPOSITE_TEAM_FIXED_TARGET -> {
                callingDelta = +bid
                oppositeDelta = -OPPOSITE_TEAM_FIXED_TARGET
            }
            else -> {
                callingDelta = +bid
                oppositeDelta = +OPPOSITE_TEAM_FIXED_TARGET
            }
        }

        val delta0 = if (callingTeam == 0) callingDelta else oppositeDelta
        val delta1 = if (callingTeam == 1) callingDelta else oppositeDelta
        val newScore0 = state.teamScores.first + delta0
        val newScore1 = state.teamScores.second + delta1
        val updatedScores = newScore0 to newScore1

        val summary = PureRoundScoreSummary(
            roundNumber = state.roundNumber,
            callingTeam = callingTeam,
            oppositeTeam = oppositeTeam,
            bid = bid,
            callingTricks = callingTricks,
            oppositeTricks = oppositeTricks,
            deltaTeam0 = delta0,
            deltaTeam1 = delta1,
            trumpSuit = state.trumpSuit ?: state.hiddenTrumpCard?.suit,
        )

        val nextDealerSeat = PureGameState.nextCounterClockwiseSeat(state.dealerSeat)
        val effectiveTarget = if (state.targetScore > 0) normalizeTargetScore(state.targetScore) else 50
        val reachedTarget = (newScore0 >= effectiveTarget || newScore1 >= effectiveTarget) &&
            newScore0 != newScore1
        val matchWinner = if (reachedTarget) (if (newScore0 > newScore1) 0 else 1) else null
        val nextPhase = if (reachedTarget) PureGamePhase.MATCH_OVER else PureGamePhase.ROUND_OVER

        val newState = state.copy(
            phase = nextPhase,
            dealerSeat = nextDealerSeat,
            currentTurnSeat = null,
            leadSuit = null,
            currentTrick = emptyList(),
            trickWinnerSeat = null,
            lastCompletedTrick = completedTrick,
            teamScores = updatedScores,
            winnerTeam = matchWinner,
            lastRoundSummary = summary,
            roundHistory = state.roundHistory + summary,
            moveHistory = state.moveHistory + action,
        )

        val events = ArrayList<DomainEvent>(3)
        events.add(
            DomainEvent.TrickCollected(
                completedTrickNumber = 13,
                winnerSeat = winnerSeat,
                nextTrickNumber = 13,
                isRoundOver = true,
            ),
        )
        events.add(
            DomainEvent.RoundEnded(
                roundNumber = state.roundNumber,
                summary = summary,
                teamScores = updatedScores,
                nextDealerSeat = nextDealerSeat,
            ),
        )
        if (matchWinner != null) {
            events.add(
                DomainEvent.MatchEnded(
                    winnerTeam = matchWinner,
                    teamScores = updatedScores,
                    roundNumber = state.roundNumber,
                ),
            )
        }
        return EngineResult.Success(newState = newState, domainEvents = events)
    }
}
