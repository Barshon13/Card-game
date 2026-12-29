package com.barshon.dak.engine

/**
 * DakUiState <-> PureGameState conversion coordinator.
 * Pure functions: the ViewModel stays the single state owner and
 * passes its current pure snapshot in explicitly.
 */
object DakStateSync {
    /**
     * Synchronizes a `PureGameState` snapshot from `DakUiState` + `deck` whenever
     * an offline save is restored or an online sanitized public checkpoint is merged.
     */
    fun pureFromUi(
        ui: DakUiState,
        deck: List<Card>,
        prevPure: PureGameState,
    ): PureGameState {
        val purePhase = when (ui.phase) {
            GamePhase.TITLE, GamePhase.DEALING_WAVE_1 -> PureGamePhase.BIDDING
            GamePhase.BIDDING -> PureGamePhase.BIDDING
            GamePhase.HIDE_TRUMP -> PureGamePhase.SELECT_TRUMP
            GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3, GamePhase.TRICK_PLAY -> {
                if (ui.isTrickResolving || ui.trickResolution != null || ui.centerTrickCards.size >= 4) {
                    PureGamePhase.TRICK_COMPLETE
                } else {
                    PureGamePhase.PLAYING
                }
            }
            GamePhase.ROUND_SUMMARY -> PureGamePhase.ROUND_OVER
            GamePhase.MATCH_OVER -> PureGamePhase.MATCH_OVER
        }
        // M13: pure fallback is same-round only. Cross-round, an empty
        // UI hand means unknown/cleared — resurrecting the previous
        // round's pure hand poisoned legal-card filtering and any
        // later migration state. Same-round fallback is also limited
        // to pre-play phases (deal/bid/hide), where an empty UI hand
        // is animation lag; in trick play an empty hand can be real
        // (last card played) and must stay empty.
        val sameRoundAsPrevPure = prevPure.roundNumber == ui.roundNumber
        val handsByIdx = SeatId.entries.associate { s ->
            val uiCards = ui.hands[s].orEmpty()
            val fallbackCards = if (
                sameRoundAsPrevPure &&
                ui.phase in setOf(
                    GamePhase.DEALING_WAVE_1,
                    GamePhase.BIDDING,
                    GamePhase.HIDE_TRUMP,
                )
            ) {
                prevPure.hands[s.seatIndex].orEmpty()
            } else {
                emptyList()
            }
            s.seatIndex to (if (uiCards.isNotEmpty() || ui.phase == GamePhase.TITLE) uiCards else fallbackCards)
        }
        val biddingTurn = if (ui.phase == GamePhase.BIDDING) {
            (ui.currentBidderSeat ?: ui.biddingOrder.getOrNull(ui.currentBidderIndex))?.seatIndex
        } else {
            null
        }
        val passed = ui.bids.values
            .filter { it.action == BidActionType.PASS }
            .map { it.seat.seatIndex }
            .toSet()
        val pureBids = ui.bids.entries.associate { (s, b) ->
            s.seatIndex to PureBidRecord(
                seat = s.seatIndex,
                isPass = b.action == BidActionType.PASS,
                amount = b.amount,
                isForcedSeven = b.isAutoSeven,
            )
        }
        // Never let the masked placeholder (2 of spades) become a real
        // hidden trump in pure state: a later reveal would display it as
        // the trump card until a checkpoint corrected it.
        // M13: trump fallback only for provably the same trump — same
        // round, same hiddenBy/highest-bidder seat, same reveal state.
        val prevTrumpMatches = sameRoundAsPrevPure &&
            ui.trump.hiddenBy != null &&
            ui.trump.hiddenBy.seatIndex == prevPure.highestBidderSeat &&
            ui.trump.isRevealed == prevPure.isTrumpRevealed
        val realHiddenCard = ui.trump.hiddenCard?.takeIf { it.id != "hidden-masked" }
            ?: prevPure.hiddenTrumpCard?.takeIf { it.id != "hidden-masked" && prevTrumpMatches }
        val resolvedTrumpSuit = ui.trump.suit
            ?: realHiddenCard?.takeIf { it.id != "hidden-masked" }?.suit
            ?: prevPure.trumpSuit?.takeIf { prevTrumpMatches }

        return PureGameState(
            roundNumber = ui.roundNumber.coerceAtLeast(1),
            dealerSeat = ui.dealerSeat.seatIndex,
            phase = purePhase,
            hands = handsByIdx,
            biddingTurnSeat = biddingTurn,
            bidTurnIndex = ui.currentBidderIndex,
            highestBid = ui.highestBid,
            highestBidderSeat = ui.highestBidder?.seatIndex,
            passedSeats = passed,
            bidsBySeat = pureBids,
            trumpSuit = resolvedTrumpSuit,
            hiddenTrumpCard = realHiddenCard,
            isTrumpRevealed = ui.trump.isRevealed,
            trumpRevealedBySeat = ui.trump.revealedBy?.seatIndex,
            trumpRevealedOnTrick = ui.trump.revealedOnTrick
                ?: prevPure.trumpRevealedOnTrick?.takeIf { prevTrumpMatches },
            mustPlayTrumpSeat = ui.trump.mustPlayRevealerSeat?.seatIndex,
            currentTurnSeat = ui.activeTurnSeat?.seatIndex,
            trickNumber = ui.trickNumber,
            leadSuit = ui.leadSuit,
            currentTrick = ui.currentTrickPlays.map { PlayedCard(seat = it.seat.seatIndex, card = it.card) },
            trickWinnerSeat = ui.trickResolution?.winnerSeat?.seatIndex,
            lastCompletedTrick = ui.lastCompletedTrick?.let { lt ->
                PureCompletedTrick(
                    trickNumber = lt.trickNumber,
                    cards = lt.plays.map { PlayedCard(it.seat.seatIndex, it.card) },
                    winnerSeat = lt.winnerSeat.seatIndex,
                    winningTeam = if (lt.winningTeam == TeamId.X) 0 else 1,
                )
            },
            tricksWon = (ui.roundTricksWon[TeamId.X] ?: 0) to (ui.roundTricksWon[TeamId.Y] ?: 0),
            teamScores = (ui.cumulativePoints[TeamId.X] ?: 0) to (ui.cumulativePoints[TeamId.Y] ?: 0),
            targetScore = normalizeMatchTargetScore(ui.matchTargetScore),
            winnerTeam = ui.matchWinnerTeam?.let { if (it == TeamId.X) 0 else 1 },
            roundSeed = prevPure.roundSeed,
            deckQueue = deck.toList(),
            lastRoundSummary = prevPure.lastRoundSummary,
            roundHistory = prevPure.roundHistory,
            moveHistory = prevPure.moveHistory,
        )
    }

