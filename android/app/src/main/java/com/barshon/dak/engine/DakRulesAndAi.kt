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

    /**
     * Brand-new 52-card deck + Deep Multi-Stage Casino Shuffle using a fresh `java.security.SecureRandom`:
     * - 7 full passes of unbiased Fisher-Yates shuffle interleaved with simulated uneven Riffle Shuffles (24..28 split, 1..3 card interleaving)
     * - Random Cut (10..42)
     * - Validated inside up to 100 attempts against 5+4+4 packet distribution, Fair-Deal checks, no 4-Aces, and Anti-Repeat (< 7 shared cards).
     */
    fun createShuffledDeck(
        previousHands: Map<SeatId, Set<String>> = emptyMap(),
        dealerSeat: SeatId = SeatId.SOUTH,
    ): List<Card> {
        val rng = SecureRandom()
        var lastCandidate: List<Card> = emptyList()

        for (attempt in 0 until 100) {
            // Always construct a brand-new 52-card deck list (never mutate/reuse an old deck)
            val deck = ArrayList<Card>(52)
            for (suit in Suit.entries) {
                for (rank in 2..14) {
                    deck.add(Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank))
                }
            }

            // 7 full passes of Fisher-Yates interleaved with simulated Riffle Shuffles
            var working = deck
            repeat(7) {
                for (i in working.lastIndex downTo 1) {
                    val j = rng.nextInt(i + 1)
                    if (i != j) {
                        val tmp = working[i]
                        working[i] = working[j]
                        working[j] = tmp
                    }
                }
                working = simulateRiffleShuffle(working, rng)
            }

            // Random Cut in [10..42]
            val cutIndex = 10 + rng.nextInt(33) // 10..42
            val cutDeck = ArrayList<Card>(52)
            for (i in cutIndex until working.size) cutDeck.add(working[i])
            for (i in 0 until cutIndex) cutDeck.add(working[i])
            lastCandidate = cutDeck

            if (validateFairDeal(cutDeck, previousHands, dealerSeat)) {
                return cutDeck
            }
        }
        return lastCandidate.ifEmpty {
            buildList(52) {
                for (suit in Suit.entries) {
                    for (rank in 2..14) add(Card("${suit.name.lowercase()}-$rank", suit, rank))
                }
            }
        }
    }

    /**
     * Simulates an authentic physical Riffle Shuffle:
     * uneven split around midpoint (24..28 cards) and random 1..3 card interleaving.
     */
    private fun simulateRiffleShuffle(deck: ArrayList<Card>, rng: SecureRandom): ArrayList<Card> {
        val split = 24 + rng.nextInt(5) // 24..28
        var leftIdx = 0
        var rightIdx = split
        val result = ArrayList<Card>(deck.size)
        var takeFromLeft = rng.nextBoolean()

        while (leftIdx < split || rightIdx < deck.size) {
            if (takeFromLeft && leftIdx < split) {
                val burst = (1 + rng.nextInt(3)).coerceAtMost(split - leftIdx)
                repeat(burst) { result.add(deck[leftIdx++]) }
            } else if (!takeFromLeft && rightIdx < deck.size) {
                val burst = (1 + rng.nextInt(3)).coerceAtMost(deck.size - rightIdx)
                repeat(burst) { result.add(deck[rightIdx++]) }
            } else if (leftIdx < split) {
                val burst = (1 + rng.nextInt(3)).coerceAtMost(split - leftIdx)
                repeat(burst) { result.add(deck[leftIdx++]) }
            } else {
                val burst = (1 + rng.nextInt(3)).coerceAtMost(deck.size - rightIdx)
                repeat(burst) { result.add(deck[rightIdx++]) }
            }
            takeFromLeft = !takeFromLeft
        }
        return result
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
     * Fair-Deal Validator & Anti-Repeat Guard (No Dead Hands):
     * Evaluates contiguous 5+4+4 packets for all 4 seats identically:
     * 1. Initial 5-card Packet 1: >= 1 Honor (J, Q, K, A) AND >= 2 cards >= 8.
     * 2. Full 13-card hand: >= 3 Honors (J, Q, K, A), >= 1 Royalty (Q, K, A), and < 4 Aces (no single seat gets all 4 Aces).
     * 3. Anti-Repeat: no seat shares >= 7 cards with its previous round's 13-card hand.
     */
    private fun validateFairDeal(
        deck: List<Card>,
        previousHands: Map<SeatId, Set<String>>,
        dealerSeat: SeatId,
    ): Boolean {
        if (deck.size < 52) return false
        val handsBySeat = previewPacketDealtHands(deck, dealerSeat)
        if (handsBySeat.size != 4) return false

        for ((seat, fullHand) in handsBySeat) {
            // Check Initial 5-card Packet 1
            val wave1 = fullHand.subList(0, 5)
            val honors5 = wave1.count { it.rank >= 11 }
            val highCards5 = wave1.count { it.rank >= 8 }
            if (honors5 < 1 || highCards5 < 2) return false

            // Check Full 13-card Hand
            val totalHonors13 = fullHand.count { it.rank >= 11 }
            val royalty13 = fullHand.count { it.rank >= 12 }
            val aces13 = fullHand.count { it.rank == 14 }
            if (totalHonors13 < 3 || royalty13 < 1 || aces13 >= 4) return false

            // Anti-Repeat Guard against previous round's 13 cards
            val prevSet = previousHands[seat]
            if (!prevSet.isNullOrEmpty()) {
                val sharedCount = fullHand.count { it.id in prevSet }
                if (sharedCount >= 7) return false
            }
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
