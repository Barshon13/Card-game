package com.barshon.dak.engine

import java.security.SecureRandom

object DakRulesAndAi {

    const val OPPOSITE_TEAM_FIXED_TARGET = 5

    val QUICK_CHAT_REACTIONS = listOf(
        "🔥 Nice move!",
        "😎 Too easy!",
        "👏 Well played!",
        "🍀 Good luck!",
        "⚡ Hurry up!",
        "😂 Haha!",
        "😱 What a play!",
        "🤝 Good partner!",
        "💪 Let's go!",
        "🏆 GG!",
    )

    val QUICK_CHAT_REACTIONS_BENGALI = listOf(
        "🔥 দারুণ চাল!",
        "🃏 তুরুপ দেখাও",
        "⚡ তাড়াতাড়ি খেলো",
        "👏 ভালো খেলেছো!",
        "🔁 আরেকটা ম্যাচ?",
        "😎 খুব সহজ!",
        "😂 হাহা!",
        "🤝 দারুণ পার্টনার!",
    )

    /**
     * Brand-new 52-card deck shuffled using pure, unbiased multi-pass `SecureRandom`
     * Fisher-Yates + Riffle Shuffle + Random Cut (via `DeckEngine`).
     * Fair trump distribution is enforced symmetrically AFTER trump selection on the remaining 32 cards.
     */
    fun createShuffledDeck(
        previousHands: Map<SeatId, Set<String>> = emptyMap(),
        dealerSeat: SeatId = SeatId.SOUTH,
    ): List<Card> {
        // Check purely unbiased deck; avoid identical repeats only on rare consecutive hands without suit bias
        var deck = DeckEngine.createUnbiasedShuffledDeck()
        if (previousHands.isNotEmpty()) {
            repeat(5) {
                val hands = previewPacketDealtHands(deck, dealerSeat)
                val highOverlap = hands.any { (seat, cards) ->
                    val prev = previousHands[seat] ?: return@any false
                    cards.count { it.id in prev } >= 9
                }
                if (!highOverlap) return deck
                deck = DeckEngine.createUnbiasedShuffledDeck()
            }
        }
        return deck
    }

    /**
     * Extracts exact 13-card hands dealt in contiguous `5 + 4 + 4` whole packets starting from `(dealer + 1) % 4`:
     * Packet 1 (5): [0..4], [5..9], [10..14], [15..19]
     * Packet 2 (4): [20..23], [24..27], [28..31], [32..35]
     * Packet 3 (4): [36..39], [40..43], [44..47], [48..51]
     */
    fun previewPacketDealtHands(deck: List<Card>, dealerSeat: SeatId): Map<SeatId, List<Card>> {
        if (deck.size < 52) return emptyMap()
        val dealOrder = getOrderStartingRightOf(dealerSeat)
        val hands = Array(4) { ArrayList<Card>(13) }
        var idx = 0
        for (p in 0 until 4) {
            repeat(5) { hands[p].add(deck[idx++]) }
        }
        for (p in 0 until 4) {
            repeat(4) { hands[p].add(deck[idx++]) }
        }
        for (p in 0 until 4) {
            repeat(4) { hands[p].add(deck[idx++]) }
        }
        return dealOrder.mapIndexed { i, seat -> seat to hands[i] }.toMap()
    }

    /**
     * Sorts human hand cleanly in alternating Black-Red-Black-Red suit order, high-to-low rank.
     */
    fun sortHand(cards: List<Card>): List<Card> =
        cards.sortedWith(compareBy<Card> { it.suit.sortOrder }.thenByDescending { it.rank })

    /**
     * Exact Dak right-hand order starting from the seat to the right of `anchor`.
     */
    fun getOrderStartingRightOf(anchor: SeatId): List<SeatId> {
        val first = anchor.nextRightSeat()
        val second = first.nextRightSeat()
        val third = second.nextRightSeat()
        val fourth = third.nextRightSeat()
        return listOf(first, second, third, fourth)
    }

    /**
     * Legal cards for trick play — delegates directly to `DakPureEngine.computeLegalPlayableCardsForHand(...)`
     * so UI card dimming, Bot AI, and pure engine validation are 100% identical.
     */
    fun getLegalCards(
        hand: List<Card>,
        leadSuit: Suit?,
        trump: TrumpState? = null,
        seat: SeatId? = null,
    ): List<Card> {
        return DakPureEngine.computeLegalPlayableCardsForHand(
            hand = hand,
            seat = seat?.seatIndex,
            leadSuit = leadSuit,
            trumpSuit = trump?.suit ?: trump?.hiddenCard?.suit,
            isTrumpRevealed = trump?.isRevealed ?: false,
            highestBidderSeat = trump?.hiddenBy?.seatIndex,
            trumpRevealedBySeat = trump?.revealedBy?.seatIndex,
            trumpRevealedOnTrick = trump?.revealedOnTrick,
            mustPlayTrumpSeat = trump?.mustPlayRevealerSeat?.seatIndex,
            currentTrickNumber = trump?.currentTrickNumber ?: 1,
        )
    }

