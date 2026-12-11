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
}
