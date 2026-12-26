package com.barshon.dak.engine

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt
import kotlin.random.Random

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
    // Ordered public play history (seat to card) so the memory can be
    // persisted in the offline save and rebuilt exactly after a kill/resume
    // or an undo, instead of resetting (which silently disabled the
    // endgame solver and corrupted void inference after every resume).
    private val orderedPlays = mutableListOf<Pair<SeatId, Card>>()
    private val showTrumpVoids = mutableListOf<Pair<SeatId, Suit>>()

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
        orderedPlays.clear()
        showTrumpVoids.clear()
    }

    /** Ordered public plays, for persisting in the offline save. */
    fun exportPlays(): List<Pair<SeatId, Card>> = orderedPlays.toList()

    /** Show-Trump void deductions (seat was void in the led suit). */
    fun exportShowTrumpVoids(): List<Pair<SeatId, Suit>> = showTrumpVoids.toList()

    /**
     * Rebuilds the memory from a persisted play history. Plays are grouped
     * in tricks of 4 in play order, so the lead suit of each play is the
     * first card of its trick; [currentTrickLeadSuit] covers a trailing
     * partial trick whose leader is not at a multiple-of-4 offset after a
     * repaired resume (the caller passes the restored lead suit).
     */
    fun restore(
        plays: List<Pair<SeatId, Card>>,
        voids: List<Pair<SeatId, Suit>> = emptyList(),
    ) {
        reset()
        plays.forEachIndexed { index, (seat, card) ->
            val leadSuit = if (index % 4 == 0) null else plays[index - (index % 4)].second.suit
            recordPlay(seat, card, leadSuit)
        }
        voids.forEach { (seat, suit) -> recordShowTrumpVoid(seat, suit) }
    }

    fun recordPlay(seat: SeatId, card: Card, leadSuit: Suit?) {
        // Position inside the current trick, from the ordered history.
        // Some callers pass the merged lead suit even for the leader
        // (leadSuit == card.suit), which used to lose the led-suit record;
        // the history position is the reliable leader signal.
        val positionInTrick = orderedPlays.size % 4
        val derivedLeadSuit = if (positionInTrick == 0) {
            null
        } else {
            orderedPlays[orderedPlays.size - positionInTrick].second.suit
        }
        val effectiveLeadSuit = leadSuit ?: derivedLeadSuit
        if (seenCardIds.add(card.id)) {
            orderedPlays.add(seat to card)
            playedRanksBySuit.getOrPut(card.suit) { mutableSetOf() }.add(card.rank)
            val counts = seatSuitPlayCounts.getOrPut(seat) { mutableMapOf() }
            counts[card.suit] = (counts[card.suit] ?: 0) + 1
            if (effectiveLeadSuit == null || positionInTrick == 0) {
                seatLedSuits.getOrPut(seat) { mutableSetOf() }.add(card.suit)
            }
        }
        if (effectiveLeadSuit != null && card.suit != effectiveLeadSuit && positionInTrick != 0) {
            voidSeatsBySuit.getOrPut(effectiveLeadSuit) { mutableSetOf() }.add(seat)
        }
    }

    fun recordShowTrumpVoid(seat: SeatId, leadSuit: Suit?) {
        if (leadSuit != null) {
            voidSeatsBySuit.getOrPut(leadSuit) { mutableSetOf() }.add(seat)
            if ((seat to leadSuit) !in showTrumpVoids) showTrumpVoids.add(seat to leadSuit)
        }
    }

    fun snapshot(): CardMemorySnapshot {
        return CardMemorySnapshot(
            playedRanksBySuit = playedRanksBySuit.mapValues { (_, ranks) -> ranks.toSet() },
            voidSeatsBySuit = voidSeatsBySuit.mapValues { (_, seats) -> seats.toSet() },
            seatSuitPlayCounts = seatSuitPlayCounts.mapValues { (_, m) -> m.toMap() },
            seatLedSuits = seatLedSuits.mapValues { (_, s) -> s.toSet() },
            orderedPlays = orderedPlays.toList(),
        )
    }
}

