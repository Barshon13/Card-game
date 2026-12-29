package com.barshon.dak.network

import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakRules
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.LastCompletedTrick
import com.barshon.dak.engine.RevealStage
import com.barshon.dak.engine.RoundHistoryEntry
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.TeamId
import com.barshon.dak.engine.TrumpState

/**
 * Zero-dependency JSON wire protocol using Android SDK `org.json`
 * shared by both Firebase Realtime Database (`OnlineRoomManager`)
 * and Offline Nearby Connections (`NearbyBluetoothManager`).
 */
/** Offline-resume repair: completes pending transitions on decode. */
object DakResumeRepair {
    /**
     * Validates a decoded offline save and completes any pending transition
     * so resume always lands on a consistent, playable state (P0-6), or
     * returns null for a corrupt/inconsistent save (P1-13) so the caller
     * discards it and starts fresh. Pure and deterministic: the same save
     * always repairs to the same state, and cards already dealt/played are
     * never re-rolled.
     *
     * Traps completed here:
     *  (a) save during trick resolution (4 cards on the table, nobody's
     *      turn) -> trick is collected, winner leads the next trick (or the
     *      round summary is produced after trick 13);
     *  (b) save during the trump-reveal flip (bidder a card short) -> the
     *      hidden card is returned to the bidder's hand;
     *  (c) save right after trump hide / during deal waves 2-3 -> the
     *      remaining deck is dealt out in the exact packet order and trick
     *      play starts with the correct first leader.
     */
    internal fun repairOfflineResume(
        state: DakUiState,
        deck: List<Card>,
    ): Pair<DakUiState, List<Card>>? {
        if (state.phase == GamePhase.TITLE || state.phase == GamePhase.MATCH_OVER) return null
        if (state.roundNumber < 1) return null
        if (state.matchTargetScore !in 15..500) return null
        val tricksX = state.roundTricksWon[TeamId.X] ?: 0
        val tricksY = state.roundTricksWon[TeamId.Y] ?: 0
        if (tricksX !in 0..13 || tricksY !in 0..13) return null
        if (state.highestBid != null && state.highestBid !in 7..13) return null
        if (state.bids.values.any { it.action == BidActionType.BID && (it.amount == null || it.amount !in 7..13) }) {
            return null
        }
        // Round history must be a plausible completed-round sequence and
        // the cumulative points exactly its sum; a corrupt-but-plausible
        // save that disagrees with itself is discarded, not resumed.
        if (state.roundHistory.size > state.roundNumber) return null
        var sumX = 0
        var sumY = 0
        state.roundHistory.forEachIndexed { index, h ->
            if (h.roundNumber != index + 1 || h.bid !in 7..13) return null
            val callingDelta = if (h.callingTeam == TeamId.X) h.deltaX else h.deltaY
            val oppositeDelta = if (h.callingTeam == TeamId.X) h.deltaY else h.deltaX
            val plausible = (callingDelta == h.bid && oppositeDelta == 5) ||
                (callingDelta == h.bid && oppositeDelta == -5) ||
                (callingDelta == -h.bid && oppositeDelta == 5)
            if (!plausible) return null
            sumX += h.deltaX
            sumY += h.deltaY
        }
        // During a round the history holds only completed rounds; at the
        // summary it also holds the round just finished. Cumulative points
        // include the finished round only in the summary (or in a
        // trick-13 resolution save whose history was already appended).
        val pointsX = state.cumulativePoints[TeamId.X] ?: 0
        val pointsY = state.cumulativePoints[TeamId.Y] ?: 0
        val historyIncludesCurrent =
            state.roundHistory.lastOrNull()?.roundNumber == state.roundNumber
        if (historyIncludesCurrent) {
            if (pointsX != sumX || pointsY != sumY) return null
        } else {
            if (state.roundHistory.size != state.roundNumber - 1) return null
            if (pointsX != sumX || pointsY != sumY) return null
        }
        // Bidding order is fully determined by the dealer; any other
        // permutation is corrupt (it would strand the auction).
        if (state.biddingOrder != DakRules.getOrderStartingRightOf(state.dealerSeat)) {
            return null
        }
        if (state.currentBidderIndex !in 0..4) return null
        // Recorded bids must be exactly the seats that have acted, in
        // order, with strictly increasing bid amounts.
        val actedSeats = state.biddingOrder.take(state.currentBidderIndex.coerceAtMost(4))
        if (state.bids.keys != actedSeats.toSet()) return null
        var lastBidAmount = 6
        for (seat in actedSeats) {
            val entry = state.bids.getValue(seat)
            if (entry.seat != seat) return null
            if (entry.action == BidActionType.BID) {
                val amount = entry.amount ?: return null
                // Strictly increasing only while the auction is live; a
                // completed auction in a summary/escrow may carry the
                // next round's dealer (hence a rotated order).
                if ((state.phase == GamePhase.BIDDING ||
                        state.phase == GamePhase.DEALING_WAVE_1) &&
                    amount <= lastBidAmount
                ) {
                    return null
                }
                lastBidAmount = amount
            }
        }
        // Center cards / lead suit must agree with the authoritative plays.
        val playsForCenter = state.currentTrickPlays
        if (state.centerTrickCards != playsForCenter.associate { it.seat.seatIndex to it.card }) {
            return null
        }
        val expectedLead = playsForCenter.firstOrNull()?.card?.suit
        if (state.leadSuit != expectedLead) return null
        // Last completed trick must be internally consistent.
        state.lastCompletedTrick?.let { lt ->
            if (lt.plays.size != 4) return null
            if (lt.plays.map { it.seat }.toSet().size != 4) return null
            if (lt.winnerSeat.team != lt.winningTeam) return null
            if (lt.plays.none { it.seat == lt.winnerSeat }) return null
            for (i in 1 until lt.plays.size) {
                if (lt.plays[i].seat != lt.plays[i - 1].seat.nextRightSeat()) return null
            }
        }

        // ---- Card accounting: canonical ids, no duplicates anywhere. ----
        val hands = SeatId.entries.associateWith { state.hands[it].orEmpty() }
        val plays = state.currentTrickPlays
        val lastTrickCards = state.lastCompletedTrick?.plays?.map { it.card }.orEmpty()
        val inPlayCards = hands.values.flatten() + deck + plays.map { it.card }
        if (inPlayCards.any { !isCanonicalCard(it) }) return null
        if (inPlayCards.map { it.id }.toSet().size != inPlayCards.size) return null
        if (lastTrickCards.any { !isCanonicalCard(it) }) return null
        if (lastTrickCards.map { it.id }.toSet().size != lastTrickCards.size) return null
        // Already-collected cards must not reappear in a hand/deck/trick.
        if (lastTrickCards.any { lt -> inPlayCards.any { it.id == lt.id } }) return null
        if (plays.map { it.seat }.toSet().size != plays.size) return null
        // Trick plays must run consecutively in turn order from the leader.
        for (i in 1 until plays.size) {
            if (plays[i].seat != plays[i - 1].seat.nextRightSeat()) return null
        }

        val hidden = state.trump.hiddenCard
        if (hidden != null && !isCanonicalCard(hidden)) return null
        val hiddenInPlay = hidden != null && inPlayCards.any { it.id == hidden.id }
        val hiddenInLastTrick = hidden != null && lastTrickCards.any { it.id == hidden.id }
        // An unrevealed hidden card is set aside: it cannot be in a hand,
        // the deck, the current trick, or a completed trick.
        if (hidden != null && !state.trump.isRevealed && (hiddenInPlay || hiddenInLastTrick)) return null
        val hiddenSetAside = hidden != null && !hiddenInPlay && !hiddenInLastTrick

        val biddingOrder = state.biddingOrder

        // Baseline copy with every transient flag cleared; each phase below
        // fills in its own consistent turn/phase. Center cards are rebuilt
        // from the authoritative play list.
        val base = state.copy(
            hands = hands,
            biddingOrder = biddingOrder,
            matchTargetScore = state.matchTargetScore,
            remainingDeckCount = deck.size,
            dealFlights = emptyList(),
            selectedCardId = null,
            isWaitingForHostAck = false,
            isTrickResolving = false,
            trickResolution = null,
            isPaused = false,
            offlinePauseMenuOpen = false,
            offlineResumePromptOpen = false,
            matchWinnerTeam = null,
            rematchRequestedBySeats = emptySet(),
            centerTrickCards = plays.associate { it.seat.seatIndex to it.card },
            turnTimer = null,
            turnDeadlineEpochMs = 0L,
            trump = state.trump.copy(isAnimatingReveal = false),
        )

        return when (state.phase) {
            GamePhase.DEALING_WAVE_1, GamePhase.BIDDING ->
                repairBiddingResume(base, deck, hidden)
            GamePhase.HIDE_TRUMP, GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3 ->
                repairHideTrumpResume(base, deck, hidden, hiddenSetAside)
            GamePhase.TRICK_PLAY ->
                repairTrickPlayResume(base, deck, hidden, hiddenSetAside, tricksX, tricksY)
            GamePhase.ROUND_SUMMARY -> {
                if (deck.isNotEmpty() || plays.isNotEmpty()) return null
                if (hands.values.any { it.isNotEmpty() }) return null
                if (tricksX + tricksY != 13 || state.lastRoundScore == null) return null
                val score = state.lastRoundScore ?: return null
                if (score.callingTricks + score.oppositeTricks != 13) return null
                val callingTricks = if (score.callingTeam == TeamId.X) tricksX else tricksY
                if (score.callingTricks != callingTricks) return null
                val expected = DakRules.calculateRoundScore(
                    callingTeam = score.callingTeam,
                    bid = score.bid,
                    tricksWonX = tricksX,
                    tricksWonY = tricksY,
                    trumpSuit = score.trumpSuit,
                )
                if (expected.deltaX != score.deltaX || expected.deltaY != score.deltaY) return null
                val lastHistory = state.roundHistory.lastOrNull() ?: return null
                if (lastHistory.roundNumber != state.roundNumber ||
                    lastHistory.bid != score.bid ||
                    lastHistory.callingTeam != score.callingTeam ||
                    lastHistory.deltaX != score.deltaX ||
                    lastHistory.deltaY != score.deltaY
                ) {
                    return null
                }
                base.copy(
                    activeTurnSeat = null,
                    currentBidderSeat = null,
                    leadSuit = null,
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    remainingDeckCount = 0,
                ) to emptyList()
            }
            GamePhase.TITLE, GamePhase.MATCH_OVER -> null
        }
    }

