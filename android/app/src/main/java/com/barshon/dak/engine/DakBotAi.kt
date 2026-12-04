package com.barshon.dak.engine

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import kotlin.math.roundToInt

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
 * Tracks every card played during the current round (strictly public plays — never peeks at hidden hands)
 * and infers which seats are void in each suit whenever they fail to follow lead suit.
 */
class RoundCardMemory {
    private val playedRanksBySuit: MutableMap<Suit, MutableSet<Int>> =
        Suit.entries.associateWith { mutableSetOf<Int>() }.toMutableMap()
    private val voidSeatsBySuit: MutableMap<Suit, MutableSet<SeatId>> =
        Suit.entries.associateWith { mutableSetOf<SeatId>() }.toMutableMap()
    private val seenCardIds = mutableSetOf<String>()

    fun reset() {
        Suit.entries.forEach { suit ->
            playedRanksBySuit[suit]?.clear()
            voidSeatsBySuit[suit]?.clear()
        }
        seenCardIds.clear()
    }

    fun recordPlay(seat: SeatId, card: Card, leadSuit: Suit?) {
        if (seenCardIds.add(card.id)) {
            playedRanksBySuit.getOrPut(card.suit) { mutableSetOf() }.add(card.rank)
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
        )
    }
}

@Immutable
data class CardMemorySnapshot(
    val playedRanksBySuit: Map<Suit, Set<Int>> = Suit.entries.associateWith { emptySet() },
    val voidSeatsBySuit: Map<Suit, Set<SeatId>> = Suit.entries.associateWith { emptySet() },
) {
    /**
     * Number of cards strictly higher than `rank` in `suit` that have neither been played
     * nor are in `myHand` (or known hidden card belonging to this bot).
     */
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

    /**
     * True iff `card` is currently the highest remaining unseen card in its suit (a master card).
     */
    fun isMasterCard(card: Card, myHand: List<Card>, knownHiddenCard: Card? = null): Boolean {
        return unseenHigherCount(card.suit, card.rank, myHand, knownHiddenCard) == 0
    }

    /**
     * Returns remaining high honors (`A`, `K`, `Q`) in `suit` that are neither played nor in `myHand`.
     */
    fun unseenHighHonors(suit: Suit, myHand: List<Card>): List<Int> {
        val played = playedRanksBySuit[suit].orEmpty()
        val myRanks = myHand.asSequence().filter { it.suit == suit }.map { it.rank }.toSet()
        return listOf(14, 13, 12).filter { it !in played && it !in myRanks }
    }

    /**
     * Total unseen cards still held by other players in `suit`.
     */
    fun unseenCountInSuit(suit: Suit, myHand: List<Card>, knownHiddenCard: Card? = null): Int {
        val playedCount = playedRanksBySuit[suit]?.size ?: 0
        val myCount = myHand.count { it.suit == suit }
        val hiddenCount = if (knownHiddenCard?.suit == suit && myHand.none { it.id == knownHiddenCard.id }) 1 else 0
        return (13 - playedCount - myCount - hiddenCount).coerceAtLeast(0)
    }

    fun isSeatVoidIn(seat: SeatId, suit: Suit): Boolean {
        return seat in voidSeatsBySuit[suit].orEmpty()
    }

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

    fun isPartnerVoidIn(mySeat: SeatId, suit: Suit): Boolean {
        return isSeatVoidIn(partnerSeatOf(mySeat), suit)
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

    /**
     * Computes an incremental exponential-moving-average update to `AiLearningProfile`
     * after a round finishes. Safe bounds ensure the AI stays disciplined and balanced.
     */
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

        // 1. Adapt bid aggression from observed human winning bids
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
                // Human overbid and lost -> slightly more conservative
                val targetAggression = if (observedBid >= 9) 0.90f else 0.94f
                nextBidWeight = lerp(nextBidWeight, targetAggression, 0.10f)
            }
        }

        // 2. Adapt trump reveal timing from observed human Show-Trump timing
        val revealTrick = humanTrumpRevealTrick
        val revealerSeat = humanTrumpRevealerSeat
        if (revealTrick != null && revealerSeat != null) {
            val revealerTeamWonRound = if (revealerSeat.team == callingTeam) bidMade else callingDelta < 0
            if (revealerTeamWonRound) {
                // Early reveal (tricks 1..4) -> lower threshold; late reveal (tricks 7..13) -> higher threshold
                val observedTimingNorm = ((revealTrick - 1) / 11f).coerceIn(0.25f, 0.78f)
                nextRevealThreshold = lerp(nextRevealThreshold, observedTimingNorm, 0.14f)
            }
        }

        // 3. Adapt lead-high-card preference from observed human trick leads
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
 * Advanced adaptive 2v2 DAK AI engine:
 * - Perfect card counting (tracks all played cards, remaining master cards A/K/Q, and void seats)
 * - Tactical trick play (draws opponent trumps with trump control, dumps junk when partner wins safely,
 *   wins as cheaply as possible against opponents, never wastes high trumps unnecessarily)
 * - Strictly obeys all DAK rules including Show-Trump Case A & Case B constraints
 * - Adapts bidding, trump reveal timing, and lead preferences via on-device `AiLearningProfile`
 */