    /**
     * True iff the player is allowed to trigger Show Trump:
     * - Trump is still hidden with a hidden card
     * - A lead suit exists on the current trick
     * - Player holds NO cards of the lead suit
     */
    fun canTriggerShowTrump(hand: List<Card>, leadSuit: Suit?, trump: TrumpState): Boolean {
        if (trump.isRevealed || trump.hiddenCard == null) return false
        if (leadSuit == null) return false
        return hand.none { it.suit == leadSuit }
    }

    /**
     * Continuously determines which play is currently winning the trick
     * (Lead Suit rules + Revealed Trump Suit if trump has been revealed).
     */
    fun determineTrickWinner(plays: List<TrickPlay>, activeTrumpSuit: Suit?): TrickPlay? {
        if (plays.isEmpty()) return null
        val pureWinner = DakPureEngine.evaluateTrickWinner(
            trick = plays.map { PlayedCard(seat = it.seat.seatIndex, card = it.card) },
            activeTrumpSuit = activeTrumpSuit,
        ) ?: return plays.first()
        return plays.firstOrNull { it.seat.seatIndex == pureWinner.seat && it.card.id == pureWinner.card.id }
            ?: plays.first()
    }

    /**
     * Evaluates a 5-card Wave-1 hand for AI bidding (7..13 or PASS, with mandatory Auto-7).
     */
    data class AiBidDecision(val action: BidActionType, val amount: Int? = null)

    fun computeAiBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        profile: AiLearningProfile = AiLearningProfile(),
        mySeat: SeatId? = null,
        highestBidderSeat: SeatId? = null,
    ): AiBidDecision = DakBotAi.computeBidDecision(
        hand = hand,
        highestBid = highestBid,
        mustAutoSeven = mustAutoSeven,
        profile = profile,
        mySeat = mySeat,
        highestBidderSeat = highestBidderSeat,
    )

    /**
     * AI selects the strongest suit's lowest-safe card to hide as Hidden Trump.
     */
    fun chooseAiHiddenTrumpCard(hand: List<Card>): Card? = DakBotAi.chooseHiddenTrumpCard(hand)

    sealed class AiTrickDecision {
        data object ShowTrump : AiTrickDecision()
        data class PlayCard(val card: Card) : AiTrickDecision()
    }

    /**
     * Smart 2v2 partner-aware trick-play AI (strictly obeys Show Trump Case A & Case B rules).
     */
    fun computeAiTrickDecision(
        seat: SeatId,
        hand: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        callingTeam: TeamId?,
        trickNumber: Int = 1,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        profile: AiLearningProfile = AiLearningProfile(),
        bidAmount: Int? = null,
        bidderSeat: SeatId? = null,
        roundTricksWon: Map<TeamId, Int> = emptyMap(),
    ): AiTrickDecision = DakBotAi.computeTrickDecision(
        seat = seat,
        hand = hand,
        currentTrickPlays = currentTrickPlays,
        leadSuit = leadSuit,
        trump = trump,
        callingTeam = callingTeam,
        trickNumber = trickNumber,
        memory = memory,
        profile = profile,
        bidAmount = bidAmount,
        bidderSeat = bidderSeat,
        roundTricksWon = roundTricksWon,
    )

    /**
     * Exact Dak 2v2 "Bid vs 5" round scoring formula.
     */
    fun calculateRoundScore(
        callingTeam: TeamId,
        bid: Int,
        tricksWonX: Int,
        tricksWonY: Int,
        trumpSuit: Suit?,
    ): RoundScoreResult {
        val oppositeTeam = callingTeam.opposite()
        val callingTricks = if (callingTeam == TeamId.X) tricksWonX else tricksWonY
        val oppositeTricks = if (oppositeTeam == TeamId.X) tricksWonX else tricksWonY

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

        val deltaX = if (callingTeam == TeamId.X) callingDelta else oppositeDelta
        val deltaY = if (callingTeam == TeamId.Y) callingDelta else oppositeDelta

        return RoundScoreResult(
            callingTeam = callingTeam,
            oppositeTeam = oppositeTeam,
            bid = bid,
            callingTricks = callingTricks,
            oppositeTricks = oppositeTricks,
            deltaX = deltaX,
            deltaY = deltaY,
            trumpSuit = trumpSuit,
        )
    }
}