    private fun repairBiddingResume(
        base: DakUiState,
        deck: List<Card>,
        hidden: Card?,
    ): Pair<DakUiState, List<Card>>? {
        // Wave-1/bidding saves must carry the full deal: 5 cards each plus
        // the 32 undealt. A partial wave-1 save (legacy, mid-animation) has
        // cards that exist nowhere in the save, so it cannot be resumed
        // faithfully — discard it instead of re-rolling a seen deal. New
        // saves are written as a complete stable snapshot before wave 1 is
        // shown, so resume always returns the same hands.
        if (hidden != null || base.currentTrickPlays.isNotEmpty()) return null
        if (deck.size != 32 || base.hands.values.any { it.size != 5 }) return null

        // Recompute the standing bid from the recorded bids so a corrupt
        // highestBid/highestBidder pair can never disagree with history.
        val bidEntries = base.bids.values.filter { it.action == BidActionType.BID }
        val topBid = bidEntries.maxByOrNull { it.amount ?: 0 }
        val highestBid = topBid?.amount
        val highestBidder = topBid?.seat

        if (base.currentBidderIndex >= 4) {
            // Bidding actually finished; the save caught the phase flip.
            val bidder = highestBidder ?: return null
            return base.copy(
                phase = GamePhase.HIDE_TRUMP,
                currentBidderIndex = 4,
                currentBidderSeat = null,
                highestBid = highestBid,
                highestBidder = bidder,
                activeTurnSeat = bidder,
                trump = TrumpState(),
                trickNumber = 0,
                leadSuit = null,
            ) to deck
        }
        val idx = base.currentBidderIndex
        if (idx !in 0..3) return null
        val turnSeat = base.biddingOrder[idx]
        return base.copy(
            phase = GamePhase.BIDDING,
            currentBidderIndex = idx,
            currentBidderSeat = turnSeat,
            highestBid = highestBid,
            highestBidder = highestBidder,
            activeTurnSeat = turnSeat,
            trump = TrumpState(),
            trickNumber = 0,
            leadSuit = null,
        ) to deck
    }