object DakBotAi {

    fun computeBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        profile: AiLearningProfile = AiLearningProfile(),
    ): DakRulesAndAi.AiBidDecision {
        if (mustAutoSeven) return DakRulesAndAi.AiBidDecision(BidActionType.BID, 7)
        if (hand.isEmpty()) return DakRulesAndAi.AiBidDecision(BidActionType.PASS)

        val suitGroups = hand.groupBy { it.suit }
        val aceCount = hand.count { it.rank == 14 }
        val kingCount = hand.count { it.rank == 13 }
        val maxSuitLen = suitGroups.values.maxOfOrNull { it.size } ?: 0

        // Hard discipline gate: never bid on scattered weak hands with no A/K and short suits
        if (aceCount == 0 && kingCount == 0) {
            if (maxSuitLen <= 2) {
                return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
            }
            val longestCards = suitGroups.values.maxByOrNull { it.size }.orEmpty()
            val hasQueenAndJack = longestCards.any { it.rank == 12 } && longestCards.any { it.rank == 11 }
            if (maxSuitLen == 3 && !hasQueenAndJack) {
                return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
            }
        }

        var bestSuit: Suit = hand.first().suit
        var bestSuitScore = -1.0
        var bestLen = 1
        var bestHasAce = false
        var bestHasKing = false
        var bestHasQueen = false

        for ((suit, cards) in suitGroups) {
            var honorScore = 0.0
            for (c in cards) {
                honorScore += when (c.rank) {
                    14 -> 1.15
                    13 -> 0.75
                    12 -> 0.40
                    11 -> 0.18
                    10 -> 0.08
                    else -> 0.0
                }
            }
            val lengthBonus = when {
                cards.size >= 5 -> 2.60
                cards.size == 4 -> 1.75
                cards.size == 3 -> 0.95
                cards.size == 2 -> 0.25
                else -> 0.0
            }
            val hasAce = cards.any { it.rank == 14 }
            val hasKing = cards.any { it.rank == 13 }
            val hasQueen = cards.any { it.rank == 12 }
            val synergyBonus = when {
                hasAce && hasKing && cards.size >= 3 -> 0.45
                hasAce && cards.size >= 3 -> 0.20
                hasKing && hasQueen && cards.size >= 3 -> 0.15
                else -> 0.0
            }
            val totalSuitScore = lengthBonus + honorScore + synergyBonus
            if (totalSuitScore > bestSuitScore) {
                bestSuitScore = totalSuitScore
                bestSuit = suit
                bestLen = cards.size
                bestHasAce = hasAce
                bestHasKing = hasKing
                bestHasQueen = hasQueen
            }
        }

        // Evaluate side-suit high-card controls realistically on 5 cards
        var sideControl = 0.0
        for (c in hand) {
            if (c.suit == bestSuit) continue
            val suitLen = suitGroups[c.suit]?.size ?: 1
            sideControl += when (c.rank) {
                14 -> 0.75
                13 -> if (suitLen >= 2) 0.35 else 0.15
                12 -> if (suitLen >= 2) 0.10 else 0.0
                else -> 0.0
            }
        }

        // Base realistic 5-card Wave-1 expected trick power (calibrated for 7..9 typical bids)
        val rawExpected = 5.15 + bestSuitScore + sideControl
        // Gentle learned adjustment (bounded ±0.45 tricks so bots stay disciplined)
        val learnedOffset = ((profile.bidAggressionWeight.toDouble() - 1.0) * 1.8).coerceIn(-0.45, 0.45)
        val adaptedExpected = rawExpected + learnedOffset

        // Only truly monster 5-card hands (4+ in trump suit with A+K+Q or 5-card A+K) can reach 10
        val maxRealisticBid = when {
            bestLen >= 5 && bestHasAce && bestHasKing -> 10
            bestLen >= 4 && bestHasAce && bestHasKing && bestHasQueen -> 10
            bestLen >= 4 && (bestHasAce || bestHasKing) -> 9
            bestLen >= 3 && (bestHasAce || bestHasKing || aceCount >= 1) -> 9
            aceCount >= 2 -> 8
            else -> 7
        }

        val estimatedTricks = adaptedExpected.roundToInt().coerceIn(5, maxRealisticBid)
        val minNextBid = if (highestBid == null) 7 else highestBid + 1

        // Never recklessly overbid past realistic Wave-1 strength
        return if (minNextBid <= maxRealisticBid && estimatedTricks >= minNextBid) {
            DakRulesAndAi.AiBidDecision(BidActionType.BID, minNextBid)
        } else {
            DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        }
    }

    /**
     * Selects the strongest trump suit's lowest-safe card to hide as Hidden Trump,
     * preserving high honors (`A`/`K`/`Q`) in hand for immediate trump control.
     */
    fun chooseHiddenTrumpCard(hand: List<Card>): Card? {
        if (hand.isEmpty()) return null
        val bestSuitGroup = hand.groupBy { it.suit }.values.maxByOrNull { group ->
            var honors = 0
            for (c in group) {
                honors += when (c.rank) {
                    14 -> 14
                    13 -> 10
                    12 -> 6
                    11 -> 3
                    else -> 0
                }
            }
            group.size * 12 + honors
        } ?: hand
        // Hide the lowest card in our best suit (so A/K stay immediately usable)
        return bestSuitGroup.minByOrNull { it.rank } ?: hand.first()
    }

    /**
     * Full card-counting + tactical 2v2 trick-play decision.
     * Strictly respects `DakRulesAndAi.getLegalCards` (including the unified Show-Trump rule for both bidder and non-bidder).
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
    ): DakRulesAndAi.AiTrickDecision {
        val myTeam = seat.team
        val legal = DakRulesAndAi.getLegalCards(hand, leadSuit, trump, seat)
        if (legal.isEmpty()) {
            return DakRulesAndAi.AiTrickDecision.PlayCard(hand.first())
        }

        if (legal.size == 1) {
            return DakRulesAndAi.AiTrickDecision.PlayCard(legal.first())
        }

        val activeTrumpSuit = if (trump.isRevealed) (trump.suit ?: trump.hiddenCard?.suit) else null
        val ownKnownHidden = if (!trump.isRevealed && trump.hiddenBy == seat) trump.hiddenCard else null

        // 1. LEADING A TRICK
        if (currentTrickPlays.isEmpty()) {
            return DakRulesAndAi.AiTrickDecision.PlayCard(
                chooseBestLead(
                    seat = seat,
                    myTeam = myTeam,
                    hand = hand,
                    legal = legal,
                    activeTrumpSuit = activeTrumpSuit,
                    ownKnownHidden = ownKnownHidden,
                    callingTeam = callingTeam,
                    memory = memory,
                    profile = profile,
                )
            )
        }

        // 2. FOLLOWING A TRICK
        val currentWinner = DakRulesAndAi.determineTrickWinner(currentTrickPlays, activeTrumpSuit)
        val partnerWinning = currentWinner != null && currentWinner.seat.team == myTeam
        val isLastToAct = currentTrickPlays.size == 3
        val hasLeadSuit = leadSuit != null && hand.any { it.suit == leadSuit }

        // 2A. MUST FOLLOW LEAD SUIT
        if (hasLeadSuit && leadSuit != null) {
            val asc = legal.sortedBy { it.rank }
            val winnerCutWithTrump = activeTrumpSuit != null &&
                currentWinner != null &&
                currentWinner.card.suit == activeTrumpSuit &&
                leadSuit != activeTrumpSuit

            if (partnerWinning && currentWinner != null) {
                val partnerMaster = memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)
                val fourthSeat = seat.nextRightSeat()
                val fourthVoidInLead = memory.isSeatVoidIn(fourthSeat, leadSuit)
                val fourthCanRuff = activeTrumpSuit != null &&
                    leadSuit != activeTrumpSuit &&
                    fourthVoidInLead &&
                    !memory.isSeatVoidIn(fourthSeat, activeTrumpSuit) &&
                    memory.unseenCountInSuit(activeTrumpSuit, hand, ownKnownHidden) > 0

                val partnerSafe = isLastToAct ||
                    winnerCutWithTrump ||
                    (partnerMaster && !fourthCanRuff) ||
                    (currentTrickPlays.size == 2 && currentWinner.card.rank >= 13 && !fourthCanRuff)

                if (partnerSafe) {
                    // Partner is already winning safely -> dump lowest card
                    return DakRulesAndAi.AiTrickDecision.PlayCard(asc.first())
                }

                // 3rd seat & partner's lead is vulnerable: secure cheaply with a master card if we hold one
                val myMasters = asc.filter { memory.isMasterCard(it, hand, ownKnownHidden) }
                if (currentTrickPlays.size == 2 && myMasters.isNotEmpty() && !fourthCanRuff) {
                    return DakRulesAndAi.AiTrickDecision.PlayCard(myMasters.first())
                }
                return DakRulesAndAi.AiTrickDecision.PlayCard(asc.first())
            }

            // Opponent already cut with trump on a non-trump lead -> cannot beat, dump lowest
            if (winnerCutWithTrump) {
                return DakRulesAndAi.AiTrickDecision.PlayCard(asc.first())
            }

            // Opponent is winning in lead suit -> try to win as cheaply as possible
            val targetRank = currentWinner?.card?.rank ?: 0
            val beating = asc.filter { it.rank > targetRank }
            if (beating.isNotEmpty()) {
                if (isLastToAct) {
                    // 4th seat: strictly play the smallest beating card
                    return DakRulesAndAi.AiTrickDecision.PlayCard(beating.first())
                }
                // 2nd/3rd seat: if smallest beating card is already a master, play it immediately;
                // if 3rd seat and we also hold a master while higher unseen cards threaten beating.first(),
                // secure with the lowest master card when leadHighCardWeight is confident.
                val cheapestBeating = beating.first()
                if (memory.isMasterCard(cheapestBeating, hand, ownKnownHidden)) {
                    return DakRulesAndAi.AiTrickDecision.PlayCard(cheapestBeating)
                }
                val cheapestMaster = beating.firstOrNull { memory.isMasterCard(it, hand, ownKnownHidden) }
                if (currentTrickPlays.size == 2 && cheapestMaster != null && profile.leadHighCardWeight >= 0.92f) {
                    val fourthSeat = seat.nextRightSeat()
                    val fourthLikelyFollows = !memory.isSeatVoidIn(fourthSeat, leadSuit) &&
                        memory.unseenHigherCount(leadSuit, cheapestBeating.rank, hand, ownKnownHidden) > 0
                    if (fourthLikelyFollows) {
                        return DakRulesAndAi.AiTrickDecision.PlayCard(cheapestMaster)
                    }
                }
                return DakRulesAndAi.AiTrickDecision.PlayCard(cheapestBeating)
            }

            // Cannot beat opponent -> dump lowest card
            return DakRulesAndAi.AiTrickDecision.PlayCard(asc.first())
        }

        // 2B. VOID IN LEAD SUIT — TRUMP STILL HIDDEN
        if (!trump.isRevealed && trump.hiddenCard != null) {
            val partnerMaster = partnerWinning && currentWinner != null &&
                memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)
            val partnerStrong = partnerWinning && currentWinner != null &&
                (partnerMaster || currentWinner.card.rank >= 13 || (isLastToAct && currentWinner.card.rank >= 10))
            if (partnerStrong || (partnerWinning && isLastToAct)) {
                return DakRulesAndAi.AiTrickDecision.PlayCard(
                    chooseSmartDiscard(hand, legal, null, ownKnownHidden, memory)
                )
            }

            // Decide whether to reveal trump now based on game situation & learned reveal threshold
            val shouldReveal = when {
                trump.hiddenBy == seat -> {
                    // Bidder knows own hidden trump card; reveal to take control if opponent winning or partner weak
                    !partnerWinning || (currentTrickPlays.size == 2 && (currentWinner?.card?.rank ?: 0) < 12)
                }
                !partnerWinning -> {
                    // Non-bidder & opponent winning: reveal unless learned threshold strongly favors holding early
                    val holdEarly = trickNumber <= 2 &&
                        profile.trumpRevealThreshold >= 0.68f &&
                        (currentWinner?.card?.rank ?: 0) < 12 &&
                        callingTeam == myTeam
                    !holdEarly
                }
                else -> {
                    // Partner winning weakly on 3rd seat
                    currentTrickPlays.size == 2 &&
                        (currentWinner?.card?.rank ?: 0) <= 10 &&
                        profile.trumpRevealThreshold <= 0.45f
                }
            }
            if (shouldReveal) {
                return DakRulesAndAi.AiTrickDecision.ShowTrump
            }
            return DakRulesAndAi.AiTrickDecision.PlayCard(
                chooseSmartDiscard(hand, legal, null, ownKnownHidden, memory)
            )
        }

        // 2C. VOID IN LEAD SUIT — TRUMP REVEALED
        val myTrumps = if (activeTrumpSuit != null) {
            legal.filter { it.suit == activeTrumpSuit }.sortedBy { it.rank }
        } else {
            emptyList()
        }

        // Unified Show-Trump same-turn rule for both bidder and non-bidder:
        // If this seat just clicked Show Trump and holds >= 1 trump card, any trump card is legal (non-trumps are blocked).
        if (trump.isRevealed && trump.mustPlayRevealerSeat == seat && myTrumps.isNotEmpty() && activeTrumpSuit != null) {
            val winnerIsTrump = currentWinner?.card?.suit == activeTrumpSuit
            if (winnerIsTrump && currentWinner != null) {
                val overTrumps = myTrumps.filter { it.rank > currentWinner.card.rank }
                return DakRulesAndAi.AiTrickDecision.PlayCard(overTrumps.firstOrNull() ?: myTrumps.first())
            }
            return DakRulesAndAi.AiTrickDecision.PlayCard(myTrumps.first())
        }

        if (partnerWinning && currentWinner != null) {
            val partnerCutWithTrump = activeTrumpSuit != null && currentWinner.card.suit == activeTrumpSuit
            val partnerMaster = memory.isMasterCard(currentWinner.card, hand, ownKnownHidden)
            val fourthSeat = seat.nextRightSeat()
            val fourthVoidInLead = leadSuit != null && memory.isSeatVoidIn(fourthSeat, leadSuit)

            val partnerSafe = isLastToAct ||
                partnerCutWithTrump ||
                (partnerMaster && !fourthVoidInLead) ||
                (currentTrickPlays.size == 2 && currentWinner.card.rank >= 12 && !fourthVoidInLead)

            if (partnerSafe || myTrumps.isEmpty()) {
                // Partner is winning safely -> dump lowest junk card, NEVER waste a trump
                return DakRulesAndAi.AiTrickDecision.PlayCard(
                    chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory)
                )
            }

            // Partner's low card is exposed on 3rd seat -> ruff cheaply ONLY with a low/mid trump (never Ace/King)
            val cheapTrump = myTrumps.first()
            if (cheapTrump.rank <= 11) {
                return DakRulesAndAi.AiTrickDecision.PlayCard(cheapTrump)
            }
            return DakRulesAndAi.AiTrickDecision.PlayCard(
                chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory)
            )
        }

        // Opponent is winning & we are void in lead suit
        if (myTrumps.isNotEmpty() && activeTrumpSuit != null) {
            val winnerIsTrump = currentWinner?.card?.suit == activeTrumpSuit
            if (winnerIsTrump && currentWinner != null) {
                val overTrumps = myTrumps.filter { it.rank > currentWinner.card.rank }
                return if (overTrumps.isNotEmpty()) {
                    // Over-trump using the lowest winning trump
                    DakRulesAndAi.AiTrickDecision.PlayCard(overTrumps.first())
                } else {
                    // Cannot over-trump -> NEVER waste a losing trump; discard lowest junk
                    DakRulesAndAi.AiTrickDecision.PlayCard(
                        chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory)
                    )
                }
            }

            // Opponent winning with a non-trump card -> cut with the lowest trump (never waste high trumps)
            return DakRulesAndAi.AiTrickDecision.PlayCard(myTrumps.first())
        }

        return DakRulesAndAi.AiTrickDecision.PlayCard(
            chooseSmartDiscard(hand, legal, activeTrumpSuit, ownKnownHidden, memory)
        )
    }

    private fun chooseBestLead(
        seat: SeatId,
        myTeam: TeamId,
        hand: List<Card>,
        legal: List<Card>,
        activeTrumpSuit: Suit?,
        ownKnownHidden: Card?,
        callingTeam: TeamId?,
        memory: CardMemorySnapshot,
        profile: AiLearningProfile,
    ): Card {
        val myTrumps = if (activeTrumpSuit != null) {
            legal.filter { it.suit == activeTrumpSuit }.sortedByDescending { it.rank }
        } else {
            emptyList()
        }

        // 1. Trump Control Draw: draw out opponent trumps when we have trump dominance & opponents still hold trumps
        if (activeTrumpSuit != null && myTrumps.isNotEmpty()) {
            val opponentsHoldTrumps = memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
            val unseenTrumps = memory.unseenCountInSuit(activeTrumpSuit, hand, ownKnownHidden)
            val hasMasterTrump = memory.isMasterCard(myTrumps.first(), hand, ownKnownHidden)
            val hasTrumpControl = myTrumps.size >= 3 && (hasMasterTrump || myTrumps.size >= unseenTrumps)
            val isAggressiveDraw = callingTeam == myTeam && myTrumps.size >= 2 && hasMasterTrump && unseenTrumps in 1..4

            if (opponentsHoldTrumps && (hasTrumpControl || isAggressiveDraw)) {
                // Lead master trump to strip opponent trumps safely
                return if (hasMasterTrump) myTrumps.first() else myTrumps.last()
            }
        }

        // 2. Cash Safe Master Side Cards (Aces, or Kings/Queens promoted to master via card counting)
        val nonTrumpLegal = legal.filter { it.suit != activeTrumpSuit }.ifEmpty { legal }
        val masterNonTrumps = nonTrumpLegal.filter { card ->
            memory.isMasterCard(card, hand, ownKnownHidden)
        }
        if (masterNonTrumps.isNotEmpty() && profile.leadHighCardWeight >= 0.84f) {
            val safeMaster = masterNonTrumps.firstOrNull { card ->
                val oppVoid = memory.anyOpponentVoidIn(seat, card.suit)
                val oppCanRuff = activeTrumpSuit != null &&
                    oppVoid &&
                    memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
                !oppCanRuff
            }
            if (safeMaster != null) {
                return safeMaster
            }
        }

        // 3. Feed Partner's Known Void for a Ruff (when trump is revealed and partner isn't void in trump)
        if (activeTrumpSuit != null && !memory.isPartnerVoidIn(seat, activeTrumpSuit)) {
            val partnerVoidSuitCards = nonTrumpLegal.filter { card ->
                memory.isPartnerVoidIn(seat, card.suit) &&
                    !memory.isMasterCard(card, hand, ownKnownHidden) &&
                    memory.opponentsLikelyHoldingSuit(seat, card.suit, hand, ownKnownHidden)
            }
            if (partnerVoidSuitCards.isNotEmpty()) {
                return partnerVoidSuitCards.minBy { it.rank }
            }
        }

        // 4. Touching High Sequence Lead (e.g., K-Q or Q-J when higher honors are gone or to force out the Ace)
        val groupedBySuit = nonTrumpLegal.groupBy { it.suit }
        val bestSequenceLead = groupedBySuit.values
            .mapNotNull { suitCards ->
                val desc = suitCards.sortedByDescending { it.rank }
                if (desc.size >= 2 && desc[0].rank >= 12 && desc[0].rank - desc[1].rank == 1) {
                    val oppCanRuff = activeTrumpSuit != null &&
                        memory.anyOpponentVoidIn(seat, desc[0].suit) &&
                        memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
                    if (!oppCanRuff) desc.first() else null
                } else {
                    null
                }
            }
            .maxByOrNull { it.rank }
        if (bestSequenceLead != null && profile.leadHighCardWeight >= 0.96f) {
            return bestSequenceLead
        }

        // 5. Safe Defensive Lead: prefer lowest card from longest suit (avoiding breaking a bare K or Q)
        val scoredSuits = groupedBySuit.entries.sortedByDescending { (suit, cards) ->
            var score = cards.size * 10
            // Avoid leading into a suit where an opponent is known void and can ruff
            if (activeTrumpSuit != null && memory.anyOpponentVoidIn(seat, suit)) {
                score -= 22
            }
            // Slight penalty for breaking a 2-card suit headed by an unprotected King/Queen
            if (cards.size == 2 && cards.any { it.rank in 12..13 } && cards.none { it.rank == 14 }) {
                score -= 8
            }
            score
        }
        val chosenSuitCards = scoredSuits.firstOrNull()?.value ?: nonTrumpLegal
        return chosenSuitCards.minBy { it.rank }
    }

    /**
     * Dumps the lowest junk card while protecting trumps, master cards, and guarded honors.
     */
    private fun chooseSmartDiscard(
        hand: List<Card>,
        candidates: List<Card>,
        trumpSuit: Suit?,
        ownKnownHidden: Card?,
        memory: CardMemorySnapshot,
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
                keepCost += 30
            } else if (card.rank == 14) {
                keepCost += 24
            } else if (card.rank == 13) {
                // Keep a guarded King (length >= 2) far more than a hopeless singleton King
                val len = suitLengths[card.suit] ?: 1
                keepCost += if (len >= 2) 14 else 6
            } else if (card.rank == 12) {
                val len = suitLengths[card.suit] ?: 1
                keepCost += if (len >= 3) 8 else 3
            }
            // Slightly favor shedding a low card from a weak short suit to create a future ruffing void
            val len = suitLengths[card.suit] ?: 1
            if (len == 1 && card.rank <= 9) {
                keepCost -= 2
            }
            keepCost
        } ?: candidates.first()
    }
}
