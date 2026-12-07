package com.barshon.dak.engine

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Lightweight on-device self-learning weights persisted across sessions.
 * Silently adapts from observed human bids, trump-reveal timings, and trick leads
 * in both Offline and Online matches.
 */
@Immutable
data class AiLearningProfile(
    val bidAggressionWeight: Float = 1.0f,    // 0.80f..1.22f
    val trumpRevealThreshold: Float = 0.50f,  // 0.25f..0.78f (lower = reveal earlier)
    val leadHighCardWeight: Float = 1.0f,     // 0.78f..1.26f
    val matchesObserved: Int = 0,
) {
    fun toJson(): String = JSONObject().apply {
        put("bidAggressionWeight", bidAggressionWeight.toDouble())
        put("trumpRevealThreshold", trumpRevealThreshold.toDouble())
        put("leadHighCardWeight", leadHighCardWeight.toDouble())
        put("matchesObserved", matchesObserved)
    }.toString()

    companion object {
        fun fromJson(json: String?): AiLearningProfile {
            if (json.isNullOrBlank()) return AiLearningProfile()
            return runCatching {
                val obj = JSONObject(json)
                AiLearningProfile(
                    bidAggressionWeight = obj.optDouble("bidAggressionWeight", 1.0).toFloat().coerceIn(0.80f, 1.22f),
                    trumpRevealThreshold = obj.optDouble("trumpRevealThreshold", 0.50).toFloat().coerceIn(0.25f, 0.78f),
                    leadHighCardWeight = obj.optDouble("leadHighCardWeight", 1.0).toFloat().coerceIn(0.78f, 1.26f),
                    matchesObserved = obj.optInt("matchesObserved", 0).coerceAtLeast(0),
                )
            }.getOrDefault(AiLearningProfile())
        }
    }
}

/**
 * Perfect round-level card-counting & void-inference memory.
 * Strictly tracks public plays (all 52 cards as played) — never peeks at unplayed hidden cards —
 * deduces confirmed voids whenever a seat fails to follow a lead suit, and records public lead suits
 * to deduce likely bidder trump length/suit.
 */
class RoundCardMemory {
    private val playedRanksBySuit: MutableMap<Suit, MutableSet<Int>> =
        Suit.entries.associateWith { mutableSetOf<Int>() }.toMutableMap()
    private val voidSeatsBySuit: MutableMap<Suit, MutableSet<SeatId>> =
        Suit.entries.associateWith { mutableSetOf<SeatId>() }.toMutableMap()
    private val seatSuitPlayCounts: MutableMap<SeatId, MutableMap<Suit, Int>> =
        SeatId.entries.associateWith { mutableMapOf<Suit, Int>() }.toMutableMap()
    private val seatLedSuits: MutableMap<SeatId, MutableSet<Suit>> =
        SeatId.entries.associateWith { mutableSetOf<Suit>() }.toMutableMap()
    private val seenCardIds = mutableSetOf<String>()

    fun reset() {
        Suit.entries.forEach { suit ->
            playedRanksBySuit[suit]?.clear()
            voidSeatsBySuit[suit]?.clear()
        }
        SeatId.entries.forEach { seat ->
            seatSuitPlayCounts[seat]?.clear()
            seatLedSuits[seat]?.clear()
        }
        seenCardIds.clear()
    }

    fun recordPlay(seat: SeatId, card: Card, leadSuit: Suit?) {
        if (seenCardIds.add(card.id)) {
            playedRanksBySuit.getOrPut(card.suit) { mutableSetOf() }.add(card.rank)
            val counts = seatSuitPlayCounts.getOrPut(seat) { mutableMapOf() }
            counts[card.suit] = (counts[card.suit] ?: 0) + 1
            if (leadSuit == null) {
                seatLedSuits.getOrPut(seat) { mutableSetOf() }.add(card.suit)
            }
        }
        if (leadSuit != null && card.suit != leadSuit) {
            voidSeatsBySuit.getOrPut(leadSuit) { mutableSetOf() }.add(seat)
        }
    }

    fun recordShowTrumpVoid(seat: SeatId, leadSuit: Suit?) {
        if (leadSuit != null) {
            voidSeatsBySuit.getOrPut(leadSuit) { mutableSetOf() }.add(seat)
        }
    }

    fun snapshot(): CardMemorySnapshot {
        return CardMemorySnapshot(
            playedRanksBySuit = playedRanksBySuit.mapValues { (_, ranks) -> ranks.toSet() },
            voidSeatsBySuit = voidSeatsBySuit.mapValues { (_, seats) -> seats.toSet() },
            seatSuitPlayCounts = seatSuitPlayCounts.mapValues { (_, m) -> m.toMap() },
            seatLedSuits = seatLedSuits.mapValues { (_, s) -> s.toSet() },
        )
    }
}

@Immutable
data class CardMemorySnapshot(
    val playedRanksBySuit: Map<Suit, Set<Int>> = Suit.entries.associateWith { emptySet() },
    val voidSeatsBySuit: Map<Suit, Set<SeatId>> = Suit.entries.associateWith { emptySet() },
    val seatSuitPlayCounts: Map<SeatId, Map<Suit, Int>> = emptyMap(),
    val seatLedSuits: Map<SeatId, Set<Suit>> = emptyMap(),
) {
    fun totalPlayedCount(): Int = playedRanksBySuit.values.sumOf { it.size }

    fun trumpsPlayedCount(trumpSuit: Suit?): Int =
        if (trumpSuit == null) 0 else playedRanksBySuit[trumpSuit]?.size ?: 0

    fun unseenHigherCount(suit: Suit, rank: Int, myHand: List<Card>, knownHiddenCard: Card? = null): Int {
        val played = playedRanksBySuit[suit].orEmpty()
        val myRanks = myHand.asSequence().filter { it.suit == suit }.map { it.rank }.toSet()
        val hiddenRank = if (knownHiddenCard?.suit == suit) knownHiddenCard.rank else null
        var count = 0
        for (r in (rank + 1)..14) {
            if (r !in played && r !in myRanks && r != hiddenRank) {
                count++
            }
        }
        return count
    }

    fun isMasterCard(card: Card, myHand: List<Card>, knownHiddenCard: Card? = null): Boolean =
        unseenHigherCount(card.suit, card.rank, myHand, knownHiddenCard) == 0

    fun unseenHighHonors(suit: Suit, myHand: List<Card>, knownHiddenCard: Card? = null): List<Int> {
        val played = playedRanksBySuit[suit].orEmpty()
        val myRanks = myHand.asSequence().filter { it.suit == suit }.map { it.rank }.toSet()
        val hiddenRank = if (knownHiddenCard?.suit == suit) knownHiddenCard.rank else null
        return listOf(14, 13, 12, 11).filter { it !in played && it !in myRanks && it != hiddenRank }
    }

    fun unseenCountInSuit(suit: Suit, myHand: List<Card>, knownHiddenCard: Card? = null): Int {
        val playedCount = playedRanksBySuit[suit]?.size ?: 0
        val myCount = myHand.count { it.suit == suit }
        val hiddenCount = if (knownHiddenCard?.suit == suit && myHand.none { it.id == knownHiddenCard.id }) 1 else 0
        return (13 - playedCount - myCount - hiddenCount).coerceAtLeast(0)
    }

    fun isSeatVoidIn(seat: SeatId, suit: Suit): Boolean =
        seat in voidSeatsBySuit[suit].orEmpty()

    fun opponentsLikelyHoldingSuit(mySeat: SeatId, suit: Suit, myHand: List<Card>, knownHiddenCard: Card? = null): Boolean {
        if (unseenCountInSuit(suit, myHand, knownHiddenCard) <= 0) return false
        val opp1 = mySeat.nextRightSeat()
        val opp2 = opp1.nextRightSeat().nextRightSeat()
        return !isSeatVoidIn(opp1, suit) || !isSeatVoidIn(opp2, suit)
    }

    fun anyOpponentVoidIn(mySeat: SeatId, suit: Suit): Boolean {
        val opp1 = mySeat.nextRightSeat()
        val opp2 = opp1.nextRightSeat().nextRightSeat()
        return isSeatVoidIn(opp1, suit) || isSeatVoidIn(opp2, suit)
    }

    fun partnerSeatOf(mySeat: SeatId): SeatId = mySeat.nextRightSeat().nextRightSeat()

    fun isPartnerVoidIn(mySeat: SeatId, suit: Suit): Boolean =
        isSeatVoidIn(partnerSeatOf(mySeat), suit)

    fun remainingSeatsAfterMe(mySeat: SeatId, currentTrickPlays: List<TrickPlay>): List<SeatId> {
        val playedSeats = currentTrickPlays.map { it.seat }.toSet() + mySeat
        val res = ArrayList<SeatId>(3)
        var s = mySeat.nextRightSeat()
        repeat(3) {
            if (s !in playedSeats) res.add(s)
            s = s.nextRightSeat()
        }
        return res
    }

    fun remainingOpponentsAfterMe(mySeat: SeatId, currentTrickPlays: List<TrickPlay>): List<SeatId> =
        remainingSeatsAfterMe(mySeat, currentTrickPlays).filter { it.team != mySeat.team }

    /**
     * True iff at least one unplayed opponent behind `mySeat` in the current trick is already
     * deduced void in `leadSuit` and could over-ruff in `activeTrumpSuit`.
     */
    fun canOpponentBehindOverRuff(
        mySeat: SeatId,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        activeTrumpSuit: Suit?,
        myHand: List<Card>,
        knownHiddenCard: Card? = null,
    ): Boolean {
        if (activeTrumpSuit == null || leadSuit == null || leadSuit == activeTrumpSuit) return false
        if (unseenCountInSuit(activeTrumpSuit, myHand, knownHiddenCard) <= 0) return false
        return remainingOpponentsAfterMe(mySeat, currentTrickPlays).any { opp ->
            isSeatVoidIn(opp, leadSuit) && !isSeatVoidIn(opp, activeTrumpSuit)
        }
    }

    /**
     * Deduces suspected hidden trump suit of an opponent bidder strictly from public plays
     * (suits they never led, aren't void in, and where unseen count remains substantial).
     */
    fun inferSuspectedBidderTrumpSuit(
        bidderSeat: SeatId?,
        activeTrumpSuit: Suit?,
        myHand: List<Card>,
        ownKnownHidden: Card? = null,
    ): Suit? {
        if (activeTrumpSuit != null) return activeTrumpSuit
        if (ownKnownHidden != null) return ownKnownHidden.suit
        if (bidderSeat == null) return null

        val ledByBidder = seatLedSuits[bidderSeat].orEmpty()
        val bidderPlays = seatSuitPlayCounts[bidderSeat].orEmpty()

        return Suit.entries
            .filter { suit -> !isSeatVoidIn(bidderSeat, suit) && unseenCountInSuit(suit, myHand, ownKnownHidden) > 0 }
            .maxByOrNull { suit ->
                var suspicion = unseenCountInSuit(suit, myHand, ownKnownHidden) * 3
                if (suit !in ledByBidder) suspicion += 12
                val timesPlayed = bidderPlays[suit] ?: 0
                if (timesPlayed == 0) suspicion += 6
                suspicion -= timesPlayed * 4
                suspicion
            }
    }

    /**
     * Infers expected remaining trumps held by the bidder once trump is known.
     */
    fun estimateBidderRemainingTrumps(
        bidderSeat: SeatId?,
        trumpSuit: Suit?,
        bidAmount: Int?,
        myHand: List<Card>,
        ownKnownHidden: Card? = null,
    ): Int {
        if (trumpSuit == null) return 0
        val unseenTrumps = unseenCountInSuit(trumpSuit, myHand, ownKnownHidden)
        if (unseenTrumps == 0 || bidderSeat == null || isSeatVoidIn(bidderSeat, trumpSuit)) return 0
        val bidderTrumpsPlayed = seatSuitPlayCounts[bidderSeat]?.get(trumpSuit) ?: 0
        val estimatedInitial = 4 + (((bidAmount ?: 8) - 7).coerceAtLeast(0) * 0.65).roundToInt()
        return (estimatedInitial - bidderTrumpsPlayed).coerceIn(1, unseenTrumps)
    }
}