    private fun repairHideTrumpResume(
        base: DakUiState,
        deck: List<Card>,
        hidden: Card?,
        hiddenSetAside: Boolean,
    ): Pair<DakUiState, List<Card>>? {
        val bidder = base.highestBidder ?: return null
        if (base.highestBid == null) return null
        if (base.currentBidderIndex != 4 || base.bids.size != 4) return null
        val topBidEntry = base.bids.values.filter { it.action == BidActionType.BID }
            .maxByOrNull { it.amount ?: 0 } ?: return null
        if (topBidEntry.seat != bidder || topBidEntry.amount != base.highestBid) return null
        if (base.currentTrickPlays.isNotEmpty()) return null

        if (hidden == null) {
            // Still waiting for the bidder to choose: only valid pre-hide.
            if (base.phase != GamePhase.HIDE_TRUMP) return null
            if (deck.size != 32 || base.hands.values.any { it.size != 5 }) return null
            return base.copy(
                phase = GamePhase.HIDE_TRUMP,
                currentBidderIndex = 4,
                currentBidderSeat = null,
                activeTurnSeat = bidder,
                trump = TrumpState(),
                trickNumber = 0,
                leadSuit = null,
            ) to deck
        }

        // Trump already hidden (trap c): finish waves 2+3 from the saved
        // deck in the exact packet order the live deal uses — wave 2 gives
        // every seat up to base+4 in deal order, then wave 3 up to base+8
        // (bidder base 4, everyone else base 5). Cards already in hands
        // stay put; nothing is re-rolled.
        if (!hiddenSetAside || base.trump.isRevealed) return null
        val dealOrder = DakRules.getOrderStartingRightOf(base.dealerSeat)
        val newHands = SeatId.entries.associateWith { base.hands[it].orEmpty().toMutableList() }
        for (seat in SeatId.entries) {
            val baseSize = if (seat == bidder) 4 else 5
            if (newHands.getValue(seat).size !in baseSize..(baseSize + 8)) return null
        }
        val remaining = deck.toMutableList()
        for (waveTarget in listOf(4, 8)) {
            for (seat in dealOrder) {
                val baseSize = if (seat == bidder) 4 else 5
                while (newHands.getValue(seat).size < baseSize + waveTarget) {
                    if (remaining.isEmpty()) return null
                    newHands.getValue(seat).add(remaining.removeAt(0))
                }
            }
        }
        if (remaining.isNotEmpty()) return null

        val finalHands = SeatId.entries.associateWith { seat ->
            val hand = newHands.getValue(seat).toList()
            if (seat == base.localSeat) DakRules.sortHand(hand) else hand
        }
        return base.copy(
            phase = GamePhase.TRICK_PLAY,
            hands = finalHands,
            currentBidderIndex = 4,
            currentBidderSeat = null,
            // First leader is the seat right of the bidder, as in the
            // pure engine's TrumpSelected event.
            activeTurnSeat = bidder.nextRightSeat(),
            trump = TrumpState(
                hiddenCard = hidden,
                hiddenBy = bidder,
                isRevealed = false,
                currentTrickNumber = 1,
                revealStage = RevealStage.HIDDEN,
                isAnimatingReveal = false,
                cardInCenterSlot = true,
                suit = hidden.suit,
            ),
            trickNumber = 1,
            leadSuit = null,
            centerTrickCards = emptyMap(),
            currentTrickPlays = emptyList(),
            lastCompletedTrick = null,
            roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
            remainingDeckCount = 0,
        ) to emptyList()
    }

