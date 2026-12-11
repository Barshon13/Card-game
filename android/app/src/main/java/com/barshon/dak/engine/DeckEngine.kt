package com.barshon.dak.engine

import java.security.SecureRandom
import kotlin.math.max
import kotlin.random.Random

/**
 * Pure unbiased multi-pass SecureRandom & Deterministic Seed shuffle +
 * Post-Bid Symmetric Fair Trump Distribution Engine.
 */
object DeckEngine {

    /**
     * Generates a fresh cryptographically strong random 64-bit seed via `SecureRandom`.
     */
    fun generateSecureSeed(): Long = SecureRandom().nextLong()

    /**
     * Shuffles a brand-new 52-card deck using pure, unbiased multi-pass `SecureRandom` Fisher-Yates
     * interleaved with simulated physical Riffle Shuffles + Random Cut.
     * Deliberately performs NO pre-bid suit balancing across packets.
     */
    fun createUnbiasedShuffledDeck(): List<Card> {
        // Live path: the deterministic deck (seeded from SecureRandom) gets
        // one final complete Fisher-Yates pass driven directly by
        // SecureRandom, so live shuffling never depends on `Random()`.
        // The deterministic `createDeterministicUnbiasedDeck(seed)` below
        // keeps `Random(seed)` on purpose — replays must reconstruct the
        // exact same deck from the round seed.
        return shuffleWithSecureRandom(createDeterministicUnbiasedDeck(generateSecureSeed()))
    }

    /**
     * Complete Fisher-Yates shuffle driven by `java.security.SecureRandom`.
     * Live (non-replay) path only — see [createUnbiasedShuffledDeck].
     */
    fun shuffleWithSecureRandom(cards: List<Card>): List<Card> {
        val secure = SecureRandom()
        val working = ArrayList(cards)
        for (i in working.lastIndex downTo 1) {
            val j = secure.nextInt(i + 1)
            if (i != j) {
                val tmp = working[i]
                working[i] = working[j]
                working[j] = tmp
            }
        }
        return working
    }

    /** High-card points: A=4, K=3, Q=2, J=1. */
    fun highCardPoints(hand: List<Card>): Int = hand.sumOf { card ->
        val points: Int = when (card.rank) {
            14 -> 4
            13 -> 3
            12 -> 2
            11 -> 1
            else -> 0
        }
        points
    }

    /** Honor / point card for the Stage-1 deal: A, K, Q, J or 10. */
    fun isHonorOrPointCard(card: Card): Boolean = card.rank >= 10

    /**
     * Stage-1 fairness for a 5-card opening hand: at least 1 honor/point
     * card (A, K, Q, J, 10) and never 3+ Aces in the first 5.
     */
    fun isFairFirstFiveHand(hand: List<Card>): Boolean =
        hand.any { isHonorOrPointCard(it) } && hand.count { it.rank == 14 } < 3

    /** Number of Stage-1 violations across all four 5-card hands (0 = fair). */
    fun firstFiveViolationCount(hands: Map<Int, List<Card>>): Int =
        hands.values.sumOf { hand ->
            var violations = 0
            if (hand.none { isHonorOrPointCard(it) }) violations++
            if (hand.count { it.rank == 14 } >= 3) violations++
            violations
        }

    data class FairFirstFiveDeal(
        val wave1Hands: Map<Int, List<Card>>,
        val remaining32: List<Card>,
        val attemptsUsed: Int,
        val isValid: Boolean,
    )