@Immutable
data class CardMemorySnapshot(
    val playedRanksBySuit: Map<Suit, Set<Int>> = Suit.entries.associateWith { emptySet() },
    val voidSeatsBySuit: Map<Suit, Set<SeatId>> = Suit.entries.associateWith { emptySet() },
    val seatSuitPlayCounts: Map<SeatId, Map<Suit, Int>> = emptyMap(),
    val seatLedSuits: Map<SeatId, Set<Suit>> = emptyMap(),
    /**
     * Ordered PUBLIC plays (seat to card) in play order, tricks of 4.
     * Partner signalling reads only this — cards everyone at the table
     * has already seen. Never contains unplayed/hidden cards.
     */
    val orderedPlays: List<Pair<SeatId, Card>> = emptyList(),
) {
    /**
     * Played ranks per suit, unioning the stored map with [orderedPlays].
     * A snapshot rebuilt from the public play history alone (offline-save
     * restore, remote merge, tests) therefore counts exactly the same as
     * one recorded play-by-play — memory can no longer silently go stale
     * because one of the two representations was not fed.
     */
    fun effectivePlayedRanksBySuit(): Map<Suit, Set<Int>> {
        if (orderedPlays.isEmpty()) return playedRanksBySuit
        val merged = Suit.entries.associateWith { suit ->
            playedRanksBySuit[suit].orEmpty().toMutableSet()
        }
        for ((_, card) in orderedPlays) merged[card.suit]?.add(card.rank)
        return merged
    }

    /**
     * Confirmed voids per suit, unioning the stored map with voids
     * derived from [orderedPlays] (a seat that did not follow the led
     * suit of its trick is void in it) and, when supplied, from the
     * cards already on the table in the current trick.
     */
    fun effectiveVoidSeatsBySuit(
        currentTrickPlays: List<TrickPlay> = emptyList(),
        leadSuit: Suit? = null,
    ): Map<Suit, Set<SeatId>> {
        val merged = Suit.entries.associateWith { suit ->
            voidSeatsBySuit[suit].orEmpty().toMutableSet()
        }
        orderedPlays.forEachIndexed { index, (seat, card) ->
            if (index % 4 == 0) return@forEachIndexed
            val led = orderedPlays[index - (index % 4)].second.suit
            if (card.suit != led) merged[led]?.add(seat)
        }
        val tableLead = leadSuit ?: currentTrickPlays.firstOrNull()?.card?.suit
        if (tableLead != null) {
            for (play in currentTrickPlays) {
                if (play.card.suit != tableLead) merged[tableLead]?.add(play.seat)
            }
        }
        return merged
    }

    /** Suits each seat has led, stored map unioned with [orderedPlays] leaders. */
    fun effectiveSeatLedSuits(): Map<SeatId, Set<Suit>> {
        if (orderedPlays.isEmpty()) return seatLedSuits
        val merged = SeatId.entries.associateWith { seat ->
            seatLedSuits[seat].orEmpty().toMutableSet()
        }
        orderedPlays.forEachIndexed { index, (seat, card) ->
            if (index % 4 == 0) merged[seat]?.add(card.suit)
        }
        return merged
    }

    /** Cards each seat has played per suit, stored map unioned with [orderedPlays]. */
    fun effectiveSeatSuitPlayCounts(): Map<SeatId, Map<Suit, Int>> {
        if (orderedPlays.isEmpty()) return seatSuitPlayCounts
        val merged = SeatId.entries.associateWith { seat ->
            (seatSuitPlayCounts[seat].orEmpty()).toMutableMap()
        }
        // orderedPlays is authoritative when present; recount from it so
        // a partially-fed stored map cannot double-count.
        val fromHistory = SeatId.entries.associateWith { mutableMapOf<Suit, Int>() }
        for ((seat, card) in orderedPlays) {
            val counts = fromHistory[seat] ?: continue
            counts[card.suit] = (counts[card.suit] ?: 0) + 1
        }
        for (seat in SeatId.entries) {
            val historyCounts = fromHistory[seat].orEmpty()
            if (historyCounts.isNotEmpty()) {
                merged[seat]?.clear()
                merged[seat]?.putAll(historyCounts)
            }
        }
        return merged
    }

    /**
     * This snapshot enriched with the cards already on the table, for
     * callers that record a trick only once it completes. Played ranks
     * and voids always merge; [orderedPlays] is extended only when it
     * ends exactly at a trick boundary, so partner-signal trick
     * numbering can never be shifted by a partial history.
     */
    fun withCurrentTrick(
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
    ): CardMemorySnapshot {
        if (currentTrickPlays.isEmpty()) return this
        val knownIds = orderedPlays.map { it.second.id }.toSet()
        val newPlays = currentTrickPlays.filter { it.card.id !in knownIds }
        if (newPlays.isEmpty()) return this
        val tableLead = leadSuit ?: currentTrickPlays.first().card.suit
        val played = Suit.entries.associateWith { suit ->
            effectivePlayedRanksBySuit()[suit].orEmpty().toMutableSet()
        }
        val voids = Suit.entries.associateWith { suit ->
            effectiveVoidSeatsBySuit()[suit].orEmpty().toMutableSet()
        }
        for (play in newPlays) {
            played[play.card.suit]?.add(play.card.rank)
            if (play.card.suit != tableLead) voids[tableLead]?.add(play.seat)
        }
        val extendHistory = orderedPlays.size % 4 == 0
        return copy(
            playedRanksBySuit = played,
            voidSeatsBySuit = voids,
            orderedPlays = if (extendHistory) {
                orderedPlays + newPlays.map { it.seat to it.card }
            } else {
                orderedPlays
            },
        )
    }

    /** Public cards [seat] has already played, in play order (partner's known cards). */
    fun knownCardsPlayedBy(seat: SeatId): List<Card> =
        orderedPlays.filter { it.first == seat }.map { it.second }

    /** Honors (J/Q/K/A) [seat] has already shown in public. */
    fun honorsPlayedBy(seat: SeatId): List<Card> =
        knownCardsPlayedBy(seat).filter { it.rank >= 11 }

    fun cardsPlayedByCount(seat: SeatId): Int = knownCardsPlayedBy(seat).size

    /** Suits [seat] is confirmed void in (stored + derived). */
    fun knownVoidSuits(seat: SeatId): Set<Suit> =
        Suit.entries.filter { suit -> seat in effectiveVoidSeatsBySuit()[suit].orEmpty() }.toSet()

    /**
     * Exact unseen ranks per suit: every rank not played, not in
     * [myHand], not the known hidden card and not on the table. This is
     * the exact endgame pool the solver samples from.
     */
    fun unseenRanksBySuit(
        myHand: List<Card>,
        knownHiddenCard: Card? = null,
        currentTrickPlays: List<TrickPlay> = emptyList(),
    ): Map<Suit, List<Int>> {
        val played = effectivePlayedRanksBySuit()
        val tableRanks = currentTrickPlays.groupBy({ it.card.suit }, { it.card.rank })
        return Suit.entries.associateWith { suit ->
            val gone = played[suit].orEmpty() +
                myHand.filter { it.suit == suit }.map { it.rank } +
                tableRanks[suit].orEmpty() +
                listOfNotNull(knownHiddenCard?.takeIf { it.suit == suit }?.rank)
            (2..14).filter { it !in gone }
        }
    }

    /** Exact unseen trump ranks (empty when trump is unknown or exhausted). */
    fun unseenTrumpRanks(
        trumpSuit: Suit?,
        myHand: List<Card>,
        knownHiddenCard: Card? = null,
        currentTrickPlays: List<TrickPlay> = emptyList(),
    ): List<Int> =
        if (trumpSuit == null) {
            emptyList()
        } else {
            unseenRanksBySuit(myHand, knownHiddenCard, currentTrickPlays)[trumpSuit].orEmpty()
        }

    /**
     * Other seats that can still hold [suit]: not confirmed void in it,
     * and at least one card of the suit is unseen. Empty means the suit
     * is exhausted or every other seat is known void — exact counting
     * the lead/discard logic and the solver constraints rely on.
     */
    fun possibleHoldersOfSuit(
        suit: Suit,
        mySeat: SeatId,
        myHand: List<Card>,
        knownHiddenCard: Card? = null,
        currentTrickPlays: List<TrickPlay> = emptyList(),
    ): List<SeatId> {
        if (unseenRanksBySuit(myHand, knownHiddenCard, currentTrickPlays)[suit].isNullOrEmpty()) {
            return emptyList()
        }
        val voids = effectiveVoidSeatsBySuit(currentTrickPlays)
        return SeatId.entries.filter { seat ->
            seat != mySeat && seat !in voids[suit].orEmpty()
        }
    }

    /**
     * Min..max cards of [suit] [seat] can still hold, from the exact
     * unseen count and every other possible holder's remaining slots
     * ([remainingSlots] per seat; seats absent from the map are assumed
     * able to hold all unseen cards of the suit).
     */
    fun seatSuitRemainingBounds(
        seat: SeatId,
        suit: Suit,
        mySeat: SeatId,
        myHand: List<Card>,
        knownHiddenCard: Card? = null,
        currentTrickPlays: List<TrickPlay> = emptyList(),
        remainingSlots: Map<SeatId, Int> = emptyMap(),
    ): IntRange {
        val unseen = unseenRanksBySuit(myHand, knownHiddenCard, currentTrickPlays)[suit]
            .orEmpty().size
        if (seat == mySeat || unseen == 0 || isSeatVoidIn(seat, suit)) return 0..0
        val holders = possibleHoldersOfSuit(suit, mySeat, myHand, knownHiddenCard, currentTrickPlays)
        if (seat !in holders) return 0..0
        val seatCapacity = remainingSlots[seat] ?: unseen
        val othersCapacity = holders.filter { it != seat }
            .sumOf { other -> remainingSlots[other] ?: unseen }
        val min = (unseen - othersCapacity).coerceAtLeast(0)
        val max = minOf(unseen, seatCapacity)
        return min..maxOf(min, max)
    }

    fun totalPlayedCount(): Int = effectivePlayedRanksBySuit().values.sumOf { it.size }

    fun trumpsPlayedCount(trumpSuit: Suit?): Int =
        if (trumpSuit == null) 0 else effectivePlayedRanksBySuit()[trumpSuit]?.size ?: 0

    fun unseenHigherCount(suit: Suit, rank: Int, myHand: List<Card>, knownHiddenCard: Card? = null): Int {
        val played = effectivePlayedRanksBySuit()[suit].orEmpty()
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
        val played = effectivePlayedRanksBySuit()[suit].orEmpty()
        val myRanks = myHand.asSequence().filter { it.suit == suit }.map { it.rank }.toSet()
        val hiddenRank = if (knownHiddenCard?.suit == suit) knownHiddenCard.rank else null
        return listOf(14, 13, 12, 11).filter { it !in played && it !in myRanks && it != hiddenRank }
    }

    fun unseenCountInSuit(suit: Suit, myHand: List<Card>, knownHiddenCard: Card? = null): Int {
        val playedCount = effectivePlayedRanksBySuit()[suit]?.size ?: 0
        val myCount = myHand.count { it.suit == suit }
        val hiddenCount = if (knownHiddenCard?.suit == suit && myHand.none { it.id == knownHiddenCard.id }) 1 else 0
        return (13 - playedCount - myCount - hiddenCount).coerceAtLeast(0)
    }

    fun isSeatVoidIn(seat: SeatId, suit: Suit): Boolean =
        seat in effectiveVoidSeatsBySuit()[suit].orEmpty()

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

        val ledByBidder = effectiveSeatLedSuits()[bidderSeat].orEmpty()
        val bidderPlays = effectiveSeatSuitPlayCounts()[bidderSeat].orEmpty()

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
     * Most likely hidden trump suit among the suits [myHand] actually holds
     * (excluding [excludeSuit], e.g. the led suit the bot is void in), using
     * only public information: unseen counts, suits the bidder has/hasn't
     * led or played, and confirmed voids. Ties break toward the suit where
     * the bot's own holding is strongest. This is what a fair non-bidder bot
     * may use for a Show-Trump decision — never the real hidden suit.
     */
    fun suspectedTrumpSuitAmongHeld(
        bidderSeat: SeatId?,
        myHand: List<Card>,
        excludeSuit: Suit?,
    ): Suit? {
        val held = myHand.map { it.suit }.toSet() - setOfNotNull(excludeSuit)
        if (held.isEmpty()) return null
        val ledByBidder = bidderSeat?.let { effectiveSeatLedSuits()[it].orEmpty() }.orEmpty()
        val bidderPlays = bidderSeat?.let { effectiveSeatSuitPlayCounts()[it].orEmpty() }.orEmpty()
        return held
            .filter { suit ->
                (bidderSeat == null || !isSeatVoidIn(bidderSeat, suit)) &&
                    unseenCountInSuit(suit, myHand) > 0
            }
            .maxWithOrNull(
                compareBy<Suit> { suit ->
                    var suspicion = unseenCountInSuit(suit, myHand) * 3
                    if (suit !in ledByBidder) suspicion += 12
                    val timesPlayed = bidderPlays[suit] ?: 0
                    if (timesPlayed == 0) suspicion += 6
                    suspicion -= timesPlayed * 4
                    suspicion
                }.thenBy { suit -> myHand.filter { it.suit == suit }.maxOfOrNull { it.rank } ?: 0 }
                    .thenBy { suit -> myHand.count { it.suit == suit } }
            )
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
        val bidderTrumpsPlayed = effectiveSeatSuitPlayCounts()[bidderSeat]?.get(trumpSuit) ?: 0
        val estimatedInitial = 4 + (((bidAmount ?: 8) - 7).coerceAtLeast(0) * 0.65).roundToInt()
        return (estimatedInitial - bidderTrumpsPlayed).coerceIn(1, unseenTrumps)
    }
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
     * - +1.0 for each off-suit Ace, +side honors (guarded K 0.5, Q 0.25),
     *   +shortness (void 0.6 / singleton 0.3 with 3+ trumps), +A/K control 0.4
     * Fairness fix (v20 / TASK 2b): the old bands let ordinary good hands
     * bid 11-13 (e.g. score 7.0 with only 3 top honours bid 12). A 13-trick
     * contract needs ~85% of the tricks, so bot bids are now HARD-CAPPED
     * at 10 — a bot NEVER bids 11, 12 or 13, however strong its 5 cards
     * look (the earlier near-certain-hand 11+ escalation is removed).
     * - score < 5.0  -> PASS (0), unless the mandatory-7 floor in
     *   [computeBidDecision] fires (>= 3 of a suit with A/K, or 2+
     *   Aces/Kings overall)
     * - 5.0 .. 5.49  -> up to 7
     * - 5.5 .. 5.99  -> up to 8
     * - 6.0 .. 6.49  -> up to 9
     * - >= 6.5       -> up to 10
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
        // Side honors: a guarded side King is a likely trick, a guarded
        // Queen/Jack a possible one; bare honors are worth half.
        var sideHonorBonus = 0.0
        for (suit in Suit.entries) {
            if (suit == candidateSuit) continue
            val cards = hand.filter { it.suit == suit }
            val guarded = cards.size >= 2
            for (c in cards) {
                sideHonorBonus += when (c.rank) {
                    13 -> if (guarded) 0.5 else 0.25
                    12 -> if (guarded) 0.25 else 0.1
                    11 -> if (guarded) 0.1 else 0.0
                    else -> 0.0
                }
            }
        }
        // Shortness: a side void/singleton in the first 5 cards means ruffs
        // once the remaining 8 arrive — worth real tricks with trump length.
        var shortnessBonus = 0.0
        if (suitCount >= 3) {
            for (suit in Suit.entries) {
                if (suit == candidateSuit) continue
                when (hand.count { it.suit == suit }) {
                    0 -> shortnessBonus += 0.6
                    1 -> shortnessBonus += 0.3
                }
            }
        }
        // Top trump control (A+K) draws opposing trumps safely.
        val controlBonus = if (hasAce && hasKing) 0.4 else 0.0
        val totalScore = honorScore + extraLengthBonus + offSuitAcesBonus +
            sideHonorBonus + shortnessBonus + controlBonus

        // Base bid from score, hard-capped at 10 — a bot never bids 11+.
        // Recalibrated 2026-12-26 from 6,000-deal simulation: the old
        // 5.0 floor passed 95% of hands, yet those "pass" hands still
        // made 7 tricks 59% of the time (fair-deal guards + partner).
        // Bands now match measured make-rates.
        val maxSafeBid = when {
            totalScore < 2.6 -> 0
            totalScore < 4.0 -> 7
            totalScore < 5.2 -> 8
            totalScore < 6.2 -> 9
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
     * Partner signalling (v41) — a public-information convention between
     * bot partners, exactly like a human pair agreeing signals:
     * - an EARLY high lead (J/Q/K/A, tricks 1-5) signals a STRONG suit:
     *   "I hold strength here, return this suit / trust me to win it";
     * - an EARLY low lead (7 or under) signals WEAK / trump saved:
     *   "nothing here, my strength (if any) is my trump — do not return
     *   this suit expecting help".
     * Mid leads (8-10) carry no signal. Only cards already played in
     * public are ever read; no hidden hand is inspected.
     */
    enum class PartnerSignal { STRONG, WEAK }

    /** Signal carried by one early lead card, or null for a mid lead. */
    fun signalFromLead(card: Card): PartnerSignal? = when {
        card.rank >= 11 -> PartnerSignal.STRONG
        card.rank <= 7 -> PartnerSignal.WEAK
        else -> null
    }

    /**
     * Signals [partnerSeat] has sent with early leads so far, by suit.
     * The first early lead in a suit is the signal; later leads in the
     * same suit do not overwrite it. Leads are every 4th public play.
     */
    fun partnerSignals(
        memory: CardMemorySnapshot,
        partnerSeat: SeatId,
    ): Map<Suit, PartnerSignal> {
        val signals = LinkedHashMap<Suit, PartnerSignal>()
        memory.orderedPlays.forEachIndexed { index, (seat, card) ->
            val trickNumber = index / 4 + 1
            if (index % 4 != 0 || seat != partnerSeat || trickNumber > 5) return@forEachIndexed
            val signal = signalFromLead(card) ?: return@forEachIndexed
            if (card.suit !in signals) signals[card.suit] = signal
        }
        return signals
    }

    /**
     * Bot Trump Selection from initial 5 cards:
     * Automatically selects the highest-scoring suit from its 5 cards and hides its lowest card
     * so high honors remain active in hand until reveal.
     */
    fun chooseHiddenTrumpCard(
        hand: List<Card>,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Card? {
        if (hand.isEmpty()) return null
        if (difficulty == BotDifficulty.EASY) {
            // Weaker: hides the lowest card of its longest suit, without
            // weighing honors, side aces or shortness like HARD does.
            val longestSuit = Suit.entries
                .filter { suit -> hand.any { it.suit == suit } }
                .maxByOrNull { suit -> hand.count { it.suit == suit } }
            return hand.filter { it.suit == longestSuit }.minByOrNull { it.rank }
                ?: hand.minByOrNull { it.rank }
        }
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
     * Bot bid evaluation (cap 10 absolute at every difficulty):
     * - HARD opening (no bid yet): ordinary playable hands open 7, very
     *   strong hands 8, and only an exceptional safe-10 hand opens 9.
     *   Jump openings past that are -EV in simulation (PR82: safe-9
     *   opening 9 makes ~17-23%, EV -4.8 vs +5.0 opening 7), so a bot
     *   never opens 10 — 10 is reached only by overcalling a standing 9.
     * - HARD overcalling an opponent: contest at the safe level, or one
     *   above it when exceptional or the score demands a stretch
     *   (opponents close to target, or this bid would reach target).
     * - HARD raising partner: support at the safe level.
     * - EASY bids looser and weaker: opens 7 on any honor / 3-card suit
     *   Hard would pass, never jump-opens past 8, overcalls one trick
     *   above its safe level, and rarely raises partner. The cap-10 and
     *   mandatory-7 rules are identical.
     */
    fun computeBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        mySeat: SeatId? = null,
        highestBidderSeat: SeatId? = null,
        bidTurnIndex: Int = 0,
        myTeamScore: Int = 0,
        opponentTeamScore: Int = 0,
        targetScore: Int = 50,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): DakRulesAndAi.AiBidDecision {
        if (mustAutoSeven) return DakRulesAndAi.AiBidDecision(BidActionType.BID, 7)
        if (hand.isEmpty()) return DakRulesAndAi.AiBidDecision(BidActionType.PASS)

        val bestEval = pickBestCandidateTrumpEval(hand) ?: return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        val currentMinBid = DakPureEngine.minAllowedBid(highestBid)
        if (currentMinBid !in 7..10) {
            // Bots never bid 11+ (hard cap), so a standing 10 cannot be raised.
            return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        }
        val exceptional = isExceptionallyStrong(hand, bestEval)
        val safe = bestEval.maxSafeBid
        val partnerSeat = mySeat?.nextRightSeat()?.nextRightSeat()
        val partnerHoldsBid = partnerSeat != null && highestBidderSeat == partnerSeat
        // Score pressure: stretch a trick when losing the contract likely
        // loses the match, or winning it at this level likely wins it.
        val stretch = opponentTeamScore >= targetScore - 10 ||
            myTeamScore + currentMinBid >= targetScore

        val easy = difficulty == BotDifficulty.EASY
        if (highestBid == null) {
            // EASY opens looser: any Ace/King or any 3-card suit is
            // enough for a hopeful 7 that HARD would pass.
            val easyLooseOpen = easy && (
                hand.any { it.rank >= 13 } ||
                    Suit.entries.any { suit -> hand.count { it.suit == suit } >= 3 }
                )
            if (safe < 7 && !mustBidSevenFloor(hand) && !easyLooseOpen) {
                return DakRulesAndAi.AiBidDecision(BidActionType.PASS)
            }
            // Simulation: jump openings are -EV (safe-9 opening 9 makes
            // ~17-23%, EV -4.8 vs +5.0 opening 7). Never jump past 8;
            // only an exceptional safe-10 hand opens 9, and EASY never
            // jump-opens to 9 at all.
            val opening = when {
                bidTurnIndex >= 3 -> 7
                !easy && exceptional && safe >= 10 -> 9
                isVeryStrong(hand, bestEval) -> 8
                else -> 7
            }.coerceAtMost(10)
            return DakRulesAndAi.AiBidDecision(BidActionType.BID, opening)
        }

        if (partnerHoldsBid) {
            // Partner's bid is information: HARD supports at our safe
            // level; EASY under-supports and needs a trick to spare.
            val mayRaise = if (easy) safe >= currentMinBid + 1 else safe >= currentMinBid
            return if (mayRaise) {
                DakRulesAndAi.AiBidDecision(BidActionType.BID, currentMinBid)
            } else {
                DakRulesAndAi.AiBidDecision(BidActionType.PASS)
            }
        }

        val marginOk = safe >= currentMinBid + 1
        // Compete: simulation showed opponents stole the contract at 7
        // in ~95% of auctions because bots demanded a margin. At our
        // safe level we contest; stretch/exceptional allow one above.
        // EASY always stretches one above its safe level (looser, and
        // regularly set — exactly what makes it beatable).
        val exactOk = safe >= currentMinBid ||
            (safe >= currentMinBid - 1 && (exceptional || stretch || easy))
        return if (marginOk || exactOk) {
            DakRulesAndAi.AiBidDecision(BidActionType.BID, currentMinBid.coerceAtMost(10))
        } else {
            DakRulesAndAi.AiBidDecision(BidActionType.PASS)
        }
    }

    /**
     * Suggested bid for the human player (UI hint): the amount the bot
     * engine would bid with this hand, or null when passing is the
     * suggestion. Always respects the current minimum
     * (`DakPureEngine.minAllowedBid(highestBid)`) and the absolute cap
     * of 10 — a standing 10 (or higher) always suggests pass, and a
     * mandatory auto-7 always suggests 7. Defaults to HARD quality
     * regardless of the bot difficulty the player selected; the UI
     * should not pass EASY here unless it wants a weaker hint.
     */
    fun suggestedBid(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean = false,
        mySeat: SeatId? = null,
        highestBidderSeat: SeatId? = null,
        bidTurnIndex: Int = 0,
        myTeamScore: Int = 0,
        opponentTeamScore: Int = 0,
        targetScore: Int = 50,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Int? {
        if (mustAutoSeven) return 7
        val decision = computeBidDecision(
            hand = hand,
            highestBid = highestBid,
            mustAutoSeven = false,
            mySeat = mySeat,
            highestBidderSeat = highestBidderSeat,
            bidTurnIndex = bidTurnIndex,
            myTeamScore = myTeamScore,
            opponentTeamScore = opponentTeamScore,
            targetScore = targetScore,
            difficulty = difficulty,
        )
        val amount = decision.amount ?: return null
        if (decision.action != BidActionType.BID) return null
        val minBid = DakPureEngine.minAllowedBid(highestBid)
        return amount.takeIf { it in minBid..10 }
    }

    /**
     * Queries `DakPureEngine.getLegalMoves(state, botSeat)` and selects the optimal legal `EngineAction`
     * for `botSeat`, guaranteeing that the Bot AI can NEVER generate an illegal move.
     */
    fun chooseEngineAction(
        state: PureGameState,
        botSeat: Int,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        difficulty: BotDifficulty = BotDifficulty.HARD,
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
                    mySeat = seatId,
                    highestBidderSeat = state.highestBidderSeat?.let(SeatId::fromIndex),
                    bidTurnIndex = state.bidTurnIndex,
                    myTeamScore = if (seatId.team == TeamId.X) state.teamScores.first else state.teamScores.second,
                    opponentTeamScore = if (seatId.team == TeamId.X) state.teamScores.second else state.teamScores.first,
                    targetScore = state.targetScore,
                    difficulty = difficulty,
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
                val chosenCard = chooseHiddenTrumpCard(hand, difficulty)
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
                    bidAmount = state.highestBid,
                    bidderSeat = bidderSeatId,
                    roundTricksWon = mapOf(
                        TeamId.X to state.tricksWon.first,
                        TeamId.Y to state.tricksWon.second,
                    ),
                    difficulty = difficulty,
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
     * Full 2v2 trick-play decision.
     * HARD: positional heuristics + complete card counting (played
     * honors/trumps, confirmed voids, partner signals, exact unseen
     * pool) and the time-budgeted determinized endgame solver with
     * 2..6 cards left once trump is known to this seat (revealed, or
     * the seat is the bidder who legitimately knows its own trump).
     * EASY: heuristics only — no solver, memory stripped to played
     * ranks (no void inference, no partner signals), eager Show-Trump
     * reveals, and an occasional deterministic suboptimal card. Easy
     * still never plays an illegal card and never trumps a partner's
     * winning trick as its "mistake".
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
        bidAmount: Int? = null,
        bidderSeat: SeatId? = null,
        roundTricksWon: Map<TeamId, Int> = emptyMap(),
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): DakRulesAndAi.AiTrickDecision {
        val easy = difficulty == BotDifficulty.EASY
        // Counting must include the cards already on the table even if
        // the caller records a trick only once it completes.
        val enrichedMemory = memory.withCurrentTrick(currentTrickPlays, leadSuit)
        val effectiveMemory = if (easy) {
            // Less memory use: played ranks only — no voids, no signals,
            // no led-suit inference.
            CardMemorySnapshot(
                playedRanksBySuit = enrichedMemory.effectivePlayedRanksBySuit(),
            )
        } else {
            enrichedMemory
        }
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

        val activeTrumpSuit = if (trump.isRevealed) {
            trump.suit ?: trump.hiddenCard?.suit
        } else if (trump.hiddenBy == seat) {
            // Bidder bot legitimately knows its own hidden trump suit.
            trump.suit ?: trump.hiddenCard?.suit
        } else {
            null
        }
        val ownKnownHidden = if (!trump.isRevealed && trump.hiddenBy == seat) trump.hiddenCard else null

        // Contract urgency, from the full round state (bid + tricks already
        // won by each team + tricks remaining): true when the contract is
        // decided by every remaining trick — the calling team must win them
        // all to make the bid, or (defending) the opponents must win them
        // all, so winning any one trick sets them. In that state the bot
        // stops conserving cards and fights for every trick.
        val mustWinEveryTrick = run {
            // The bidder still has the hidden card set aside: it returns on
            // reveal / trick 13, so the bidder plays one more trick than
            // the cards currently in hand suggest.
            val tricksRemaining = hand.size +
                if (!trump.isRevealed && trump.hiddenBy == seat && trump.hiddenCard != null) 1 else 0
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
                memory = effectiveMemory,
                ownKnownHidden = ownKnownHidden,
                mustWinEveryTrick = mustWinEveryTrick,
                difficulty = difficulty,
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
            memory = effectiveMemory,
            mustWinEveryTrick = mustWinEveryTrick,
            trickNumber = trickNumber,
        )

        // Endgame (HARD only): with 6 or fewer cards left and trump
        // known to this seat, run the determinized solver over the
        // exact unseen pool, constrained by every void deduced from
        // earlier tricks and the current trick. The bidder's own
        // hidden card is excluded from the pool and the other seats'
        // hand sizes adjusted for it, so the solver also runs for the
        // bidder before the reveal (it previously bailed out on the
        // card-count mismatch). It returns null when the played-card
        // memory is incomplete, in which case the tactical choice
        // stands; the tactical card is the tie-breaker.
        val solverChosen = if (!easy && activeTrumpSuit != null && hand.size in 2..6) {
            EndgameSolver.findBestMove(
                mySeat = seat,
                myHand = hand,
                legal = legal,
                currentTrickPlays = currentTrickPlays,
                leadSuit = leadSuit,
                activeTrumpSuit = activeTrumpSuit,
                memory = effectiveMemory,
                tieBreakerPreferred = chosen,
                bidAmount = bidAmount,
                callingTeam = callingTeam,
                roundTricksWon = roundTricksWon,
                knownHiddenCard = ownKnownHidden,
                hiddenHeldBySeat = if (trump.isRevealed) null else trump.hiddenBy,
            )
        } else {
            null
        }
        var finalChosen = solverChosen ?: chosen
        // Third-player biggest-card rule must survive the endgame
        // solver: 3rd to act, opponent currently winning, HARD only —
        // strongest legal card that overtakes the current winner
        // (follow-suit winner, or biggest winning trump when void).
        // Partner winning is untouched: never waste a big card there.
        if (!easy && currentTrickPlays.size == 2 && leadSuit != null) {
            val winnerNow = DakRulesAndAi.determineTrickWinner(currentTrickPlays, activeTrumpSuit)
            val partnerSeatNow = SeatId.fromIndex((seat.seatIndex + 2) % 4)
            if (winnerNow != null && winnerNow.seat != partnerSeatNow) {
                val overtaking = legal.filter { card ->
                    when {
                        winnerNow.card.suit == activeTrumpSuit && activeTrumpSuit != null ->
                            card.suit == activeTrumpSuit && card.rank > winnerNow.card.rank
                        card.suit == leadSuit -> card.rank > winnerNow.card.rank
                        activeTrumpSuit != null && card.suit == activeTrumpSuit -> true
                        else -> false
                    }
                }
                // Prefer following suit when possible; trump only when void.
                val followWinners = overtaking.filter { it.suit == leadSuit }
                val pool = followWinners.ifEmpty { overtaking }
                pool.maxByOrNull { it.rank }?.let { finalChosen = it }
            }
        }
        if (easy && legal.size > 1) {
            // Occasional suboptimal card, deterministic in the position
            // (same position -> same mistake, so tests and replays are
            // stable): roughly one decision in four plays the lowest
            // legal card instead of the tactical choice. Guards: never
            // trump partner's winning trick, never waste a master/Ace
            // the tactical choice was conserving.
            val mistakeKey = hand.sumOf { it.rank } +
                trickNumber * 7 +
                currentTrickPlays.sumOf { it.card.rank }
            if (mistakeKey % 4 == 0) {
                val partnerSeat = seat.partnerSeat()
                val currentWinner = DakRulesAndAi.determineTrickWinner(
                    currentTrickPlays, activeTrumpSuit,
                )
                val partnerWinning = currentWinner != null && currentWinner.seat == partnerSeat
                val alternative = legal
                    .filter { it.id != finalChosen.id }
                    .filter { card ->
                        !(partnerWinning && activeTrumpSuit != null &&
                            card.suit == activeTrumpSuit && finalChosen.suit != activeTrumpSuit)
                    }
                    .filter { card ->
                        card.rank < 14 &&
                            !effectiveMemory.isMasterCard(card, hand, ownKnownHidden)
                    }
                    .minByOrNull { it.rank }
                if (alternative != null) finalChosen = alternative
            }
        }
        val safeChosen = if (legal.any { it.id == finalChosen.id }) finalChosen else legal.first()
        return DakRulesAndAi.AiTrickDecision.PlayCard(safeChosen)
    }

    /**
     * Sanitized trump view for a hint to [seat]: a non-bidder must not
     * learn the hidden trump suit/card from the hint engine. The real
     * hidden card is replaced by a neutral placeholder (only its
     * existence matters for the Show-Trump decision); the bidder keeps
     * its own hidden card, which it legitimately knows, and a revealed
     * trump is public.
     */
    private fun trumpViewForHint(seat: SeatId, trump: TrumpState): TrumpState {
        if (trump.isRevealed || trump.hiddenBy == seat) return trump
        return trump.copy(
            hiddenCard = trump.hiddenCard?.let {
                Card(id = "hidden-trump", suit = Suit.SPADES, rank = 2)
            },
            suit = null,
            mustPlayRevealerSeat = null,
        )
    }

    /**
     * Full hint decision for the human player (UI): same engine, memory
     * and legality as a HARD bot, using public information only — the
     * hidden trump suit/card is masked unless [seat] is the bidder.
     * Returns [DakRulesAndAi.AiTrickDecision.ShowTrump] when revealing
     * trump is the recommended move, otherwise the best legal card.
     * Callers must pass the same public [memory] snapshot the bots get
     * (e.g. `roundCardMemory.snapshot()` in the ViewModel).
     */
    fun hintDecision(
        seat: SeatId,
        hand: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        callingTeam: TeamId?,
        trickNumber: Int = 1,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        bidAmount: Int? = null,
        bidderSeat: SeatId? = null,
        roundTricksWon: Map<TeamId, Int> = emptyMap(),
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): DakRulesAndAi.AiTrickDecision? {
        if (hand.isEmpty()) return null
        return computeTrickDecision(
            seat = seat,
            hand = hand,
            currentTrickPlays = currentTrickPlays,
            leadSuit = leadSuit,
            trump = trumpViewForHint(seat, trump),
            callingTeam = callingTeam,
            trickNumber = trickNumber,
            memory = memory,
            bidAmount = bidAmount,
            bidderSeat = bidderSeat,
            roundTricksWon = roundTricksWon,
            difficulty = difficulty,
        )
    }

    /**
     * Best legal card for the human player (UI hint), or null when
     * there is no card to hint: empty hand, or the engine recommends
     * Show Trump first (prompt the player to reveal, then ask again —
     * the card to play after revealing depends on the revealed suit).
     * The returned card is always in the legal set for [seat]; public
     * information only, no hidden-trump leak (see [hintDecision]).
     */
    fun hintCard(
        seat: SeatId,
        hand: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        callingTeam: TeamId?,
        trickNumber: Int = 1,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        bidAmount: Int? = null,
        bidderSeat: SeatId? = null,
        roundTricksWon: Map<TeamId, Int> = emptyMap(),
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Card? {
        val decision = hintDecision(
            seat = seat,
            hand = hand,
            currentTrickPlays = currentTrickPlays,
            leadSuit = leadSuit,
            trump = trump,
            callingTeam = callingTeam,
            trickNumber = trickNumber,
            memory = memory,
            bidAmount = bidAmount,
            bidderSeat = bidderSeat,
            roundTricksWon = roundTricksWon,
            difficulty = difficulty,
        ) ?: return null
        val card = (decision as? DakRulesAndAi.AiTrickDecision.PlayCard)?.card ?: return null
        // Belt and braces: never hint a card outside the legal set
        // computed from the sanitized (public) trump view.
        val legal = DakRulesAndAi.getLegalCards(
            hand = hand,
            leadSuit = leadSuit,
            trump = trumpViewForHint(seat, trump),
            seat = seat,
        )
        return if (legal.any { it.id == card.id }) card else legal.firstOrNull()
    }

    /**
     * Hidden-Trump Reveal Decision when Bot is Void in Led Suit.
     *
     * Fairness: only the bidder bot knows the hidden suit/card. A
     * non-bidder bot must NOT peek at `trump.suit`/`trump.hiddenCard` —
     * it decides from the suspected trump suit inferred from public plays
     * ([CardMemorySnapshot.suspectedTrumpSuitAmongHeld]) and its own
     * holding in that suit, exactly like a human who has been counting.
     * Revealing is a gamble for it: if the suspicion is wrong it has spent
     * the information for nothing, so it requires a real holding (2+ cards
     * or an honor) in the suspected suit.
     *
     * - Partner currently winning -> never reveal.
     * - Opponent winning -> reveal when an honor is at stake, partner has
     *   already played, the round is late, or every trick decides the
     *   contract; not for a cheap trick while partner is still to act.
     * - The bidder counts the returning hidden card in its cheapest-trump
     *   calculation, so it does not burn a King when the hidden card is
     *   the one that would actually be played.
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
        ownKnownHidden: Card?,
        mustWinEveryTrick: Boolean = false,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Boolean {
        val currentWinner = DakRulesAndAi.determineTrickWinner(currentTrickPlays, null)
        val partnerSeat = SeatId.fromIndex((seat.seatIndex + 2) % 4)
        val partnerWinning = currentWinner != null && currentWinner.seat == partnerSeat
        if (partnerWinning) return false

        val isBidder = trump.hiddenBy == seat
        val candidateSuit: Suit
        val cheapestCandidateRank: Int?
        if (isBidder) {
            // Bidder knows its own hidden card; it returns on reveal.
            candidateSuit = ownKnownHidden?.suit ?: return false
            if (leadSuit == candidateSuit) return false
            cheapestCandidateRank = (hand.filter { it.suit == candidateSuit }.map { it.rank } +
                listOfNotNull(ownKnownHidden.rank)).minOrNull()
        } else {
            // Masked: infer from public information only.
            candidateSuit = memory.suspectedTrumpSuitAmongHeld(
                bidderSeat = trump.hiddenBy,
                myHand = hand,
                excludeSuit = leadSuit,
            ) ?: return false
            val holding = hand.filter { it.suit == candidateSuit }
            val strongHolding = holding.size >= 2 || holding.any { it.rank >= 11 }
            if (!strongHolding) return false
            cheapestCandidateRank = holding.minOfOrNull { it.rank }
        }

        val partnerYetToAct = currentTrickPlays.none { it.seat == partnerSeat }
        val winnerRank = currentWinner?.card?.rank ?: 0
        val cheapTrick = winnerRank <= 10
        // EASY reveals eagerly: it gives away the trump suit for a cheap
        // trick instead of waiting for partner / a better moment.
        if (difficulty == BotDifficulty.EASY) return true
        if (cheapTrick && partnerYetToAct && trickNumber <= 8 && !mustWinEveryTrick) {
            return false
        }
        if (cheapTrick && partnerYetToAct && !mustWinEveryTrick &&
            cheapestCandidateRank != null && cheapestCandidateRank >= 13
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
        mustWinEveryTrick: Boolean = false,
        trickNumber: Int = 6,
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
                mustWinEveryTrick = mustWinEveryTrick,
                trickNumber = trickNumber,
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
                // Securing with a master of the led suit still loses to a
                // ruff: if an opponent behind is known void in the led suit
                // and trumps are still out, overtaking partner just donates
                // the master. Duck and keep it for a trick it can hold.
                val opponentBehindMayRuff = activeTrumpSuit != null &&
                    leadSuit != activeTrumpSuit &&
                    memory.canOpponentBehindOverRuff(
                        mySeat = seat,
                        currentTrickPlays = currentTrickPlays,
                        leadSuit = leadSuit,
                        activeTrumpSuit = activeTrumpSuit,
                        myHand = hand,
                        knownHiddenCard = ownKnownHidden,
                    )
                if (opponentYetToAct && !partnerCardIsMaster && !opponentBehindMayRuff) {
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
                // Partner signalling: partner led this suit high early =
                // strong here and still to act behind the opponent. Trust
                // the signal and duck low instead of spending a winner
                // partner is set up to take.
                val cheapestWinner = beatingCards.first()
                val partnerStrongHere = partnerSignals(memory, partnerSeat)[leadSuit] ==
                    PartnerSignal.STRONG
                // Never duck a master on a stale signal: partner's
                // signal honour is already spent, so only a higher
                // unseen card could still save the trick.
                if (partnerStrongHere && !mustWinEveryTrick &&
                    highestTableRank <= 11 &&
                    !memory.isSeatVoidIn(partnerSeat, leadSuit) &&
                    !memory.isMasterCard(cheapestWinner, hand, ownKnownHidden)
                ) {
                    return asc.first()
                }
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

            // 3rd to act (Callbridge rule Barshon asked for): partner is
            // not winning and an opponent holds the trick, so play the
            // STRONGEST winning card — biggest card wins the trick now
            // and leaves only one opponent behind to beat it.
            return beatingCards.last()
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
                // 3rd to act, opponent winning: biggest winning trump.
                if (seatPosition == 3) return winningTrumps.last()
                val cheapestWinner = winningTrumps.first()
                val partnerYetToAct = currentTrickPlays.none { it.seat == partnerSeat }
                val lowTrick = (currentWinner?.card?.suit != activeTrumpSuit) &&
                    (currentWinner?.card?.rank ?: 0) <= 10
                if (!mustWinEveryTrick) {
                    // Partner signalled STRONG in the led suit and is
                    // yet to act: don't burn trump on a cheap trick
                    // partner is set up to win.
                    if (partnerYetToAct && lowTrick && cheapestWinner.rank <= 11 &&
                        leadSuit != null &&
                        partnerSignals(memory, partnerSeat)[leadSuit] == PartnerSignal.STRONG &&
                        !memory.isSeatVoidIn(partnerSeat, leadSuit)
                    ) {
                        return chooseSmartDiscard(
                            hand = hand,
                            candidates = nonTrumpLegal.ifEmpty { legal },
                            trumpSuit = activeTrumpSuit,
                            ownKnownHidden = ownKnownHidden,
                            memory = memory,
                        )
                    }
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
        mustWinEveryTrick: Boolean = false,
        trickNumber: Int = 6,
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
            if (activeTrumpSuit != null) {
                memory.anyOpponentVoidIn(seat, suit) &&
                    memory.opponentsLikelyHoldingSuit(seat, activeTrumpSuit, hand, ownKnownHidden)
            } else {
                // Trump still hidden: an opponent known void in this suit
                // can Show Trump and ruff the Ace/master if they hold the
                // (unknown) trump suit. Do not cash honors into a known
                // void before the reveal unless the contract demands it.
                memory.anyOpponentVoidIn(seat, suit)
            }

        val nonTrumpAces = nonTrumpLegal.filter { it.rank == 14 }
        val safeAce = nonTrumpAces.firstOrNull { ace -> !opponentMayRuffSuit(ace.suit) }
        if (safeAce != null) return safeAce
        if (nonTrumpAces.isNotEmpty() && mustWinEveryTrick) {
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
        // Partner signalling: return a suit partner signalled STRONG
        // (early high lead); avoid returning a WEAK-signalled suit
        // (early low lead = weak / trump saved) expecting help there.
        val signalsFromPartner = partnerSignals(memory, partnerSeat)
        val grouped = nonTrumpLegal.groupBy { it.suit }
        fun suitLeadScore(cards: List<Card>): Int {
            val suit = cards.first().suit
            var score = cards.size * 10 + (cards.maxOfOrNull { it.rank } ?: 0)
            when (signalsFromPartner[suit]) {
                // Strong enough to return partner's suit over a one-card
                // longer side suit; the void-opponent vetoes below
                // (-18 next seat, -4 any) still override it.
                PartnerSignal.STRONG -> score += 14
                PartnerSignal.WEAK ->
                    if ((cards.maxOfOrNull { it.rank } ?: 0) < 12) score -= 5
                null -> if (suit in memory.effectiveSeatLedSuits()[partnerSeat].orEmpty()) score += 6
            }
            if (activeTrumpSuit != null && memory.isPartnerVoidIn(seat, suit) &&
                !memory.isSeatVoidIn(partnerSeat, activeTrumpSuit)
            ) {
                score += 5
            }
            if (memory.isSeatVoidIn(nextOpponent, suit)) score -= 18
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
        // Partner signalling (sending): early in the round, lead HIGH
        // from a genuinely strong suit (length 4+, or an honor backed by
        // a 10+) so partner reads STRONG and can return/trust the suit.
        // A lone unbacked honor is not wasted as a signal. From a weak
        // suit the lowest card is led instead — partner reads WEAK /
        // trump saved. Both are ordinary public leads; nothing hidden
        // is revealed beyond the card itself.
        val earlyTrick = trickNumber in 1..5
        // Signal STRONG only with continuing strength: honour backed
        // by length + a 10+, never into a known-void opponent.
        val strongSuit = desc.size >= 3 && desc[1].rank >= 10
        if (earlyTrick && strongSuit && desc.first().rank in 12..13 &&
            !opponentMayRuffSuit(desc.first().suit)
        ) {
            return desc.first()
        }
        // Holding K/Q but not signalling: lead a mid card (no signal)
        // instead of a low card partner would misread as WEAK.
        if (earlyTrick && desc.first().rank >= 12) {
            desc.firstOrNull { it.rank in 8..10 }?.let { return it }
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
     * Determinized endgame solver.
     *
     * - Unbiased sampling: seat assignment order is shuffled per card, so
     *   sampled worlds are not skewed toward low seat indices.
     * - One deadline + node cap covers BOTH sampling and search, so a
     *   low-end phone (Helio-class) cannot stall a bot turn in sampling.
     * - Worlds are sampled/evaluated lazily until the budget runs out
     *   (more worlds when the position is cheap), and a world whose
     *   evaluation is cut off by the deadline is discarded whole rather
     *   than biasing scores toward the first legal cards tried.
     * - Contract-aware objective: utility rewards crossing the bid
     *   threshold (making/setting the contract) and the opposite team's
     *   5-trick threshold, not just raw trick count.
     * - Equivalent-card reduction counts cards already on the table.
     */
    internal object EndgameSolver {
        private const val TIME_BUDGET_NS = 90_000_000L // 90ms: runs concurrently with think delay; keeps frame budget on low-end phones
        private const val MAX_WORLDS = 96
        private const val MIN_WORLDS = 16
        private const val MAX_SAMPLE_NODES = 60_000
        private const val MAX_SEARCH_NODES = 900_000

        private fun Card.toCode(): Int = suit.ordinal * 13 + (rank - 2)
        private fun codeSuit(code: Int): Int = code / 13
        private fun codeRank(code: Int): Int = (code % 13) + 2

        /** Mutable budget shared by sampling and search for one decision. */
        private class Budget(val deadlineNs: Long) {
            var sampleNodes: Int = 0
            var searchNodes: Int = 0
            fun samplingExhausted(): Boolean =
                sampleNodes > MAX_SAMPLE_NODES || System.nanoTime() > deadlineNs
            fun searchExhausted(): Boolean =
                searchNodes > MAX_SEARCH_NODES || System.nanoTime() > deadlineNs
        }

        fun findBestMove(
            mySeat: SeatId,
            myHand: List<Card>,
            legal: List<Card>,
            currentTrickPlays: List<TrickPlay>,
            leadSuit: Suit?,
            activeTrumpSuit: Suit,
            memory: CardMemorySnapshot,
            tieBreakerPreferred: Card,
            bidAmount: Int? = null,
            callingTeam: TeamId? = null,
            roundTricksWon: Map<TeamId, Int> = emptyMap(),
            // Bidder's own hidden trump card, when [mySeat] is the
            // bidder and trump is not yet revealed. It is excluded from
            // the unseen pool and modelled as part of my future hand
            // (it returns on reveal / the last trick), so hand sizes
            // balance and the solver can run before the reveal instead
            // of bailing out on the card-count mismatch. The first move
            // is still restricted to [legal]; only future tricks may
            // use it, which approximates the reveal timing.
            knownHiddenCard: Card? = null,
            hiddenHeldBySeat: SeatId? = null,
            // Test hooks: deterministic world count / budget so unit tests
            // exercise the solver itself, not deadline luck.
            maxWorlds: Int = MAX_WORLDS,
            timeBudgetNs: Long = TIME_BUDGET_NS,
        ): Card? {
            if (legal.size <= 1) return legal.firstOrNull()
            // A hidden card held by another seat is unknown information;
            // never model it (callers pass null once trump is revealed).
            if (hiddenHeldBySeat != null && hiddenHeldBySeat != mySeat) return null
            val budget = Budget(System.nanoTime() + timeBudgetNs)

            val solverHand = if (knownHiddenCard != null &&
                hiddenHeldBySeat == mySeat &&
                myHand.none { it.id == knownHiddenCard.id }
            ) {
                myHand + knownHiddenCard
            } else {
                myHand
            }
            val codeToCard = HashMap<Int, Card>(myHand.size)
            var myMask = 0L
            for (c in solverHand) {
                val code = c.toCode()
                if (myHand.any { it.id == c.id }) codeToCard[code] = c
                myMask = myMask or (1L shl code)
            }

            var seenMask = myMask
            val effectivePlayed = memory.effectivePlayedRanksBySuit()
            for (s in Suit.entries) {
                for (r in effectivePlayed[s].orEmpty()) {
                    seenMask = seenMask or (1L shl (s.ordinal * 13 + (r - 2)))
                }
            }
            for (tp in currentTrickPlays) {
                seenMask = seenMask or (1L shl tp.card.toCode())
            }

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

            val alreadyPlayedInTrick = BooleanArray(4)
            for (tp in currentTrickPlays) {
                alreadyPlayedInTrick[tp.seat.seatIndex] = true
            }
            val targetCounts = IntArray(4)
            var expectedOtherTotal = 0
            for (s in SeatId.entries) {
                if (s == mySeat) {
                    targetCounts[s.seatIndex] = solverHand.size
                } else {
                    // Exact counting: every seat started the trick with
                    // solverHand.size cards (the bidder's hidden card
                    // included); seats already on the table hold one less.
                    val cnt = if (alreadyPlayedInTrick[s.seatIndex]) {
                        solverHand.size - 1
                    } else {
                        solverHand.size
                    }
                    if (cnt < 0) return null
                    targetCounts[s.seatIndex] = cnt
                    expectedOtherTotal += cnt
                }
            }
            // Incomplete played-card memory (e.g. legacy save without a
            // persisted history): unseen pool cannot be trusted.
            if (expectedOtherTotal != unseenCount) return null

            // Void constraints from all of memory: stored voids, voids
            // derived from the ordered public history, and seats that
            // failed to follow suit earlier in the current trick.
            val effectiveVoids = memory.effectiveVoidSeatsBySuit(currentTrickPlays, leadSuit)
            val voidSuitMask = IntArray(4)
            for (s in SeatId.entries) {
                var vm = 0
                for (suit in Suit.entries) {
                    if (s in effectiveVoids[suit].orEmpty()) {
                        vm = vm or (1 shl suit.ordinal)
                    }
                }
                voidSuitMask[s.seatIndex] = vm
            }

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
            val useExactAlphaBeta = solverHand.size <= 3
            val legalCodes = legal.map { it.toCode() }

            // Contract-aware utility over tricks my team wins from now
            // (including the bidder's returning hidden card, if any).
            val tricksRemaining = solverHand.size
            val utility: (Double) -> Double = { myFutureTricks ->
                var u = myFutureTricks
                if (bidAmount != null && callingTeam != null && roundTricksWon.isNotEmpty()) {
                    val myWon = roundTricksWon[mySeat.team] ?: 0
                    val oppWon = roundTricksWon[callingTeam.opposite()] ?: 0
                    if (mySeat.team == callingTeam) {
                        // Making the bid dominates; also keep opponents
                        // under their 5-trick threshold when possible.
                        if (myWon + myFutureTricks >= bidAmount) u += 8.0
                        val oppFuture = tricksRemaining - myFutureTricks
                        if (oppWon + oppFuture < 5) u += 3.0
                    } else {
                        // Setting the contract dominates; reaching our own
                        // 5-trick threshold is the secondary goal.
                        val callingFuture = tricksRemaining - myFutureTricks
                        if ((roundTricksWon[callingTeam] ?: 0) + callingFuture < bidAmount) u += 8.0
                        if (myWon + myFutureTricks >= 5) u += 3.0
                    }
                }
                u
            }

            val totalScoreByCode = DoubleArray(52)
            var worldsEvaluated = 0
            val baseSeed = myMask xor (currentTrickPlays.size.toLong() shl 4) xor
                (unseenCount.toLong() shl 12) xor (trickLen.toLong() shl 20)

            while (worldsEvaluated < maxWorlds) {
                if (worldsEvaluated >= MIN_WORLDS && budget.searchExhausted()) break
                if (worldsEvaluated > 0 && System.nanoTime() > budget.deadlineNs) break
                val world = sampleWorld(
                    mySeatIdx = mySeat.seatIndex,
                    myMask = myMask,
                    unseenCodes = unseenCodes.copyOf(unseenCount),
                    targetCounts = targetCounts,
                    voidSuitMask = voidSuitMask,
                    seed = baseSeed + worldsEvaluated * 0x1F2E3D4C5B6A7987L,
                    budget = budget,
                ) ?: break

                // Evaluate this world into a scratch array; commit only if
                // every legal card got a score (or it is the first world,
                // where a deadline-cut score still beats no solver move —
                // but then only commit cards that were fully scored and
                // require all of them, else abandon the solver).
                val worldScores = DoubleArray(52)
                var complete = true
                for (cardCode in legalCodes) {
                    if (worldsEvaluated > 0 && budget.searchExhausted()) {
                        complete = false
                        break
                    }
                    val nextHands = world.copyOf()
                    nextHands[mySeat.seatIndex] = nextHands[mySeat.seatIndex] xor (1L shl cardCode)
                    val nextTrickCards = trickCards.copyOf()
                    val nextTrickSeats = trickSeats.copyOf()
                    nextTrickCards[trickLen] = cardCode
                    nextTrickSeats[trickLen] = mySeat.seatIndex
                    val nextTrickLen = trickLen + 1
                    val nextLead = if (leadSuitIdx == -1) codeSuit(cardCode) else leadSuitIdx

                    val futureTricks = if (nextTrickLen == 4) {
                        val winnerSeat = winnerOfTrick(nextTrickCards, nextTrickSeats, trumpSuitIdx)
                        val winPoint = if ((winnerSeat % 2) == myTeamIdx) 1.0 else 0.0
                        winPoint + evalNode(
                            hands = nextHands,
                            turnSeat = winnerSeat,
                            trickCards = IntArray(4) { -1 },
                            trickSeats = IntArray(4) { -1 },
                            trickLen = 0,
                            leadSuit = -1,
                            trumpSuit = trumpSuitIdx,
                            myTeamIdx = myTeamIdx,
                            depthLeft = if (useExactAlphaBeta) 16 else 7,
                            alpha = -100.0,
                            beta = 100.0,
                            budget = budget,
                        )
                    } else {
                        evalNode(
                            hands = nextHands,
                            turnSeat = (mySeat.seatIndex + 1) and 3,
                            trickCards = nextTrickCards,
                            trickSeats = nextTrickSeats,
                            trickLen = nextTrickLen,
                            leadSuit = nextLead,
                            trumpSuit = trumpSuitIdx,
                            myTeamIdx = myTeamIdx,
                            depthLeft = if (useExactAlphaBeta) 16 else 7,
                            alpha = -100.0,
                            beta = 100.0,
                            budget = budget,
                        )
                    }
                    worldScores[cardCode] = utility(futureTricks)
                }
                if (!complete) break
                for (code in legalCodes) totalScoreByCode[code] += worldScores[code]
                worldsEvaluated++
            }
            if (worldsEvaluated == 0) return null

            val preferredCode = tieBreakerPreferred.toCode()
            var bestCode = legalCodes.first()
            var bestVal = Double.NEGATIVE_INFINITY
            for (code in legalCodes) {
                val bonus = if (code == preferredCode) 0.02 else 0.0
                val v = totalScoreByCode[code] / worldsEvaluated + bonus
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
            budget: Budget,
        ): LongArray? {
            val rng = Random(seed)
            // Shuffle cards first: within equal constraint classes the order
            // must stay random, not sorted by card code.
            for (i in unseenCodes.lastIndex downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = unseenCodes[i]
                unseenCodes[i] = unseenCodes[j]
                unseenCodes[j] = tmp
            }
            // Most-constrained suits first (stable insertion sort keeps the
            // shuffle within a class).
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
                rng = rng,
                budget = budget,
            )
            if (success) return hands
            if (budget.samplingExhausted()) return null

            // Fallback: greedy placement with shuffled seat order (never a
            // fixed 0->3 sweep, which skewed every fallback world).
            val fallbackHands = LongArray(4)
            fallbackHands[mySeatIdx] = myMask
            val fbRem = targetCounts.copyOf()
            fbRem[mySeatIdx] = 0
            for (code in unseenCodes) {
                val suit = codeSuit(code)
                val seatOrder = intArrayOf(0, 1, 2, 3)
                for (i in seatOrder.lastIndex downTo 1) {
                    val j = rng.nextInt(i + 1)
                    val tmp = seatOrder[i]
                    seatOrder[i] = seatOrder[j]
                    seatOrder[j] = tmp
                }
                var chosen = -1
                for (s in seatOrder) {
                    if (s != mySeatIdx && fbRem[s] > 0 && (voidSuitMask[s] and (1 shl suit)) == 0) {
                        chosen = s
                        break
                    }
                }
                if (chosen == -1) {
                    for (s in seatOrder) {
                        if (s != mySeatIdx && fbRem[s] > 0) {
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
            rng: Random,
            budget: Budget,
        ): Boolean {
            if (idx == unseenCodes.size) return true
            if (++budget.sampleNodes > MAX_SAMPLE_NODES) return false
            if ((budget.sampleNodes and 0x3F) == 0 && System.nanoTime() > budget.deadlineNs) {
                return false
            }
            val code = unseenCodes[idx]
            val suitBit = 1 shl codeSuit(code)
            // Shuffled seat order per card: the first feasible assignment
            // must not systematically favour low seat indices.
            val seatOrder = intArrayOf(0, 1, 2, 3)
            for (i in seatOrder.lastIndex downTo 1) {
                val j = rng.nextInt(i + 1)
                val tmp = seatOrder[i]
                seatOrder[i] = seatOrder[j]
                seatOrder[j] = tmp
            }
            for (s in seatOrder) {
                if (s == mySeatIdx || rem[s] <= 0) continue
                if ((voidSuitMask[s] and suitBit) != 0) continue
                hands[s] = hands[s] or (1L shl code)
                rem[s]--
                if (assignRecursive(idx + 1, unseenCodes, hands, rem, voidSuitMask, mySeatIdx, rng, budget)) {
                    return true
                }
                rem[s]++
                hands[s] = hands[s] xor (1L shl code)
                if (budget.samplingExhausted()) return false
            }
            return false
        }

        /**
         * Expected additional tricks for `myTeamIdx` from this node forward.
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
            budget: Budget,
        ): Double {
            if (hands[turnSeat] == 0L) return 0.0
            budget.searchNodes++
            if (depthLeft <= 0 || budget.searchExhausted()) {
                return fastTacticalRollout(hands, turnSeat, trickCards, trickSeats, trickLen, leadSuit, trumpSuit, myTeamIdx)
            }

            val legalMask = legalBitmask(hands[turnSeat], leadSuit)
            val isMax = (turnSeat % 2) == myTeamIdx
            var a = alpha
            var b = beta
            var bestScore = if (isMax) Double.NEGATIVE_INFINITY else Double.POSITIVE_INFINITY

            // Equivalent-card reduction: skip a card when no remaining card
            // separates it from the previous card of the same suit. Cards
            // already on the table count as separators — e.g. holding 5
            // and 7 while the 6 is winning the current trick, the 7 is
            // NOT equivalent to the 5.
            var allRemaining = hands[0] or hands[1] or hands[2] or hands[3]
            for (i in 0 until trickLen) {
                if (trickCards[i] >= 0) allRemaining = allRemaining or (1L shl trickCards[i])
            }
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
                    pt + evalNode(
                        hands = hands,
                        turnSeat = winner,
                        trickCards = IntArray(4) { -1 },
                        trickSeats = IntArray(4) { -1 },
                        trickLen = 0,
                        leadSuit = -1,
                        trumpSuit = trumpSuit,
                        myTeamIdx = myTeamIdx,
                        depthLeft = depthLeft - 1,
                        alpha = a - pt,
                        beta = b - pt,
                        budget = budget,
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
                        budget = budget,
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
