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
     * the current host only (H1). Host migration transacts `hostId` to the
     * new host first and only then fetches the escrow, so no guest ever
     * needs read access — a seated guest reading it while the old host is
     * offline/stale would learn every hand + the hidden trump for the
     * whole round, even if the old host returns. Mirrored in
     * database.rules.json.
     */
    fun canReadEscrow(uid: String?, hostId: String): Boolean =
        !uid.isNullOrBlank() && uid == hostId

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

    /**
     * Per-sender token bucket (M9): the online host consumes guest
     * packets from `lastAction/{uid}` serially, and every invalid packet
     * used to amplify into a rejection write plus a full checkpoint
     * broadcast. A seated guest flooding packets could therefore freeze
     * the host and grow RTDB without bound. The host now spends one
     * token per packet from that sender's bucket and silently drops
     * (already deleted from RTDB) packets it cannot pay for — no VM
     * dispatch, no rejection, no checkpoint. Capacity absorbs a legit
     * reconnect flush (pending queue is 8) plus normal human move pace;
     * refill is far above any real turn rate. Mirrored count caps live
     * in database.rules.json (lastAction/alerts/actionRejections).
     */
    class TokenBucket(
        private val capacity: Double = 16.0,
        private val refillPerMs: Double = 1.0 / 500.0,
    ) {
        private var tokens: Double = capacity
        private var lastRefillMs: Long = -1L

        @Synchronized
        fun tryAcquire(nowMs: Long): Boolean {
            if (lastRefillMs < 0L) {
                lastRefillMs = nowMs
            } else if (nowMs > lastRefillMs) {
                tokens = minOf(capacity, tokens + (nowMs - lastRefillMs) * refillPerMs)
                lastRefillMs = nowMs
            }
            if (tokens < 1.0) return false
            tokens -= 1.0
            return true
        }
    }

    /** Host-side per-sender packet budget (M9); see [TokenBucket]. */
    fun newGuestPacketBucket(): TokenBucket = TokenBucket()

    /**
     * Private-hand freshness (M12): a versioned hand applies only when
     * strictly newer than the last applied version. Version 0 is a
     * legacy (pre-v38) hand with no version tag — accepted under the
     * round check alone so old hosts still work.
     */
    fun isPrivateHandVersionFresh(version: Long, lastAppliedVersion: Long): Boolean =
        version <= 0L || version > lastAppliedVersion

    /**
     * A private hand whose version restarted below the guest gate but
     * belongs to the current or a newer round is a restarted host
     * sequence (rejoin after host restart), not a stale replay.
     * Previous-round hands stay stale.
     */
    fun isPrivateHandSeqRestart(
        version: Long,
        lastAppliedVersion: Long,
        handRound: Int,
        currentRound: Int,
    ): Boolean =
        version in 1..MAX_MOVE_SEQ && lastAppliedVersion > 0L &&
            version <= lastAppliedVersion &&
            (handRound <= 0 || currentRound <= 0 || handRound >= currentRound)

    /** Extended expiry on activity, using server time (clock-skew safe). */
    fun extendedExpiryMs(serverNowMs: Long, currentExpiryMs: Long?): Long =
        maxOf(currentExpiryMs ?: 0L, serverNowMs + ROOM_EXPIRY_MS)

    fun isRoomExpired(expiresAtMs: Long?, createdAtMs: Long?, serverNowMs: Long): Boolean {
        val expiry = expiresAtMs ?: createdAtMs?.plus(ROOM_EXPIRY_MS) ?: return false
        return expiry <= serverNowMs
    }

    /**
     * Ghost seats: seat claims with no matching player row, or (lobby only)
     * a player who is offline, whose heartbeat is stale, or who never sent
     * a heartbeat and joined longer than the stale grace ago (M8 — a frozen
     * app keeps `online=true` with a stale heartbeat, and a crashed join
     * may leave no heartbeat at all). Mid-match seats with a player row are
     * never ghosts here — a disconnected player may still rejoin.
     * Mirrored in database.rules.json (players/seats ghost deletion).
     */
    fun ghostSeats(
        seats: Map<SeatId, String>,
        playerUids: Set<String>,
        onlineByUid: Map<String, Boolean>,
        lastSeenByUid: Map<String, Long?>,
        nowMs: Long,
        lobby: Boolean,
        joinedAtByUid: Map<String, Long> = emptyMap(),
    ): Set<SeatId> = seats.entries.filter { (_, uid) ->
        when {
            uid.startsWith("bot_") -> false
            uid !in playerUids -> true
            !lobby -> false
            onlineByUid[uid] == false -> true
            isHostStale(onlineByUid[uid], lastSeenByUid[uid], nowMs) -> true
            // No heartbeat ever: ghost only once the join itself is older
            // than the grace window, so a just-joined player whose first
            // heartbeat write is still in flight is never cleaned up.
            lastSeenByUid[uid] == null -> {
                val joinedAt = joinedAtByUid[uid] ?: 0L
                joinedAt > 0L && nowMs - joinedAt > HEARTBEAT_STALE_MS
            }
            else -> false
        }
    }.map { it.key }.toSet()

    /**
     * Lobby shuffle assignment (M4): a full permutation of [shuffledSeats]
     * over [playerIds], or null for an invalid composition (fewer than 2
     * or more than 4 players, duplicate ids, host missing, human/bot
     * counts that cannot belong to [mode]). The caller writes every seat
     * in one multi-path update — assigned seats get their uid, unassigned
     * seats get an explicit null — so no stale duplicate seat claim can
     * survive a shuffle with fewer than 4 players.
     */
    fun lobbyShuffleAssignment(
        playerIds: List<String>,
        hostId: String,
        mode: String,
        shuffledSeats: List<SeatId>,
    ): Map<String, SeatId>? {
        if (playerIds.size !in 2..4) return null
        if (playerIds.distinct().size != playerIds.size) return null
        if (playerIds.any { it.isBlank() }) return null
        if (hostId !in playerIds || hostId.startsWith("bot_")) return null
        if (shuffledSeats.size != SeatId.entries.size ||
            shuffledSeats.distinct().size != SeatId.entries.size
        ) {
            return null
        }
        val botCount = playerIds.count { it.startsWith("bot_") }
        val humanCount = playerIds.size - botCount
        val compositionOk = when (mode) {
            "2_HUMANS_2_BOTS" -> humanCount in 1..2 && botCount in 0..2
            "4_HUMANS" -> botCount == 0 && humanCount in 2..4
            else -> false
        }
        if (!compositionOk) return null
        return playerIds.zip(shuffledSeats).toMap()
    }

    /** Next seats to try after a lost seat race, in join-preference order. */
    fun seatRetryOrder(occupiedSeats: Set<SeatId>): List<SeatId> =
        listOf(SeatId.WEST, SeatId.NORTH, SeatId.EAST, SeatId.SOUTH)
            .filter { it !in occupiedSeats }

    // ---- Serial stream / snapshot resync / proxy (items 1-3) ----

    /** Disconnected seat is proxy-played by the host after this grace. */
    const val PROXY_DISCONNECT_GRACE_MS = 5_000L

    /** Minimum spacing between guest snapshot-resync requests. */
    const val RESYNC_MIN_INTERVAL_MS = 3_000L

    /** Host answers at most one snapshot request per seat per this window. */
    const val SNAPSHOT_RESPONSE_MIN_INTERVAL_MS = 2_000L

    /** No host update for this long while waiting on another seat = stale. */
    const val GUEST_STALE_NO_UPDATE_MS = 12_000L

    /** Hard cap on proxy/bot bids; a human may still bid up to 13. */
    const val PROXY_MAX_BID = 10

    enum class MoveSeqDecision {
        /** Exactly the next seq (or a first-seen baseline): apply now. */
        APPLY,

        /** At/below the applied floor: drop, never re-apply. */
        DUPLICATE,

        /** Ahead of the next expected seq: buffer + request a snapshot. */
        GAP,

        /** Round-deal at/below the floor: host restarted its seq; rebase. */
        RESTART,

        /** Outside the plausible seq range: drop + request a snapshot. */
        INVALID,
    }

    /**
     * Serial gate for the host move stream. Moves apply strictly in seq
     * order: a duplicate is dropped, a gap is buffered (never applied
     * out of order, never silently dropped) and healed by a snapshot,
     * and only a round deal may rebase a restarted host sequence — a
     * late non-deal move at/below the floor is a duplicate, not a
     * restart. [lastAppliedSeq] 0 means no baseline yet (fresh join):
     * the first move applies as the baseline and the join snapshot
     * heals anything before it.
     */
    fun classifyMoveSeq(
        seq: Long,
        lastAppliedSeq: Long,
        isRoundDeal: Boolean,
    ): MoveSeqDecision = when {
        seq !in 1..MAX_MOVE_SEQ -> MoveSeqDecision.INVALID
        isRoundDeal && isMoveSeqRestart(seq, lastAppliedSeq) ->
            MoveSeqDecision.RESTART
        lastAppliedSeq <= 0L -> MoveSeqDecision.APPLY
        seq <= lastAppliedSeq -> MoveSeqDecision.DUPLICATE
        seq == lastAppliedSeq + 1L -> MoveSeqDecision.APPLY
        // A round deal supersedes any missed end-of-round moves: it is
        // a full round reset, so a gap before it must not stall it.
        isRoundDeal -> MoveSeqDecision.APPLY
        seq - lastAppliedSeq > 10_000L -> MoveSeqDecision.INVALID
        else -> MoveSeqDecision.GAP
    }

    /**
     * Bounded reorder buffer for gap moves. Payloads are held by seq
     * until the missing seq arrives or a snapshot rebases the floor
     * past them ([dropThrough]); [drainContiguous] releases them in
     * strict seq order. Overflow drops the oldest buffered move — the
     * snapshot that the gap triggered heals the state regardless.
     */
    class MoveGapBuffer(private val capacity: Int = 64) {
        private val buffered = sortedMapOf<Long, String>()

        val size: Int get() = buffered.size

        fun contains(seq: Long): Boolean = buffered.containsKey(seq)

        /** True when stored; false for a duplicate seq already buffered. */
        fun offer(seq: Long, payload: String): Boolean {
            if (seq <= 0L || buffered.containsKey(seq)) return false
            if (buffered.size >= capacity) {
                buffered.remove(buffered.firstKey())
            }
            buffered[seq] = payload
            return true
        }

        /** Removes and returns every buffered move at/below [seq]. */
        fun dropThrough(seq: Long): Int {
            val stale = buffered.keys.filter { it <= seq }
            stale.forEach { buffered.remove(it) }
            return stale.size
        }

        /**
         * Removes and returns the contiguous run starting at
         * [lastAppliedSeq] + 1, in seq order. Stops at the first hole.
         */
        fun drainContiguous(lastAppliedSeq: Long): List<Pair<Long, String>> {
            val out = mutableListOf<Pair<Long, String>>()
            var next = lastAppliedSeq + 1L
            while (true) {
                val payload = buffered.remove(next) ?: break
                out.add(next to payload)
                next += 1L
            }
            return out
        }

        fun clear() = buffered.clear()
    }

    /**
     * Safe proxy bid: the bot's amount only when it legally raises and
     * stays at/below [PROXY_MAX_BID]; otherwise pass (null). The forced
     * dealer 7 is honoured exactly — it only exists with no standing
     * bid, and proxying it as a pass would stall bidding forever.
     */
    fun safeProxyBid(
        botBidAmount: Int?,
        highestBid: Int?,
        mustAutoSeven: Boolean,
    ): Int? {
        if (mustAutoSeven && highestBid == null) return 7
        val amount = botBidAmount ?: return null
        if (amount !in 7..PROXY_MAX_BID) return null
        if (highestBid != null && amount <= highestBid) return null
        return amount
    }

    /** True when a disconnected/AFK seat should be proxy-played now. */
    fun shouldProxySeat(
        isRemoteHuman: Boolean,
        isDisconnected: Boolean,
        disconnectedForMs: Long,
    ): Boolean =
        isRemoteHuman && isDisconnected &&
            disconnectedForMs >= PROXY_DISCONNECT_GRACE_MS

    /**
     * Expected size of the local seat's own hand in a snapshot, or null
     * when the phase carries no fixed size (title/summary/match-over).
     * The bidder's hand is one short while the trump card is hidden and
     * unreturned; wave 2/3 private hands are the full post-deal hand
     * even while the deal animation is still running.
     */
    fun expectedOwnHandSize(
        phaseName: String,
        trickNumber: Int,
        playedThisTrick: Boolean,
        isBidder: Boolean,
        trumpHiddenUnreturned: Boolean,
    ): Int? = when (phaseName) {
        "DEALING_WAVE_1", "BIDDING" -> 5
        "HIDE_TRUMP" -> if (isBidder && trumpHiddenUnreturned) 4 else 5
        "DEALING_WAVE_2", "DEALING_WAVE_3" -> if (isBidder) 12 else 13
        "TRICK_PLAY" -> {
            if (trickNumber !in 1..13) {
                null
            } else {
                13 - (trickNumber - 1) -
                    (if (playedThisTrick) 1 else 0) -
                    (if (isBidder && trumpHiddenUnreturned) 1 else 0)
            }
        }
        else -> null
    }

    /**
     * Snapshot-rebuild invariants for a guest. Returns human-readable
     * problems; empty means the rebuilt table is consistent. A hidden
     * trump must stay masked (no suit, no real card) for guests, the
     * center holds at most one card per seat, and the own hand size
     * must match the phase/trick. [ownHandSize] null skips the hand
     * check (private hand not yet arrived).
     */
    fun snapshotProblems(
        phaseName: String,
        trickNumber: Int,
        centerPlayCount: Int,
        centerSeatCount: Int,
        ownHandSize: Int?,
        playedThisTrick: Boolean,
        isBidder: Boolean,
        trumpRevealed: Boolean,
        trumpSuitKnown: Boolean,
        trumpCardKnown: Boolean,
        trumpHiddenUnreturned: Boolean,
        activeTurnSeatKnown: Boolean,
    ): List<String> {
        val problems = mutableListOf<String>()
        if (centerPlayCount !in 0..4 || centerSeatCount != centerPlayCount) {
            problems.add("center trick inconsistent")
        }
        if (phaseName == "TRICK_PLAY" && trickNumber !in 1..13) {
            problems.add("trick number out of range")
        }
        if (!trumpRevealed && (trumpSuitKnown || trumpCardKnown)) {
            problems.add("hidden trump leaked to guest")
        }
        if (phaseName in setOf("BIDDING", "HIDE_TRUMP", "TRICK_PLAY") &&
            !activeTurnSeatKnown && centerPlayCount < 4
        ) {
            problems.add("no active turn seat")
        }
        val expected = expectedOwnHandSize(
            phaseName = phaseName,
            trickNumber = trickNumber,
            playedThisTrick = playedThisTrick,
            isBidder = isBidder,
            trumpHiddenUnreturned = trumpHiddenUnreturned,
        )
        if (expected != null && ownHandSize != null && ownHandSize != expected) {
            problems.add("own hand size $ownHandSize != expected $expected")
        }
        return problems
    }

    /**
     * Guest stale watchdog: waiting on another seat (or a summary /
     * deal transition) with no host update for [GUEST_STALE_NO_UPDATE_MS],
     * or a turn/summary deadline already passed, means request a
     * snapshot resync instead of freezing. Never fires on the local
     * seat's own turn — no host update is expected while thinking.
     */
    fun isGuestSnapshotStale(
        waitingForHost: Boolean,
        lastHostActivityElapsedMs: Long,
        nowElapsedMs: Long,
        deadlinePassed: Boolean,
    ): Boolean {
        if (!waitingForHost) return false
        if (deadlinePassed) return true
        return lastHostActivityElapsedMs > 0L &&
            nowElapsedMs - lastHostActivityElapsedMs > GUEST_STALE_NO_UPDATE_MS
    }
}
