package com.barshon.dak.network

import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TrumpState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * P0-1..P0-4 online security: protocol/code helpers, redacted authority
 * moves (no seed, no hidden trump, no other hands on the public stream),
 * and the host escrow snapshot round-trip.
 */
class OnlineProtocolTest {

    @Test
    fun roomCodeIsSixUnambiguousChars() {
        repeat(200) {
            val code = OnlineProtocol.generateRoomCode(Random(it))
            assertEquals(6, code.length)
            assertTrue(code.all { ch -> ch in OnlineProtocol.ROOM_CODE_ALPHABET })
            assertTrue(OnlineProtocol.isValidRoomCode(code))
        }
        // Ambiguous glyphs are never valid.
        assertFalse(OnlineProtocol.isValidRoomCode("ABC10O"))
        assertFalse(OnlineProtocol.isValidRoomCode("ABCIL2"))
        // Old 4-digit codes are rejected.
        assertFalse(OnlineProtocol.isValidRoomCode("1234"))
        assertFalse(OnlineProtocol.isValidRoomCode(""))
        assertFalse(OnlineProtocol.isValidRoomCode("ABCDEFG"))
    }

    @Test
    fun roomCodeNormalizationAcceptsCopiedShareText() {
        assertEquals("ABCDEF", OnlineProtocol.normalizeRoomCode(" abc-def "))
        assertEquals("ABCDEF", OnlineProtocol.normalizeRoomCode("ABC DEF"))
        assertTrue(OnlineProtocol.isValidRoomCode("abc-def"))
    }

    @Test
    fun protocolRangeRejectsOldAndFutureRooms() {
        assertFalse(OnlineProtocol.isProtocolCompatible(0)) // pre-v26 room, no field
        assertFalse(OnlineProtocol.isProtocolCompatible(1)) // seed-broadcast protocol
        assertTrue(OnlineProtocol.isProtocolCompatible(OnlineProtocol.PROTOCOL_VERSION))
        assertFalse(OnlineProtocol.isProtocolCompatible(99))
    }

    @Test
    fun packetIdentityComesFromUidSeatMappingOnly() {
        val seats = mapOf(
            SeatId.SOUTH to "host-uid",
            SeatId.WEST to "guest-uid",
            SeatId.NORTH to "bot_north",
        )
        assertEquals(SeatId.WEST, OnlineProtocol.seatForUid(seats, "guest-uid"))
        assertNull(OnlineProtocol.seatForUid(seats, "stranger"))
        assertNull(OnlineProtocol.seatForUid(seats, ""))

        assertTrue(OnlineProtocol.isPacketFromSeat(seats, "guest-uid", SeatId.WEST))
        // Claiming another seat never passes, whatever the packet says.
        assertFalse(OnlineProtocol.isPacketFromSeat(seats, "guest-uid", SeatId.SOUTH))
        assertFalse(OnlineProtocol.isPacketFromSeat(seats, "guest-uid", SeatId.NORTH))
        // Empty/unknown identity never bypasses (the old P0-4 hole).
        assertFalse(OnlineProtocol.isPacketFromSeat(seats, null, SeatId.WEST))
        assertFalse(OnlineProtocol.isPacketFromSeat(seats, "", SeatId.WEST))
        assertFalse(OnlineProtocol.isPacketFromSeat(seats, "stranger", SeatId.WEST))
    }

    @Test
    fun chooseOpenSeatPrefersWestAndReportsFull() {
        assertEquals(SeatId.WEST, OnlineProtocol.chooseOpenSeat(setOf(SeatId.SOUTH)))
        assertEquals(
            SeatId.EAST,
            OnlineProtocol.chooseOpenSeat(setOf(SeatId.SOUTH, SeatId.WEST, SeatId.NORTH)),
        )
        assertNull(OnlineProtocol.chooseOpenSeat(SeatId.entries.toSet()))
    }

    @Test
    fun humanCapRollbackIsDeterministic() {
        val joined = mapOf("host" to 100L, "guest-a" to 200L, "guest-b" to 300L)
        assertFalse(OnlineProtocol.shouldRollbackJoin(joined, cap = 2, myUid = "host"))
        assertFalse(OnlineProtocol.shouldRollbackJoin(joined, cap = 2, myUid = "guest-a"))
        assertTrue(OnlineProtocol.shouldRollbackJoin(joined, cap = 2, myUid = "guest-b"))
        assertFalse(OnlineProtocol.shouldRollbackJoin(joined, cap = 4, myUid = "guest-b"))
        // Tie on joinedAt breaks by uid, same answer on every device.
        val tied = mapOf("b-uid" to 100L, "a-uid" to 100L, "c-uid" to 100L)
        assertFalse(OnlineProtocol.shouldRollbackJoin(tied, cap = 2, myUid = "a-uid"))
        assertTrue(OnlineProtocol.shouldRollbackJoin(tied, cap = 2, myUid = "c-uid"))
    }

    @Test
    fun escrowReadableOnlyByCurrentHost() {
        assertTrue(OnlineProtocol.canReadEscrow("host-uid", "host-uid"))
        // H1: a seated guest must never read it — not while the host is
        // live, and not while the host is offline/stale either. Migration
        // transacts hostId first; only then does the new host fetch it.
        assertFalse(OnlineProtocol.canReadEscrow("guest-uid", "host-uid"))
        assertFalse(OnlineProtocol.canReadEscrow("stranger", "host-uid"))
        assertFalse(OnlineProtocol.canReadEscrow(null, "host-uid"))
        assertFalse(OnlineProtocol.canReadEscrow("", "host-uid"))
        assertFalse(OnlineProtocol.canReadEscrow("host-uid", ""))
    }