    /**
     * Stage 1 — fair initial deal (TASK 2c): deals 5 cards each from a
     * deterministic shuffle of `seed`, validating that every player gets
     * >= 1 honor/point card and nobody gets 3+ Aces in the first 5.
     * Retries with deterministically derived seeds (`seed + attempt`) up
     * to [maxAttempts] times (default 30); if no shuffle passes, returns
     * the least-violating deal so play can never stall. Deterministic in
     * `seed`, so engine replays reconstruct the exact same hands.
     */
    fun dealFairFirstFiveHands(
        seed: Long,
        dealerSeat: Int,
        maxAttempts: Int = 30,
    ): FairFirstFiveDeal {
        val dealOrder = PureGameState.dealOrderFromDealer(dealerSeat)
        var bestDeal: FairFirstFiveDeal? = null
        var bestViolations = Int.MAX_VALUE
        val attempts = maxAttempts.coerceAtLeast(1)
        for (attempt in 0 until attempts) {
            val deck = createDeterministicUnbiasedDeck(seed + attempt.toLong())
            val hands = LinkedHashMap<Int, List<Card>>(4)
            var cursor = 0
            for (seat in dealOrder) {
                hands[seat] = deck.subList(cursor, cursor + 5).toList()
                cursor += 5
            }
            val remaining32 = deck.subList(cursor, 52).toList()
            val violations = firstFiveViolationCount(hands)
            if (violations == 0) {
                return FairFirstFiveDeal(
                    wave1Hands = hands,
                    remaining32 = remaining32,
                    attemptsUsed = attempt + 1,
                    isValid = true,
                )
            }
            if (violations < bestViolations) {
                bestViolations = violations
                bestDeal = FairFirstFiveDeal(
                    wave1Hands = hands,
                    remaining32 = remaining32,
                    attemptsUsed = attempt + 1,
                    isValid = false,
                )
            }
        }
        return bestDeal ?: FairFirstFiveDeal(
            wave1Hands = emptyMap(),
            remaining32 = emptyList(),
            attemptsUsed = attempts,
            isValid = false,
        )
    }

    /**
     * Stage-2 fairness for the full 13-card hands once trump is known
     * (TASK 2c). `fullHands` are the final 13-card hands — the bidder's
     * hand includes the hidden trump card, which returns to the bidder.
     * Requires: (1) every player holds >= 1 trump, (2) neither team holds
     * more than 8 trumps out of 13 (so the defending team always holds
     * >= 5 trumps), (3) every player has >= 5 HCP across 13 cards.
     */
    fun validateFullHandsAfterDeal(
        fullHands: Map<Int, List<Card>>,
        trumpSuit: Suit,
        bidderSeat: Int,
    ): Boolean {
        if (fullHands.size < 4) return false
        val trumpCounts = IntArray(4) { seat ->
            fullHands[seat].orEmpty().count { it.suit == trumpSuit }
        }
        for (seat in 0..3) {
            if (trumpCounts[seat] < 1) return false
            if (highCardPoints(fullHands[seat].orEmpty()) < 5) return false
        }
        val callingTeam = PureGameState.teamOfSeat(bidderSeat)
        for (team in 0..1) {
            val teamTrumps = (0..3)
                .filter { PureGameState.teamOfSeat(it) == team }
                .sumOf { trumpCounts[it] }
            if (teamTrumps > 8) return false
            if (team != callingTeam && teamTrumps < 5) return false
        }
        return true
    }

    /** Number of Stage-2 violations in `fullHands` (0 = fair). */
    fun fullHandsViolationCount(
        fullHands: Map<Int, List<Card>>,
        trumpSuit: Suit,
        bidderSeat: Int,
    ): Int {
        var violations = 0
        val trumpCounts = IntArray(4) { seat ->
            fullHands[seat].orEmpty().count { it.suit == trumpSuit }
        }
        for (seat in 0..3) {
            if (trumpCounts[seat] < 1) violations++
            if (highCardPoints(fullHands[seat].orEmpty()) < 5) violations++
        }
        val callingTeam = PureGameState.teamOfSeat(bidderSeat)
        for (team in 0..1) {
            val teamTrumps = (0..3)
                .filter { PureGameState.teamOfSeat(it) == team }
                .sumOf { trumpCounts[it] }
            if (teamTrumps > 8) violations += teamTrumps - 8
            if (team != callingTeam && teamTrumps < 5) violations += 5 - teamTrumps
        }
        return violations
    }

