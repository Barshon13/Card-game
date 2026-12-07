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
        return createDeterministicUnbiasedDeck(generateSecureSeed())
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
     * If violated, reshuffles ONLY the 32 undealt cards and retries up to 50 iterations.
     */
    fun dealRemaining32WithFairTrumpGuard(
        undealt32Cards: List<Card>,
        initialHandsWithHiddenIncluded: Map<SeatId, List<Card>>,
        bidderSeat: SeatId,
        dealerSeat: SeatId,
        trumpSuit: Suit,
        maxAttempts: Int = 50,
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
        maxAttempts: Int = 50,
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

            // Simulate 4 + 4 packet deal counter-clockwise starting from (dealerSeat + 1) % 4
            val addedCounts = IntArray(4)
            var idx = 0
            // Wave 2: 4 cards per seat
            for (p in 0 until 4) {
                repeat(4) {
                    if (candidate[idx++].suit == trumpSuit) addedCounts[p]++
                }
            }
            // Wave 3: 4 cards per seat
            for (p in 0 until 4) {
                repeat(4) {
                    if (candidate[idx++].suit == trumpSuit) addedCounts[p]++
                }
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
            if (bidderValid && othersValid) {
                return candidate.toList()
            }

            val bidderPenalty = when {
                bidderTotalTrumps < 3 -> (3 - bidderTotalTrumps) * 10
                bidderTotalTrumps > 6 -> (bidderTotalTrumps - 6) * 10
                else -> 0
            }
            val otherPenalty = max(0, maxOtherTrumps - 5) * 12
            val totalPenalty = bidderPenalty + otherPenalty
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
