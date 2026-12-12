package com.barshon.dak.network

import com.barshon.dak.engine.SeatId
import java.security.SecureRandom
import kotlin.random.Random

/**
 * Online-room protocol constants and pure helpers (P0-1..P0-4).
 *
 * Identity: an online player's id IS their anonymous Firebase Auth uid.
 * The uid is the key under `players/`, `seats/` values, `private/{uid}`,
 * `lastAction/{uid}`, `quickChat/{uid}`, `alerts/{uid}` and
 * `actionRejections/{uid}`, so Realtime Database rules can scope every
 * guest write/read to its owner and the host can derive the sender's seat
 * from the path instead of trusting a claimed playerId/seat in the packet.
 *
 * Protocol version: rooms carry `protocolVersion`. A client joins only if
 * the room protocol is inside [MIN_SUPPORTED_PROTOCOL]..[MAX_SUPPORTED_PROTOCOL]
 * — deliberately a range, not an exact app-version lock (audit P1-6), so a
 * future app release that keeps protocol 2 can still join v26 rooms.
 * Protocol 1 was the pre-fix wire format (seed + hidden trump broadcast,
 * forgeable local player ids, 4-digit codes); it is not supported, and
 * old rooms (no `protocolVersion` field) get a clear mismatch error.
 */
object OnlineProtocol {
    const val PROTOCOL_VERSION = 2
    const val MIN_SUPPORTED_PROTOCOL = 2
    const val MAX_SUPPORTED_PROTOCOL = 2

    /** 6 chars from a 31-symbol unambiguous alphabet (no 0/O, 1/I/L): 31^6 ≈ 887M codes. */
    const val ROOM_CODE_LENGTH = 6
    const val ROOM_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    private val secureRandom = SecureRandom()

    fun generateRoomCode(): String {
        val sb = StringBuilder(ROOM_CODE_LENGTH)
        repeat(ROOM_CODE_LENGTH) {
            sb.append(ROOM_CODE_ALPHABET[secureRandom.nextInt(ROOM_CODE_ALPHABET.length)])
        }
        return sb.toString()
    }

    /** Test-friendly overload with an injectable RNG. */
    fun generateRoomCode(random: Random): String {
        val sb = StringBuilder(ROOM_CODE_LENGTH)
        repeat(ROOM_CODE_LENGTH) {
            sb.append(ROOM_CODE_ALPHABET[random.nextInt(ROOM_CODE_ALPHABET.length)])
        }
        return sb.toString()
    }

    /** Upper-cases and strips separators people copy from share text ("abc-def", "ABC DEF"). */
    fun normalizeRoomCode(raw: String): String =
        raw.trim().uppercase().filter { it.isLetterOrDigit() }

    fun isValidRoomCode(code: String): Boolean {
        val normalized = normalizeRoomCode(code)
        return normalized.length == ROOM_CODE_LENGTH &&
            normalized.all { it in ROOM_CODE_ALPHABET }
    }

    fun isProtocolCompatible(roomProtocolVersion: Int): Boolean =
        roomProtocolVersion in MIN_SUPPORTED_PROTOCOL..MAX_SUPPORTED_PROTOCOL

    /** Seat owned by [uid] in a seat->uid map, or null if the uid is not seated. */
    fun seatForUid(playerIdsBySeat: Map<SeatId, String>, uid: String): SeatId? {
        if (uid.isBlank()) return null
        return playerIdsBySeat.entries.firstOrNull { it.value == uid }?.key
    }

    /**
     * True only when the packet's claimed seat is exactly the seat the
     * sender uid owns. An empty/unknown uid or a mismatched claim never
     * passes — there is no fallback to trusting the packet (P0-4).
     */
    fun isPacketFromSeat(
        playerIdsBySeat: Map<SeatId, String>,
        senderUid: String?,
        claimedSeat: SeatId,
    ): Boolean {
        if (senderUid.isNullOrBlank()) return false
        return seatForUid(playerIdsBySeat, senderUid) == claimedSeat
    }

    /** First open seat in join-preference order, or null when the room is full. */
    fun chooseOpenSeat(occupiedSeats: Set<SeatId>): SeatId? =
        listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
            .firstOrNull { it !in occupiedSeats }

    /**
     * Human-cap race resolution for concurrent joins: after claiming a seat
     * the joiner re-reads the roster; if more humans are seated than [cap]
     * allows, everyone past the cap in (joinedAt, uid) order must roll back
     * their own claim. Deterministic on every device, so exactly the
     * earliest [cap] joiners stay.
     */
    fun shouldRollbackJoin(joinedAtByUid: Map<String, Long>, cap: Int, myUid: String): Boolean {
        if (cap <= 0 || joinedAtByUid.size <= cap) return false
        val ordered = joinedAtByUid.entries
            .sortedWith(compareBy({ it.value }, { it.key }))
            .map { it.key }
        val myRank = ordered.indexOf(myUid)
        return myRank >= cap
    }

    /**
     * Who may read the host escrow snapshot (full hands + hidden trump):
     * the current host, or a seated player while the host is offline
     * (host-migration takeover window). A seated player must never read it
     * while the host is online — that would re-open the P0-1 leak.
     * Mirrored in database.rules.json.
     */
    fun canReadEscrow(
        uid: String?,
        hostId: String,
        seatedUids: Set<String>,
        hostOnline: Boolean,
    ): Boolean {
        if (uid.isNullOrBlank()) return false
        if (uid == hostId) return true
        return uid in seatedUids && !hostOnline
    }

    // ---- Online resilience (batch 1) pure helpers ----