/**
 * Silent per-round telemetry collector that learns from human decisions during
 * both Offline and Online matches and updates `AiLearningProfile` incrementally.
 */
class HumanBehaviorRoundObserver {
    private var humanBidderSeat: SeatId? = null
    private var humanBidAmount: Int? = null
    private var humanTrumpRevealerSeat: SeatId? = null
    private var humanTrumpRevealTrick: Int? = null
    private var humanHighLeadCount: Int = 0
    private var humanHighLeadWins: Int = 0
    private var humanLowLeadCount: Int = 0
    private var humanLowLeadWins: Int = 0
    private var currentTrickLeaderWasHuman: Boolean = false
    private var currentTrickLeadWasHigh: Boolean = false
    private var currentTrickLeaderTeam: TeamId? = null

    fun resetForNewRound() {
        humanBidderSeat = null
        humanBidAmount = null
        humanTrumpRevealerSeat = null
        humanTrumpRevealTrick = null
        humanHighLeadCount = 0
        humanHighLeadWins = 0
        humanLowLeadCount = 0
        humanLowLeadWins = 0
        currentTrickLeaderWasHuman = false
        currentTrickLeadWasHigh = false
        currentTrickLeaderTeam = null
    }

    fun observeWinningBid(bidderSeat: SeatId, bidAmount: Int, isHumanSeat: Boolean) {
        if (isHumanSeat) {
            humanBidderSeat = bidderSeat
            humanBidAmount = bidAmount
        }
    }

    fun observeTrumpReveal(revealerSeat: SeatId, trickNumber: Int, isHumanSeat: Boolean) {
        if (isHumanSeat && humanTrumpRevealTrick == null) {
            humanTrumpRevealerSeat = revealerSeat
            humanTrumpRevealTrick = trickNumber.coerceIn(1, 13)
        }
    }

    fun observeLeadCard(
        leaderSeat: SeatId,
        leadCard: Card,
        isHumanSeat: Boolean,
        wasMasterOrHigh: Boolean,
    ) {
        currentTrickLeaderWasHuman = isHumanSeat
        currentTrickLeadWasHigh = wasMasterOrHigh || leadCard.rank >= 13
        currentTrickLeaderTeam = leaderSeat.team
    }

    fun observeTrickWon(winningTeam: TeamId) {
        if (!currentTrickLeaderWasHuman) return
        val won = currentTrickLeaderTeam == winningTeam
        if (currentTrickLeadWasHigh) {
            humanHighLeadCount++
            if (won) humanHighLeadWins++
        } else {
            humanLowLeadCount++
            if (won) humanLowLeadWins++
        }
        currentTrickLeaderWasHuman = false
    }

    fun applyRoundLearning(
        current: AiLearningProfile,
        callingTeam: TeamId,
        bidMade: Boolean,
        callingDelta: Int,
        incrementMatchCount: Boolean,
    ): AiLearningProfile {
        var nextBidWeight = current.bidAggressionWeight
        var nextRevealThreshold = current.trumpRevealThreshold
        var nextLeadHighWeight = current.leadHighCardWeight

        val observedBid = humanBidAmount
        val bidderSeat = humanBidderSeat
        if (observedBid != null && bidderSeat != null && bidderSeat.team == callingTeam) {
            if (bidMade) {
                val targetAggression = when {
                    observedBid >= 10 -> 1.15f
                    observedBid >= 9 -> 1.09f
                    observedBid == 8 -> 1.03f
                    else -> 0.96f
                }
                nextBidWeight = lerp(nextBidWeight, targetAggression, 0.12f)
            } else {
                val targetAggression = if (observedBid >= 9) 0.90f else 0.94f
                nextBidWeight = lerp(nextBidWeight, targetAggression, 0.10f)
            }
        }

        val revealTrick = humanTrumpRevealTrick
        val revealerSeat = humanTrumpRevealerSeat
        if (revealTrick != null && revealerSeat != null) {
            val revealerTeamWonRound = if (revealerSeat.team == callingTeam) bidMade else callingDelta < 0
            if (revealerTeamWonRound) {
                val observedTimingNorm = ((revealTrick - 1) / 11f).coerceIn(0.25f, 0.78f)
                nextRevealThreshold = lerp(nextRevealThreshold, observedTimingNorm, 0.14f)
            }
        }

        if (humanHighLeadCount >= 2) {
            val highSuccessRate = humanHighLeadWins.toFloat() / humanHighLeadCount.toFloat()
            val targetLeadWeight = (0.82f + highSuccessRate * 0.42f).coerceIn(0.78f, 1.26f)
            nextLeadHighWeight = lerp(nextLeadHighWeight, targetLeadWeight, 0.12f)
        } else if (humanLowLeadCount >= 3) {
            val lowSuccessRate = humanLowLeadWins.toFloat() / humanLowLeadCount.toFloat()
            if (lowSuccessRate >= 0.55f) {
                nextLeadHighWeight = lerp(nextLeadHighWeight, 0.90f, 0.10f)
            }
        }

        return AiLearningProfile(
            bidAggressionWeight = nextBidWeight.coerceIn(0.80f, 1.22f),
            trumpRevealThreshold = nextRevealThreshold.coerceIn(0.25f, 0.78f),
            leadHighCardWeight = nextLeadHighWeight.coerceIn(0.78f, 1.26f),
            matchesObserved = current.matchesObserved + if (incrementMatchCount) 1 else 0,
        )
    }

    private fun lerp(start: Float, target: Float, alpha: Float): Float =
        start + (target - start) * alpha
}

/**
 * Hardcore / Grandmaster Pro 2v2 DAK AI engine (zero cheating):
 * 1. Exact expected-trick Wave-1 bidding (7..13) & highest-expectation hidden trump selection
 * 2. Complete 52-card counting, confirmed void deduction, and bidder trump inference
 * 3. Championship 2v2 positional play (opening leads, 2nd-low, 3rd-high, 4th-cheap/void-slough,
 *    smart Show-Trump timing, and over-ruff prevention when opponents behind are void)
 * 4. Time-budgeted (<15ms) determinized Endgame Minimax & Rollout solver for the final 5 tricks
 */
object DakBotAi {

    private data class SuitEvaluation(
        val suit: Suit,
        val suitCards: List<Card>,
        val trumpSuitScore: Double,
        val expectedTeamTricks: Double,
        val hasAce: Boolean,
        val hasKing: Boolean,
        val hasQueen: Boolean,
        val hasJack: Boolean,
    )