    /**
     * Maps a deterministically replayed `PureGameState` (from `DakPureEngine.replay(...)` in `< 1ms`)
     * directly into `DakUiState` for instant 45-second reconnects and desync recovery.
     */
    fun uiFromPure(
        ui: DakUiState,
        pure: PureGameState,
        mySeat: SeatId,
    ): DakUiState {
        val uiPhase = when (pure.phase) {
            PureGamePhase.DEAL_5, PureGamePhase.BIDDING -> GamePhase.BIDDING
            PureGamePhase.SELECT_TRUMP -> GamePhase.HIDE_TRUMP
            PureGamePhase.DEAL_8, PureGamePhase.PLAYING, PureGamePhase.TRICK_COMPLETE -> GamePhase.TRICK_PLAY
            PureGamePhase.ROUND_OVER -> GamePhase.ROUND_SUMMARY
            PureGamePhase.MATCH_OVER -> GamePhase.MATCH_OVER
        }
        val handsMap = SeatId.entries.associateWith { s ->
            val raw = pure.hands[s.seatIndex].orEmpty()
            if (s == mySeat) DakRules.sortHand(raw) else raw
        }
        val bidsMap = pure.bidsBySeat.entries.associate { (seatIdx, rec) ->
            val seat = SeatId.fromIndex(seatIdx)
            seat to BidEntry(
                seat = seat,
                action = if (rec.isPass) BidActionType.PASS else BidActionType.BID,
                amount = rec.amount,
                isAutoSeven = rec.isForcedSeven,
            )
        }
        val bidderSeat = pure.highestBidderSeat?.let { SeatId.fromIndex(it) }
        val hiddenCardForUi = when {
            pure.hiddenTrumpCard == null -> null
            pure.isTrumpRevealed || bidderSeat == mySeat || ui.privateRoom.isHost -> pure.hiddenTrumpCard
            else -> Card("hidden-masked", Suit.SPADES, 2)
        }
        val suitForUi = when {
            pure.isTrumpRevealed || bidderSeat == mySeat || ui.privateRoom.isHost -> pure.trumpSuit
            else -> null
        }
        val trumpState = TrumpState(
            hiddenCard = hiddenCardForUi,
            hiddenBy = bidderSeat,
            isRevealed = pure.isTrumpRevealed,
            revealedBy = pure.trumpRevealedBySeat?.let { SeatId.fromIndex(it) },
            revealedOnTrick = pure.trumpRevealedOnTrick,
            currentTrickNumber = pure.trickNumber.coerceAtLeast(1),
            mustPlayRevealerSeat = pure.mustPlayTrumpSeat?.let { SeatId.fromIndex(it) },
            revealStage = when {
                pure.hiddenTrumpCard == null -> RevealStage.NONE
                pure.isTrumpRevealed -> RevealStage.RETURNED
                else -> RevealStage.HIDDEN
            },
            isAnimatingReveal = false,
            cardInCenterSlot = pure.hiddenTrumpCard != null && !pure.isTrumpRevealed,
            suit = suitForUi,
        )
        val centerCards = pure.currentTrick.associate { it.seat to it.card }
        val plays = pure.currentTrick.map { TrickPlay(SeatId.fromIndex(it.seat), it.card) }
        val dealer = SeatId.fromIndex(pure.dealerSeat)

        return ui.copy(
            phase = uiPhase,
            roundNumber = pure.roundNumber,
            dealerSeat = dealer,
            biddingOrder = DakRules.getOrderStartingRightOf(dealer),
            hands = handsMap,
            remainingDeckCount = pure.deckQueue.size,
            bids = bidsMap,
            highestBid = pure.highestBid,
            highestBidder = bidderSeat,
            currentBidderIndex = pure.bidTurnIndex,
            currentBidderSeat = pure.biddingTurnSeat?.let { SeatId.fromIndex(it) },
            activeTurnSeat = pure.currentTurnSeat?.let { SeatId.fromIndex(it) },
            trump = trumpState,
            trickNumber = pure.trickNumber,
            leadSuit = pure.leadSuit,
            centerTrickCards = centerCards,
            currentTrickPlays = plays,
            isTrickResolving = pure.phase == PureGamePhase.TRICK_COMPLETE,
            roundTricksWon = mapOf(
                TeamId.X to pure.tricksWon.first,
                TeamId.Y to pure.tricksWon.second,
            ),
            cumulativePoints = mapOf(
                TeamId.X to pure.teamScores.first,
                TeamId.Y to pure.teamScores.second,
            ),
            matchTargetScore = normalizeMatchTargetScore(pure.targetScore),
            matchWinnerTeam = pure.winnerTeam?.let { if (it == 0) TeamId.X else TeamId.Y },
        )
    }

}
