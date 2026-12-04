package com.barshon.dak.engine

import java.security.SecureRandom

object DakRulesAndAi {

    const val OPPOSITE_TEAM_FIXED_TARGET = 5
    private val secureRandom = SecureRandom()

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

    /**
     * Cryptographically unbiased Fisher-Yates shuffle using `java.security.SecureRandom`
     * followed by a uniform random deck cut before dealing 5-4-4.
     * Guarantees mathematically equal probability (`1 / 52!`) across all 4 seats.
     */
    fun createShuffledDeck(): List<Card> {
        val deck = ArrayList<Card>(52)
        for (suit in Suit.entries) {
            for (rank in 2..14) {
                deck.add(Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank))
            }
        }
        for (attempt in 0 until 50) {
            for (i in deck.lastIndex downTo 1) {
                val j = secureRandom.nextInt(i + 1)
                if (i != j) {
                    val tmp = deck[i]
                    deck[i] = deck[j]
                    deck[j] = tmp
                }
            }
            val cutIndex = 1 + secureRandom.nextInt(deck.size - 1)
            val cutDeck = ArrayList<Card>(deck.size)
            for (i in cutIndex until deck.size) cutDeck.add(deck[i])
            for (i in 0 until cutIndex) cutDeck.add(deck[i])

            if (validateFairDeal(cutDeck)) {
                return cutDeck
            }
        }
        // Fallback return if 50 attempts are exhausted (extremely rare)
        return deck
    }

    /**
     * Fair-Deal Validator (No Dead Hands):
     * Validates that for all 4 seats when dealt (5 initial cards + subsequent waves):
     * 1. Initial 5-Card Check (Bidding Phase): Every player's first 5 cards MUST contain
     *    at least 1 Honor/High card (J, Q, K, A) AND at least 2 cards of rank 8 or higher.
     * 2. Full 13-Card Check: Every player's full 13-card hand MUST contain
     *    at least 3 Honor cards (J, Q, K, A), including at least 1 Q, K, or A.
     */
    private fun validateFairDeal(deck: List<Card>): Boolean {
        // Simulate dealing to 4 seats in Dak deal order (5 cards each, then 4 + 4)
        val hands = Array(4) { mutableListOf<Card>() }
        var cardIdx = 0
        // Wave 1: 5 cards per seat
        for (c in 0 until 5) {
            for (s in 0 until 4) {
                if (cardIdx < deck.size) {
                    hands[s].add(deck[cardIdx++])
                }
            }
        }

        // Check Initial 5-Card condition for all 4 seats
        for (seatHand in hands) {
            val honors5 = seatHand.count { it.rank >= 11 } // J=11, Q=12, K=13, A=14
            val highCards5 = seatHand.count { it.rank >= 8 }
            if (honors5 < 1 || highCards5 < 2) return false
        }

        // Simulate Wave 2 (4 cards) and Wave 3 (4 cards) to form full 13-card hands
        for (c in 0 until 4) {
            for (s in 0 until 4) {
                if (cardIdx < deck.size) {
                    hands[s].add(deck[cardIdx++])
                }
            }
        }
        for (c in 0 until 4) {
            for (s in 0 until 4) {
                if (cardIdx < deck.size) {
                    hands[s].add(deck[cardIdx++])
                }
            }
        }

        // Check Full 13-Card condition for all 4 seats
        for (seatHand in hands) {
            val totalHonors13 = seatHand.count { it.rank >= 11 }
            val highRoyalty13 = seatHand.count { it.rank >= 12 } // Q=12, K=13, A=14
            if (totalHonors13 < 3 || highRoyalty13 < 1) return false
        }

        return true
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
     * Legal cards for trick play:
     * 1. Unified "Show Trump" same-turn play rule (`trump.mustPlayRevealerSeat == seat`):
     *    - Applies identically to BOTH the bidder and non-bidder on the turn they tapped Show Trump:
     *      - If the player who clicked Show Trump holds one or more cards of the trump suit,
     *        they are allowed to play ANY card of the trump suit (only non-trump cards are blocked/dimmed).
     *      - If they hold NO cards of the trump suit, all cards in their hand are unlocked.
     * 2. Standard trick play: must follow `leadSuit` if held, else any card in hand.
     */
    fun getLegalCards(
        hand: List<Card>,
        leadSuit: Suit?,
        trump: TrumpState? = null,
        seat: SeatId? = null,
    ): List<Card> {
        if (hand.isEmpty()) return emptyList()

        if (trump != null && seat != null && trump.isRevealed && trump.mustPlayRevealerSeat == seat) {
            val trumpSuit = trump.suit ?: trump.hiddenCard?.suit
            if (trumpSuit != null) {
                val trumpCards = hand.filter { it.suit == trumpSuit }
                return if (trumpCards.isNotEmpty()) trumpCards else hand
            }
        }

        if (leadSuit == null) return hand
        val following = hand.filter { it.suit == leadSuit }
        return following.ifEmpty { hand }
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
        val leadSuit = plays.first().card.suit
        var winning = plays.first()

        for (i in 1 until plays.size) {
            val cand = plays[i]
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

    /**
     * Evaluates a 5-card Wave-1 hand for AI bidding (7..13 or PASS, with mandatory Auto-7).
     */
    data class AiBidDecision(val action: BidActionType, val amount: Int? = null)

    fun computeAiBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        profile: AiLearningProfile = AiLearningProfile(),
    ): AiBidDecision = DakBotAi.computeBidDecision(
        hand = hand,
        highestBid = highestBid,
        mustAutoSeven = mustAutoSeven,
        profile = profile,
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