    private fun evaluateSuitAsTrump(hand: List<Card>, candidateSuit: Suit): SuitEvaluation {
        val suitGroups = hand.groupBy { it.suit }
        val trumpCards = suitGroups[candidateSuit].orEmpty()
        val suitCount = trumpCards.size

        val hasAce = trumpCards.any { it.rank == 14 }
        val hasKing = trumpCards.any { it.rank == 13 }
        val hasQueen = trumpCards.any { it.rank == 12 }
        val hasJack = trumpCards.any { it.rank == 11 }

        var sideAces = 0
        var protectedSideKings = 0
        var sideVoids = 0
        for (s in Suit.entries) {
            if (s == candidateSuit) continue
            val sc = suitGroups[s].orEmpty()
            if (sc.isEmpty()) {
                sideVoids++
            } else {
                if (sc.any { it.rank == 14 }) sideAces++
                if (sc.any { it.rank == 13 } && sc.size >= 2) protectedSideKings++
            }
        }

        val trumpSuitScore =
            (suitCount * 2.2) +
                (if (hasAce) 2.5 else 0.0) +
                (if (hasKing) 1.8 else 0.0) +
                (if (hasQueen) 1.2 else 0.0) +
                (if (hasJack) 0.7 else 0.0) +
                (sideAces * 1.0) +
                (sideVoids * 0.6)

        val projectedTrumps = suitCount + ((13 - suitCount) * 0.28)
        val topTrumpHonorBonus =
            (if (hasAce) 1.20 else 0.0) +
                (if (hasKing) 0.95 else 0.0) +
                (if (hasQueen) 0.65 else 0.0) +
                (if (hasJack) 0.30 else 0.0) +
                (if (hasAce && hasKing) 0.25 else 0.0) +
                when {
                    suitCount >= 5 -> 1.10
                    suitCount == 4 -> 0.45
                    else -> 0.0
                }
        val trumpTricks = kotlin.math.min(projectedTrumps, 4.5) * 0.75 + topTrumpHonorBonus
        val sideTricks = (sideAces * 0.9) + (protectedSideKings * 0.55)
        val totalExpectedTricks = trumpTricks + sideTricks + 1.5

        return SuitEvaluation(
            suit = candidateSuit,
            suitCards = trumpCards,
            trumpSuitScore = trumpSuitScore,
            expectedTeamTricks = totalExpectedTricks,
            hasAce = hasAce,
            hasKing = hasKing,
            hasQueen = hasQueen,
            hasJack = hasJack,
        )
    }

    private fun pickBestCandidateTrumpEval(hand: List<Card>): SuitEvaluation? {
        if (hand.isEmpty()) return null
        val suitGroups = hand.groupBy { it.suit }
        val hasMultiCardSuit = suitGroups.values.any { it.size >= 2 }
        val eligibleSuits = if (hasMultiCardSuit) {
            suitGroups.filterValues { it.size >= 2 }.keys.toList()
        } else {
            suitGroups.keys.toList()
        }
        return eligibleSuits.map { evaluateSuitAsTrump(hand, it) }.maxWithOrNull(
            compareBy<SuitEvaluation> { it.trumpSuitScore }
                .thenBy { it.suitCards.size }
                .thenBy { it.suitCards.maxOfOrNull { c -> c.rank } ?: 0 }
        )
    }

    /**
     * Pro Hidden Trump Suit Selection from initial 5 cards:
     * Scores each suit by length, A/K/Q/J honors, side Aces, and side voids,
     * strictly requiring `>= 2` cards in suit (never hiding a singleton) whenever any `>= 2` suit exists.
     */
    fun chooseHiddenTrumpCard(hand: List<Card>): Card? {
        if (hand.isEmpty()) return null
        val bestEval = pickBestCandidateTrumpEval(hand) ?: return hand.minByOrNull { it.rank }
        return bestEval.suitCards.minByOrNull { it.rank } ?: hand.first()
    }