    /**
     * Pure deterministic 52-card shuffle from a 64-bit `seed`:
     * Runs 7 passes of Fisher-Yates + simulated physical Riffle Shuffles + Random Cut.
     * Given the same `seed`, produces the exact same 52-card sequence across all devices and replays.
     */
    fun createDeterministicUnbiasedDeck(seed: Long): List<Card> {
        val rng = Random(seed)
        var working = ArrayList<Card>(52)
        for (suit in Suit.entries) {
            for (rank in 2..14) {
                working.add(Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank))
            }
        }

        repeat(7) {
            fisherYatesInPlaceDeterministic(working, rng)
            working = simulateRiffleShuffleDeterministic(working, rng)
        }

        val cutIndex = 10 + rng.nextInt(33) // 10..42
        val cutDeck = ArrayList<Card>(52)
        for (i in cutIndex until working.size) cutDeck.add(working[i])
        for (i in 0 until cutIndex) cutDeck.add(working[i])
        return cutDeck
    }

    /**
     * Symmetric Post-Bid Fair Trump Distribution Guard:
     * Once the winning bidder (Human or AI) locks in `trumpSuit`, deals the remaining 32 undealt cards
     * in contiguous `4 + 4` clockwise packets starting from `(dealerSeat + 1) % 4` and verifies:
     * 1. Bidder's full 13-card hand (initial 5 including hidden trump + remaining 8) contains `3..6` trumps.
     * 2. No single non-bidding player receives `>= 6` cards of `trumpSuit`.
     * 3. Stage-2 fairness (TASK 2c, see [validateFullHandsAfterDeal]): every player holds >= 1 trump
     *    in 13 cards, neither team holds more than 8 trumps, the defending team holds >= 5 trumps,
     *    and every player has >= 5 HCP across 13 cards.
     * If violated, reshuffles ONLY the 32 undealt cards and retries up to 30 iterations.
     */
    fun dealRemaining32WithFairTrumpGuard(
        undealt32Cards: List<Card>,
        initialHandsWithHiddenIncluded: Map<SeatId, List<Card>>,
        bidderSeat: SeatId,
        dealerSeat: SeatId,
        trumpSuit: Suit,
        maxAttempts: Int = 30,
    ): List<Card> {
        val indexedHands = initialHandsWithHiddenIncluded.entries.associate { (seat, cards) ->
            seat.seatIndex to cards
        }
        return dealRemaining32WithFairTrumpGuardDeterministic(
            seed = generateSecureSeed(),
            undealt32Cards = undealt32Cards,
            initialHandsWithHiddenIncluded = indexedHands,
            bidderSeat = bidderSeat.seatIndex,
            dealerSeat = dealerSeat.seatIndex,
            trumpSuit = trumpSuit,
            maxAttempts = maxAttempts,
        )
    }

    /**
     * Pure deterministic version of the Symmetric Post-Bid Fair Trump Distribution Guard
     * keyed by `seed`, seat indices (`0..3`), and `trumpSuit`.
     */
    fun dealRemaining32WithFairTrumpGuardDeterministic(
        seed: Long,
        undealt32Cards: List<Card>,
        initialHandsWithHiddenIncluded: Map<Int, List<Card>>,
        bidderSeat: Int,
        dealerSeat: Int,
        trumpSuit: Suit,
        maxAttempts: Int = 30,
    ): List<Card> {
        if (undealt32Cards.size < 32) return undealt32Cards

        val rng = Random(seed xor (trumpSuit.ordinal.toLong() shl 16) xor (bidderSeat.toLong() shl 8) xor -0x3A5C8F124E7B901DL)
        val dealOrder = intArrayOf(
            (dealerSeat + 1) % 4,
            (dealerSeat + 2) % 4,
            (dealerSeat + 3) % 4,
            dealerSeat % 4,
        )
        val initialCounts = IntArray(4) { p ->
            val seat = dealOrder[p]
            initialHandsWithHiddenIncluded[seat].orEmpty().count { it.suit == trumpSuit }
        }

        var candidate = ArrayList<Card>(undealt32Cards)
        var bestCandidate: List<Card> = candidate.toList()
        var bestPenalty = Int.MAX_VALUE

        for (attempt in 0 until maxAttempts.coerceAtLeast(1)) {
            if (attempt > 0) {
                candidate = ArrayList(undealt32Cards)
                repeat(3) {
                    fisherYatesInPlaceDeterministic(candidate, rng)
                    candidate = simulateRiffleShuffleDeterministic(candidate, rng)
                }
            }

            // Simulate 4 + 4 packet deal counter-clockwise starting from (dealerSeat + 1) % 4,
            // collecting the 8 cards each position receives so the full
            // 13-card hands can be validated (Stage-2 fairness, TASK 2c).
            val addedByPosition = Array(4) { ArrayList<Card>(8) }
            var idx = 0
            // Wave 2: 4 cards per seat
            for (p in 0 until 4) {
                repeat(4) {
                    addedByPosition[p].add(candidate[idx++])
                }
            }
            // Wave 3: 4 cards per seat
            for (p in 0 until 4) {
                repeat(4) {
                    addedByPosition[p].add(candidate[idx++])
                }
            }

            val addedCounts = IntArray(4) { p ->
                addedByPosition[p].count { it.suit == trumpSuit }
            }

            var bidderTotalTrumps = 0
            var maxOtherTrumps = 0
            for (p in 0 until 4) {
                val seat = dealOrder[p]
                val total = initialCounts[p] + addedCounts[p]
                if (seat == bidderSeat) {
                    bidderTotalTrumps = total
                } else if (total > maxOtherTrumps) {
                    maxOtherTrumps = total
                }
            }

            val bidderValid = bidderTotalTrumps in 3..6
            val othersValid = maxOtherTrumps < 6
            // Stage-2 fairness on the full 13-card hands: the bidder's
            // initial 5 already include the hidden trump card, which
            // returns to the bidder, so initial + added 8 = final 13.
            val fullHands = (0..3).associate { p ->
                val seat = dealOrder[p]
                seat to (initialHandsWithHiddenIncluded[seat].orEmpty() + addedByPosition[p])
            }
            val stage2Valid = validateFullHandsAfterDeal(
                fullHands = fullHands,
                trumpSuit = trumpSuit,
                bidderSeat = bidderSeat,
            )
            if (bidderValid && othersValid && stage2Valid) {
                return candidate.toList()
            }

            val bidderPenalty = when {
                bidderTotalTrumps < 3 -> (3 - bidderTotalTrumps) * 10
                bidderTotalTrumps > 6 -> (bidderTotalTrumps - 6) * 10
                else -> 0
            }
            val otherPenalty = max(0, maxOtherTrumps - 5) * 12
            val stage2Penalty = fullHandsViolationCount(
                fullHands = fullHands,
                trumpSuit = trumpSuit,
                bidderSeat = bidderSeat,
            ) * 8
            val totalPenalty = bidderPenalty + otherPenalty + stage2Penalty
            if (totalPenalty < bestPenalty) {
                bestPenalty = totalPenalty
                bestCandidate = candidate.toList()
            }
        }

        return bestCandidate
    }

    private fun fisherYatesInPlaceDeterministic(cards: ArrayList<Card>, rng: Random) {
        for (i in cards.lastIndex downTo 1) {
            val j = rng.nextInt(i + 1)
            if (i != j) {
                val tmp = cards[i]
                cards[i] = cards[j]
                cards[j] = tmp
            }
        }
    }

    private fun simulateRiffleShuffleDeterministic(deck: ArrayList<Card>, rng: Random): ArrayList<Card> {
        val mid = deck.size / 2
        val variance = (deck.size / 14).coerceAtLeast(1)
        val split = (mid - variance + rng.nextInt(variance * 2 + 1)).coerceIn(1, deck.lastIndex)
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
}
