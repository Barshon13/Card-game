package com.barshon.dak.network

import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.BidEntry
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.LastCompletedTrick
import com.barshon.dak.engine.RevealStage
import com.barshon.dak.engine.RoundScoreResult
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TeamId
import com.barshon.dak.engine.TrickPlay
import com.barshon.dak.engine.TrickResolution
import com.barshon.dak.engine.TrumpState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-6 save/resume soft-lock + P1-13 save validation.
 *
 * Every phase a save can be taken in must resume to a consistent, playable
 * state: correct turn, correct card counts, phase progresses. The three
 * animation traps (trick sweep, trump flip, trump-hide deal waves) are
 * completed deterministically on decode; corrupt saves decode to null so
 * the caller discards them and starts fresh instead of crashing/locking.
 */
class OfflineSaveResumeTest {

    private fun card(suit: Suit, rank: Int) =
        Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank)

    /** A mutable 52-card pool so test states can never duplicate a card. */
    private class Pool {
        private val cards = Suit.entries
            .flatMap { suit -> (2..14).map { rank -> Card("${suit.name.lowercase()}-$rank", suit, rank) } }
            .toMutableList()

        fun take(n: Int): List<Card> = List(n) { cards.removeAt(0) }
        fun take(suit: Suit, rank: Int): Card {
            val c = cards.first { it.suit == suit && it.rank == rank }
            cards.remove(c)
            return c
        }
        fun rest(): List<Card> = cards.toList()
    }

    private fun decode(state: DakUiState, deck: List<Card>): Pair<DakUiState, List<Card>>? =
        DakOfflineSaveCodec.decodeFullOfflineMatch(
            DakOfflineSaveCodec.encodeFullOfflineMatch(state, deck),
            DakUiState(),
        )?.let { it.state to it.deckQueue }

    private fun decodeWithExtras(
        state: DakUiState,
        deck: List<Card>,
        extras: DakOfflineSaveCodec.OfflineSaveExtras,
    ): DakOfflineSaveCodec.DecodedOfflineSave? =
        DakOfflineSaveCodec.decodeFullOfflineMatch(
            DakOfflineSaveCodec.encodeFullOfflineMatch(state, deck, extras),
            DakUiState(),
        )

    /** Complete 4-seat bidding record: SOUTH wins at 9 (order E,N,W,S). */
    private fun completedBids(): Map<SeatId, BidEntry> = mapOf(
        SeatId.EAST to BidEntry(SeatId.EAST, BidActionType.PASS),
        SeatId.NORTH to BidEntry(SeatId.NORTH, BidActionType.PASS),
        SeatId.WEST to BidEntry(SeatId.WEST, BidActionType.PASS),
        SeatId.SOUTH to BidEntry(SeatId.SOUTH, BidActionType.BID, 9),
    )

    private fun biddingState(pool: Pool): Pair<DakUiState, List<Card>> {
        val hands = SeatId.entries.associateWith { pool.take(5) }
        val deck = pool.rest()
        val state = DakUiState(
            phase = GamePhase.BIDDING,
            dealerSeat = SeatId.SOUTH,
            hands = hands,
            biddingOrder = listOf(SeatId.EAST, SeatId.NORTH, SeatId.WEST, SeatId.SOUTH),
            currentBidderIndex = 2,
            currentBidderSeat = SeatId.WEST,
            bids = mapOf(
                SeatId.EAST to BidEntry(SeatId.EAST, BidActionType.PASS),
                SeatId.NORTH to BidEntry(SeatId.NORTH, BidActionType.BID, 8),
            ),
            highestBid = 8,
            highestBidder = SeatId.NORTH,
            activeTurnSeat = SeatId.WEST,
        )
        return state to deck
    }

    @Test
    fun `bidding resume keeps hands, standing bid and turn`() {
        val (state, deck) = biddingState(Pool())
        val (restored, restoredDeck) = decode(state, deck)!!
        assertEquals(GamePhase.BIDDING, restored.phase)
        assertEquals(SeatId.WEST, restored.activeTurnSeat)
        assertEquals(SeatId.WEST, restored.currentBidderSeat)
        assertEquals(8, restored.highestBid)
        assertEquals(SeatId.NORTH, restored.highestBidder)
        assertEquals(state.hands, restored.hands)
        assertEquals(32, restoredDeck.size)
    }

    @Test
    fun `completed wave 1 resumes as bidding with the same deal, no re-roll`() {
        val (state, deck) = biddingState(Pool())
        val wave1 = state.copy(
            phase = GamePhase.DEALING_WAVE_1,
            currentBidderIndex = 0,
            bids = emptyMap(),
            highestBid = null,
            highestBidder = null,
            activeTurnSeat = null,
        )
        val (restored, _) = decode(wave1, deck)!!
        assertEquals(GamePhase.BIDDING, restored.phase)
        assertEquals(state.hands, restored.hands)
        assertEquals(SeatId.EAST, restored.activeTurnSeat)
    }

    @Test
    fun `partial wave 1 save is discarded instead of re-rolled or locked`() {
        val pool = Pool()
        val hands = mapOf(
            SeatId.EAST to pool.take(5),
            SeatId.NORTH to pool.take(5),
            SeatId.WEST to emptyList(),
            SeatId.SOUTH to emptyList(),
        )
        val state = DakUiState(
            phase = GamePhase.DEALING_WAVE_1,
            dealerSeat = SeatId.SOUTH,
            hands = hands,
            biddingOrder = listOf(SeatId.EAST, SeatId.NORTH, SeatId.WEST, SeatId.SOUTH),
        )
        // The undealt seats' cards exist nowhere in this save (deck = 32).
        assertNull(decode(state, pool.take(32)))
    }

    @Test
    fun `hide trump awaiting choice resumes on the bidder`() {
        val (bidding, deck) = biddingState(Pool())
        val state = bidding.copy(
            phase = GamePhase.HIDE_TRUMP,
            currentBidderIndex = 4,
            currentBidderSeat = null,
            activeTurnSeat = SeatId.NORTH,
            bids = mapOf(
                SeatId.EAST to BidEntry(SeatId.EAST, BidActionType.PASS),
                SeatId.NORTH to BidEntry(SeatId.NORTH, BidActionType.BID, 8),
                SeatId.WEST to BidEntry(SeatId.WEST, BidActionType.PASS),
                SeatId.SOUTH to BidEntry(SeatId.SOUTH, BidActionType.PASS),
            ),
        )
        val (restored, _) = decode(state, deck)!!
        assertEquals(GamePhase.HIDE_TRUMP, restored.phase)
        assertEquals(SeatId.NORTH, restored.activeTurnSeat)
        assertNull(restored.trump.hiddenCard)
    }

    /** State right after SOUTH hides trump, before waves 2+3 are dealt. */
    private fun trumpHiddenState(pool: Pool, phase: GamePhase): Triple<DakUiState, List<Card>, Card> {
        val hidden = pool.take(Suit.SPADES, 2)
        val hands = mapOf(
            SeatId.SOUTH to pool.take(4),
            SeatId.EAST to pool.take(5),
            SeatId.NORTH to pool.take(5),
            SeatId.WEST to pool.take(5),
        )
        val deck = pool.rest()
        assertEquals(32, deck.size)
        val state = DakUiState(
            phase = phase,
            dealerSeat = SeatId.SOUTH,
            hands = hands,
            biddingOrder = listOf(SeatId.EAST, SeatId.NORTH, SeatId.WEST, SeatId.SOUTH),
            currentBidderIndex = 4,
            bids = completedBids(),
            highestBid = 9,
            highestBidder = SeatId.SOUTH,
            activeTurnSeat = null,
            trump = TrumpState(
                hiddenCard = hidden,
                hiddenBy = SeatId.SOUTH,
                revealStage = RevealStage.HIDDEN,
                cardInCenterSlot = true,
                suit = Suit.SPADES,
            ),
        )
        return Triple(state, deck, hidden)
    }

    @Test
    fun `trap c - save right after trump hide completes the deal`() {
        val (state, deck, hidden) = trumpHiddenState(Pool(), GamePhase.HIDE_TRUMP)
        val (restored, restoredDeck) = decode(state, deck)!!
        assertEquals(GamePhase.TRICK_PLAY, restored.phase)
        assertEquals(1, restored.trickNumber)
        // First leader is right of the bidder.
        assertEquals(SeatId.EAST, restored.activeTurnSeat)
        assertEquals(12, restored.hands.getValue(SeatId.SOUTH).size)
        assertEquals(13, restored.hands.getValue(SeatId.EAST).size)
        assertEquals(13, restored.hands.getValue(SeatId.NORTH).size)
        assertEquals(13, restored.hands.getValue(SeatId.WEST).size)
        assertTrue(restoredDeck.isEmpty())
        assertEquals(hidden, restored.trump.hiddenCard)
        assertFalse(restored.trump.isRevealed)
        // Exact packet order: wave 2 (4 each, deal order E,N,W,S) then wave 3.
        assertTrue(restored.hands.getValue(SeatId.EAST).containsAll(deck.subList(0, 4)))
        assertTrue(restored.hands.getValue(SeatId.EAST).containsAll(deck.subList(16, 20)))
        assertTrue(restored.hands.getValue(SeatId.SOUTH).containsAll(deck.subList(12, 16)))
        assertTrue(restored.hands.getValue(SeatId.SOUTH).containsAll(deck.subList(28, 32)))
        // All 52 cards accounted for exactly once.
        val all = restored.hands.values.flatten() + hidden
        assertEquals(52, all.map { it.id }.toSet().size)
    }

    @Test
    fun `save during deal wave 2 completes the same deal`() {
        val (state, deck, _) = trumpHiddenState(Pool(), GamePhase.DEALING_WAVE_2)
        // Wave 2 packets already landed for EAST and NORTH.
        val midHands = state.hands + mapOf(
            SeatId.EAST to (state.hands.getValue(SeatId.EAST) + deck.subList(0, 4)),
            SeatId.NORTH to (state.hands.getValue(SeatId.NORTH) + deck.subList(4, 8)),
        )
        val (restored, _) = decode(state.copy(hands = midHands), deck.drop(8))!!
        assertEquals(GamePhase.TRICK_PLAY, restored.phase)
        assertEquals(SeatId.EAST, restored.activeTurnSeat)
        assertEquals(12, restored.hands.getValue(SeatId.SOUTH).size)
        assertTrue(restored.hands.getValue(SeatId.WEST).containsAll(deck.subList(8, 12)))
        assertTrue(restored.hands.getValue(SeatId.WEST).containsAll(deck.subList(24, 28)))
    }

    @Test
    fun `save during deal wave 3 completes the same deal`() {
        val (state, deck, _) = trumpHiddenState(Pool(), GamePhase.DEALING_WAVE_3)
        // Wave 2 fully dealt, wave 3 packet landed for EAST only.
        val midHands = mapOf(
            SeatId.EAST to (state.hands.getValue(SeatId.EAST) + deck.subList(0, 4) + deck.subList(16, 20)),
            SeatId.NORTH to (state.hands.getValue(SeatId.NORTH) + deck.subList(4, 8)),
            SeatId.WEST to (state.hands.getValue(SeatId.WEST) + deck.subList(8, 12)),
            SeatId.SOUTH to (state.hands.getValue(SeatId.SOUTH) + deck.subList(12, 16)),
        )
        val remaining = deck.subList(20, 32)
        val (restored, _) = decode(state.copy(hands = midHands), remaining)!!
        assertEquals(GamePhase.TRICK_PLAY, restored.phase)
        assertEquals(13, restored.hands.getValue(SeatId.NORTH).size)
        assertTrue(restored.hands.getValue(SeatId.NORTH).containsAll(deck.subList(20, 24)))
        assertTrue(restored.hands.getValue(SeatId.SOUTH).containsAll(deck.subList(28, 32)))
    }

    /** Trick-play state; SOUTH is bidder with spades hidden unless revealed. */
    private fun trickPlayState(
        pool: Pool,
        trickNumber: Int,
        handSizes: Map<SeatId, Int>,
        plays: List<TrickPlay>,
        tricksX: Int,
        tricksY: Int,
        trump: TrumpState,
        activeTurn: SeatId?,
    ): DakUiState = DakUiState(
        phase = GamePhase.TRICK_PLAY,
        dealerSeat = SeatId.SOUTH,
        hands = SeatId.entries.associateWith { pool.take(handSizes[it] ?: 0) },
        biddingOrder = listOf(SeatId.EAST, SeatId.NORTH, SeatId.WEST, SeatId.SOUTH),
        currentBidderIndex = 4,
        bids = completedBids(),
        highestBid = 9,
        highestBidder = SeatId.SOUTH,
        activeTurnSeat = activeTurn,
        trump = trump,
        trickNumber = trickNumber,
        leadSuit = plays.firstOrNull()?.card?.suit,
        centerTrickCards = plays.associate { it.seat.seatIndex to it.card },
        currentTrickPlays = plays,
        roundTricksWon = mapOf(TeamId.X to tricksX, TeamId.Y to tricksY),
    )

    private fun hiddenTrump(hidden: Card) = TrumpState(
        hiddenCard = hidden,
        hiddenBy = SeatId.SOUTH,
        isRevealed = false,
        revealStage = RevealStage.HIDDEN,
        cardInCenterSlot = true,
        suit = hidden.suit,
    )

    @Test
    fun `mid-trick resume derives the correct turn`() {
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 2)
        val plays = listOf(
            TrickPlay(SeatId.EAST, pool.take(Suit.HEARTS, 10)),
            TrickPlay(SeatId.NORTH, pool.take(Suit.HEARTS, 5)),
        )
        // Trick 3: started with 11; EAST/NORTH played, SOUTH has trump aside.
        val state = trickPlayState(
            pool, trickNumber = 3,
            handSizes = mapOf(SeatId.SOUTH to 10, SeatId.EAST to 10, SeatId.NORTH to 10, SeatId.WEST to 11),
            plays = plays, tricksX = 1, tricksY = 1,
            trump = hiddenTrump(hidden), activeTurn = null, // stale/null turn must heal
        )
        val (restored, _) = decode(state, emptyList())!!
        assertEquals(GamePhase.TRICK_PLAY, restored.phase)
        assertEquals(SeatId.WEST, restored.activeTurnSeat)
        assertEquals(Suit.HEARTS, restored.leadSuit)
        assertEquals(2, restored.currentTrickPlays.size)
    }

    @Test
    fun `trap a - save during trick resolution collects the trick`() {
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 2)
        val plays = listOf(
            TrickPlay(SeatId.EAST, card(Suit.HEARTS, 13)),
            TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 14)),
            TrickPlay(SeatId.WEST, card(Suit.HEARTS, 3)),
            TrickPlay(SeatId.SOUTH, card(Suit.HEARTS, 12)),
        )
        plays.forEach { pool.take(it.card.suit, it.card.rank) }
        // Trick 5: started with 9; all played; SOUTH also has trump aside.
        // roundTricksWon already counts this trick (X won it via NORTH).
        val state = trickPlayState(
            pool, trickNumber = 5,
            handSizes = mapOf(SeatId.SOUTH to 7, SeatId.EAST to 8, SeatId.NORTH to 8, SeatId.WEST to 8),
            plays = plays, tricksX = 3, tricksY = 2,
            trump = hiddenTrump(hidden), activeTurn = null,
        ).copy(
            isTrickResolving = true,
            trickResolution = TrickResolution(SeatId.NORTH, TeamId.X, "hearts-14"),
        )
        val (restored, _) = decode(state, emptyList())!!
        assertEquals(GamePhase.TRICK_PLAY, restored.phase)
        assertEquals(6, restored.trickNumber)
        assertEquals(SeatId.NORTH, restored.activeTurnSeat) // winner leads
        assertTrue(restored.currentTrickPlays.isEmpty())
        assertTrue(restored.centerTrickCards.isEmpty())
        assertNull(restored.leadSuit)
        assertFalse(restored.isTrickResolving)
        assertEquals(SeatId.NORTH, restored.lastCompletedTrick?.winnerSeat)
        // Trick counted exactly once.
        assertEquals(3, restored.roundTricksWon[TeamId.X])
        assertEquals(2, restored.roundTricksWon[TeamId.Y])
    }

    @Test
    fun `trap a on trick 13 resumes at the round summary`() {
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 14)
        val plays = listOf(
            TrickPlay(SeatId.EAST, card(Suit.HEARTS, 13)),
            TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 12)),
            TrickPlay(SeatId.WEST, card(Suit.HEARTS, 3)),
            TrickPlay(SeatId.SOUTH, hidden), // returned trump played last
        )
        plays.dropLast(1).forEach { pool.take(it.card.suit, it.card.rank) }
        val state = trickPlayState(
            pool, trickNumber = 13,
            handSizes = SeatId.entries.associateWith { 0 },
            plays = plays, tricksX = 9, tricksY = 4,
            trump = TrumpState(
                hiddenCard = hidden, hiddenBy = SeatId.SOUTH, isRevealed = true,
                revealedBy = SeatId.SOUTH, revealedOnTrick = 13,
                revealStage = RevealStage.RETURNED, cardInCenterSlot = false,
                suit = Suit.SPADES,
            ),
            activeTurn = null,
        ).copy(
            isTrickResolving = true,
            cumulativePoints = mapOf(TeamId.X to 0, TeamId.Y to 0),
        )
        val (restored, _) = decode(state, emptyList())!!
        assertEquals(GamePhase.ROUND_SUMMARY, restored.phase)
        assertNotNull(restored.lastRoundScore)
        // Bid 9 made with 9 tricks; opponents under 5: +9 / -5.
        assertEquals(9, restored.cumulativePoints[TeamId.X])
        assertEquals(-5, restored.cumulativePoints[TeamId.Y])
        assertEquals(1, restored.roundHistory.size)
        assertNull(restored.activeTurnSeat)
    }

    @Test
    fun `trap b - save during trump reveal flip returns the card`() {
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 9)
        val plays = listOf(
            TrickPlay(SeatId.EAST, pool.take(Suit.HEARTS, 10)),
            TrickPlay(SeatId.NORTH, pool.take(Suit.HEARTS, 5)),
            TrickPlay(SeatId.WEST, pool.take(Suit.HEARTS, 7)),
        )
        // Trick 4: started with 10; SOUTH revealed and must play, but the
        // hidden card has not landed back in the hand yet (9 cards).
        val state = trickPlayState(
            pool, trickNumber = 4,
            handSizes = mapOf(SeatId.SOUTH to 9, SeatId.EAST to 9, SeatId.NORTH to 9, SeatId.WEST to 9),
            plays = plays, tricksX = 2, tricksY = 1,
            trump = TrumpState(
                hiddenCard = hidden, hiddenBy = SeatId.SOUTH, isRevealed = true,
                revealedBy = SeatId.SOUTH, revealedOnTrick = 4,
                mustPlayRevealerSeat = SeatId.SOUTH,
                revealStage = RevealStage.FLIPPING, isAnimatingReveal = true,
                cardInCenterSlot = true, suit = Suit.SPADES,
            ),
            activeTurn = SeatId.SOUTH,
        )
        val (restored, _) = decode(state, emptyList())!!
        assertEquals(10, restored.hands.getValue(SeatId.SOUTH).size)
        assertTrue(restored.hands.getValue(SeatId.SOUTH).any { it.id == hidden.id })
        assertEquals(RevealStage.RETURNED, restored.trump.revealStage)
        assertFalse(restored.trump.isAnimatingReveal)
        assertFalse(restored.trump.cardInCenterSlot)
        assertEquals(SeatId.SOUTH, restored.activeTurnSeat)
        assertEquals(SeatId.SOUTH, restored.trump.mustPlayRevealerSeat)
    }

    @Test
    fun `trick 13 auto-reveal window returns the trump card`() {
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 9)
        // Trick 12 just collected (EAST won), auto-reveal not yet fired:
        // SOUTH holds 0 cards, everyone else 1, trump still hidden.
        val state = trickPlayState(
            pool, trickNumber = 13,
            handSizes = mapOf(SeatId.SOUTH to 0, SeatId.EAST to 1, SeatId.NORTH to 1, SeatId.WEST to 1),
            plays = emptyList(), tricksX = 7, tricksY = 5,
            trump = hiddenTrump(hidden), activeTurn = SeatId.EAST,
        ).copy(
            lastCompletedTrick = LastCompletedTrick(
                trickNumber = 12,
                plays = listOf(
                    TrickPlay(SeatId.NORTH, card(Suit.CLUBS, 14)),
                    TrickPlay(SeatId.WEST, card(Suit.CLUBS, 13)),
                    TrickPlay(SeatId.SOUTH, card(Suit.CLUBS, 12)),
                    TrickPlay(SeatId.EAST, card(Suit.DIAMONDS, 14)),
                ),
                winnerSeat = SeatId.EAST,
                winningTeam = TeamId.Y,
            ),
        )
        // Those last-trick cards are gone from the pool in a real game.
        listOf(Suit.CLUBS to 14, Suit.CLUBS to 13, Suit.CLUBS to 12, Suit.DIAMONDS to 14)
            .forEach { (s, r) -> runCatching { pool.take(s, r) } }
        val (restored, _) = decode(state, emptyList())!!
        assertTrue(restored.trump.isRevealed)
        assertEquals(1, restored.hands.getValue(SeatId.SOUTH).size)
        assertEquals(hidden.id, restored.hands.getValue(SeatId.SOUTH).first().id)
        assertEquals(SeatId.EAST, restored.activeTurnSeat)
        assertNull(restored.trump.mustPlayRevealerSeat)
    }

    @Test
    fun `round summary resume is preserved`() {
        val state = DakUiState(
            phase = GamePhase.ROUND_SUMMARY,
            dealerSeat = SeatId.SOUTH,
            hands = SeatId.entries.associateWith { emptyList() },
            biddingOrder = listOf(SeatId.EAST, SeatId.NORTH, SeatId.WEST, SeatId.SOUTH),
            currentBidderIndex = 4,
            bids = completedBids(),
            highestBid = 9,
            highestBidder = SeatId.SOUTH,
            roundTricksWon = mapOf(TeamId.X to 8, TeamId.Y to 5),
            cumulativePoints = mapOf(TeamId.X to -9, TeamId.Y to 5),
            roundHistory = listOf(
                com.barshon.dak.engine.RoundHistoryEntry(1, 9, TeamId.X, Suit.SPADES, -9, 5),
            ),
            lastRoundScore = RoundScoreResult(TeamId.X, TeamId.Y, 9, 8, 5, -9, 5, Suit.SPADES),
        )
        val (restored, _) = decode(state, emptyList())!!
        assertEquals(GamePhase.ROUND_SUMMARY, restored.phase)
        assertEquals(-9, restored.cumulativePoints[TeamId.X])
    }

    @Test
    fun `corrupt saves decode to null, never crash or lock`() {
        // Garbage / truncated JSON.
        assertNull(DakOfflineSaveCodec.decodeFullOfflineMatch("not json", DakUiState()))
        assertNull(DakOfflineSaveCodec.decodeFullOfflineMatch("{\"phase\":\"TRICK_PLAY\"", DakUiState()))
        assertNull(DakOfflineSaveCodec.decodeFullOfflineMatch("{}", DakUiState()))

        // Duplicate card across two hands.
        val (bidding, deck) = biddingState(Pool())
        val dupHands = bidding.hands + (SeatId.EAST to
            (bidding.hands.getValue(SeatId.EAST).drop(1) + bidding.hands.getValue(SeatId.NORTH).first()))
        assertNull(decode(bidding.copy(hands = dupHands), deck))

        // Missing card: a hand short in trick play.
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 2)
        val short = trickPlayState(
            pool, trickNumber = 3,
            handSizes = mapOf(SeatId.SOUTH to 9, SeatId.EAST to 11, SeatId.NORTH to 11, SeatId.WEST to 11),
            plays = emptyList(), tricksX = 1, tricksY = 1,
            trump = hiddenTrump(hidden), activeTurn = SeatId.EAST,
        )
        assertNull(decode(short, emptyList()))

        // Impossible bid.
        assertNull(decode(bidding.copy(highestBid = 20), deck))

        // Title / match-over saves are not resumable.
        assertNull(decode(bidding.copy(phase = GamePhase.TITLE), deck))
        assertNull(decode(bidding.copy(phase = GamePhase.MATCH_OVER), deck))
    }

    @Test
    fun `only partial wave 1 is skipped by autosave, other transients persist`() {
        val (bidding, _) = biddingState(Pool())
        assertFalse(DakOfflineSaveCodec.isTransientOfflineSaveState(bidding))
        // Partial wave-1 hands: the complete pre-deal snapshot stays.
        assertTrue(DakOfflineSaveCodec.isTransientOfflineSaveState(
            bidding.copy(
                phase = GamePhase.DEALING_WAVE_1,
                hands = bidding.hands + (SeatId.WEST to emptyList()),
            )))
        // Trick resolution / trump flip / trump hidden / waves 2-3 are
        // persisted and repaired on decode — skipping them lost the last
        // move and reopened replay exploits.
        assertFalse(DakOfflineSaveCodec.isTransientOfflineSaveState(
            bidding.copy(isTrickResolving = true)))
        assertFalse(DakOfflineSaveCodec.isTransientOfflineSaveState(
            bidding.copy(trump = TrumpState(isAnimatingReveal = true))))
        assertFalse(DakOfflineSaveCodec.isTransientOfflineSaveState(
            bidding.copy(
                phase = GamePhase.HIDE_TRUMP,
                trump = TrumpState(hiddenCard = card(Suit.SPADES, 2)),
            )))
        assertFalse(DakOfflineSaveCodec.isTransientOfflineSaveState(
            bidding.copy(phase = GamePhase.DEALING_WAVE_2)))
        assertFalse(DakOfflineSaveCodec.isTransientOfflineSaveState(
            bidding.copy(phase = GamePhase.DEALING_WAVE_3)))
    }

    @Test
    fun `trick 13 summary reaching target is preserved for result and stats`() {
        // Kill during the final sweep: repair produces the summary with
        // the target reached. It must decode (not be discarded as
        // already-won) so the result is shown and stats recorded once.
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 14)
        val plays = listOf(
            TrickPlay(SeatId.EAST, card(Suit.HEARTS, 13)),
            TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 12)),
            TrickPlay(SeatId.WEST, card(Suit.HEARTS, 3)),
            TrickPlay(SeatId.SOUTH, hidden),
        )
        plays.dropLast(1).forEach { pool.take(it.card.suit, it.card.rank) }
        val state = trickPlayState(
            pool, trickNumber = 13,
            handSizes = SeatId.entries.associateWith { 0 },
            plays = plays, tricksX = 9, tricksY = 4,
            trump = TrumpState(
                hiddenCard = hidden, hiddenBy = SeatId.SOUTH, isRevealed = true,
                revealedBy = SeatId.SOUTH, revealedOnTrick = 13,
                revealStage = RevealStage.RETURNED, cardInCenterSlot = false,
                suit = Suit.SPADES,
            ),
            activeTurn = null,
        ).copy(
            isTrickResolving = true,
            matchTargetScore = 15,
            roundNumber = 2,
            cumulativePoints = mapOf(TeamId.X to 10, TeamId.Y to 5),
            roundHistory = listOf(
                com.barshon.dak.engine.RoundHistoryEntry(1, 10, TeamId.X, Suit.HEARTS, 10, 5),
            ),
        )
        val decoded = decodeWithExtras(
            state, emptyList(),
            DakOfflineSaveCodec.OfflineSaveExtras(
                lostTrumpTrick = true,
                statsRecordedRound = 1,
                matchStatsRecorded = false,
            ),
        )!!
        assertEquals(GamePhase.ROUND_SUMMARY, decoded.state.phase)
        assertEquals(19, decoded.state.cumulativePoints[TeamId.X])
        assertTrue(decoded.state.cumulativePoints.getValue(TeamId.X) >= 15)
        assertNotNull(decoded.state.lastRoundScore)
        // Stats flags: round 2 not yet recorded, match not yet recorded.
        assertEquals(1, decoded.extras.statsRecordedRound)
        assertFalse(decoded.extras.matchStatsRecorded)
        assertTrue(decoded.extras.lostTrumpTrick)

        // Double-resume: re-saving the summary with recorded flags and
        // decoding again keeps the result and the flags, so stats are
        // not recorded twice.
        val resaved = decodeWithExtras(
            decoded.state, emptyList(),
            decoded.extras.copy(statsRecordedRound = 2, matchStatsRecorded = true),
        )!!
        assertEquals(GamePhase.ROUND_SUMMARY, resaved.state.phase)
        assertEquals(19, resaved.state.cumulativePoints[TeamId.X])
        assertEquals(2, resaved.extras.statsRecordedRound)
        assertTrue(resaved.extras.matchStatsRecorded)
        assertEquals(2, resaved.state.roundHistory.size)
    }

    @Test
    fun `corrupt bidding order and bid history are discarded`() {
        val (bidding, deck) = biddingState(Pool())
        // Permutation that is not the dealer's rotation.
        assertNull(decode(
            bidding.copy(
                biddingOrder = listOf(SeatId.NORTH, SeatId.EAST, SeatId.WEST, SeatId.SOUTH),
            ),
            deck,
        ))
        // Duplicate seat in the order.
        assertNull(decode(
            bidding.copy(
                biddingOrder = listOf(SeatId.EAST, SeatId.EAST, SeatId.WEST, SeatId.SOUTH),
            ),
            deck,
        ))
        // Bid recorded for a seat that has not acted yet.
        assertNull(decode(
            bidding.copy(
                bids = bidding.bids + (SeatId.WEST to BidEntry(SeatId.WEST, BidActionType.BID, 9)),
            ),
            deck,
        ))
        // Non-increasing bid amounts.
        assertNull(decode(
            bidding.copy(
                currentBidderIndex = 3,
                currentBidderSeat = SeatId.SOUTH,
                activeTurnSeat = SeatId.SOUTH,
                bids = mapOf(
                    SeatId.EAST to BidEntry(SeatId.EAST, BidActionType.BID, 8),
                    SeatId.NORTH to BidEntry(SeatId.NORTH, BidActionType.BID, 8),
                    SeatId.WEST to BidEntry(SeatId.WEST, BidActionType.PASS),
                ),
                highestBid = 8,
                highestBidder = SeatId.NORTH,
            ),
            deck,
        ))
        // Cumulative points disagreeing with round history.
        assertNull(decode(
            bidding.copy(cumulativePoints = mapOf(TeamId.X to 30, TeamId.Y to 0)),
            deck,
        ))
        // Center cards disagreeing with the play list.
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 2)
        val play = TrickPlay(SeatId.EAST, pool.take(Suit.HEARTS, 10))
        val trickState = trickPlayState(
            pool, trickNumber = 3,
            handSizes = mapOf(SeatId.SOUTH to 10, SeatId.EAST to 10, SeatId.NORTH to 11, SeatId.WEST to 11),
            plays = listOf(play), tricksX = 1, tricksY = 1,
            trump = hiddenTrump(hidden), activeTurn = SeatId.NORTH,
        )
        assertNull(decode(
            trickState.copy(centerTrickCards = mapOf(SeatId.WEST.seatIndex to play.card)),
            emptyList(),
        ))
    }

    @Test
    fun `played history extras round-trip and corrupt history is discarded`() {
        val pool = Pool()
        val hidden = pool.take(Suit.SPADES, 2)
        // Trick 2, one card played: history = trick 1 (4) + current (1).
        val currentPlay = TrickPlay(SeatId.EAST, pool.take(Suit.HEARTS, 10))
        val state = trickPlayState(
            pool, trickNumber = 2,
            handSizes = mapOf(SeatId.SOUTH to 11, SeatId.EAST to 11, SeatId.NORTH to 12, SeatId.WEST to 12),
            plays = listOf(currentPlay), tricksX = 1, tricksY = 0,
            trump = hiddenTrump(hidden), activeTurn = SeatId.NORTH,
        )
        // The only cards not in a hand / hidden / current trick are the
        // four high diamonds — exactly the completed first trick.
        val trick1 = listOf(
            TrickPlay(SeatId.EAST, card(Suit.DIAMONDS, 14)),
            TrickPlay(SeatId.NORTH, card(Suit.DIAMONDS, 11)),
            TrickPlay(SeatId.WEST, card(Suit.DIAMONDS, 12)),
            TrickPlay(SeatId.SOUTH, card(Suit.DIAMONDS, 13)),
        )
        val handIds = state.hands.values.flatten().map { it.id }.toSet()
        assertTrue(trick1.none { it.card.id in handIds })
        val extras = DakOfflineSaveCodec.OfflineSaveExtras(
            playedHistory = trick1 + currentPlay,
            showTrumpVoids = listOf(SeatId.WEST to Suit.HEARTS),
            lostTrumpTrick = false,
            statsRecordedRound = 0,
            hasPlayedHistory = true,
        )
        val decoded = decodeWithExtras(state, emptyList(), extras)!!
        assertEquals(5, decoded.extras.playedHistory.size)
        assertEquals(listOf(SeatId.WEST to Suit.HEARTS), decoded.extras.showTrumpVoids)
        // Wrong history count for the trick number is corrupt.
        assertNull(decodeWithExtras(
            state, emptyList(),
            extras.copy(playedHistory = trick1),
        ))
        // History card also in a hand is corrupt.
        val handCard = state.hands.getValue(SeatId.NORTH).first()
        assertNull(decodeWithExtras(
            state, emptyList(),
            extras.copy(
                playedHistory = listOf(TrickPlay(SeatId.EAST, handCard)) +
                    trick1.drop(1) + currentPlay,
            ),
        ))
    }
}