    /**
     * Disciplined Realistic Expected-Trick Bidding (`7..13` or `PASS`, plus mandatory Auto-7):
     * - Opens `7` iff `floor(totalExpectedTricks) >= 7`
     * - Overbids (`8..13`) ONLY when `floor(totalExpectedTricks) >= currentBid + 1` AND AI holds
     *   `>= 3` trumps (or `A+K` of trump) in its initial 5 cards; otherwise `PASS`.
     */
    fun computeBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        profile: AiLearningProfile = AiLearningProfile(),
    ): DakRulesAndAi.AiBidDecision {
        if (mustAutoSeven) return DakRulesAndAi.AiBidDecision(BidActionType.BID, 7)
        if (hand.isEmpty()) return DakRulesAndAi.AiBidDecision(BidActionType.PASS)

        val bestEval = pickBestCandidateTrumpEval(hand) ?: return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        val initialTrumpCount = bestEval.suitCards.size
        val learnedAdj = if (profile.matchesObserved > 0) {
            ((profile.bidAggressionWeight.toDouble() - 1.0) * 0.8).coerceIn(-0.25, 0.25)
        } else {
            0.0
        }
        val expectedFloor = kotlin.math.floor(bestEval.expectedTeamTricks + learnedAdj).toInt()

        if (highestBid == null) {
            return if (expectedFloor >= 7) {
                DakRulesAndAi.AiBidDecision(BidActionType.BID, 7)
            } else {
                DakRulesAndAi.AiBidDecision(BidActionType.PASS)
            }
        }

        val nextBid = highestBid + 1
        val hasOverbidTrumpCore = initialTrumpCount >= 3 || (bestEval.hasAce && bestEval.hasKing)
        return if (nextBid in 8..13 && expectedFloor >= nextBid && hasOverbidTrumpCore) {
            DakRulesAndAi.AiBidDecision(BidActionType.BID, nextBid)
        } else {
            DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        }
    }

    /**
     * Queries `DakPureEngine.getLegalMoves(state, botSeat)` and selects the optimal legal `EngineAction`
     * for `botSeat`, guaranteeing that the Bot AI can NEVER generate an illegal move.
     */
    fun chooseEngineAction(
        state: PureGameState,
        botSeat: Int,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        profile: AiLearningProfile = AiLearningProfile(),
    ): EngineAction? {
        val legalMoves = DakPureEngine.getLegalMoves(state, botSeat)
        if (legalMoves.isEmpty()) return null

        val hand = state.hands[botSeat].orEmpty()
        val seatId = SeatId.fromIndex(botSeat)

        return when (state.phase) {
            PureGamePhase.BIDDING -> {
                val mustAutoSeven = DakPureEngine.isDealerForcedSeven(state, botSeat)
                val decision = computeBidDecision(
                    hand = hand,
                    highestBid = state.highestBid,
                    mustAutoSeven = mustAutoSeven,
                    profile = profile,
                )
                if (decision.action == BidActionType.BID && decision.amount != null) {
                    legalMoves.filterIsInstance<EngineAction.PlaceBid>()
                        .firstOrNull { it.bidAmount == decision.amount }
                        ?: legalMoves.filterIsInstance<EngineAction.PlaceBid>().firstOrNull()
                        ?: legalMoves.first()
                } else {
                    legalMoves.filterIsInstance<EngineAction.PassBid>().firstOrNull()
                        ?: legalMoves.first()
                }
            }

            PureGamePhase.SELECT_TRUMP -> {
                val chosenCard = chooseHiddenTrumpCard(hand)
                if (chosenCard != null) {
                    legalMoves.filterIsInstance<EngineAction.SelectTrump>()
                        .firstOrNull { it.cardId == chosenCard.id }
                        ?: legalMoves.first()
                } else {
                    legalMoves.first()
                }
            }

            PureGamePhase.PLAYING -> {
                val bidderSeatId = state.highestBidderSeat?.let(SeatId::fromIndex)
                val trumpState = TrumpState(
                    hiddenCard = state.hiddenTrumpCard,
                    hiddenBy = bidderSeatId,
                    isRevealed = state.isTrumpRevealed,
                    revealedBy = state.trumpRevealedBySeat?.let(SeatId::fromIndex),
                    revealedOnTrick = state.trumpRevealedOnTrick,
                    currentTrickNumber = state.trickNumber,
                    mustPlayRevealerSeat = state.mustPlayTrumpSeat?.let(SeatId::fromIndex),
                    suit = state.trumpSuit,
                )
                val trickPlays = state.currentTrick.map {
                    TrickPlay(seat = SeatId.fromIndex(it.seat), card = it.card)
                }
                val decision = computeTrickDecision(
                    seat = seatId,
                    hand = hand,
                    currentTrickPlays = trickPlays,
                    leadSuit = state.leadSuit,
                    trump = trumpState,
                    callingTeam = bidderSeatId?.team,
                    trickNumber = state.trickNumber.coerceAtLeast(1),
                    memory = memory,
                    profile = profile,
                    bidAmount = state.highestBid,
                    bidderSeat = bidderSeatId,
                    roundTricksWon = mapOf(
                        TeamId.X to state.tricksWon.first,
                        TeamId.Y to state.tricksWon.second,
                    ),
                )
                when (decision) {
                    is DakRulesAndAi.AiTrickDecision.ShowTrump -> {
                        legalMoves.filterIsInstance<EngineAction.RevealTrump>().firstOrNull()
                            ?: legalMoves.filterIsInstance<EngineAction.PlayCard>().firstOrNull()
                            ?: legalMoves.first()
                    }
                    is DakRulesAndAi.AiTrickDecision.PlayCard -> {
                        legalMoves.filterIsInstance<EngineAction.PlayCard>()
                            .firstOrNull { it.card.id == decision.card.id }
                            ?: legalMoves.filterIsInstance<EngineAction.PlayCard>().firstOrNull()
                            ?: legalMoves.first()
                    }
                }
            }

            PureGamePhase.TRICK_COMPLETE -> EngineAction.CollectTrick
            else -> legalMoves.firstOrNull()
        }
    }

    /**
     * Full Grandmaster 2v2 trick-play decision:
     * 1. Runs time-budgeted (<15ms) determinized Endgame Minimax/Rollout solver in Tricks 9..13 (`hand.size <= 5`)
     *    once trump is revealed (respecting all Show-Trump & void rules with zero cheating).
     * 2. Uses Championship positional heuristics + void/over-ruff deduction for early & mid-game tricks.
     */
    fun computeTrickDecision(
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
    ): DakRulesAndAi.AiTrickDecision {
        val myTeam = seat.team
        val legal = DakPureEngine.computeLegalPlayableCardsForHand(
            hand = hand,
            seat = seat.seatIndex,
            leadSuit = leadSuit,
            trumpSuit = trump.suit ?: trump.hiddenCard?.suit,
            isTrumpRevealed = trump.isRevealed,
            highestBidderSeat = trump.hiddenBy?.seatIndex,
            trumpRevealedBySeat = trump.revealedBy?.seatIndex,
            trumpRevealedOnTrick = trump.revealedOnTrick,
            mustPlayTrumpSeat = trump.mustPlayRevealerSeat?.seatIndex,
            currentTrickNumber = trickNumber.coerceAtLeast(1),
        )
        if (legal.isEmpty()) return DakRulesAndAi.AiTrickDecision.PlayCard(hand.first())

        val activeTrumpSuit = if (trump.isRevealed) (trump.suit ?: trump.hiddenCard?.suit) else null
        val ownKnownHidden = if (!trump.isRevealed && trump.hiddenBy == seat) trump.hiddenCard else null

        // Check Show-Trump trigger BEFORE returning single legal card if void in leadSuit & trump hidden
        if (!trump.isRevealed &&
            trump.hiddenCard != null &&
            leadSuit != null &&
            hand.none { it.suit == leadSuit }
        ) {
            val shouldReveal = evaluateShowTrumpTiming(
                seat = seat,
                myTeam = myTeam,
                hand = hand,
                currentTrickPlays = currentTrickPlays,
                leadSuit = leadSuit,
                trump = trump,
                callingTeam = callingTeam,
                trickNumber = trickNumber,
                memory = memory,
                profile = profile,
                ownKnownHidden = ownKnownHidden,
            )
            if (shouldReveal) {
                return DakRulesAndAi.AiTrickDecision.ShowTrump
            }
        }

        if (legal.size == 1) {
            return DakRulesAndAi.AiTrickDecision.PlayCard(legal.first())
        }

        // Fast Endgame Minimax / Rollout Solver for final 5 tricks when trump is revealed
        if (trump.isRevealed && activeTrumpSuit != null && hand.size in 2..5) {
            val heuristicFallback = chooseTacticalCard(
                seat = seat,
                myTeam = myTeam,
                hand = hand,
                legal = legal,
                currentTrickPlays = currentTrickPlays,
                leadSuit = leadSuit,
                trump = trump,
                activeTrumpSuit = activeTrumpSuit,
                ownKnownHidden = ownKnownHidden,
                callingTeam = callingTeam,
                bidderSeat = bidderSeat,
                bidAmount = bidAmount,
                memory = memory,
                profile = profile,
            )
            val solvedCard = EndgameSolver.findBestMove(
                mySeat = seat,
                myHand = hand,
                legal = legal,
                currentTrickPlays = currentTrickPlays,
                leadSuit = leadSuit,
                activeTrumpSuit = activeTrumpSuit,
                memory = memory,
                tieBreakerPreferred = heuristicFallback,
            )
            if (solvedCard != null && legal.any { it.id == solvedCard.id }) {
                return DakRulesAndAi.AiTrickDecision.PlayCard(solvedCard)
            }
            return DakRulesAndAi.AiTrickDecision.PlayCard(heuristicFallback)
        }

        val chosen = chooseTacticalCard(
            seat = seat,
            myTeam = myTeam,
            hand = hand,
            legal = legal,
            currentTrickPlays = currentTrickPlays,
            leadSuit = leadSuit,
            trump = trump,
            activeTrumpSuit = activeTrumpSuit,
            ownKnownHidden = ownKnownHidden,
            callingTeam = callingTeam,
            bidderSeat = bidderSeat,
            bidAmount = bidAmount,
            memory = memory,
            profile = profile,
        )
        val safeChosen = if (legal.any { it.id == chosen.id }) chosen else legal.first()
        return DakRulesAndAi.AiTrickDecision.PlayCard(safeChosen)
    }

    private fun evaluateShowTrumpTiming(
        seat: SeatId,
        myTeam: TeamId,
        hand: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit,
        trump: TrumpState,
        callingTeam: TeamId?,
        trickNumber: Int,
        memory: CardMemorySnapshot,
        profile: AiLearningProfile,
        ownKnownHidden: Card?,
    ): Boolean {
        val currentWinner = DakRulesAndAi.determineTrickWinner(currentTrickPlays, null)
        val partnerWinning = currentWinner != null && currentWinner.seat.team == myTeam
        val isLastToAct = currentTrickPlays.size == 3

        // Never waste Show Trump when partner is already winning securely!
        if (partnerWinning && currentWinner != null) {
            val partnerMaster = memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)
            if (isLastToAct || partnerMaster || currentWinner.card.rank >= 13) {
                return false
            }
            // In 3rd seat, if partner led Q/J/10 and 4th seat might beat, reveal only if bidder or aggressive
            if (currentTrickPlays.size == 2 && currentWinner.card.rank >= 11) {
                return false
            }
        }

        // If Bot is the bidder who hid trump:
        // Reveal to ruff opponent's winner (or protect partner's vulnerable <= 10 lead in 3rd seat),
        // provided we will have a trump card after our hidden card returns (which is guaranteed since we hid one!).
        if (trump.hiddenBy == seat) {
            return !partnerWinning || (currentTrickPlays.size == 2 && (currentWinner?.card?.rank ?: 0) <= 10)
        }

        // Non-bidder opponent winning trick: reveal to take control cleanly
        if (!partnerWinning) {
            // Slight learned hesitation on very early tricks (tricks 1..2) when callingTeam is our own team
            // and current opponent winner is below Queen so bidder keeps secrecy slightly longer if preferred
            val holdEarly = trickNumber <= 2 &&
                callingTeam == myTeam &&
                profile.trumpRevealThreshold >= 0.68f &&
                (currentWinner?.card?.rank ?: 0) < 12
            return !holdEarly
        }

        return currentTrickPlays.size == 2 &&
            (currentWinner?.card?.rank ?: 0) <= 9 &&
            profile.trumpRevealThreshold <= 0.42f
    }

    private fun chooseTacticalCard(
        seat: SeatId,
        myTeam: TeamId,
        hand: List<Card>,
        legal: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        activeTrumpSuit: Suit?,
        ownKnownHidden: Card?,
        callingTeam: TeamId?,
        bidderSeat: SeatId?,
        bidAmount: Int?,
        memory: CardMemorySnapshot,
        profile: AiLearningProfile,
    ): Card {
        // 1. LEADING A TRICK
        if (currentTrickPlays.isEmpty()) {
            return chooseBestLead(
                seat = seat,
                myTeam = myTeam,
                hand = hand,
                legal = legal,
                activeTrumpSuit = activeTrumpSuit,
                ownKnownHidden = ownKnownHidden,
                callingTeam = callingTeam,
                bidderSeat = bidderSeat,
                bidAmount = bidAmount,
                memory = memory,
                profile = profile,
            )
        }

        // 2. FOLLOWING / VOID IN TRICK
        val currentWinner = DakRulesAndAi.determineTrickWinner(currentTrickPlays, activeTrumpSuit)
        val partnerWinning = currentWinner != null && currentWinner.seat.team == myTeam
        val seatPosition = currentTrickPlays.size + 1 // 2=2nd, 3=3rd, 4=4th
        val isLastToAct = seatPosition == 4
        val hasLeadSuit = leadSuit != null && hand.any { it.suit == leadSuit }

        // 2A. MUST FOLLOW LEAD SUIT
        if (hasLeadSuit && leadSuit != null) {
            val asc = legal.sortedBy { it.rank }
            val winnerCutWithTrump = activeTrumpSuit != null &&
                currentWinner != null &&
                currentWinner.card.suit == activeTrumpSuit &&
                leadSuit != activeTrumpSuit

            if (partnerWinning && currentWinner != null) {
                val fourthSeat = seat.nextRightSeat()
                val fourthVoidInLead = memory.isSeatVoidIn(fourthSeat, leadSuit)
                val fourthCanRuff = activeTrumpSuit != null &&
                    leadSuit != activeTrumpSuit &&
                    fourthVoidInLead &&
                    !memory.isSeatVoidIn(fourthSeat, activeTrumpSuit) &&
                    memory.unseenCountInSuit(activeTrumpSuit, hand, ownKnownHidden) > 0
                val partnerMaster = memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)

                val partnerSafe = isLastToAct ||
                    winnerCutWithTrump ||
                    (partnerMaster && !fourthCanRuff) ||
                    (seatPosition == 3 && currentWinner.card.rank >= 13 && !fourthCanRuff)

                if (partnerSafe) {
                    // Partner winning safely -> conserve high cards, play lowest
                    return asc.first()
                }

                // 3rd Seat Third-Hand High: partner led low/medium; beat current winner & force 4th seat's Ace/highest!
                if (seatPosition == 3) {
                    val beatingPartner = asc.filter { it.rank > currentWinner.card.rank }
                    if (beatingPartner.isNotEmpty() && !fourthCanRuff) {
                        val highestInSuit = beatingPartner.last()
                        // If we hold touching top sequence (e.g. K-Q or Q-J), play lowest of the touching top honors!
                        return lowestOfTouchingTopGroup(asc, highestInSuit)
                    }
                }
                return asc.first()
            }

            // Opponent cut with trump on non-trump lead -> cannot overtake in follow-suit, dump lowest
            if (winnerCutWithTrump) {
                return asc.first()
            }

            val targetRank = currentWinner?.card?.rank ?: 0
            val beating = asc.filter { it.rank > targetRank }

            if (isLastToAct) {
                // 4th Seat: win as cheaply as possible if opponent is winning, else dump lowest
                return beating.firstOrNull() ?: asc.first()
            }

            if (seatPosition == 2) {
                // 2nd Seat: Second-Hand Low by default!
                // Only play high if holding a guaranteed master over opponent's high lead (e.g. Ace over K/Q)
                // or a promoted master in suit when 2nd seat needs to seize lead.
                val oppLedRank = currentTrickPlays.first().card.rank
                val beatingMaster = beating.firstOrNull { memory.isMasterCard(it, hand, ownKnownHidden) }
                if (beatingMaster != null && (oppLedRank >= 12 || (beatingMaster.rank == 14 && oppLedRank >= 11))) {
                    return beatingMaster
                }
                return asc.first()
            }

            // 3rd Seat & Opponent (2nd seat) overtook Partner's lead:
            if (beating.isNotEmpty()) {
                val fourthSeat = seat.nextRightSeat()
                val fourthCanRuff = activeTrumpSuit != null &&
                    leadSuit != activeTrumpSuit &&
                    memory.isSeatVoidIn(fourthSeat, leadSuit) &&
                    !memory.isSeatVoidIn(fourthSeat, activeTrumpSuit)
                if (!fourthCanRuff) {
                    val masterWin = beating.firstOrNull { memory.isMasterCard(it, hand, ownKnownHidden) }
                    if (masterWin != null) return masterWin
                    // Force 4th seat's highest card using lowest of top touching honors that beats 2nd seat
                    val highest = beating.last()
                    val thirdHandCard = lowestOfTouchingTopGroup(asc, highest)
                    if (thirdHandCard.rank > targetRank) return thirdHandCard
                }
                return beating.first()
            }

            return asc.first()
        }

        // 2B. VOID IN LEAD SUIT — UNIFIED SHOW-TRUMP SAME-TURN OR REGULAR RUFF / SLOUGH
        val myTrumps = if (activeTrumpSuit != null) {
            legal.filter { it.suit == activeTrumpSuit }.sortedBy { it.rank }
        } else {
            emptyList()
        }

        // Same-turn unified Show-Trump play: any trump card is legal if held (must beat winning trump if any)
        if (trump.isRevealed && trump.mustPlayRevealerSeat == seat && myTrumps.isNotEmpty() && activeTrumpSuit != null) {
            return chooseOptimalRuffCard(
                mySeat = seat,
                myTrumps = myTrumps,
                currentTrickPlays = currentTrickPlays,
                currentWinner = currentWinner,
                leadSuit = leadSuit,
                activeTrumpSuit = activeTrumpSuit,
                hand = hand,
                ownKnownHidden = ownKnownHidden,
                memory = memory,
            )
        }

        if (partnerWinning && currentWinner != null) {
            val partnerCutWithTrump = activeTrumpSuit != null && currentWinner.card.suit == activeTrumpSuit
            val partnerMaster = memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)
            val oppBehindVoidInLead = leadSuit != null && memory.remainingOpponentsAfterMe(seat, currentTrickPlays)
                .any { memory.isSeatVoidIn(it, leadSuit) }

            val partnerSafe = isLastToAct ||
                partnerCutWithTrump ||
                (partnerMaster && !oppBehindVoidInLead) ||
                (seatPosition == 3 && currentWinner.card.rank >= 13 && !oppBehindVoidInLead)

            if (partnerSafe || myTrumps.isEmpty()) {
                // Partner winning safely (especially 4th seat!) -> slough from 1-2 card weak side suit to build void!
                return chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory, callingTeam != null && callingTeam != myTeam)
            }

            // Partner's lead is vulnerable in 2nd/3rd seat and opponent behind threatens -> ruff smartly
            if (myTrumps.first().rank <= 11 || oppBehindVoidInLead) {
                return chooseOptimalRuffCard(
                    mySeat = seat,
                    myTrumps = myTrumps,
                    currentTrickPlays = currentTrickPlays,
                    currentWinner = currentWinner,
                    leadSuit = leadSuit,
                    activeTrumpSuit = activeTrumpSuit,
                    hand = hand,
                    ownKnownHidden = ownKnownHidden,
                    memory = memory,
                )
            }
            return chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory, callingTeam != null && callingTeam != myTeam)
        }

        // Opponent is winning & we are void in lead suit
        if (myTrumps.isNotEmpty() && activeTrumpSuit != null) {
            val winnerIsTrump = currentWinner?.card?.suit == activeTrumpSuit
            if (winnerIsTrump && currentWinner != null) {
                val overTrumps = myTrumps.filter { it.rank > currentWinner.card.rank }
                if (overTrumps.isEmpty()) {
                    // Cannot over-trump -> NEVER waste a losing trump; slough intelligently
                    return chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory, callingTeam != null && callingTeam != myTeam)
                }
                return chooseOptimalRuffCard(
                    mySeat = seat,
                    myTrumps = overTrumps,
                    currentTrickPlays = currentTrickPlays,
                    currentWinner = currentWinner,
                    leadSuit = leadSuit,
                    activeTrumpSuit = activeTrumpSuit,
                    hand = hand,
                    ownKnownHidden = ownKnownHidden,
                    memory = memory,
                )
            }

            return chooseOptimalRuffCard(
                mySeat = seat,
                myTrumps = myTrumps,
                currentTrickPlays = currentTrickPlays,
                currentWinner = currentWinner,
                leadSuit = leadSuit,
                activeTrumpSuit = activeTrumpSuit,
                hand = hand,
                ownKnownHidden = ownKnownHidden,
                memory = memory,
            )
        }

        return chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory, callingTeam != null && callingTeam != myTeam)
    }

    /**
     * Lowest of touching equal cards starting at `topCard` (e.g., plays Q from K-Q, J from Q-J-10).
     */
    private fun lowestOfTouchingTopGroup(ascSuit: List<Card>, topCard: Card): Card {
        var current = topCard
        for (i in ascSuit.lastIndex downTo 0) {
            val cand = ascSuit[i]
            if (cand.rank < current.rank) {
                if (current.rank - cand.rank == 1 && cand.rank >= 10) {
                    current = cand
                } else {
                    break
                }
            }
        }
        return current
    }

    /**
     * Smart Trump Cutting & Over-Ruff Prevention:
     * - Normally ruffs with the lowest winning trump (`candidates.first()`).
     * - If an unplayed opponent behind us is deduced ALSO void in `leadSuit` and can over-ruff,
     *   steps up to a higher trump (`J`/`Q`/`K`, or highest safe honor < unseen master or master itself)
     *   to prevent a cheap over-ruff!
     */
    private fun chooseOptimalRuffCard(
        mySeat: SeatId,
        myTrumps: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        currentWinner: TrickPlay?,
        leadSuit: Suit?,
        activeTrumpSuit: Suit?,
        hand: List<Card>,
        ownKnownHidden: Card?,
        memory: CardMemorySnapshot,
    ): Card {
        val sortedAsc = myTrumps.sortedBy { it.rank }
        val minRequiredRank = if (activeTrumpSuit != null && currentWinner?.card?.suit == activeTrumpSuit) {
            currentWinner.card.rank + 1
        } else {
            2
        }
        val winningTrumps = sortedAsc.filter { it.rank >= minRequiredRank }.ifEmpty { sortedAsc }

        val overRuffThreat = memory.canOpponentBehindOverRuff(
            mySeat = mySeat,
            currentTrickPlays = currentTrickPlays,
            leadSuit = leadSuit,
            activeTrumpSuit = activeTrumpSuit,
            myHand = hand,
            knownHiddenCard = ownKnownHidden,
        )

        if (overRuffThreat && winningTrumps.size >= 2) {
            // Guard against over-ruff with J / Q / K (or top trump honor if needed)
            val guardHonor = winningTrumps.lastOrNull { it.rank in 11..13 }
                ?: winningTrumps.firstOrNull { memory.isMasterCard(it, hand, ownKnownHidden) }
                ?: winningTrumps.last()
            return guardHonor
        }

        // Standard: win cheaply with lowest winning trump
        return winningTrumps.first()
    }

    /**
     * Opening Lead Mastery:
     * - Bot's Team Won Bid & Trump Revealed: lead high trumps (A/K/Q) immediately to bleed opponents' trumps
     *   before cashing side Aces/Kings.
     * - Bot's Team Won Bid & Trump Hidden: cash unbid side-suit Aces first, or lead from a strong 4+ card side suit.
     * - Opponents Won Bid (Defending): cash unbid side-suit Aces early, lead a singleton or doubleton to create
     *   immediate ruffing voids, and avoid leading the bidder's suspected/revealed trump suit.
     */
    private fun chooseBestLead(
        seat: SeatId,
        myTeam: TeamId,
        hand: List<Card>,
        legal: List<Card>,
        activeTrumpSuit: Suit?,
        ownKnownHidden: Card?,
        callingTeam: TeamId?,
        bidderSeat: SeatId?,
        bidAmount: Int?,
        memory: CardMemorySnapshot,
        profile: AiLearningProfile,
    ): Card {
        val botTeamWonBid = callingTeam == myTeam
        val defending = callingTeam != null && callingTeam != myTeam

        val myTrumps = if (activeTrumpSuit != null) {
            legal.filter { it.suit == activeTrumpSuit }.sortedByDescending { it.rank }
        } else {
            emptyList()
        }
        val nonTrumpLegal = legal.filter { it.suit != activeTrumpSuit }.ifEmpty { legal }
        val suspectedBidderTrump = if (defending) {
            memory.inferSuspectedBidderTrumpSuit(bidderSeat, activeTrumpSuit, hand, ownKnownHidden)
        } else {
            ownKnownHidden?.suit
        }

        // CASE 1: BOT'S TEAM WON THE BID & TRUMP REVEALED -> Bleed Opponents' Trumps First!
        if (botTeamWonBid && activeTrumpSuit != null && myTrumps.isNotEmpty()) {
            val unseenTrumps = memory.unseenCountInSuit(activeTrumpSuit, hand, ownKnownHidden)
            val oppHoldTrumps = memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
            if (oppHoldTrumps && unseenTrumps > 0) {
                val topTrump = myTrumps.first()
                // Lead high trumps (A/K/Q or master trump) immediately to draw opponent trumps
                if (topTrump.rank >= 12 || memory.isMasterCard(topTrump, hand, ownKnownHidden)) {
                    return topTrump
                }
                // Or lead low trump toward partner's likely trump control if we have 3+ trumps
                if (myTrumps.size >= 3 && !memory.isPartnerVoidIn(seat, activeTrumpSuit)) {
                    return myTrumps.last()
                }
            }
        }

        // CASE 2: CASH SAFE SIDE-SUIT ACES & PROMOTED MASTERS (both Declarer after trumps & Defender early cash)
        val masterNonTrumps = nonTrumpLegal.filter { card ->
            memory.isMasterCard(card, hand, ownKnownHidden) &&
                card.suit != ownKnownHidden?.suit &&
                (!defending || card.suit != suspectedBidderTrump)
        }.sortedByDescending { it.rank }

        if (masterNonTrumps.isNotEmpty() && profile.leadHighCardWeight >= 0.80f) {
            val safeMaster = masterNonTrumps.firstOrNull { card ->
                val oppVoid = memory.anyOpponentVoidIn(seat, card.suit)
                val oppCanRuff = activeTrumpSuit != null &&
                    oppVoid &&
                    memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
                !oppCanRuff
            }
            if (safeMaster != null) return safeMaster
        }

        // CASE 3: BOT'S TEAM WON BID & TRUMP STILL HIDDEN -> Lead strong 4+ card side suit to force out opponent cards
        if (botTeamWonBid && activeTrumpSuit == null) {
            val nonHiddenSuits = nonTrumpLegal
                .filter { it.suit != ownKnownHidden?.suit }
                .groupBy { it.suit }
            val strongFourPlus = nonHiddenSuits.values
                .filter { it.size >= 4 }
                .maxByOrNull { cards ->
                    cards.size * 10 + cards.count { it.rank >= 11 } * 4
                }
            if (strongFourPlus != null) {
                val desc = strongFourPlus.sortedByDescending { it.rank }
                if (desc.size >= 2 && desc[0].rank >= 12 && desc[0].rank - desc[1].rank == 1) {
                    return desc.first() // K from K-Q-x-x or Q from Q-J-x-x
                }
                return desc.last() // 4th-best/low from long suit to preserve K/Q tenace
            }
        }

        // CASE 4: DEFENDING (OPPONENTS WON BID) -> Lead Singleton or Doubleton to build immediate ruffing void!
        if (defending) {
            // Feed partner's already-known void first if trump revealed and partner isn't out of trump
            if (activeTrumpSuit != null && !memory.isPartnerVoidIn(seat, activeTrumpSuit)) {
                val feedPartner = nonTrumpLegal.firstOrNull { c ->
                    c.suit != activeTrumpSuit &&
                        memory.isPartnerVoidIn(seat, c.suit) &&
                        !memory.isMasterCard(c, hand, ownKnownHidden)
                }
                if (feedPartner != null) return feedPartner
            }

            // Prefer non-trump singleton (non-A/K) when avoiding bidder's suspected trump suit
            val defPool = nonTrumpLegal.filter { it.suit != suspectedBidderTrump }.ifEmpty { nonTrumpLegal }
            val defGroups = defPool.groupBy { it.suit }

            val singleton = defGroups.values
                .filter { it.size == 1 && it.first().rank <= 11 }
                .minByOrNull { it.first().rank }
                ?.first()
            if (singleton != null) return singleton

            val doubleton = defGroups.values
                .filter { it.size == 2 && it.none { c -> c.rank >= 13 } }
                .minByOrNull { it.sumOf { c -> c.rank } }
                ?.minByOrNull { it.rank }
            if (doubleton != null) return doubleton
        }

        // CASE 5: Feed Partner's Known Void (for Declarers too once trumps pulled or side short)
        if (activeTrumpSuit != null && !memory.isPartnerVoidIn(seat, activeTrumpSuit)) {
            val partnerVoidCard = nonTrumpLegal.filter { card ->
                memory.isPartnerVoidIn(seat, card.suit) &&
                    !memory.isMasterCard(card, hand, ownKnownHidden) &&
                    memory.opponentsLikelyHoldingSuit(seat, card.suit, hand, ownKnownHidden)
            }.minByOrNull { it.rank }
            if (partnerVoidCard != null) return partnerVoidCard
        }

        // CASE 6: Touching Honor Sequence Lead (K-Q, Q-J, J-10) avoiding bidder's suspected trump
        val groupedBySuit = nonTrumpLegal.groupBy { it.suit }
        val seqLead = groupedBySuit.entries
            .filter { (suit, _) -> !defending || suit != suspectedBidderTrump }
            .mapNotNull { (_, suitCards) ->
                val desc = suitCards.sortedByDescending { it.rank }
                if (desc.size >= 2 && desc[0].rank >= 11 && desc[0].rank - desc[1].rank == 1) {
                    val oppCanRuff = activeTrumpSuit != null &&
                        memory.anyOpponentVoidIn(seat, desc[0].suit) &&
                        memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
                    if (!oppCanRuff) desc.first() else null
                } else null
            }
            .maxByOrNull { it.rank }
        if (seqLead != null && profile.leadHighCardWeight >= 0.90f) return seqLead

        // CASE 7: Safe Long Suit Lead (avoiding bidder's suspected trump & avoiding leading into opponent ruffs)
        val rankedSuits = groupedBySuit.entries.sortedByDescending { (suit, cards) ->
            var score = cards.size * 10
            if (defending && suit == suspectedBidderTrump) score -= 35
            if (suit == ownKnownHidden?.suit) score -= 24
            if (activeTrumpSuit != null && memory.anyOpponentVoidIn(seat, suit)) score -= 20
            if (cards.size == 2 && cards.any { it.rank in 12..13 } && cards.none { it.rank == 14 }) score -= 8
            score
        }
        val chosenGroup = rankedSuits.firstOrNull()?.value ?: nonTrumpLegal
        return chosenGroup.minByOrNull { it.rank } ?: legal.first()
    }

    /**
     * Sloughs intelligently when partner is already winning safely or when helpless:
     * Protects trumps, masters, Aces, and guarded Kings; favors stripping a 1–2 card side suit
     * to create a void for future ruffing!
     */
    private fun chooseSmartDiscard(
        hand: List<Card>,
        candidates: List<Card>,
        trumpSuit: Suit?,
        ownKnownHidden: Card?,
        memory: CardMemorySnapshot,
        preferVoidingShortSuit: Boolean = true,
    ): Card {
        val pool = if (trumpSuit != null) {
            candidates.filter { it.suit != trumpSuit }.ifEmpty { candidates }
        } else {
            candidates
        }
        val suitLengths = hand.groupingBy { it.suit }.eachCount()

        return pool.minByOrNull { card ->
            var keepCost = card.rank
            if (memory.isMasterCard(card, hand, ownKnownHidden)) {
                keepCost += 34
            } else if (card.rank == 14) {
                keepCost += 26
            } else if (card.rank == 13) {
                val len = suitLengths[card.suit] ?: 1
                keepCost += if (len >= 2) 16 else 6
            } else if (card.rank == 12) {
                val len = suitLengths[card.suit] ?: 1
                keepCost += if (len >= 3) 9 else 3
            }

            // Favor sloughing from weak 1–2 card side suits (without Aces/guarded Kings) to create ruffing voids
            val len = suitLengths[card.suit] ?: 1
            if (preferVoidingShortSuit && len in 1..2 && card.rank <= 10) {
                keepCost -= if (len == 1) 4 else 2
            }
            keepCost
        } ?: candidates.first()
    }

    /**
     * Fast, zero-cheating Determinized Minimax + Rollout Endgame Solver for Final 5 Tricks (`hand.size <= 5`).
     * Encodes all 52 cards into compact `Long` bitmasks for near-zero GC pressure and strictly caps runtime < 15ms.
     */
    private object EndgameSolver {
        private const val TIME_BUDGET_NS = 10_000_000L // Hard 10ms cap across all determinized worlds
        private const val NUM_WORLDS = 4

        private fun Card.toCode(): Int = suit.ordinal * 13 + (rank - 2)
        private fun codeSuit(code: Int): Int = code / 13
        private fun codeRank(code: Int): Int = (code % 13) + 2

        fun findBestMove(
            mySeat: SeatId,
            myHand: List<Card>,
            legal: List<Card>,
            currentTrickPlays: List<TrickPlay>,
            leadSuit: Suit?,
            activeTrumpSuit: Suit,
            memory: CardMemorySnapshot,
            tieBreakerPreferred: Card,
        ): Card? {
            if (legal.size <= 1) return legal.firstOrNull()

            val codeToCard = HashMap<Int, Card>(myHand.size)
            var myMask = 0L
            for (c in myHand) {
                val code = c.toCode()
                codeToCard[code] = c
                myMask = myMask or (1L shl code)
            }

            var seenMask = myMask
            for (s in Suit.entries) {
                for (r in memory.playedRanksBySuit[s].orEmpty()) {
                    seenMask = seenMask or (1L shl (s.ordinal * 13 + (r - 2)))
                }
            }
            for (tp in currentTrickPlays) {
                seenMask = seenMask or (1L shl tp.card.toCode())
            }

            // Collect exact unseen pool (remaining cards held by the other 3 players)
            val unseenCodes = IntArray(20)
            var unseenCount = 0
            for (code in 0 until 52) {
                if ((seenMask and (1L shl code)) == 0L) {
                    if (unseenCount < unseenCodes.size) {
                        unseenCodes[unseenCount++] = code
                    } else {
                        return null
                    }
                }
            }

            // Expected remaining card count for the 3 other seats
            val alreadyPlayedInTrick = BooleanArray(4)
            for (tp in currentTrickPlays) {
                alreadyPlayedInTrick[tp.seat.seatIndex] = true
            }
            val targetCounts = IntArray(4)
            var expectedOtherTotal = 0
            for (s in SeatId.entries) {
                if (s == mySeat) {
                    targetCounts[s.seatIndex] = myHand.size
                } else {
                    val cnt = if (alreadyPlayedInTrick[s.seatIndex]) myHand.size - 1 else myHand.size
                    if (cnt < 0) return null
                    targetCounts[s.seatIndex] = cnt
                    expectedOtherTotal += cnt
                }
            }
            if (expectedOtherTotal != unseenCount) return null

            // Build void bitmask per seat (bit `suit.ordinal` = 1 if seat is confirmed void in that suit)
            val voidSuitMask = IntArray(4)
            for (s in SeatId.entries) {
                var vm = 0
                for (suit in Suit.entries) {
                    if (memory.isSeatVoidIn(s, suit)) {
                        vm = vm or (1 shl suit.ordinal)
                    }
                }
                voidSuitMask[s.seatIndex] = vm
            }

            val worlds = ArrayList<LongArray>(NUM_WORLDS)
            val baseSeed = myMask xor (currentTrickPlays.size.toLong() shl 4) xor (unseenCount.toLong() shl 12)
            for (w in 0 until NUM_WORLDS) {
                val world = sampleWorld(
                    mySeatIdx = mySeat.seatIndex,
                    myMask = myMask,
                    unseenCodes = unseenCodes.copyOf(unseenCount),
                    targetCounts = targetCounts,
                    voidSuitMask = voidSuitMask,
                    seed = baseSeed + w * 0x1F2E3D4C5B6A7987L,
                )
                if (world != null) worlds.add(world)
            }
            if (worlds.isEmpty()) return null

            // Prepare current trick primitive state
            val trickCards = IntArray(4) { -1 }
            val trickSeats = IntArray(4) { -1 }
            for (i in currentTrickPlays.indices) {
                trickCards[i] = currentTrickPlays[i].card.toCode()
                trickSeats[i] = currentTrickPlays[i].seat.seatIndex
            }
            val trickLen = currentTrickPlays.size
            val leadSuitIdx = leadSuit?.ordinal ?: -1
            val trumpSuitIdx = activeTrumpSuit.ordinal
            val myTeamIdx = mySeat.team.ordinal
            val useExactAlphaBeta = myHand.size <= 3

            val legalCodes = legal.map { it.toCode() }
            val totalScoreByCode = DoubleArray(52)
            val startNs = System.nanoTime()
            val deadlineNs = startNs + TIME_BUDGET_NS

            for (world in worlds) {
                if (System.nanoTime() > deadlineNs && world !== worlds.first()) break
                for (cardCode in legalCodes) {
                    val nextHands = world.copyOf()
                    nextHands[mySeat.seatIndex] = nextHands[mySeat.seatIndex] xor (1L shl cardCode)

                    val nextTrickCards = trickCards.copyOf()
                    val nextTrickSeats = trickSeats.copyOf()
                    nextTrickCards[trickLen] = cardCode
                    nextTrickSeats[trickLen] = mySeat.seatIndex
                    val nextTrickLen = trickLen + 1
                    val nextLead = if (leadSuitIdx == -1) codeSuit(cardCode) else leadSuitIdx

                    val score = if (nextTrickLen == 4) {
                        val winnerSeat = winnerOfTrick(nextTrickCards, nextTrickSeats, trumpSuitIdx)
                        val winPoint = if ((winnerSeat % 2) == myTeamIdx) 1.0 else 0.0
                        val clearedCards = IntArray(4) { -1 }
                        val clearedSeats = IntArray(4) { -1 }
                        winPoint + evalNode(
                            hands = nextHands,
                            turnSeat = winnerSeat,
                            trickCards = clearedCards,
                            trickSeats = clearedSeats,
                            trickLen = 0,
                            leadSuit = -1,
                            trumpSuit = trumpSuitIdx,
                            myTeamIdx = myTeamIdx,
                            depthLeft = if (useExactAlphaBeta) 16 else 7,
                            alpha = -100.0,
                            beta = 100.0,
                            deadlineNs = deadlineNs,
                        )
                    } else {
                        val nextSeat = (mySeat.seatIndex + 1) and 3
                        evalNode(
                            hands = nextHands,
                            turnSeat = nextSeat,
                            trickCards = nextTrickCards,
                            trickSeats = nextTrickSeats,
                            trickLen = nextTrickLen,
                            leadSuit = nextLead,
                            trumpSuit = trumpSuitIdx,
                            myTeamIdx = myTeamIdx,
                            depthLeft = if (useExactAlphaBeta) 16 else 7,
                            alpha = -100.0,
                            beta = 100.0,
                            deadlineNs = deadlineNs,
                        )
                    }
                    totalScoreByCode[cardCode] += score
                }
            }

            // Pick highest expected tricks, breaking exact/near ties in favor of tieBreakerPreferred
            val preferredCode = tieBreakerPreferred.toCode()
            var bestCode = legalCodes.first()
            var bestVal = Double.NEGATIVE_INFINITY
            for (code in legalCodes) {
                val bonus = if (code == preferredCode) 0.02 else 0.0
                val v = totalScoreByCode[code] + bonus
                if (v > bestVal) {
                    bestVal = v
                    bestCode = code
                }
            }
            return codeToCard[bestCode]
        }

        private fun sampleWorld(
            mySeatIdx: Int,
            myMask: Long,
            unseenCodes: IntArray,
            targetCounts: IntArray,
            voidSuitMask: IntArray,
            seed: Long,
        ): LongArray? {
            val rng = Random(seed)
            for (i in unseenCodes.lastIndex downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = unseenCodes[i]
                unseenCodes[i] = unseenCodes[j]
                unseenCodes[j] = tmp
            }
            // Assign cards belonging to suits with fewest eligible seats first (constraint satisfaction)
            fun eligibleSeatsForSuit(suit: Int): Int {
                var c = 0
                for (s in 0..3) {
                    if (s != mySeatIdx && (voidSuitMask[s] and (1 shl suit)) == 0) c++
                }
                return c
            }
            for (i in 1 until unseenCodes.size) {
                val key = unseenCodes[i]
                val keyElig = eligibleSeatsForSuit(codeSuit(key))
                var j = i - 1
                while (j >= 0 && eligibleSeatsForSuit(codeSuit(unseenCodes[j])) > keyElig) {
                    unseenCodes[j + 1] = unseenCodes[j]
                    j--
                }
                unseenCodes[j + 1] = key
            }

            val hands = LongArray(4)
            hands[mySeatIdx] = myMask
            val rem = targetCounts.copyOf()
            rem[mySeatIdx] = 0

            val success = assignRecursive(
                idx = 0,
                unseenCodes = unseenCodes,
                hands = hands,
                rem = rem,
                voidSuitMask = voidSuitMask,
                mySeatIdx = mySeatIdx,
            )
            if (success) return hands

            // Fallback: greedy constrained placement ignoring voids only if deduction conflicted
            val fallbackHands = LongArray(4)
            fallbackHands[mySeatIdx] = myMask
            val fbRem = targetCounts.copyOf()
            fbRem[mySeatIdx] = 0
            for (code in unseenCodes) {
                val suit = codeSuit(code)
                var chosen = -1
                for (s in 0..3) {
                    if (fbRem[s] > 0 && (voidSuitMask[s] and (1 shl suit)) == 0) {
                        chosen = s
                        break
                    }
                }
                if (chosen == -1) {
                    for (s in 0..3) {
                        if (fbRem[s] > 0) {
                            chosen = s
                            break
                        }
                    }
                }
                if (chosen == -1) return null
                fallbackHands[chosen] = fallbackHands[chosen] or (1L shl code)
                fbRem[chosen]--
            }
            return fallbackHands
        }

        private fun assignRecursive(
            idx: Int,
            unseenCodes: IntArray,
            hands: LongArray,
            rem: IntArray,
            voidSuitMask: IntArray,
            mySeatIdx: Int,
        ): Boolean {
            if (idx == unseenCodes.size) return true
            val code = unseenCodes[idx]
            val suitBit = 1 shl codeSuit(code)
            for (s in 0..3) {
                if (s == mySeatIdx || rem[s] <= 0) continue
                if ((voidSuitMask[s] and suitBit) != 0) continue
                hands[s] = hands[s] or (1L shl code)
                rem[s]--
                if (assignRecursive(idx + 1, unseenCodes, hands, rem, voidSuitMask, mySeatIdx)) return true
                rem[s]++
                hands[s] = hands[s] xor (1L shl code)
            }
            return false
        }

        /**
         * Returns expected additional tricks for `myTeamIdx` from this node forward.
         */
        private fun evalNode(
            hands: LongArray,
            turnSeat: Int,
            trickCards: IntArray,
            trickSeats: IntArray,
            trickLen: Int,
            leadSuit: Int,
            trumpSuit: Int,
            myTeamIdx: Int,
            depthLeft: Int,
            alpha: Double,
            beta: Double,
            deadlineNs: Long,
        ): Double {
            if (hands[turnSeat] == 0L) return 0.0
            if (depthLeft <= 0 || System.nanoTime() > deadlineNs) {
                return fastTacticalRollout(hands, turnSeat, trickCards, trickSeats, trickLen, leadSuit, trumpSuit, myTeamIdx)
            }

            val legalMask = legalBitmask(hands[turnSeat], leadSuit)
            val isMax = (turnSeat % 2) == myTeamIdx
            var a = alpha
            var b = beta
            var bestScore = if (isMax) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY

            // Equivalent-card reduction: skip lower adjacent card in same suit if no unseen card separates them across all 4 hands
            val allRemaining = hands[0] or hands[1] or hands[2] or hands[3]
            var mask = legalMask
            var prevSuit = -1
            var prevRank = -1

            while (mask != 0L) {
                val code = java.lang.Long.numberOfTrailingZeros(mask)
                mask = mask and (mask - 1L)
                val s = codeSuit(code)
                val r = codeRank(code)

                if (s == prevSuit && prevRank == r - 1) {
                    prevRank = r
                    continue
                }
                if (s == prevSuit) {
                    var gapHasOther = false
                    for (midR in (prevRank + 1) until r) {
                        if ((allRemaining and (1L shl (s * 13 + midR - 2))) != 0L) {
                            gapHasOther = true
                            break
                        }
                    }
                    if (!gapHasOther) {
                        prevRank = r
                        continue
                    }
                }
                prevSuit = s
                prevRank = r

                hands[turnSeat] = hands[turnSeat] xor (1L shl code)
                trickCards[trickLen] = code
                trickSeats[trickLen] = turnSeat
                val nextLead = if (leadSuit == -1) s else leadSuit

                val childScore = if (trickLen + 1 == 4) {
                    val winner = winnerOfTrick(trickCards, trickSeats, trumpSuit)
                    val pt = if ((winner % 2) == myTeamIdx) 1.0 else 0.0
                    val nextCards = IntArray(4) { -1 }
                    val nextSeats = IntArray(4) { -1 }
                    pt + evalNode(
                        hands = hands,
                        turnSeat = winner,
                        trickCards = nextCards,
                        trickSeats = nextSeats,
                        trickLen = 0,
                        leadSuit = -1,
                        trumpSuit = trumpSuit,
                        myTeamIdx = myTeamIdx,
                        depthLeft = depthLeft - 1,
                        alpha = a - pt,
                        beta = b - pt,
                        deadlineNs = deadlineNs,
                    )
                } else {
                    evalNode(
                        hands = hands,
                        turnSeat = (turnSeat + 1) and 3,
                        trickCards = trickCards,
                        trickSeats = trickSeats,
                        trickLen = trickLen + 1,
                        leadSuit = nextLead,
                        trumpSuit = trumpSuit,
                        myTeamIdx = myTeamIdx,
                        depthLeft = depthLeft - 1,
                        alpha = a,
                        beta = b,
                        deadlineNs = deadlineNs,
                    )
                }

                trickCards[trickLen] = -1
                trickSeats[trickLen] = -1
                hands[turnSeat] = hands[turnSeat] or (1L shl code)

                if (isMax) {
                    if (childScore > bestScore) bestScore = childScore
                    if (bestScore > a) a = bestScore
                    if (a >= b) break
                } else {
                    if (childScore < bestScore) bestScore = childScore
                    if (bestScore < b) b = bestScore
                    if (a >= b) break
                }
            }
            return bestScore
        }

        /**
         * Fast allocation-light tactical rollout to end of round for leaf evaluation when depthLeft == 0.
         */
        private fun fastTacticalRollout(
            handsIn: LongArray,
            startSeat: Int,
            trickCardsIn: IntArray,
            trickSeatsIn: IntArray,
            trickLenIn: Int,
            leadSuitIn: Int,
            trumpSuit: Int,
            myTeamIdx: Int,
        ): Double {
            val h = handsIn.copyOf()
            var turn = startSeat
            val tc = trickCardsIn.copyOf()
            val ts = trickSeatsIn.copyOf()
            var tLen = trickLenIn
            var lead = leadSuitIn
            var teamTricks = 0.0

            while (h[turn] != 0L) {
                val legal = legalBitmask(h[turn], lead)
                val chosen = pickFastPolicyCard(legal, tc, ts, tLen, lead, trumpSuit, turn)
                h[turn] = h[turn] xor (1L shl chosen)
                tc[tLen] = chosen
                ts[tLen] = turn
                if (lead == -1) lead = codeSuit(chosen)
                tLen++

                if (tLen == 4) {
                    val winner = winnerOfTrick(tc, ts, trumpSuit)
                    if ((winner % 2) == myTeamIdx) teamTricks += 1.0
                    tLen = 0
                    lead = -1
                    turn = winner
                } else {
                    turn = (turn + 1) and 3
                }
            }
            return teamTricks
        }

        private fun pickFastPolicyCard(
            legalMask: Long,
            trickCards: IntArray,
            trickSeats: IntArray,
            trickLen: Int,
            leadSuit: Int,
            trumpSuit: Int,
            seat: Int,
        ): Int {
            if (trickLen == 0) {
                // Lead highest trump if any, else highest card
                val trumpMask = (legalMask ushr (trumpSuit * 13)) and 0x1FFFL
                if (trumpMask != 0L) {
                    return trumpSuit * 13 + (63 - java.lang.Long.numberOfLeadingZeros(trumpMask))
                }
                var bestCode = java.lang.Long.numberOfTrailingZeros(legalMask)
                var bestRank = codeRank(bestCode)
                var m = legalMask
                while (m != 0L) {
                    val c = java.lang.Long.numberOfTrailingZeros(m)
                    m = m and (m - 1L)
                    if (codeRank(c) > bestRank) {
                        bestRank = codeRank(c)
                        bestCode = c
                    }
                }
                return bestCode
            }

            // Current trick winner
            var winCode = trickCards[0]
            var winSeat = trickSeats[0]
            for (i in 1 until trickLen) {
                val c = trickCards[i]
                if (beatsCard(c, winCode, leadSuit, trumpSuit)) {
                    winCode = c
                    winSeat = trickSeats[i]
                }
            }
            val partnerWinning = (winSeat % 2) == (seat % 2)
            if (partnerWinning) {
                return lowestRankCard(legalMask)
            }

            // Try cheapest winning card in legalMask
            var bestWin = -1
            var bestWinRank = 99
            var bestWinIsTrump = true
            var m = legalMask
            while (m != 0L) {
                val c = java.lang.Long.numberOfTrailingZeros(m)
                m = m and (m - 1L)
                if (beatsCard(c, winCode, leadSuit, trumpSuit)) {
                    val isT = codeSuit(c) == trumpSuit
                    val r = codeRank(c)
                    if (bestWin == -1 || (!isT && bestWinIsTrump) || (isT == bestWinIsTrump && r < bestWinRank)) {
                        bestWin = c
                        bestWinRank = r
                        bestWinIsTrump = isT
                    }
                }
            }
            if (bestWin != -1) return bestWin
            return lowestRankCard(legalMask)
        }

        private fun lowestRankCard(maskIn: Long): Int {
            var m = maskIn
            var best = java.lang.Long.numberOfTrailingZeros(m)
            var bestRank = codeRank(best)
            while (m != 0L) {
                val c = java.lang.Long.numberOfTrailingZeros(m)
                m = m and (m - 1L)
                val r = codeRank(c)
                if (r < bestRank) {
                    bestRank = r
                    best = c
                }
            }
            return best
        }

        private fun legalBitmask(handMask: Long, leadSuit: Int): Long {
            if (leadSuit < 0) return handMask
            val shift = leadSuit * 13
            val suitBits = handMask and (0x1FFFL shl shift)
            return if (suitBits != 0L) suitBits else handMask
        }

        private fun beatsCard(cand: Int, win: Int, leadSuit: Int, trumpSuit: Int): Boolean {
            val cTrump = codeSuit(cand) == trumpSuit
            val wTrump = codeSuit(win) == trumpSuit
            return when {
                cTrump && !wTrump -> true
                cTrump && wTrump -> codeRank(cand) > codeRank(win)
                !wTrump && codeSuit(cand) == leadSuit -> codeRank(cand) > codeRank(win)
                else -> false
            }
        }

        private fun winnerOfTrick(trickCards: IntArray, trickSeats: IntArray, trumpSuit: Int): Int {
            val leadSuit = codeSuit(trickCards[0])
            var winIdx = 0
            for (i in 1 until 4) {
                if (beatsCard(trickCards[i], trickCards[winIdx], leadSuit, trumpSuit)) {
                    winIdx = i
                }
            }
            return trickSeats[winIdx]
        }
    }
}