    private fun card(suit: Suit, rank: Int) =
        Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank)

    @Test
    fun redactedRoundDealCarriesNoCardsOrSeed() {
        val move = DakMoveCodec.AuthorityMove.RoundDeal(
            round = 2,
            dealerIndex = 1,
            hostSeatIndex = 0,
            keepHistory = true,
            wave1BySeatIndex = emptyMap(),
            playerNamesBySeatIndex = mapOf(0 to "Host", 3 to "Guest"),
            teamXName = "Team X",
            teamYName = "Team Y",
            remoteHumanIndices = setOf(3),
            seq = 7L,
            targetScore = 50,
        )
        val json = DakMoveCodec.encodeAuthorityMove(move)
        // No seed field, no card codes anywhere in the public packet.
        assertFalse(json.contains("\"sd\""))
        for (suit in Suit.entries) {
            for (rank in 2..14) {
                val code = DakCardCodec.encodeShortCardCode(card(suit, rank))
                assertFalse("leaked $code in $json", json.contains("\"$code\""))
            }
        }
        val decoded = DakMoveCodec.decodeAuthorityMove(json)
            as DakMoveCodec.AuthorityMove.RoundDeal
        assertEquals(2, decoded.round)
        assertEquals(50, decoded.targetScore)
        assertTrue(decoded.wave1BySeatIndex.values.all { it.isEmpty() })
    }

    @Test
    fun redactedWave23AndHideTrumpCarryNoCards() {
        val wave = DakMoveCodec.encodeAuthorityMove(
            DakMoveCodec.AuthorityMove.Wave23Deal(round = 1, cards32 = emptyList(), seq = 9L),
        )
        val decodedWave = DakMoveCodec.decodeAuthorityMove(wave)
            as DakMoveCodec.AuthorityMove.Wave23Deal
        assertTrue(decodedWave.cards32.isEmpty())

        val hide = DakMoveCodec.encodeAuthorityMove(
            DakMoveCodec.AuthorityMove.HideTrump(seatIndex = 3, seq = 8L),
        )
        assertFalse(hide.contains("\"c\""))
        val decodedHide = DakMoveCodec.decodeAuthorityMove(hide)
            as DakMoveCodec.AuthorityMove.HideTrump
        assertEquals(3, decodedHide.seatIndex)
    }

    @Test
    fun showTrumpRevealCarriesTheCardOnlyOnReveal() {
        val hidden = card(Suit.HEARTS, 14)
        val json = DakMoveCodec.encodeAuthorityMove(
            DakMoveCodec.AuthorityMove.ShowTrump(
                seatIndex = 3,
                hiddenCardCode = DakCardCodec.encodeShortCardCode(hidden),
                seq = 20L,
            ),
        )
        val decoded = DakMoveCodec.decodeAuthorityMove(json)
            as DakMoveCodec.AuthorityMove.ShowTrump
        assertEquals("AH", decoded.hiddenCardCode)
    }

    @Test
    fun privateHandRoundTagRoundTrips() {
        val hand = listOf(card(Suit.SPADES, 14), card(Suit.CLUBS, 7))
        val json = DakSyncCodec.encodePrivateHand(SeatId.WEST, hand, round = 3)
        assertEquals(3, DakSyncCodec.extractPrivateHandRound(json))
        val (seat, cards) = DakSyncCodec.decodePrivateHand(json)!!
        assertEquals(SeatId.WEST, seat)
        assertEquals(hand.map { it.id }, cards.map { it.id })
        // Legacy hands without a round tag read as round 0.
        val legacy = DakSyncCodec.encodePrivateHand(SeatId.WEST, hand)
        assertEquals(0, DakSyncCodec.extractPrivateHandRound(legacy))
    }

    @Test
    fun maskedPlaceholderNeverBroadcastAsRevealedTrump() {
        // A migrated host may only hold the masked placeholder (2 of
        // spades); encoding it as the revealed trump showed guests a
        // wrong trump card/suit until a later checkpoint corrected it.
        val state = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            trump = TrumpState(
                hiddenCard = Card(id = "hidden-masked", suit = Suit.SPADES, rank = 2),
                hiddenBy = SeatId.NORTH,
                isRevealed = true,
                suit = null,
            ),
        )
        val json = DakSyncCodec.encodeSanitizedPublicState(state)
        assertFalse(json.contains("revealedCard"))
        assertFalse(json.contains("\"suit\":\"SPADES\""))
    }

    @Test
    fun revealedCheckpointWithoutCardKeepsKnownTrumpOrStaysMasked() {
        val hostState = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            trump = TrumpState(
                hiddenCard = Card(id = "hidden-masked", suit = Suit.SPADES, rank = 2),
                hiddenBy = SeatId.NORTH,
                isRevealed = true,
                suit = Suit.HEARTS,
            ),
        )
        val json = DakSyncCodec.encodeSanitizedPublicState(hostState)
        // Guest that already knows the real card keeps it.
        val known = card(Suit.HEARTS, 9)
        val guestKnown = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            trump = TrumpState(hiddenCard = known, hiddenBy = SeatId.NORTH, isRevealed = true, suit = Suit.HEARTS),
        )
        val mergedKnown = DakSyncCodec.applySanitizedPublicState(guestKnown, json, SeatId.SOUTH)
        assertEquals(known.id, mergedKnown.trump.hiddenCard?.id)
        // Guest that does not know it stays masked face-down, never wrong.
        val mergedUnknown = DakSyncCodec.applySanitizedPublicState(
            DakUiState(phase = GamePhase.TRICK_PLAY), json, SeatId.SOUTH,
        )
        assertEquals("hidden-masked", mergedUnknown.trump.hiddenCard?.id)
        assertEquals(Suit.HEARTS, mergedUnknown.trump.suit)
    }


    @Test
    fun guestPacketTokenBucketBoundsFloodButAllowsReconnectFlush() {
        val bucket = OnlineProtocol.newGuestPacketBucket()
        // Reconnect flush (pending queue 8) + normal moves fit capacity.
        repeat(16) { assertTrue(bucket.tryAcquire(1_000L)) }
        // Flood beyond capacity is dropped, not dispatched.
        assertFalse(bucket.tryAcquire(1_000L))
        assertFalse(bucket.tryAcquire(1_100L))
        // Refill: 1 token per 500ms, far above human turn pace.
        assertTrue(bucket.tryAcquire(1_500L))
        assertFalse(bucket.tryAcquire(1_500L))
        // Idle time refills only up to capacity.
        repeat(16) { assertTrue(bucket.tryAcquire(100_000L)) }
        assertFalse(bucket.tryAcquire(100_000L))
    }

    @Test
    fun privateHandVersionDropsStaleReplay() {
        val hand = listOf(card(Suit.SPADES, 14))
        val json = DakSyncCodec.encodePrivateHand(SeatId.WEST, hand, round = 3, handVersion = 42L)
        assertEquals(42L, DakSyncCodec.extractPrivateHandVersion(json))
        assertTrue(OnlineProtocol.isPrivateHandVersionFresh(42L, 41L))
        assertFalse(OnlineProtocol.isPrivateHandVersionFresh(42L, 42L))
        assertFalse(OnlineProtocol.isPrivateHandVersionFresh(41L, 42L))
        // Legacy unversioned hands still apply under the round check.
        val legacy = DakSyncCodec.encodePrivateHand(SeatId.WEST, hand, round = 3)
        assertEquals(0L, DakSyncCodec.extractPrivateHandVersion(legacy))
        assertTrue(OnlineProtocol.isPrivateHandVersionFresh(0L, 42L))
        // Oversized / duplicate-card hands never replace a real hand.
        val huge = (1..14).joinToString(",") { "\"spades-${(it % 13) + 2}\"" }
        assertNull(
            DakSyncCodec.decodePrivateHand(
                "{\"type\":\"PRIVATE_HAND\",\"seat\":\"WEST\",\"cards\":[$huge]}",
            ),
        )
        val dup = DakSyncCodec.decodePrivateHand(
            "{\"type\":\"PRIVATE_HAND\",\"seat\":\"WEST\"," +
                "\"cards\":[\"spades-14\",\"spades-14\"]}",
        )
        assertEquals(1, dup!!.second.size)
    }

    @Test
    fun checkpointNeverCarriesTrumpOrHandsAcrossRounds() {
        // Round 2 checkpoint: trump hidden by NORTH, not revealed.
        val hostState = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            roundNumber = 2,
            trump = TrumpState(
                hiddenCard = card(Suit.CLUBS, 8),
                hiddenBy = SeatId.NORTH,
                isRevealed = false,
            ),
        )
        val json = DakSyncCodec.encodeSanitizedPublicState(hostState)
        // Guest still holding round 1's revealed trump + opponent hands.
        val staleGuest = DakUiState(
            phase = GamePhase.ROUND_SUMMARY,
            roundNumber = 1,
            trump = TrumpState(
                hiddenCard = card(Suit.HEARTS, 14),
                hiddenBy = SeatId.NORTH,
                isRevealed = true,
                suit = Suit.HEARTS,
            ),
            hands = mapOf(
                SeatId.SOUTH to listOf(card(Suit.SPADES, 7)),
                SeatId.NORTH to listOf(card(Suit.DIAMONDS, 9)),
            ),
        )
        val merged = DakSyncCodec.applySanitizedPublicState(staleGuest, json, SeatId.SOUTH)
        // Previous trump is masked, suit cleared, opponent hand cleared,
        // and the stale 1-card local hand does not survive into round 2.
        assertEquals("hidden-masked", merged.trump.hiddenCard?.id)
        assertNull(merged.trump.suit)
        assertTrue(merged.hands[SeatId.NORTH].orEmpty().isEmpty())
        assertTrue(merged.hands[SeatId.SOUTH].orEmpty().isEmpty())
    }

    @Test
    fun checkpointPreservesBidderOwnHiddenTrumpSameRound() {
        val hostState = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            roundNumber = 2,
            trump = TrumpState(
                hiddenCard = card(Suit.CLUBS, 8),
                hiddenBy = SeatId.SOUTH,
                isRevealed = false,
            ),
        )
        val json = DakSyncCodec.encodeSanitizedPublicState(hostState)
        val bidderGuest = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            roundNumber = 2,
            trump = TrumpState(
                hiddenCard = card(Suit.CLUBS, 8),
                hiddenBy = SeatId.SOUTH,
                isRevealed = false,
            ),
            hands = mapOf(SeatId.SOUTH to List(12) { card(Suit.SPADES, it + 2) }),
        )
        val merged = DakSyncCodec.applySanitizedPublicState(bidderGuest, json, SeatId.SOUTH)
        assertEquals("clubs-8", merged.trump.hiddenCard?.id)
        assertEquals(12, merged.hands[SeatId.SOUTH].orEmpty().size)
    }

    @Test
    fun codecDecodeCapsPeerSuppliedFields() {
        val longName = "x".repeat(500)
        val packet = DakPacketCodec.decodeClientPacket(
            "{\"type\":\"JOIN_HELLO\",\"playerId\":\"p1\"," +
                "\"playerName\":\"$longName\",\"avatarBase64\":\"${"a".repeat(40_000)}\"}",
        ) as DakPacketCodec.ClientPacket.JoinHello
        assertEquals(OnlineProtocol.MAX_NAME_CHARS, packet.playerName.length)
        assertNull(packet.avatarBase64)
        val chat = DakPacketCodec.decodeClientPacket(
            "{\"type\":\"QUICK_CHAT\",\"seat\":\"WEST\",\"text\":\"$longName\"}",
        ) as DakPacketCodec.ClientPacket.QuickChat
        assertEquals(OnlineProtocol.MAX_QUICK_CHAT_CHARS, chat.text.length)
        // Out-of-range seat/bid authority moves are rejected outright.
        assertNull(DakMoveCodec.decodeAuthorityMove("{\"t\":\"BID\",\"s\":9,\"b\":8,\"seq\":1}"))
        assertNull(DakMoveCodec.decodeAuthorityMove("{\"t\":\"BID\",\"s\":1,\"b\":99,\"seq\":1}"))
    }

    @Test
    fun hostEscrowRoundTripsFullState() {
        val pool = Suit.entries
            .flatMap { suit -> (2..14).map { rank -> card(suit, rank) } }
            .toMutableList()
        fun take(n: Int): List<Card> = List(n) { pool.removeAt(0) }
        val hands = SeatId.entries.associateWith { take(5) }
        val deck = pool.toList()
        val state = DakUiState(
            phase = GamePhase.BIDDING,
            // Round 1: a real round-2 escrow carries 1 roundHistory entry,
            // and strict save validation rejects history/round mismatch.
            roundNumber = 1,
            dealerSeat = SeatId.EAST,
            hands = hands,
            biddingOrder = listOf(SeatId.NORTH, SeatId.WEST, SeatId.SOUTH, SeatId.EAST),
            currentBidderIndex = 0,
            activeTurnSeat = SeatId.NORTH,
            matchTargetScore = 50,
        )
        val json = DakOfflineSaveCodec.encodeHostEscrow(state, deck, moveSeq = 42L, stateSeq = 17L)
        val escrow = DakOfflineSaveCodec.decodeHostEscrow(json, DakUiState())
        assertNotNull(escrow)
        assertEquals(42L, escrow!!.moveSeq)
        assertEquals(17L, escrow.stateSeq)
        assertEquals(32, escrow.deckQueue.size)
        for (seat in SeatId.entries) {
            assertEquals(
                hands[seat]!!.map { it.id }.toSet(),
                escrow.state.hands[seat]!!.map { it.id }.toSet(),
            )
        }
        // Corrupt / foreign payloads decode to null, never a half state.
        assertNull(DakOfflineSaveCodec.decodeHostEscrow("{\"v\":2}", DakUiState()))
        assertNull(DakOfflineSaveCodec.decodeHostEscrow("not json", DakUiState()))
    }

    @Test
    fun transientAuthFailureKeepsSavedSession() {
        // UNKNOWN must never clear the saved session.
        assertEquals(
            OnlineProtocol.RoomCheckOutcome.UNKNOWN,
            OnlineProtocol.roomCheckOutcome(authOk = false, definitiveAnswer = false, active = false),
        )
        assertEquals(
            OnlineProtocol.RoomCheckOutcome.UNKNOWN,
            OnlineProtocol.roomCheckOutcome(authOk = true, definitiveAnswer = false, active = false),
        )
        assertEquals(
            OnlineProtocol.RoomCheckOutcome.INACTIVE,
            OnlineProtocol.roomCheckOutcome(authOk = true, definitiveAnswer = true, active = false),
        )
        assertEquals(
            OnlineProtocol.RoomCheckOutcome.ACTIVE,
            OnlineProtocol.roomCheckOutcome(authOk = true, definitiveAnswer = true, active = true),
        )
    }

    @Test
    fun staleHeartbeatCountsAsHostGone() {
        val now = 1_000_000L
        assertTrue(OnlineProtocol.isHostStale(online = false, lastSeenAtMs = now, nowMs = now))
        assertFalse(OnlineProtocol.isHostStale(online = true, lastSeenAtMs = now - 10_000L, nowMs = now))
        assertTrue(
            OnlineProtocol.isHostStale(
                online = true,
                lastSeenAtMs = now - OnlineProtocol.HEARTBEAT_STALE_MS - 1L,
                nowMs = now,
            ),
        )
        // Legacy host without heartbeat: online flag alone decides.
        assertFalse(OnlineProtocol.isHostStale(online = true, lastSeenAtMs = null, nowMs = now))
    }

    @Test
    fun migrationBackoffGrowsAndCaps() {
        assertEquals(0L, OnlineProtocol.migrationBackoffMs(0))
        assertEquals(5_000L, OnlineProtocol.migrationBackoffMs(1))
        assertEquals(10_000L, OnlineProtocol.migrationBackoffMs(2))
        assertEquals(20_000L, OnlineProtocol.migrationBackoffMs(3))
        assertEquals(60_000L, OnlineProtocol.migrationBackoffMs(10))
    }

    @Test
    fun emptyGuestHandNeverOverwritesRealHand() {
        assertFalse(OnlineProtocol.shouldWritePrivateHand(cardsInHand = 0, expectedMinCards = 5))
        assertTrue(OnlineProtocol.shouldWritePrivateHand(cardsInHand = 5, expectedMinCards = 5))
        assertTrue(OnlineProtocol.shouldWritePrivateHand(cardsInHand = 0, expectedMinCards = 0))
    }

    @Test
    fun absurdMoveSeqRejected() {
        assertTrue(OnlineProtocol.isPlausibleMoveSeq(11L, lastAppliedSeq = 10L))
        assertFalse(OnlineProtocol.isPlausibleMoveSeq(10L, lastAppliedSeq = 10L))
        assertFalse(OnlineProtocol.isPlausibleMoveSeq(0L, lastAppliedSeq = 0L))
        assertFalse(OnlineProtocol.isPlausibleMoveSeq(Long.MAX_VALUE, lastAppliedSeq = 10L))
        assertFalse(OnlineProtocol.isPlausibleMoveSeq(1_000_000L, lastAppliedSeq = 10L))
    }

    @Test
    fun moveSeqRestartDetectedWhenHostRestartsSequence() {
        // Round 2 on an older host build: seq restarts at 1 while the guest
        // already applied e.g. 57 moves. The RoundDeal must be accepted as
        // a restart, otherwise every move is dropped and nobody can play.
        assertTrue(OnlineProtocol.isMoveSeqRestart(seq = 1L, lastAppliedSeq = 57L))
        assertTrue(OnlineProtocol.isMoveSeqRestart(seq = 57L, lastAppliedSeq = 57L))
        assertFalse(OnlineProtocol.isMoveSeqRestart(seq = 58L, lastAppliedSeq = 57L))
        assertFalse(OnlineProtocol.isMoveSeqRestart(seq = 1L, lastAppliedSeq = 0L))
        assertFalse(OnlineProtocol.isMoveSeqRestart(seq = 0L, lastAppliedSeq = 57L))
        // After rebasing to 0 the restarted deal is plausible again.
        assertTrue(OnlineProtocol.isPlausibleMoveSeq(1L, lastAppliedSeq = 0L))
    }

    @Test
    fun ghostSeatsDetectedInLobbyOnly() {
        val now = 1_000_000L
        val seats = mapOf(
            SeatId.SOUTH to "host-uid",
            SeatId.WEST to "ghost-uid",
            SeatId.NORTH to "bot_north",
            SeatId.EAST to "stale-uid",
        )
        val players = setOf("host-uid", "bot_north", "stale-uid")
        val online = mapOf("host-uid" to true, "stale-uid" to false)
        val seen = mapOf("host-uid" to now, "stale-uid" to now - 120_000L)
        assertEquals(
            setOf(SeatId.WEST, SeatId.EAST),
            OnlineProtocol.ghostSeats(seats, players, online, seen, now, lobby = true),
        )
        // Mid-match: only the claim with no player row is a ghost.
        assertEquals(
            setOf(SeatId.WEST),
            OnlineProtocol.ghostSeats(seats, players, online, seen, now, lobby = false),
        )
    }

    @Test
    fun ghostSeatsOfflineStaleOrMissingHeartbeatInLobby() {
        // M8: client definition mirrored in database.rules.json.
        val now = 1_000_000L
        val seats = mapOf(
            SeatId.SOUTH to "host-uid",
            SeatId.WEST to "offline-uid",
            SeatId.NORTH to "frozen-uid",
            SeatId.EAST to "no-heartbeat-uid",
        )
        val players = seats.values.toSet()
        val online = mapOf(
            "host-uid" to true,
            "offline-uid" to false,
            "frozen-uid" to true,
            "no-heartbeat-uid" to true,
        )
        val seen = mapOf<String, Long?>(
            "host-uid" to now,
            // Offline with a FRESH heartbeat is still a lobby ghost.
            "offline-uid" to now,
            // Frozen app: online=true but heartbeat stale.
            "frozen-uid" to now - 120_000L,
            "no-heartbeat-uid" to null,
        )
        val joined = mapOf("no-heartbeat-uid" to now - 120_000L)
        assertEquals(
            setOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST),
            OnlineProtocol.ghostSeats(seats, players, online, seen, now, lobby = true, joinedAtByUid = joined),
        )
        // Just joined, first heartbeat still in flight: not a ghost.
        val justJoined = mapOf("no-heartbeat-uid" to now - 5_000L)
        assertEquals(
            setOf(SeatId.WEST, SeatId.NORTH),
            OnlineProtocol.ghostSeats(seats, players, online, seen, now, lobby = true, joinedAtByUid = justJoined),
        )
        // Mid-match: none of these are ghosts (rejoin stays possible).
        assertEquals(
            emptySet<SeatId>(),
            OnlineProtocol.ghostSeats(seats, players, online, seen, now, lobby = false, joinedAtByUid = joined),
        )
    }

    @Test
    fun lobbyShuffleAssignmentValidatesComposition() {
        val shuffled = listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
        // Host + 2 bots (M4 repro): full permutation over 3 players, the
        // 4th seat is left for the caller's explicit null.
        val assignment = OnlineProtocol.lobbyShuffleAssignment(
            playerIds = listOf("host-uid", "bot_north", "bot_east"),
            hostId = "host-uid",
            mode = "2_HUMANS_2_BOTS",
            shuffledSeats = shuffled,
        )
        assertEquals(
            mapOf(
                "host-uid" to SeatId.WEST,
                "bot_north" to SeatId.NORTH,
                "bot_east" to SeatId.EAST,
            ),
            assignment,
        )
        assertEquals(3, assignment!!.values.distinct().size)
        // 2 humans in 4-human mode.
        assertNotNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "guest-uid"), "host-uid", "4_HUMANS", shuffled,
            ),
        )
        // Invalid compositions are rejected, never partially shuffled.
        assertNull(OnlineProtocol.lobbyShuffleAssignment(listOf("host-uid"), "host-uid", "4_HUMANS", shuffled))
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "a", "b", "c", "d"), "host-uid", "4_HUMANS", shuffled,
            ),
        )
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "host-uid"), "host-uid", "4_HUMANS", shuffled,
            ),
        )
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("guest-uid", "other-uid"), "host-uid", "4_HUMANS", shuffled,
            ),
        )
        // 3 humans cannot belong to a 2-humans room; bots cannot belong
        // to a 4-humans room; unknown mode never shuffles.
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "a", "b"), "host-uid", "2_HUMANS_2_BOTS", shuffled,
            ),
        )
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "bot_1"), "host-uid", "4_HUMANS", shuffled,
            ),
        )
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "guest-uid"), "host-uid", "SOMETHING_ELSE", shuffled,
            ),
        )
        // A non-permutation seat list is rejected.
        assertNull(
            OnlineProtocol.lobbyShuffleAssignment(
                listOf("host-uid", "guest-uid"), "host-uid", "4_HUMANS",
                listOf(SeatId.WEST, SeatId.WEST, SeatId.EAST, SeatId.SOUTH),
            ),
        )
    }

    @Test
    fun seatRetryAndExpiryExtension() {
        assertEquals(
            listOf(SeatId.NORTH, SeatId.EAST),
            OnlineProtocol.seatRetryOrder(setOf(SeatId.SOUTH, SeatId.WEST)),
        )
        val now = 5_000_000L
        assertEquals(
            now + OnlineProtocol.ROOM_EXPIRY_MS,
            OnlineProtocol.extendedExpiryMs(now, currentExpiryMs = now - 1L),
        )
        assertTrue(OnlineProtocol.isRoomExpired(now - 1L, null, now))
        assertFalse(OnlineProtocol.isRoomExpired(now + 1L, null, now))
    }

    @Test
    fun spamCapsAndSanitizers() {
        assertFalse(OnlineProtocol.isPacketSizeOk("x".repeat(OnlineProtocol.MAX_PACKET_BYTES + 1)))
        assertTrue(OnlineProtocol.isPacketSizeOk("{}"))
        assertEquals(64, OnlineProtocol.sanitizeDisplayName("x".repeat(100), "P").length)
        assertEquals("P", OnlineProtocol.sanitizeDisplayName("  ", "P"))
        assertNull(OnlineProtocol.sanitizeAvatar("x".repeat(OnlineProtocol.MAX_AVATAR_CHARS + 1)))
        assertFalse(OnlineProtocol.rateGateOk(lastMs = 100L, nowMs = 500L, minIntervalMs = 1_000L))
        assertTrue(OnlineProtocol.rateGateOk(lastMs = 100L, nowMs = 1_100L, minIntervalMs = 1_000L))
    }

    @Test
    fun serialMoveSeqClassification() {
        // Next in order applies; duplicates drop; a gap buffers.
        assertEquals(
            OnlineProtocol.MoveSeqDecision.APPLY,
            OnlineProtocol.classifyMoveSeq(11L, 10L, isRoundDeal = false),
        )
        assertEquals(
            OnlineProtocol.MoveSeqDecision.DUPLICATE,
            OnlineProtocol.classifyMoveSeq(10L, 10L, isRoundDeal = false),
        )
        assertEquals(
            OnlineProtocol.MoveSeqDecision.DUPLICATE,
            OnlineProtocol.classifyMoveSeq(3L, 10L, isRoundDeal = false),
        )
        assertEquals(
            OnlineProtocol.MoveSeqDecision.GAP,
            OnlineProtocol.classifyMoveSeq(13L, 10L, isRoundDeal = false),
        )
        // Only a round deal rebases a restarted host sequence; a
        // round deal also supersedes missed end-of-round moves.
        assertEquals(
            OnlineProtocol.MoveSeqDecision.RESTART,
            OnlineProtocol.classifyMoveSeq(1L, 57L, isRoundDeal = true),
        )
        assertEquals(
            OnlineProtocol.MoveSeqDecision.APPLY,
            OnlineProtocol.classifyMoveSeq(60L, 57L, isRoundDeal = true),
        )
        // Fresh join baseline and absurd seqs.
        assertEquals(
            OnlineProtocol.MoveSeqDecision.APPLY,
            OnlineProtocol.classifyMoveSeq(57L, 0L, isRoundDeal = false),
        )
        assertEquals(
            OnlineProtocol.MoveSeqDecision.INVALID,
            OnlineProtocol.classifyMoveSeq(0L, 10L, isRoundDeal = false),
        )
        assertEquals(
            OnlineProtocol.MoveSeqDecision.INVALID,
            OnlineProtocol.classifyMoveSeq(
                OnlineProtocol.MAX_MOVE_SEQ + 1L, 10L, isRoundDeal = false,
            ),
        )
    }

    @Test
    fun gapBufferReleasesOnlyContiguousInOrder() {
        val buffer = OnlineProtocol.MoveGapBuffer(capacity = 4)
        assertTrue(buffer.offer(13L, "m13"))
        assertTrue(buffer.offer(12L, "m12"))
        assertFalse(buffer.offer(12L, "dup"))
        // Hole at 11: nothing releases.
        assertTrue(buffer.drainContiguous(10L).isEmpty())
        // Missing 11 applied elsewhere: 12,13 release in order.
        assertEquals(
            listOf(12L to "m12", 13L to "m13"),
            buffer.drainContiguous(11L),
        )
        assertEquals(0, buffer.size)
        // Snapshot rebase drops everything it already includes.
        buffer.offer(20L, "m20")
        buffer.offer(21L, "m21")
        assertEquals(2, buffer.dropThrough(25L))
        assertEquals(0, buffer.size)
        // Bounded: overflow drops the oldest buffered move.
        val small = OnlineProtocol.MoveGapBuffer(capacity = 2)
        small.offer(1L, "a")
        small.offer(2L, "b")
        small.offer(3L, "c")
        assertEquals(2, small.size)
        assertFalse(small.contains(1L))
    }

    @Test
    fun safeProxyBidCapsAtTenAndHonoursForcedSeven() {
        assertEquals(7, OnlineProtocol.safeProxyBid(null, null, mustAutoSeven = true))
        assertEquals(7, OnlineProtocol.safeProxyBid(12, null, mustAutoSeven = true))
        assertEquals(9, OnlineProtocol.safeProxyBid(9, 8, mustAutoSeven = false))
        assertEquals(10, OnlineProtocol.safeProxyBid(10, 9, mustAutoSeven = false))
        // Never 11+, never a non-raising bid: pass instead.
        assertNull(OnlineProtocol.safeProxyBid(11, 10, mustAutoSeven = false))
        assertNull(OnlineProtocol.safeProxyBid(8, 8, mustAutoSeven = false))
        assertNull(OnlineProtocol.safeProxyBid(null, 8, mustAutoSeven = false))
        assertNull(OnlineProtocol.safeProxyBid(6, null, mustAutoSeven = false))
    }

    @Test
    fun proxySeatOnlyAfterDisconnectGrace() {
        assertFalse(
            OnlineProtocol.shouldProxySeat(
                isRemoteHuman = true, isDisconnected = true,
                disconnectedForMs = OnlineProtocol.PROXY_DISCONNECT_GRACE_MS - 1L,
            ),
        )
        assertTrue(
            OnlineProtocol.shouldProxySeat(
                isRemoteHuman = true, isDisconnected = true,
                disconnectedForMs = OnlineProtocol.PROXY_DISCONNECT_GRACE_MS,
            ),
        )
        assertFalse(
            OnlineProtocol.shouldProxySeat(
                isRemoteHuman = true, isDisconnected = false,
                disconnectedForMs = 60_000L,
            ),
        )
        assertFalse(
            OnlineProtocol.shouldProxySeat(
                isRemoteHuman = false, isDisconnected = true,
                disconnectedForMs = 60_000L,
            ),
        )
    }

    @Test
    fun snapshotExpectedOwnHandSizeByPhaseAndTrick() {
        assertEquals(
            5,
            OnlineProtocol.expectedOwnHandSize("BIDDING", 0, false, false, false),
        )
        assertEquals(
            4,
            OnlineProtocol.expectedOwnHandSize("HIDE_TRUMP", 0, false, true, true),
        )
        assertEquals(
            12,
            OnlineProtocol.expectedOwnHandSize("DEALING_WAVE_3", 0, false, true, true),
        )
        // Trick 5, not yet played, bidder trump still hidden: 13-4-1.
        assertEquals(
            8,
            OnlineProtocol.expectedOwnHandSize("TRICK_PLAY", 5, false, true, true),
        )
        // Trick 5, already played, trump revealed: 13-4-1.
        assertEquals(
            8,
            OnlineProtocol.expectedOwnHandSize("TRICK_PLAY", 5, true, true, false),
        )
        assertNull(
            OnlineProtocol.expectedOwnHandSize("ROUND_SUMMARY", 13, false, false, false),
        )
    }

    @Test
    fun snapshotProblemsCatchLeakAndInconsistency() {
        val ok = OnlineProtocol.snapshotProblems(
            phaseName = "TRICK_PLAY", trickNumber = 5,
            centerPlayCount = 2, centerSeatCount = 2,
            ownHandSize = 8, playedThisTrick = false,
            isBidder = true, trumpRevealed = false,
            trumpSuitKnown = false, trumpCardKnown = false,
            trumpHiddenUnreturned = true, activeTurnSeatKnown = true,
        )
        assertTrue(ok.isEmpty())
        val leaked = OnlineProtocol.snapshotProblems(
            phaseName = "TRICK_PLAY", trickNumber = 5,
            centerPlayCount = 2, centerSeatCount = 1,
            ownHandSize = 13, playedThisTrick = false,
            isBidder = false, trumpRevealed = false,
            trumpSuitKnown = true, trumpCardKnown = true,
            trumpHiddenUnreturned = true, activeTurnSeatKnown = false,
        )
        assertTrue(leaked.any { it.contains("leaked") })
        assertTrue(leaked.any { it.contains("center") })
        assertTrue(leaked.any { it.contains("hand size") })
    }

    @Test
    fun guestStaleWatchdogOnlyWhileWaitingForHost() {
        val now = 1_000_000L
        assertFalse(
            OnlineProtocol.isGuestSnapshotStale(
                waitingForHost = false,
                lastHostActivityElapsedMs = now - 60_000L,
                nowElapsedMs = now, deadlinePassed = true,
            ),
        )
        assertTrue(
            OnlineProtocol.isGuestSnapshotStale(
                waitingForHost = true,
                lastHostActivityElapsedMs = now - 1_000L,
                nowElapsedMs = now, deadlinePassed = true,
            ),
        )
        assertTrue(
            OnlineProtocol.isGuestSnapshotStale(
                waitingForHost = true,
                lastHostActivityElapsedMs =
                    now - OnlineProtocol.GUEST_STALE_NO_UPDATE_MS - 1L,
                nowElapsedMs = now, deadlinePassed = false,
            ),
        )
        assertFalse(
            OnlineProtocol.isGuestSnapshotStale(
                waitingForHost = true,
                lastHostActivityElapsedMs = now - 1_000L,
                nowElapsedMs = now, deadlinePassed = false,
            ),
        )
    }

    @Test
    fun resyncRequestPacketRoundTrips() {
        val json = DakPacketCodec.encodeClientPacket(
            DakPacketCodec.ClientPacket.ResyncRequest(
                seat = SeatId.WEST,
                lastAppliedMoveSeq = 41L,
                lastAppliedStateSeq = 97L,
            ),
        )
        val decoded = DakPacketCodec.decodeClientPacket(json)
            as DakPacketCodec.ClientPacket.ResyncRequest
        assertEquals(SeatId.WEST, decoded.seat)
        assertEquals(41L, decoded.lastAppliedMoveSeq)
        assertEquals(97L, decoded.lastAppliedStateSeq)
    }

    @Test
    fun snapshotCheckpointTargetsSeatAndMarksProxy() {
        val hostState = DakUiState(
            phase = GamePhase.TRICK_PLAY,
            roundNumber = 2,
            trickNumber = 5,
            activeTurnSeat = SeatId.WEST,
            turnDeadlineEpochMs = 1_900_000_000_000L,
            trump = TrumpState(
                hiddenCard = card(Suit.CLUBS, 8),
                hiddenBy = SeatId.NORTH,
                isRevealed = false,
                suit = Suit.CLUBS,
            ),
        )
        val json = DakSyncCodec.encodeSanitizedPublicState(
            state = hostState,
            includeStaticMeta = true,
            hostClockMs = 1_900_000_000_000L,
            moveSeq = 42L,
            proxySeats = setOf(SeatId.EAST),
            snapshotSeat = SeatId.WEST,
        )
        assertTrue(DakPacketCodec.isSnapshotCheckpointFor(json, SeatId.WEST))
        assertFalse(DakPacketCodec.isSnapshotCheckpointFor(json, SeatId.EAST))
        assertEquals(SeatId.WEST, DakPacketCodec.extractSnapshotSeat(json))
        assertEquals(setOf(SeatId.EAST), DakPacketCodec.extractProxySeats(json))
        // Hidden trump never leaks in a snapshot: no suit, no card.
        assertFalse(json.contains("revealedCard"))
        assertFalse(json.contains("\"suit\":\"CLUBS\""))
        val merged = DakSyncCodec.applySanitizedPublicState(
            DakUiState(phase = GamePhase.TRICK_PLAY, roundNumber = 2),
            json,
            SeatId.WEST,
        )
        assertEquals("hidden-masked", merged.trump.hiddenCard?.id)
        assertNull(merged.trump.suit)
        assertEquals(SeatId.WEST, merged.activeTurnSeat)
        assertEquals(
            DakSyncCodec.PROXY_REACTION_TEXT,
            merged.seatReactions[SeatId.EAST]?.text,
        )
        // Proxy marker clears when the seat leaves the proxy list.
        val clearedJson = DakSyncCodec.encodeSanitizedPublicState(
            state = hostState,
            includeStaticMeta = true,
            moveSeq = 43L,
            proxySeats = emptySet(),
        )
        val cleared = DakSyncCodec.applySanitizedPublicState(
            merged, clearedJson, SeatId.WEST,
        )
        assertNull(cleared.seatReactions[SeatId.EAST])
    }

    @Test
    fun privateHandSeqRestartRebasesOnlyCurrentOrNewerRound() {
        // Host restart: version fell below gate, same round -> restart.
        assertTrue(OnlineProtocol.isPrivateHandSeqRestart(3L, 800L, 2, 2))
        assertTrue(OnlineProtocol.isPrivateHandSeqRestart(3L, 800L, 3, 2))
        // Previous-round replay stays stale.
        assertFalse(OnlineProtocol.isPrivateHandSeqRestart(3L, 800L, 1, 2))
        // Normal fresh hand is not a restart.
        assertFalse(OnlineProtocol.isPrivateHandSeqRestart(801L, 800L, 2, 2))
        assertFalse(OnlineProtocol.isPrivateHandSeqRestart(0L, 800L, 2, 2))
    }
}
