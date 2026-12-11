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
        val maxSafeBid: Int,
        val hasAce: Boolean,
        val hasKing: Boolean,
        val hasQueen: Boolean,
        val hasJack: Boolean,
    )

    /**
     * Exact 5-card suit valuation as potential trump (v17 weights kept):
     * - Ace = 2.0, King = 1.5, Queen = 1.0, Jack = 0.5
     * - +0.75 for each card beyond 2 in that suit
     * - +1.0 for each off-suit Ace
     * Fairness fix (v20 / TASK 2b): the old bands let ordinary good hands
     * bid 11-13 (e.g. score 7.0 with only 3 top honours bid 12). A 13-trick
     * contract needs ~85% of the tricks, so bot bids are now HARD-CAPPED
     * at 10 — a bot NEVER bids 11, 12 or 13, however strong its 5 cards
     * look (the earlier near-certain-hand 11+ escalation is removed).
     * - score < 4.5  -> PASS (0), unless the TASK 2b mandatory-7 floor
     *   in [computeBidDecision] fires (>= 3 of a suit with A/K, or 2+
     *   Aces/Kings overall)
     * - 4.5 .. 4.99  -> up to 7
     * - 5.0 .. 5.49  -> up to 8
     * - 5.5 .. 5.99  -> up to 9
     * - >= 6.0       -> up to 10
     */
    private fun evaluateSuitAsTrump(hand: List<Card>, candidateSuit: Suit): SuitEvaluation {
        val suitCards = hand.filter { it.suit == candidateSuit }
        val suitCount = suitCards.size

        val hasAce = suitCards.any { it.rank == 14 }
        val hasKing = suitCards.any { it.rank == 13 }
        val hasQueen = suitCards.any { it.rank == 12 }
        val hasJack = suitCards.any { it.rank == 11 }

        val honorScore =
            (if (hasAce) 2.0 else 0.0) +
                (if (hasKing) 1.5 else 0.0) +
                (if (hasQueen) 1.0 else 0.0) +
                (if (hasJack) 0.5 else 0.0)

        val extraLengthBonus = (suitCount - 2).coerceAtLeast(0) * 0.75
        val offSuitAcesBonus = hand.count { it.suit != candidateSuit && it.rank == 14 } * 1.0
        val totalScore = honorScore + extraLengthBonus + offSuitAcesBonus

        // Base bid from score, hard-capped at 10 — a bot never bids 11+.
        val maxSafeBid = when {
            totalScore < 4.5 -> 0
            totalScore < 5.0 -> 7
            totalScore < 5.5 -> 8
            totalScore < 6.0 -> 9
            else -> 10
        }.coerceAtMost(10)

        return SuitEvaluation(
            suit = candidateSuit,
            suitCards = suitCards,
            trumpSuitScore = totalScore,
            maxSafeBid = maxSafeBid,
            hasAce = hasAce,
            hasKing = hasKing,
            hasQueen = hasQueen,
            hasJack = hasJack,
        )
    }

    private fun pickBestCandidateTrumpEval(hand: List<Card>): SuitEvaluation? {
        if (hand.isEmpty()) return null
        val presentSuits = Suit.entries.filter { suit -> hand.any { it.suit == suit } }
        if (presentSuits.isEmpty()) return null
        return presentSuits.map { evaluateSuitAsTrump(hand, it) }.maxWithOrNull(
            compareBy<SuitEvaluation> { it.trumpSuitScore }
                .thenBy { it.suitCards.size }
                .thenBy { it.suitCards.maxOfOrNull { c -> c.rank } ?: 0 }
        )
    }

    /**
     * Bot Trump Selection from initial 5 cards:
     * Automatically selects the highest-scoring suit from its 5 cards and hides its lowest card
     * so high honors remain active in hand until reveal.
     */
    fun chooseHiddenTrumpCard(hand: List<Card>): Card? {
        if (hand.isEmpty()) return null
        val bestEval = pickBestCandidateTrumpEval(hand) ?: return hand.minByOrNull { it.rank }
        return bestEval.suitCards.minByOrNull { it.rank } ?: hand.first()
    }

    /**
     * TASK 2b — mandatory-bid floor: at minAllowedBid 7 the bot must not
     * passively pass a playable hand. True when the bot holds >= 3 cards
     * of one suit with an Ace or King, or 2+ Aces/Kings overall.
     */
    private fun mustBidSevenFloor(hand: List<Card>): Boolean {
        if (hand.count { it.rank == 14 || it.rank == 13 } >= 2) return true
        return Suit.entries.any { suit ->
            val suitCards = hand.filter { it.suit == suit }
            suitCards.size >= 3 && suitCards.any { it.rank == 14 || it.rank == 13 }
        }
    }

    /**
     * TASK 2b — exceptionally strong 5-card hand: the only hands allowed
     * to outbid at minAllowedBid >= 8 (or raise a partner's bid):
     * 4+ cards of the candidate trump suit with A and K + a side Ace, or
     * 3+ honors (J/Q/K/A) in one suit + 2 side Aces.
     */
    private fun isExceptionallyStrong(hand: List<Card>, bestEval: SuitEvaluation): Boolean {
        val suitCards = hand.filter { it.suit == bestEval.suit }
        val sideAces = hand.count { it.suit != bestEval.suit && it.rank == 14 }
        val fourWithAceKing = suitCards.size >= 4 &&
            suitCards.any { it.rank == 14 } &&
            suitCards.any { it.rank == 13 } &&
            sideAces >= 1
        val honorsPlusTwoAces = suitCards.count { it.rank >= 11 } >= 3 && sideAces >= 2
        return fourWithAceKing || honorsPlusTwoAces
    }

    /** Very strong at min 7: safe bid 8+ or an exceptionally strong hand. */
    private fun isVeryStrong(hand: List<Card>, bestEval: SuitEvaluation): Boolean =
        bestEval.maxSafeBid >= 8 || isExceptionallyStrong(hand, bestEval)

    /**
     * Disciplined 5-Card Bot Bid Evaluation (fairness fix, v20 + TASK 2b):
     * - Evaluates all 4 suits using exact honor + length (>2) + off-suit Ace scoring
     * - Maps best score to maxSafeBid (0=PASS, 7..10; HARD-CAPPED at 10, never 11+)
     * - At minAllowedBid 7 the mandatory-bid floor applies: >= 3 cards of
     *   one suit with A/K (or 2+ Aces/Kings overall) MUST bid 7 — 8 when
     *   very strong — instead of passing every round
     * - At minAllowedBid >= 8 only an exceptionally strong hand outbids,
     *   and only at exactly minAllowedBid (never jumping wildly)
     * - Partner-held bid is only raised by an exceptionally strong hand
     *   with maxSafeBid 10 — never raise our own partner blindly
     * - Increments strictly by +1 (`currentMinBid = (highestBid ?: 6) + 1`), never jumping wildly
     * - Mandatory Dealer Auto-7 when first 3 players all PASS
     */
    fun computeBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        profile: AiLearningProfile = AiLearningProfile(),
        mySeat: SeatId? = null,
        highestBidderSeat: SeatId? = null,
    ): DakRulesAndAi.AiBidDecision {
        if (mustAutoSeven) return DakRulesAndAi.AiBidDecision(BidActionType.BID, 7)
        if (hand.isEmpty()) return DakRulesAndAi.AiBidDecision(BidActionType.PASS)

        val bestEval = pickBestCandidateTrumpEval(hand) ?: return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        val currentMinBid = DakPureEngine.minAllowedBid(highestBid)
        if (currentMinBid !in 7..13) {
            return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        }

        // Partner holds the current bid: do not raise our own partner blindly.
        // Let partner play the contract unless this hand is exceptional
        // (maxSafeBid 10 + exceptionally strong — the old >= 12 gate can
        // never fire now that bot bids are hard-capped at 10).
        val partnerSeat = mySeat?.nextRightSeat()?.nextRightSeat()
        if (partnerSeat != null && highestBidderSeat == partnerSeat &&
            !(bestEval.maxSafeBid >= 10 && isExceptionallyStrong(hand, bestEval))
        ) {
            return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        }

        return when {
            currentMinBid == 7 -> {
                // Mandatory-bid floor: a playable 5-card hand must bid 7
                // (8 when very strong) instead of passing every round.
                if (bestEval.maxSafeBid >= 7 || mustBidSevenFloor(hand)) {
                    val amount = if (isVeryStrong(hand, bestEval)) 8 else 7
                    DakRulesAndAi.AiBidDecision(BidActionType.BID, amount)
                } else {
                    DakRulesAndAi.AiBidDecision(BidActionType.PASS)
                }
            }
            // minAllowedBid >= 8: only outbid with an exceptionally strong
            // 5-card hand, and only up to the hard-capped safe bid (<= 10).
            isExceptionallyStrong(hand, bestEval) && bestEval.maxSafeBid >= currentMinBid -> {
                DakRulesAndAi.AiBidDecision(BidActionType.BID, currentMinBid)
            }
            else -> DakRulesAndAi.AiBidDecision(BidActionType.PASS)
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
                    mySeat = seatId,
                    highestBidderSeat = state.highestBidderSeat?.let(SeatId::fromIndex),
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

        // Contract urgency, from the full round state (bid + tricks already
        // won by each team + tricks remaining): true when the contract is
        // decided by every remaining trick — the calling team must win them
        // all to make the bid, or (defending) the opponents must win them
        // all, so winning any one trick sets them. In that state the bot
        // stops conserving cards and fights for every trick.
        val mustWinEveryTrick = run {
            val tricksRemaining = hand.size
            if (bidAmount == null || callingTeam == null || roundTricksWon.isEmpty() || tricksRemaining == 0) {
                false
            } else if (myTeam == callingTeam) {
                val needed = bidAmount - (roundTricksWon[myTeam] ?: 0)
                needed == tricksRemaining
            } else {
                val opponentsNeeded = bidAmount - (roundTricksWon[callingTeam] ?: 0)
                opponentsNeeded == tricksRemaining
            }
        }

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
                mustWinEveryTrick = mustWinEveryTrick,
            )
            if (shouldReveal) {
                return DakRulesAndAi.AiTrickDecision.ShowTrump
            }
        }

        if (legal.size == 1) {
            return DakRulesAndAi.AiTrickDecision.PlayCard(legal.first())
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
            mustWinEveryTrick = mustWinEveryTrick,
        )

        // Endgame: with 5 or fewer cards left and trump revealed, run the
        // determinized solver over the unseen cards (constrained by every
        // void deduced from earlier tricks) instead of heuristics alone.
        // It returns null when the played-card memory is incomplete, in
        // which case the tactical choice stands. The tactical card is the
        // tie-breaker so equal-value lines keep the human-like play.
        val solverChosen = if (activeTrumpSuit != null && hand.size in 2..5) {
            EndgameSolver.findBestMove(
                mySeat = seat,
                myHand = hand,
                legal = legal,
                currentTrickPlays = currentTrickPlays,
                leadSuit = leadSuit,
                activeTrumpSuit = activeTrumpSuit,
                memory = memory,
                tieBreakerPreferred = chosen,
            )
        } else {
            null
        }
        val finalChosen = solverChosen ?: chosen
        val safeChosen = if (legal.any { it.id == finalChosen.id }) finalChosen else legal.first()
        return DakRulesAndAi.AiTrickDecision.PlayCard(safeChosen)
    }

    /**
     * Hidden-Trump Reveal Decision when Bot is Void in Led Suit:
     * - Case A: NEVER reveal trump if partner (`(botSeat + 2) % 4`) is currently winning the trick.
     * - Case B: Opponent is winning -> trigger Reveal Trump iff bot holds a trump card that can win the trick
     *   (if bot is the bidder who hid trump, the hidden card returns on reveal so bot is guaranteed to hold trump).
     */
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
        mustWinEveryTrick: Boolean = false,
    ): Boolean {
        val currentWinner = DakRulesAndAi.determineTrickWinner(currentTrickPlays, null)
        val partnerSeat = SeatId.fromIndex((seat.seatIndex + 2) % 4)
        val partnerWinning = currentWinner != null && currentWinner.seat == partnerSeat

        // Case A: Partner is currently winning -> NEVER reveal or trump partner's winning trick!
        if (partnerWinning) {
            return false
        }

        // Case B: Opponent is currently winning & bot is void in led suit.
        // Only reveal trump if bot holds a trump card that can cut and win this trick.
        val hiddenSuit = trump.suit ?: trump.hiddenCard?.suit ?: return false
        val willHaveTrumpAfterReveal = (trump.hiddenBy == seat && trump.hiddenCard != null) ||
            hand.any { it.suit == hiddenSuit }
        if (!willHaveTrumpAfterReveal) {
            return false
        }

        if (leadSuit == hiddenSuit) return false

        // Timing, accounting for everyone who has already played and who is
        // still to act: revealing trump exposes the trump suit to both
        // opponents and obliges the revealer to trump in, so do not spend
        // that information (and a trump) on a cheap trick early while
        // partner is still to act and may win it unaided. Reveal when an
        // honor is at stake, partner has already played and cannot win,
        // the round is late, or every remaining trick decides the contract.
        val partnerYetToAct = currentTrickPlays.none { it.seat == partnerSeat }
        val winnerRank = currentWinner?.card?.rank ?: 0
        val cheapTrick = winnerRank <= 10
        if (cheapTrick && partnerYetToAct && trickNumber <= 8 && !mustWinEveryTrick) {
            return false
        }
        // Likewise, do not burn the Ace/King of trumps to reveal for a
        // cheap trick while partner can still cover it.
        val cheapestTrumpRank = hand.filter { it.suit == hiddenSuit }.minOfOrNull { it.rank }
        if (cheapTrick && partnerYetToAct && !mustWinEveryTrick &&
            cheapestTrumpRank != null && cheapestTrumpRank >= 13
        ) {
            return false
        }
        return true
    }

    /**
     * Partner-Aware Tactical Card Play:
     * - Case C (Leading): Lead unplayed non-trump Ace first; else if declarer with strong trumps (A/K) lead trump
     *   to draw opponent trumps; else lead from longest suit.
     * - Case A (Partner Winning): Follow suit with lowest-rank card (any seat, any partner card);
     *   if void discard smartly (lowest non-trump, masters/Aces protected) and NEVER trump partner's winning trick.
     * - Case B (Opponent Winning):
     *   * Follow suit: 2nd to act ducks low (a winner behind can still overtake it) unless the
     *     cheapest winner is a master card; 3rd to act wins cheaply (safe Ace over high honor);
     *     4th to act wins as cheaply as possible; else dump lowest-rank card.
     *   * Void: ruff with the lowest winning trump — but never burn an Ace/King trump on a low
     *     trick while partner is still to act; else discard smartly (lowest non-trump).
     */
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
        mustWinEveryTrick: Boolean = false,
    ): Card {
        // CASE C: BOT IS LEADING THE TRICK (first card on table)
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
                mustWinEveryTrick = mustWinEveryTrick,
            )
        }

        val partnerSeat = SeatId.fromIndex((seat.seatIndex + 2) % 4)
        val currentWinner = DakRulesAndAi.determineTrickWinner(currentTrickPlays, activeTrumpSuit)
        val partnerWinning = currentWinner != null && currentWinner.seat == partnerSeat
        val seatPosition = currentTrickPlays.size + 1 // 2, 3, or 4
        val isLastToAct = seatPosition == 4
        val hasLeadSuit = leadSuit != null && legal.any { it.suit == leadSuit }

        // ============================================================
        // FOLLOW SUIT (bot holds cards of the led suit)
        // ============================================================
        if (hasLeadSuit && leadSuit != null) {
            val asc = legal.sortedBy { it.rank }

            // CASE A: Partner is currently winning the trick. Normally play
            // the lowest-rank legal card and let partner take it. Exception,
            // from full trick accounting: an opponent is still to act behind
            // us, partner's card is NOT a master (a higher card of the suit
            // is still unseen) and could be beaten, and we hold a master
            // card of the suit — then secure the trick ourselves instead of
            // ducking and watching the opponent behind take it. Also secure
            // it when every remaining trick decides the contract and we can
            // beat partner's card at all.
            if (partnerWinning && currentWinner != null) {
                val opponentYetToAct = memory.remainingOpponentsAfterMe(seat, currentTrickPlays).isNotEmpty()
                val partnerCardIsMaster = memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)
                if (opponentYetToAct && !partnerCardIsMaster) {
                    val securingMaster = asc.firstOrNull { card ->
                        card.rank > currentWinner.card.rank &&
                            memory.isMasterCard(card, hand, ownKnownHidden)
                    }
                    if (securingMaster != null) return securingMaster
                    if (mustWinEveryTrick) {
                        val cheapestBeating = asc.firstOrNull { it.rank > currentWinner.card.rank }
                        if (cheapestBeating != null) return cheapestBeating
                    }
                }
                return asc.first()
            }

            // CASE B: Opponent is currently winning the trick
            val opponentCutWithTrump = activeTrumpSuit != null &&
                currentWinner != null &&
                currentWinner.card.suit == activeTrumpSuit &&
                leadSuit != activeTrumpSuit

            if (opponentCutWithTrump) {
                // Cannot beat opponent's trump while forced to follow a non-trump suit -> dump lowest
                return asc.first()
            }

            val highestTableRank = currentWinner?.card?.rank ?: 0
            val beatingCards = asc.filter { it.rank > highestTableRank }
            if (beatingCards.isEmpty()) {
                // Cannot beat current table card -> dump lowest-rank card of led suit
                return asc.first()
            }

            if (isLastToAct) {
                // 4th to act: win as cheaply as possible with the lowest card that still beats the table
                return beatingCards.first()
            }

            // 2nd to act: do NOT win the trick — an opponent behind can still
            // overtake with a higher card and our winner would be wasted.
            // Duck with the lowest card, unless the cheapest winning card is
            // a master card no one can beat (winning with it is free).
            if (seatPosition == 2) {
                val cheapestWinner = beatingCards.first()
                if (memory.isMasterCard(cheapestWinner, hand, ownKnownHidden)) {
                    return cheapestWinner
                }
                // When every remaining trick decides the contract there is
                // no "partner may win it later" — take the trick now with
                // the cheapest winner rather than ducking.
                if (mustWinEveryTrick) {
                    return cheapestWinner
                }
                return asc.first()
            }

            // 3rd to act: if safe Ace is available against opponent's high card (Q/K) and nobody behind can ruff,
            // cash the Ace safely; otherwise play the lowest winning card.
            val safeAce = beatingCards.firstOrNull { it.rank == 14 }
            val oppBehindCanRuff = activeTrumpSuit != null &&
                leadSuit != activeTrumpSuit &&
                memory.canOpponentBehindOverRuff(
                    mySeat = seat,
                    currentTrickPlays = currentTrickPlays,
                    leadSuit = leadSuit,
                    activeTrumpSuit = activeTrumpSuit,
                    myHand = hand,
                    knownHiddenCard = ownKnownHidden,
                )
            if (safeAce != null && highestTableRank >= 12 && !oppBehindCanRuff) {
                return safeAce
            }
            return beatingCards.first()
        }

        // ============================================================
        // VOID IN LED SUIT
        // ============================================================
        val myTrumps = if (activeTrumpSuit != null) {
            legal.filter { it.suit == activeTrumpSuit }.sortedBy { it.rank }
        } else {
            emptyList()
        }
        val nonTrumpLegal = if (activeTrumpSuit != null) {
            legal.filter { it.suit != activeTrumpSuit }
        } else {
            legal
        }

        // Same-turn unified Show-Trump legal obligation (bot just revealed trump and must play a trump if held)
        if (trump.isRevealed && trump.mustPlayRevealerSeat == seat && myTrumps.isNotEmpty() && activeTrumpSuit != null) {
            val highestTableTrumpRank = currentTrickPlays
                .filter { it.card.suit == activeTrumpSuit }
                .maxOfOrNull { it.card.rank } ?: 0
            val winningTrumps = myTrumps.filter { it.rank > highestTableTrumpRank }
            return winningTrumps.firstOrNull() ?: myTrumps.first()
        }

        // CASE A: Partner is currently winning -> normally NEVER trump
        // partner's winning trick; discard smartly instead. One exception
        // from void inference: an opponent still to act behind us is known
        // void in the led suit (from earlier tricks) and likely to ruff
        // partner's non-trump winner, and we hold the master trump — trump
        // in with it to save the trick rather than lose it to the ruff.
        if (partnerWinning) {
            val opponentBehindMayRuff = activeTrumpSuit != null &&
                leadSuit != null &&
                leadSuit != activeTrumpSuit &&
                currentWinner?.card?.suit != activeTrumpSuit &&
                memory.canOpponentBehindOverRuff(
                    mySeat = seat,
                    currentTrickPlays = currentTrickPlays,
                    leadSuit = leadSuit,
                    activeTrumpSuit = activeTrumpSuit,
                    myHand = hand,
                    knownHiddenCard = ownKnownHidden,
                )
            if (opponentBehindMayRuff && activeTrumpSuit != null) {
                val masterTrump = myTrumps.firstOrNull { trumpCard ->
                    memory.isMasterCard(trumpCard, hand, ownKnownHidden)
                }
                if (masterTrump != null) return masterTrump
            }
            return chooseSmartDiscard(
                hand = hand,
                candidates = nonTrumpLegal.ifEmpty { legal },
                trumpSuit = activeTrumpSuit,
                ownKnownHidden = ownKnownHidden,
                memory = memory,
            )
        }

        // CASE B: Opponent is currently winning & bot is void in led suit
        if (activeTrumpSuit != null && myTrumps.isNotEmpty()) {
            val highestTableTrumpRank = currentTrickPlays
                .filter { it.card.suit == activeTrumpSuit }
                .maxOfOrNull { it.card.rank } ?: 0
            val winningTrumps = myTrumps.filter { it.rank > highestTableTrumpRank }
            if (winningTrumps.isNotEmpty()) {
                val cheapestWinner = winningTrumps.first()
                val partnerYetToAct = currentTrickPlays.none { it.seat == partnerSeat }
                val lowTrick = (currentWinner?.card?.suit != activeTrumpSuit) &&
                    (currentWinner?.card?.rank ?: 0) <= 10
                if (!mustWinEveryTrick) {
                    // Don't burn a high trump (Queen or better) on a low trick
                    // when partner is still to act — partner may win it, and
                    // the honor trump is worth more saved for a trick it can
                    // win on its own.
                    if (cheapestWinner.rank >= 12 && partnerYetToAct && lowTrick) {
                        return chooseSmartDiscard(
                            hand = hand,
                            candidates = nonTrumpLegal.ifEmpty { legal },
                            trumpSuit = activeTrumpSuit,
                            ownKnownHidden = ownKnownHidden,
                            memory = memory,
                        )
                    }
                    // Over-ruff awareness from void inference: an opponent
                    // behind us is known void in the led suit and can ruff
                    // over our trump. Ruffing a low trick with a non-master
                    // trump then just donates that trump — discard instead
                    // and keep it for a trick it can actually hold.
                    val opponentBehindCanOverRuff = leadSuit != null &&
                        memory.canOpponentBehindOverRuff(
                            mySeat = seat,
                            currentTrickPlays = currentTrickPlays,
                            leadSuit = leadSuit,
                            activeTrumpSuit = activeTrumpSuit,
                            myHand = hand,
                            knownHiddenCard = ownKnownHidden,
                        )
                    if (opponentBehindCanOverRuff && lowTrick &&
                        !memory.isMasterCard(cheapestWinner, hand, ownKnownHidden)
                    ) {
                        return chooseSmartDiscard(
                            hand = hand,
                            candidates = nonTrumpLegal.ifEmpty { legal },
                            trumpSuit = activeTrumpSuit,
                            ownKnownHidden = ownKnownHidden,
                            memory = memory,
                        )
                    }
                }
                // Ruff / cut with the lowest winning trump higher than any trump on the table
                return winningTrumps.first()
            }
        }

        // Cannot beat with trump (or no trumps / trump hidden) -> discard smartly:
        // lowest non-trump, protecting masters/Aces and preferring to void
        // a short side suit for future ruffs.
        return chooseSmartDiscard(
            hand = hand,
            candidates = nonTrumpLegal.ifEmpty { legal },
            trumpSuit = activeTrumpSuit,
            ownKnownHidden = ownKnownHidden,
            memory = memory,
        )
    }

    /**
     * CASE C — Leading the Trick (first card on table):
     * 1. Lead an unplayed Ace of a non-trump suit first.
     * 2. If bot's team is the declarer and holds strong trumps (A/K), lead trump to draw out opponent trumps.
     * 3. Otherwise lead from bot's longest suit.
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
        mustWinEveryTrick: Boolean = false,
    ): Card {
        val isDeclarerTeam = callingTeam == myTeam
        val myTrumps = if (activeTrumpSuit != null) {
            legal.filter { it.suit == activeTrumpSuit }.sortedByDescending { it.rank }
        } else {
            emptyList()
        }
        val nonTrumpLegal = legal.filter { card ->
            card.suit != activeTrumpSuit && card.suit != ownKnownHidden?.suit
        }.ifEmpty {
            legal.filter { it.suit != activeTrumpSuit }.ifEmpty { legal }
        }

        // 1. Lead an unplayed Ace of a non-trump suit first — but never into
        // a suit an opponent is known void in (from earlier tricks) while
        // trumps are still out: the ace would simply be ruffed. In that
        // case fall through and lead something else; the ace keeps.
        fun opponentMayRuffSuit(suit: Suit): Boolean =
            activeTrumpSuit != null &&
                memory.anyOpponentVoidIn(seat, suit) &&
                memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)

        val nonTrumpAces = nonTrumpLegal.filter { it.rank == 14 }
        val safeAce = nonTrumpAces.firstOrNull { ace -> !opponentMayRuffSuit(ace.suit) }
        if (safeAce != null) return safeAce
        if (nonTrumpAces.isNotEmpty() && (activeTrumpSuit == null || mustWinEveryTrick)) {
            return nonTrumpAces.first()
        }

        // 1b. Cash a promoted master honor (e.g. King after the Ace is gone)
        // in any side suit before it can be ruffed away later — again only
        // when no opponent is known void in that suit.
        val masterHonor = nonTrumpLegal
            .filter { card ->
                card.rank in 12..13 &&
                    memory.isMasterCard(card, hand, ownKnownHidden) &&
                    !opponentMayRuffSuit(card.suit)
            }
            .maxByOrNull { it.rank }
        if (masterHonor != null) return masterHonor

        // 2. If bot's team is the declarer and holds strong trumps (A/K), lead trump to draw out opponent trumps
        if (isDeclarerTeam && activeTrumpSuit != null && myTrumps.isNotEmpty()) {
            val strongTrump = myTrumps.firstOrNull { it.rank >= 13 } // Ace (14) or King (13)
            val unseenTrumps = memory.unseenCountInSuit(activeTrumpSuit, hand, ownKnownHidden)
            val oppLikelyHoldTrumps = memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
            if (strongTrump != null && unseenTrumps > 0 && oppLikelyHoldTrumps) {
                return strongTrump
            }
        }

        // 3. Otherwise lead from the best side suit, scored by length plus
        // everything learned from earlier tricks: return a suit partner has
        // led before (partner showed strength there), prefer a suit partner
        // is void in when partner may still hold trumps to ruff with, and
        // avoid suits an opponent is known void in — above all the opponent
        // who plays immediately after us, who would ruff the lead cheaply.
        val partnerSeat = memory.partnerSeatOf(seat)
        val nextOpponent = seat.nextRightSeat()
        val grouped = nonTrumpLegal.groupBy { it.suit }
        fun suitLeadScore(cards: List<Card>): Int {
            val suit = cards.first().suit
            var score = cards.size * 10 + (cards.maxOfOrNull { it.rank } ?: 0)
            if (suit in memory.seatLedSuits[partnerSeat].orEmpty()) score += 6
            if (activeTrumpSuit != null && memory.isPartnerVoidIn(seat, suit) &&
                !memory.isSeatVoidIn(partnerSeat, activeTrumpSuit)
            ) {
                score += 5
            }
            if (memory.isSeatVoidIn(nextOpponent, suit)) score -= 10
            if (memory.anyOpponentVoidIn(seat, suit)) score -= 4
            return score
        }
        val longestSuitCards = grouped.values.maxWithOrNull(
            compareBy<List<Card>> { suitLeadScore(it) }
                .thenBy { it.size }
                .thenBy { cards -> cards.sumOf { it.rank } }
        ) ?: nonTrumpLegal

        val desc = longestSuitCards.sortedByDescending { it.rank }
        // If holding a master card in the longest suit (e.g. promoted King after Ace played), cash it;
        // if holding touching top honors (K-Q or Q-J), lead the top honor; otherwise lead lowest of longest suit.
        val masterInLongest = desc.firstOrNull { memory.isMasterCard(it, hand, ownKnownHidden) }
        if (masterInLongest != null) return masterInLongest
        if (desc.size >= 2 && desc[0].rank >= 12 && desc[0].rank - desc[1].rank == 1) {
            return desc.first()
        }
        return desc.lastOrNull() ?: legal.first()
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