    private fun repairTrickPlayResume(
        base: DakUiState,
        deck: List<Card>,
        hidden: Card?,
        hiddenSetAside: Boolean,
        tricksX: Int,
        tricksY: Int,
    ): Pair<DakUiState, List<Card>>? {
        val bidder = base.highestBidder ?: return null
        val bid = base.highestBid ?: return null
        if (base.currentBidderIndex != 4 || base.bids.size != 4) return null
        val topBidEntry = base.bids.values.filter { it.action == BidActionType.BID }
            .maxByOrNull { it.amount ?: 0 } ?: return null
        if (topBidEntry.seat != bidder || topBidEntry.amount != bid) return null
        if (base.trump.hiddenBy != null && base.trump.hiddenBy != bidder) return null
        if (deck.isNotEmpty()) return null
        if (base.trickNumber !in 1..13) return null
        if (hidden == null) return null

        var hands = base.hands
        var trump = base.trump.copy(
            hiddenBy = bidder,
            suit = base.trump.suit ?: hidden.suit,
            isAnimatingReveal = false,
        )
        if (trump.suit != hidden.suit) return null

        // Trap (b): save during the reveal flip/glide — the card is marked
        // revealed but has not landed back in the bidder's hand yet.
        // Complete the return so the bidder is not a card short forever.
        val revealInFlight = trump.isRevealed && hiddenSetAside &&
            (trump.revealStage == RevealStage.FLIPPING ||
                trump.revealStage == RevealStage.GLIDING_BACK ||
                trump.cardInCenterSlot)
        // Trick 13 auto-reveal: a save in the tiny window after trick 12
        // was collected but before the auto-reveal fired (or mid-flip)
        // must still return the card before anyone plays trick 13.
        val trick13AutoReveal = base.trickNumber == 13 && hiddenSetAside &&
            (!trump.isRevealed || revealInFlight)
        if (revealInFlight || trick13AutoReveal) {
            val bidderHand = hands[bidder].orEmpty() + hidden
            hands = hands + (bidder to
                if (bidder == base.localSeat) DakRules.sortHand(bidderHand) else bidderHand)
            trump = trump.copy(
                isRevealed = true,
                revealedBy = trump.revealedBy ?: bidder,
                revealedOnTrick = trump.revealedOnTrick ?: base.trickNumber,
                revealStage = RevealStage.RETURNED,
                cardInCenterSlot = false,
                mustPlayRevealerSeat = if (trick13AutoReveal && !revealInFlight) {
                    null
                } else {
                    trump.mustPlayRevealerSeat
                },
            )
        } else if (trump.isRevealed) {
            trump = trump.copy(revealStage = RevealStage.RETURNED, cardInCenterSlot = false)
        } else {
            // Still hidden: the card must be the set-aside one.
            if (!hiddenSetAside) return null
            trump = trump.copy(
                revealStage = RevealStage.HIDDEN,
                cardInCenterSlot = true,
                revealedBy = null,
                revealedOnTrick = null,
                mustPlayRevealerSeat = null,
            )
        }
        trump = trump.copy(currentTrickNumber = base.trickNumber)

        // Hand sizes must match the trick number exactly: everyone started
        // trick N with 14-N cards, minus one if they already played, minus
        // one for the bidder while the trump card is still set aside.
        val plays = base.currentTrickPlays
        val playedSeats = plays.map { it.seat }.toSet()
        for (seat in SeatId.entries) {
            var expected = 14 - base.trickNumber
            if (seat in playedSeats) expected -= 1
            if (seat == bidder && !trump.isRevealed) expected -= 1
            if (hands[seat].orEmpty().size != expected) return null
        }

        val leadSuit = plays.firstOrNull()?.card?.suit
        val withTrump = base.copy(
            hands = hands,
            trump = trump,
            leadSuit = leadSuit,
            remainingDeckCount = 0,
        )

        if (plays.size == 4) {
            // Trap (a): save during trick resolution. Collect the trick
            // deterministically instead of resuming with 4 cards on the
            // table and nobody to move.
            val winner = DakRules.determineTrickWinner(
                plays,
                if (trump.isRevealed) trump.suit else null,
            ) ?: return null
            val winnerSeat = winner.seat
            // The live flow increments roundTricksWon when resolution
            // starts, so a genuine mid-resolution save already counts this
            // trick; only add it if the save somehow predates that.
            val counted = when (tricksX + tricksY) {
                base.trickNumber -> tricksX to tricksY
                base.trickNumber - 1 -> {
                    if (winnerSeat.team == TeamId.X) (tricksX + 1) to tricksY
                    else tricksX to (tricksY + 1)
                }
                else -> return null
            }
            val completed = LastCompletedTrick(
                trickNumber = base.trickNumber,
                plays = plays,
                winnerSeat = winnerSeat,
                winningTeam = winnerSeat.team,
            )
            val collected = withTrump.copy(
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
                leadSuit = null,
                lastCompletedTrick = completed,
                roundTricksWon = mapOf(TeamId.X to counted.first, TeamId.Y to counted.second),
                trump = trump.copy(mustPlayRevealerSeat = null),
            )
            if (base.trickNumber == 13) {
                // Produce the round summary the sweep would have led to.
                val score = DakRules.calculateRoundScore(
                    callingTeam = bidder.team,
                    bid = bid,
                    tricksWonX = counted.first,
                    tricksWonY = counted.second,
                    trumpSuit = trump.suit,
                )
                val history = if (base.roundHistory.lastOrNull()?.roundNumber == base.roundNumber) {
                    base.roundHistory
                } else {
                    base.roundHistory + RoundHistoryEntry(
                        roundNumber = base.roundNumber,
                        bid = bid,
                        callingTeam = bidder.team,
                        trumpSuit = trump.suit,
                        deltaX = score.deltaX,
                        deltaY = score.deltaY,
                    )
                }
                return collected.copy(
                    phase = GamePhase.ROUND_SUMMARY,
                    activeTurnSeat = null,
                    currentBidderSeat = null,
                    lastRoundScore = score,
                    cumulativePoints = mapOf(
                        TeamId.X to ((base.cumulativePoints[TeamId.X] ?: 0) + score.deltaX),
                        TeamId.Y to ((base.cumulativePoints[TeamId.Y] ?: 0) + score.deltaY),
                    ),
                    roundHistory = history,
                ) to emptyList()
            }
            val nextTrick = base.trickNumber + 1
            var nextTrump = collected.trump.copy(currentTrickNumber = nextTrick)
            var nextHands = collected.hands
            if (nextTrick == 13 && !nextTrump.isRevealed) {
                // The live flow auto-reveals before trick 13; mirror it so
                // the bidder leads/holds the returned card.
                val bidderHand = nextHands[bidder].orEmpty() + hidden
                nextHands = nextHands + (bidder to
                    if (bidder == base.localSeat) DakRules.sortHand(bidderHand) else bidderHand)
                nextTrump = nextTrump.copy(
                    isRevealed = true,
                    revealedBy = bidder,
                    revealedOnTrick = 13,
                    revealStage = RevealStage.RETURNED,
                    cardInCenterSlot = false,
                    mustPlayRevealerSeat = null,
                )
            }
            return collected.copy(
                hands = nextHands,
                trump = nextTrump,
                trickNumber = nextTrick,
                activeTurnSeat = winnerSeat,
            ) to emptyList()
        }

        // Normal mid-trick save: tricks won so far must be exactly the
        // completed tricks, and the turn is derived from the leader so a
        // stale/null activeTurnSeat can never strand the match.
        if (tricksX + tricksY != base.trickNumber - 1) return null
        val leader = plays.firstOrNull()?.seat
            ?: base.lastCompletedTrick?.winnerSeat
            ?: bidder.nextRightSeat()
        var turnSeat = leader
        repeat(plays.size) { turnSeat = turnSeat.nextRightSeat() }
        if (hands[turnSeat].orEmpty().isEmpty()) return null
        // Keep the must-play-trump restriction only while it still applies
        // to the player about to move in the reveal trick.
        val mustPlay = trump.mustPlayRevealerSeat?.takeIf {
            trump.isRevealed && it == turnSeat && trump.revealedOnTrick == base.trickNumber
        }
        return withTrump.copy(
            activeTurnSeat = turnSeat,
            trump = trump.copy(mustPlayRevealerSeat = mustPlay),
        ) to emptyList()
    }
}
 private fun isCanonicalCard(card: Card): Boolean = card.rank in 2..14 && card.id == card.suit.name.lowercase() + "-" + card.rank