    /** Presence heartbeat cadence / staleness. Mirrored in database.rules.json. */
    const val HEARTBEAT_INTERVAL_MS = 15_000L
    const val HEARTBEAT_STALE_MS = 45_000L
    const val ROOM_EXPIRY_MS = 2 * 60 * 60 * 1000L
    const val MAX_PACKET_BYTES = 4_096
    const val MAX_QUICK_CHAT_CHARS = 200
    const val MAX_NAME_CHARS = 64
    const val MAX_AVATAR_CHARS = 32_768
    const val MAX_MOVE_SEQ = 1_000_000L

    enum class RoomCheckOutcome { ACTIVE, INACTIVE, UNKNOWN }

    /**
     * A transient auth/network failure is UNKNOWN, never INACTIVE: the
     * caller must keep the saved session and retry instead of wiping it.
     * Only a definitive server answer (room gone/dismissed/not seated)
     * may clear the session.
     */
    fun roomCheckOutcome(authOk: Boolean, definitiveAnswer: Boolean, active: Boolean): RoomCheckOutcome =
        when {
            !authOk || !definitiveAnswer -> RoomCheckOutcome.UNKNOWN
            active -> RoomCheckOutcome.ACTIVE
            else -> RoomCheckOutcome.INACTIVE
        }

    /** Host is gone/stalled: offline flag, or heartbeat older than [HEARTBEAT_STALE_MS]. */
    fun isHostStale(online: Boolean?, lastSeenAtMs: Long?, nowMs: Long): Boolean {
        if (online == false) return true
        val seen = lastSeenAtMs ?: return false
        return seen > 0L && nowMs - seen > HEARTBEAT_STALE_MS
    }

    /** Exponential backoff for migration retries: 5s,10s,20s,40s,60s cap. */
    fun migrationBackoffMs(attempt: Int): Long {
        if (attempt <= 0) return 0L
        val shift = (attempt - 1).coerceAtMost(4)
        return (5_000L shl shift).coerceAtMost(60_000L)
    }

    /**
     * Never broadcast a guest-view (empty) hand over a real private hand.
     * During a round, a seat expected to hold cards whose authoritative
     * hand is empty means escrow/state is missing: preserve, don't write.
     */
    fun shouldWritePrivateHand(cardsInHand: Int, expectedMinCards: Int): Boolean =
        cardsInHand > 0 || expectedMinCards <= 0

    /** Absurd / replayed sequence guard for the public move stream. */
    fun isPlausibleMoveSeq(seq: Long, lastAppliedSeq: Long): Boolean =
        seq in 1..MAX_MOVE_SEQ && seq > lastAppliedSeq &&
            (lastAppliedSeq <= 0L || seq - lastAppliedSeq <= 10_000L)

    /**
     * A RoundDeal whose seq is at/below what the guest already applied
     * means the host restarted its move sequence (new round on an older
     * build, host app restart, migration). Without accepting it as a
     * restart, the guest drops the deal and every following move/checkpoint
     * (seq gate) and nobody can play a card.
     */
    fun isMoveSeqRestart(seq: Long, lastAppliedSeq: Long): Boolean =
        seq in 1..MAX_MOVE_SEQ && lastAppliedSeq > 0L && seq <= lastAppliedSeq

    fun sanitizeDisplayName(raw: String?, fallback: String): String =
        raw?.trim()?.take(MAX_NAME_CHARS)?.takeIf { it.isNotBlank() } ?: fallback

    fun sanitizeAvatar(raw: String?): String? =
        raw?.takeIf { it.isNotBlank() && it.length <= MAX_AVATAR_CHARS }

    fun isPacketSizeOk(payload: String): Boolean =
        payload.isNotBlank() && payload.length <= MAX_PACKET_BYTES

    /** Rate gate: true when [nowMs] is at least [minIntervalMs] after [lastMs]. */
    fun rateGateOk(lastMs: Long, nowMs: Long, minIntervalMs: Long): Boolean =
        lastMs <= 0L || nowMs - lastMs >= minIntervalMs

    /** Extended expiry on activity, using server time (clock-skew safe). */
    fun extendedExpiryMs(serverNowMs: Long, currentExpiryMs: Long?): Long =
        maxOf(currentExpiryMs ?: 0L, serverNowMs + ROOM_EXPIRY_MS)

    fun isRoomExpired(expiresAtMs: Long?, createdAtMs: Long?, serverNowMs: Long): Boolean {
        val expiry = expiresAtMs ?: createdAtMs?.plus(ROOM_EXPIRY_MS) ?: return false
        return expiry <= serverNowMs
    }

    /**
     * Ghost seats: seat claims with no matching player row, or (lobby only)
     * a player offline with a stale heartbeat. Mid-match seats are never
     * ghosts here — a disconnected player may still rejoin.
     */
    fun ghostSeats(
        seats: Map<SeatId, String>,
        playerUids: Set<String>,
        onlineByUid: Map<String, Boolean>,
        lastSeenByUid: Map<String, Long?>,
        nowMs: Long,
        lobby: Boolean,
    ): Set<SeatId> = seats.entries.filter { (_, uid) ->
        when {
            uid.startsWith("bot_") -> false
            uid !in playerUids -> true
            lobby && isHostStale(onlineByUid[uid], lastSeenByUid[uid], nowMs) -> true
            else -> false
        }
    }.map { it.key }.toSet()

    /** Next seats to try after a lost seat race, in join-preference order. */
    fun seatRetryOrder(occupiedSeats: Set<SeatId>): List<SeatId> =
        listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
            .filter { it !in occupiedSeats }
}
