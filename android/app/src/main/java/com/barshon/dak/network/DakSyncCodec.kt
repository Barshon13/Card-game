package com.barshon.dak.network

import com.barshon.dak.BuildConfig
import com.barshon.dak.engine.ActiveTurnTimer
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.BidEntry
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakRulesAndAi
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.EngineAction
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.LastCompletedTrick
import com.barshon.dak.engine.MatchMode
import com.barshon.dak.engine.RevealStage
import com.barshon.dak.engine.RoundHistoryEntry
import com.barshon.dak.engine.RoundScoreResult
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.SeatReaction
import com.barshon.dak.engine.Suit
import com.barshon.dak.engine.TeamId
import com.barshon.dak.engine.TrickPlay
import com.barshon.dak.engine.TrickResolution
import com.barshon.dak.engine.TrumpState
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zero-dependency JSON wire protocol using Android SDK `org.json`
 * shared by both Firebase Realtime Database (`OnlineRoomManager`)
 * and Offline Nearby Connections (`NearbyBluetoothManager`).
 */
object DakSyncCodec {

    sealed class ClientPacket {
        data class JoinHello(
            val playerId: String,
            val playerName: String,
            val avatarBase64: String? = null,
            val appVersionCode: Int = BuildConfig.VERSION_CODE,
            // Bluetooth seat-reclaim token (host-issued, unicast). The first
            // JoinHello is always token-free (H3): the token is sent only in
            // a second JoinHello after the host's SEAT_RECLAIM_CHALLENGE
            // proves it is the host that issued the token. Never broadcast.
            val reclaimToken: String? = null,
        ) : ClientPacket()
        data class Bid(val seat: SeatId, val amount: Int) : ClientPacket()
        data class Pass(val seat: SeatId) : ClientPacket()
        data class HideTrump(val seat: SeatId, val cardId: String) : ClientPacket()
        data class PlayCard(val seat: SeatId, val cardId: String) : ClientPacket()
        data class ShowTrump(val seat: SeatId) : ClientPacket()
        data class QuickChat(val seat: SeatId, val text: String) : ClientPacket()
        data class RematchVote(val seat: SeatId) : ClientPacket()
        data class MoveSeat(val playerId: String, val fromSeat: SeatId, val toSeat: SeatId) : ClientPacket()
        data class SwapRequest(
            val requestId: String,
            val fromPlayerId: String,
            val fromPlayerName: String,
            val fromSeat: SeatId,
            val toSeat: SeatId,
        ) : ClientPacket()
        data class SwapResponse(
            val requestId: String,
            val fromSeat: SeatId,
            val toSeat: SeatId,
            val accepted: Boolean,
        ) : ClientPacket()

        /**
         * Guest -> host snapshot resync request: the guest detected a
         * move-seq gap, a stale/no-update table, or rejoined and wants
         * the full rebuild (sanitized public checkpoint + its own
         * private hand). Carries only the guest's applied seq floors —
         * never any card/trump information. The host derives the
         * sender's seat from the transport identity, not [seat].
         */
        data class ResyncRequest(
            val seat: SeatId,
            val lastAppliedMoveSeq: Long = 0L,
            val lastAppliedStateSeq: Long = 0L,
        ) : ClientPacket()
    }

    fun encodeClientPacket(
        packet: ClientPacket,
        sentServerTs: Long = 0L,
        clientStateSeq: Long = 0L,
        senderPlayerId: String? = null,
    ): String {
        val obj = JSONObject()
        if (sentServerTs > 0L) {
            obj.put("ts", sentServerTs)
        }
        if (clientStateSeq > 0L) {
            obj.put("seq", clientStateSeq)
        }
        // Guest -> host sender identity, so the host can verify a move packet
        // really comes from the player seated at the claimed seat. Packets
        // without it (older clients) still decode; the host then falls back
        // to the seat-membership checks. JoinHello already sets playerId.
        if (!senderPlayerId.isNullOrBlank()) {
            obj.put("playerId", senderPlayerId)
        }
        when (packet) {
            is ClientPacket.JoinHello -> {
                obj.put("type", "JOIN_HELLO")
                obj.put("playerId", packet.playerId)
                obj.put("playerName", packet.playerName)
                obj.put("username", packet.playerName)
                obj.put("appVersionCode", packet.appVersionCode)
                if (!packet.avatarBase64.isNullOrBlank()) {
                    obj.put("avatarBase64", packet.avatarBase64)
                }
                if (!packet.reclaimToken.isNullOrBlank()) {
                    obj.put("reclaimToken", packet.reclaimToken)
                }
            }
            is ClientPacket.Bid -> {
                obj.put("type", "BID")
                obj.put("seat", packet.seat.name)
                obj.put("amount", packet.amount)
            }
            is ClientPacket.Pass -> {
                obj.put("type", "PASS")
                obj.put("seat", packet.seat.name)
            }
            is ClientPacket.HideTrump -> {
                obj.put("type", "HIDE_TRUMP")
                obj.put("seat", packet.seat.name)
                obj.put("cardId", packet.cardId)
            }
            is ClientPacket.PlayCard -> {
                obj.put("type", "PLAY_CARD")
                obj.put("seat", packet.seat.name)
                obj.put("cardId", packet.cardId)
            }
            is ClientPacket.ShowTrump -> {
                obj.put("type", "SHOW_TRUMP")
                obj.put("seat", packet.seat.name)
            }
            is ClientPacket.QuickChat -> {
                obj.put("type", "QUICK_CHAT")
                obj.put("seat", packet.seat.name)
                obj.put("text", packet.text)
            }
            is ClientPacket.RematchVote -> {
                obj.put("type", "REMATCH_VOTE")
                obj.put("seat", packet.seat.name)
            }
            is ClientPacket.MoveSeat -> {
                obj.put("type", "MOVE_SEAT")
                obj.put("playerId", packet.playerId)
                obj.put("fromSeat", packet.fromSeat.name)
                obj.put("toSeat", packet.toSeat.name)
            }
            is ClientPacket.SwapRequest -> {
                obj.put("type", "SWAP_REQUEST")
                obj.put("requestId", packet.requestId)
                obj.put("fromPlayerId", packet.fromPlayerId)
                obj.put("fromPlayerName", packet.fromPlayerName)
                obj.put("fromSeat", packet.fromSeat.name)
                obj.put("toSeat", packet.toSeat.name)
            }
            is ClientPacket.SwapResponse -> {
                obj.put("type", "SWAP_RESPONSE")
                obj.put("requestId", packet.requestId)
                obj.put("fromSeat", packet.fromSeat.name)
                obj.put("toSeat", packet.toSeat.name)
                obj.put("accepted", packet.accepted)
            }
            is ClientPacket.ResyncRequest -> {
                obj.put("type", "RESYNC_REQUEST")
                obj.put("seat", packet.seat.name)
                obj.put("lastMoveSeq", packet.lastAppliedMoveSeq)
                obj.put("lastStateSeq", packet.lastAppliedStateSeq)
            }
        }
        return obj.toString()
    }

    fun extractClientPacketTs(json: String): Long = runCatching {
        JSONObject(json).optLong("ts", 0L)
    }.getOrDefault(0L)

    fun extractClientPacketPlayerId(json: String): String? = runCatching {
        JSONObject(json).optString("playerId").takeIf { it.isNotBlank() }
    }.getOrNull()

    fun extractHostClockMs(json: String): Long = runCatching {
        val obj = JSONObject(json)
        obj.optLong("hostClockMs", obj.optLong("hostServerTs", 0L))
    }.getOrDefault(0L)

    fun decodeClientPacket(json: String): ClientPacket? = runCatching {
        val obj = JSONObject(json)
        when (obj.optString("type")) {
            "JOIN_HELLO", "JOIN" -> ClientPacket.JoinHello(
                // Decode caps: a peer-supplied name/avatar/id is never
                // trusted at wire size (avatar decompression is capped
                // again at render; here we bound memory + cache keys).
                playerId = obj.optString("playerId").take(128)
                    .ifBlank { "peer_${obj.optString("username", "friend").take(64)}" },
                playerName = obj.optString("playerName").ifBlank { obj.optString("username", "Friend") }
                    .trim().take(OnlineProtocol.MAX_NAME_CHARS).ifBlank { "Friend" },
                avatarBase64 = obj.optString("avatarBase64")
                    .takeIf { it.isNotBlank() && it != "null" && it.length <= OnlineProtocol.MAX_AVATAR_CHARS },
                appVersionCode = obj.optInt("appVersionCode", 0),
                reclaimToken = obj.optString("reclaimToken")
                    .takeIf { it.isNotBlank() && it != "null" && it.length <= 256 },
            )
            "BID" -> ClientPacket.Bid(
                seat = SeatId.valueOf(obj.getString("seat")),
                amount = obj.getInt("amount"),
            )
            "PASS" -> ClientPacket.Pass(seat = SeatId.valueOf(obj.getString("seat")))
            "HIDE_TRUMP" -> ClientPacket.HideTrump(
                seat = SeatId.valueOf(obj.getString("seat")),
                cardId = obj.getString("cardId").take(32),
            )
            "PLAY_CARD" -> ClientPacket.PlayCard(
                seat = SeatId.valueOf(obj.getString("seat")),
                cardId = obj.getString("cardId").take(32),
            )
            "SHOW_TRUMP" -> ClientPacket.ShowTrump(seat = SeatId.valueOf(obj.getString("seat")))
            "QUICK_CHAT" -> ClientPacket.QuickChat(
                seat = SeatId.valueOf(obj.getString("seat")),
                text = obj.getString("text").take(OnlineProtocol.MAX_QUICK_CHAT_CHARS),
            )
            "REMATCH_VOTE" -> ClientPacket.RematchVote(seat = SeatId.valueOf(obj.getString("seat")))
            "MOVE_SEAT" -> ClientPacket.MoveSeat(
                playerId = obj.getString("playerId").take(128),
                fromSeat = SeatId.valueOf(obj.getString("fromSeat")),
                toSeat = SeatId.valueOf(obj.getString("toSeat")),
            )
            "SWAP_REQUEST" -> ClientPacket.SwapRequest(
                requestId = obj.getString("requestId").take(128),
                fromPlayerId = obj.getString("fromPlayerId").take(128),
                fromPlayerName = obj.getString("fromPlayerName").take(OnlineProtocol.MAX_NAME_CHARS),
                fromSeat = SeatId.valueOf(obj.getString("fromSeat")),
                toSeat = SeatId.valueOf(obj.getString("toSeat")),
            )
            "SWAP_RESPONSE" -> ClientPacket.SwapResponse(
                requestId = obj.getString("requestId").take(128),
                fromSeat = SeatId.valueOf(obj.getString("fromSeat")),
                toSeat = SeatId.valueOf(obj.getString("toSeat")),
                accepted = obj.getBoolean("accepted"),
            )
            "RESYNC_REQUEST" -> ClientPacket.ResyncRequest(
                seat = SeatId.valueOf(obj.getString("seat")),
                lastAppliedMoveSeq = obj.optLong("lastMoveSeq", 0L)
                    .coerceIn(0L, OnlineProtocol.MAX_MOVE_SEQ),
                lastAppliedStateSeq = obj.optLong("lastStateSeq", 0L)
                    .coerceIn(0L, OnlineProtocol.MAX_MOVE_SEQ),
            )
            else -> null
        }
    }.getOrNull()

    fun encodeVersionMismatch(hostVersionCode: Int, clientVersionCode: Int, message: String): String =
        JSONObject().apply {
            put("type", "VERSION_MISMATCH")
            put("hostVersionCode", hostVersionCode)
            put("clientVersionCode", clientVersionCode)
            put("message", message)
        }.toString()

    fun decodeVersionMismatch(json: String): String? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "VERSION_MISMATCH") return null
        val hostVer = obj.optInt("hostVersionCode", BuildConfig.VERSION_CODE)
        val clientVer = obj.optInt("clientVersionCode", BuildConfig.VERSION_CODE)
        obj.optString(
            "message",
            "App version mismatch (Host v$hostVer vs Your v$clientVer). Please update DAK on Google Play.",
        )
    }.getOrNull()

    /**
     * Host -> ONE guest endpoint only: the seat-reclaim token plus the
     * issuing host's playerId (H3). The guest binds the token to that
     * hostId and only ever presents it back to a host that challenges
     * with the same hostId. Never broadcast.
     */
    data class SeatTokenPayload(val seat: SeatId, val token: String, val hostId: String)

    fun encodeSeatToken(seat: SeatId, token: String, hostId: String): String =
        JSONObject().apply {
            put("type", "SEAT_TOKEN")
            put("seat", seat.name)
            put("token", token)
            put("hostId", hostId)
        }.toString()

    fun decodeSeatToken(json: String): SeatTokenPayload? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "SEAT_TOKEN") return null
        val token = obj.optString("token").takeIf { it.isNotBlank() && it.length <= 256 } ?: return null
        SeatTokenPayload(
            seat = SeatId.valueOf(obj.getString("seat")),
            token = token,
            hostId = obj.optString("hostId").trim().take(128),
        )
    }.getOrNull()

    /**
     * Host -> ONE guest endpoint only (H3 two-phase reclaim): a token-free
     * JoinHello claimed a seat this host already holds for that playerId,
     * so the host challenges the guest to present its reclaim token. The
     * guest answers (second JoinHello with the token) only when [hostId]
     * matches the hostId bound to its stored token — a spoofed host with
     * the same advertised name never receives the token.
     */
    data class SeatReclaimChallenge(val hostId: String, val seat: SeatId)

    fun encodeSeatReclaimChallenge(hostId: String, seat: SeatId): String =
        JSONObject().apply {
            put("type", "SEAT_RECLAIM_CHALLENGE")
            put("hostId", hostId)
            put("seat", seat.name)
        }.toString()

    fun decodeSeatReclaimChallenge(json: String): SeatReclaimChallenge? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "SEAT_RECLAIM_CHALLENGE") return null
        val hostId = obj.optString("hostId").trim().takeIf { it.isNotBlank() && it.length <= 128 } ?: return null
        SeatReclaimChallenge(
            hostId = hostId,
            seat = SeatId.valueOf(obj.getString("seat")),
        )
    }.getOrNull()

    fun encodeJoinRejected(reason: String): String = JSONObject().apply {
        put("type", "JOIN_REJECTED")
        put("reason", reason)
    }.toString()

    fun decodeJoinRejected(json: String): String? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "JOIN_REJECTED") return null
        obj.optString("reason", "Join rejected by host").take(200).ifBlank { "Join rejected by host" }
    }.getOrNull()

    data class ActionRejectedPayload(
        val seat: SeatId,
        val rejectedSeq: Long,
        val reason: String,
    )

    fun encodeActionRejected(seat: SeatId, rejectedSeq: Long, reason: String): String = JSONObject().apply {
        put("type", "ACTION_REJECTED")
        put("seat", seat.name)
        put("rejectedSeq", rejectedSeq)
        put("reason", reason)
    }.toString()

    fun decodeActionRejected(json: String): ActionRejectedPayload? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "ACTION_REJECTED") return null
        ActionRejectedPayload(
            seat = SeatId.valueOf(obj.getString("seat")),
            rejectedSeq = obj.optLong("rejectedSeq", 0L),
            reason = obj.optString("reason", "Turn updated").take(200),
        )
    }.getOrNull()

    data class LobbySyncPayload(
        val format: com.barshon.dak.engine.PrivateFormat,
        val teamXName: String,
        val teamYName: String,
        val joinedSeats: Map<SeatId, String>,
        val presence: Map<SeatId, Boolean>,
        val assignedSeatsByPlayerId: Map<String, SeatId>,
        val seatAvatars: Map<SeatId, String> = emptyMap(),
        val botSeats: Set<SeatId> = emptySet(),
        val hostSeat: SeatId = SeatId.SOUTH,
        val hostId: String = "",
        val appVersionCode: Int = BuildConfig.VERSION_CODE,
    )

    fun encodeLobbySync(payload: LobbySyncPayload): String {
        val obj = JSONObject()
        obj.put("type", "LOBBY_SYNC")
        obj.put("format", payload.format.name)
        obj.put("teamXName", payload.teamXName)
        obj.put("teamYName", payload.teamYName)
        obj.put("hostSeat", payload.hostSeat.name)
        obj.put("appVersionCode", payload.appVersionCode)
        if (payload.hostId.isNotBlank()) obj.put("hostId", payload.hostId)
        val seatsObj = JSONObject()
        payload.joinedSeats.forEach { (seat, name) -> seatsObj.put(seat.name, name) }
        obj.put("joinedSeats", seatsObj)
        val presenceObj = JSONObject()
        payload.presence.forEach { (seat, online) -> presenceObj.put(seat.name, online) }
        obj.put("presence", presenceObj)
        val assignedObj = JSONObject()
        payload.assignedSeatsByPlayerId.forEach { (pid, seat) -> assignedObj.put(pid, seat.name) }
        obj.put("assignedSeats", assignedObj)
        if (payload.botSeats.isNotEmpty()) {
            val botsArr = JSONArray()
            payload.botSeats.forEach { botsArr.put(it.name) }
            obj.put("botSeats", botsArr)
        }
        if (payload.seatAvatars.isNotEmpty()) {
            val avatarsObj = JSONObject()
            payload.seatAvatars.forEach { (seat, b64) ->
                if (b64.isNotBlank()) avatarsObj.put(seat.name, b64)
            }
            obj.put("seatAvatars", avatarsObj)
        }
        return obj.toString()
    }

    fun decodeLobbySync(json: String): LobbySyncPayload? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "LOBBY_SYNC") return null
        val format = com.barshon.dak.engine.PrivateFormat.valueOf(obj.getString("format"))
        val teamX = obj.optString("teamXName", "Team X").take(32)
        val teamY = obj.optString("teamYName", "Team Y").take(32)
        val hostSeat = obj.optString("hostSeat").takeIf { it.isNotBlank() && it != "null" }
            ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() } ?: SeatId.SOUTH
        val hostId = obj.optString("hostId", "").take(128)
        val appVer = obj.optInt("appVersionCode", 0)
        val joined = mutableMapOf<SeatId, String>()
        obj.optJSONObject("joinedSeats")?.let { sObj ->
            for (seat in SeatId.entries) {
                if (sObj.has(seat.name)) joined[seat] = sObj.getString(seat.name).take(OnlineProtocol.MAX_NAME_CHARS)
            }
        }
        val presence = mutableMapOf<SeatId, Boolean>()
        obj.optJSONObject("presence")?.let { pObj ->
            for (seat in SeatId.entries) {
                if (pObj.has(seat.name)) presence[seat] = pObj.getBoolean(seat.name)
            }
        }
        val assigned = mutableMapOf<String, SeatId>()
        obj.optJSONObject("assignedSeats")?.let { aObj ->
            val keys = aObj.keys()
            while (keys.hasNext() && assigned.size < 8) {
                val pid = keys.next().take(128)
                runCatching { SeatId.valueOf(aObj.getString(pid)) }.getOrNull()?.let { assigned[pid] = it }
            }
        }
        val botSeats = mutableSetOf<SeatId>()
        obj.optJSONArray("botSeats")?.let { bArr ->
            for (i in 0 until bArr.length()) {
                runCatching { SeatId.valueOf(bArr.getString(i)) }.getOrNull()?.let { botSeats.add(it) }
            }
        }
        val avatars = mutableMapOf<SeatId, String>()
        obj.optJSONObject("seatAvatars")?.let { avObj ->
            for (seat in SeatId.entries) {
                avObj.optString(seat.name)
                    .takeIf { it.isNotBlank() && it != "null" && it.length <= OnlineProtocol.MAX_AVATAR_CHARS }?.let {
                    avatars[seat] = it
                }
            }
        }
        LobbySyncPayload(format, teamX, teamY, joined, presence, assigned, avatars, botSeats, hostSeat, hostId, appVer)
    }.getOrNull()

    fun encodeDeckList(cards: List<Card>): String = JSONArray().apply {
        cards.forEach { put(encodeCard(it)) }
    }.toString()

    fun decodeDeckList(json: String): List<Card>? = runCatching {
        if (json.length > 16_384) return null
        val arr = JSONArray(json)
        if (arr.length() > 52) return null
        val list = mutableListOf<Card>()
        for (i in 0 until arr.length()) {
            list.add(decodeCard(arr.getJSONObject(i)))
        }
        list
    }.getOrNull()


    fun encodeMatchDismissed(reason: String): String = JSONObject().apply {
        put("type", "MATCH_DISMISSED")
        put("reason", reason)
    }.toString()

    fun decodeMatchDismissed(json: String): String? = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "MATCH_DISMISSED") return null
        obj.optString("reason", "A player left the match").take(200).ifBlank { "A player left the match" }
    }.getOrNull()

    fun extractStateSeq(json: String): Long = runCatching {
        val obj = JSONObject(json)
        obj.optLong("stateSeq", obj.optLong("stateVersion", 0L))
    }.getOrDefault(0L)

    fun extractMoveSeq(json: String): Long = runCatching {
        JSONObject(json).optLong("moveSeq", 0L)
    }.getOrDefault(0L)

    /** Seat this snapshot checkpoint targets, or null for ordinary/all. */
    fun extractSnapshotSeat(json: String): SeatId? = runCatching {
        JSONObject(json).optString("snapshotSeat")
            .takeIf { it.isNotBlank() && it != "null" }
            ?.let { SeatId.valueOf(it) }
    }.getOrNull()

    /**
     * True when this checkpoint is a snapshot rebuild for [localSeat]:
     * applying it may rebase the guest move-seq floor to its moveSeq
     * and drop gap-buffered moves it already includes.
     */
    fun isSnapshotCheckpointFor(json: String, localSeat: SeatId): Boolean =
        runCatching {
            val obj = JSONObject(json)
            obj.optBoolean("snapshotAll", false) ||
                extractSnapshotSeat(json) == localSeat
        }.getOrDefault(false)

    /** Proxy (host auto-play) seats carried by a checkpoint, if present. */
    fun extractProxySeats(json: String): Set<SeatId>? = runCatching {
        val arr = JSONObject(json).optJSONArray("proxySeats") ?: return null
        val seats = mutableSetOf<SeatId>()
        for (i in 0 until minOf(arr.length(), 4)) {
            runCatching { SeatId.valueOf(arr.getString(i)) }.getOrNull()
                ?.let { seats.add(it) }
        }
        seats
    }.getOrNull()

    /**
     * Ultra-lightweight (<600B during gameplay) sanitized public game state:
     * - NEVER includes `avatarBase64` (exchanged once in Lobby & cached in memory)
     * - NEVER includes 1-second timer ticks (single `turnDeadlineEpochMs` once per turn)
     * - Includes monotonic `stateSeq` to discard out-of-order / stale packets
     * - Uses compact card IDs (`spades-14`) & omits static/empty metadata during active turns
     */
    /** Seat-reaction text marking a host proxy (auto-play) seat. */
    const val PROXY_REACTION_TEXT = "🤖 Auto-playing"

    fun encodeSanitizedPublicState(
        state: DakUiState,
        includeStaticMeta: Boolean = true,
        hostClockMs: Long = 0L,
        moveSeq: Long = 0L,
        proxySeats: Set<SeatId> = emptySet(),
        snapshotSeat: SeatId? = null,
        snapshotAll: Boolean = false,
    ): String {
        val obj = JSONObject()
        obj.put("type", "PUBLIC_STATE")
        obj.put("stateSeq", state.stateSeq)
        if (moveSeq > 0L) obj.put("moveSeq", moveSeq)
        // Snapshot checkpoint (gap heal / reconnect rebuild): only the
        // targeted seat (or every seat when snapshotAll) rebases its
        // move-seq floor to moveSeq; other guests treat this as an
        // ordinary checkpoint so an in-flight PLAY still animates.
        if (snapshotAll) obj.put("snapshotAll", true)
        snapshotSeat?.let { obj.put("snapshotSeat", it.name) }
        // Proxy seats are always written (even empty) so a returning
        // player's proxy marker clears on the next checkpoint. Older
        // guests ignore the unknown field.
        val proxyArr = JSONArray()
        proxySeats.forEach { proxyArr.put(it.name) }
        obj.put("proxySeats", proxyArr)
        obj.put("phase", state.phase.name)
        obj.put("roundNumber", state.roundNumber)
        obj.put("dealerSeat", state.dealerSeat.name)
        obj.put("currentBidderIndex", state.currentBidderIndex)
        state.currentBidderSeat?.let { obj.put("currentBidderSeat", it.name) }
        if (state.turnDeadlineEpochMs > 0L) {
            obj.put("turnDeadlineEpochMs", state.turnDeadlineEpochMs)
            state.turnTimer?.totalSeconds?.takeIf { it != 20 }?.let { obj.put("turnTotalSec", it) }
            if (hostClockMs > 0L) {
                obj.put("hostClockMs", hostClockMs)
            }
        } else if (hostClockMs > 0L && includeStaticMeta) {
            obj.put("hostClockMs", hostClockMs)
        }
        if (state.roundSummaryDeadlineMs > 0L) {
            obj.put("roundSummaryDeadlineMs", state.roundSummaryDeadlineMs)
        }
        if (state.isTrickResolving) {
            obj.put("isTrickResolving", true)
        }
        state.highestBid?.let { obj.put("highestBid", it) }
        state.highestBidder?.let { obj.put("highestBidder", it.name) }
        state.activeTurnSeat?.let { obj.put("activeTurnSeat", it.name) }
        if (state.trickNumber > 0) {
            obj.put("trickNumber", state.trickNumber)
        }
        state.leadSuit?.let { obj.put("leadSuit", it.name) }
        obj.put("matchTargetScore", state.matchTargetScore.coerceIn(15, 500))
        state.matchWinnerTeam?.let { obj.put("matchWinnerTeam", it.name) }

        if (state.rematchRequestedBySeats.isNotEmpty()) {
            val rematchArr = JSONArray()
            state.rematchRequestedBySeats.forEach { rematchArr.put(it.name) }
            obj.put("rematchVotes", rematchArr)
        }

        if (includeStaticMeta && state.remoteHumanSeats.isNotEmpty()) {
            val remoteHumansArr = JSONArray()
            state.remoteHumanSeats.forEach { remoteHumansArr.put(it.name) }
            obj.put("remoteHumanSeats", remoteHumansArr)
        }

        if (state.peerDisconnectDeadlinesMs.isNotEmpty()) {
            val deadlinesObj = JSONObject()
            state.peerDisconnectDeadlinesMs.forEach { (seat, deadline) -> deadlinesObj.put(seat.name, deadline) }
            obj.put("peerDisconnectDeadlinesMs", deadlinesObj)
        }

        if (includeStaticMeta) {
            val namesObj = JSONObject()
            state.playerNames.forEach { (seat, name) -> namesObj.put(seat.name, name) }
            obj.put("playerNames", namesObj)

            val teamsObj = JSONObject()
            state.teamNames.forEach { (team, name) -> teamsObj.put(team.name, name) }
            obj.put("teamNames", teamsObj)
        }

        val countsObj = JSONObject()
        state.hands.forEach { (seat, cards) -> countsObj.put(seat.name, cards.size) }
        obj.put("handCounts", countsObj)

        if (state.phase == GamePhase.BIDDING || state.phase == GamePhase.HIDE_TRUMP || includeStaticMeta) {
            if (state.bids.isNotEmpty()) {
                val bidsObj = JSONObject()
                state.bids.forEach { (seat, entry) ->
                    bidsObj.put(
                        seat.name,
                        JSONObject().apply {
                            put("action", entry.action.name)
                            if (entry.amount != null) put("amount", entry.amount)
                            if (entry.isAutoSeven) put("isAutoSeven", true)
                        },
                    )
                }
                obj.put("bids", bidsObj)
            }
        }

        if (state.trump.hiddenCard != null || state.trump.isRevealed || state.trump.revealStage != RevealStage.NONE) {
            val trumpObj = JSONObject().apply {
                put("isRevealed", state.trump.isRevealed)
                state.trump.hiddenBy?.let { put("hiddenBy", it.name) }
                state.trump.revealedBy?.let { put("revealedBy", it.name) }
                state.trump.revealedOnTrick?.let { put("revealedOnTrick", it) }
                state.trump.mustPlayRevealerSeat?.let { put("mustPlayRevealerSeat", it.name) }
                put("revealStage", state.trump.revealStage.name)
                if (state.trump.cardInCenterSlot) put("cardInCenterSlot", true)
                if (state.trump.hiddenCard != null) put("hasHiddenCard", true)
                // Strict sanitization: expose suit & exact card ONLY once revealed
                if (state.trump.isRevealed) {
                    // A migrated host may only hold the masked placeholder;
                    // never broadcast it as the real trump card/suit.
                    val realHidden = state.trump.hiddenCard?.takeIf { it.id != "hidden-masked" }
                    (state.trump.suit ?: realHidden?.suit)?.let { put("suit", it.name) }
                    realHidden?.let { put("revealedCard", encodeCompactCard(it)) }
                }
            }
            obj.put("trump", trumpObj)
        }

        if (state.currentTrickPlays.isNotEmpty()) {
            val playsArr = JSONArray()
            state.currentTrickPlays.forEach { play ->
                playsArr.put(
                    JSONObject().apply {
                        put("s", play.seat.name)
                        put("c", encodeCompactCard(play.card))
                    },
                )
            }
            obj.put("plays", playsArr)
        } else if (state.centerTrickCards.isNotEmpty()) {
            val playsArr = JSONArray()
            state.centerTrickCards.entries.sortedBy { it.key }.forEach { (idx, card) ->
                playsArr.put(
                    JSONObject().apply {
                        put("s", SeatId.fromIndex(idx).name)
                        put("c", encodeCompactCard(card))
                    },
                )
            }
            obj.put("plays", playsArr)
        }

        state.trickResolution?.let { res ->
            obj.put(
                "trickResolution",
                JSONObject().apply {
                    put("winnerSeat", res.winnerSeat.name)
                    put("winningTeam", res.winningTeam.name)
                    put("winningCardId", res.winningCardId)
                    if (res.sweeping) put("sweeping", true)
                },
            )
        }

        val tricksWonObj = JSONObject().apply {
            put("X", state.roundTricksWon[TeamId.X] ?: 0)
            put("Y", state.roundTricksWon[TeamId.Y] ?: 0)
        }
        obj.put("roundTricksWon", tricksWonObj)

        val pointsObj = JSONObject().apply {
            put("X", state.cumulativePoints[TeamId.X] ?: 0)
            put("Y", state.cumulativePoints[TeamId.Y] ?: 0)
        }
        obj.put("cumulativePoints", pointsObj)

        if (includeStaticMeta || state.phase == GamePhase.ROUND_SUMMARY || state.phase == GamePhase.MATCH_OVER) {
            if (state.roundHistory.isNotEmpty()) {
                val historyArr = JSONArray()
                state.roundHistory.takeLast(100).forEach { h ->
                    historyArr.put(
                        JSONObject().apply {
                            put("roundNumber", h.roundNumber)
                            put("bid", h.bid)
                            put("callingTeam", h.callingTeam.name)
                            h.trumpSuit?.let { put("trumpSuit", it.name) }
                            put("deltaX", h.deltaX)
                            put("deltaY", h.deltaY)
                        },
                    )
                }
                obj.put("roundHistory", historyArr)
            }
        }

        // Send lastCompletedTrick only right after a trick completes or on summary/static sync
        val shouldIncludeLastTrick = state.lastCompletedTrick != null &&
            (includeStaticMeta || state.phase == GamePhase.ROUND_SUMMARY ||
                (state.currentTrickPlays.isEmpty() && state.centerTrickCards.isEmpty() && state.trickResolution == null))
        if (shouldIncludeLastTrick) {
            state.lastCompletedTrick?.let { lt ->
                obj.put(
                    "lastCompletedTrick",
                    JSONObject().apply {
                        put("trickNumber", lt.trickNumber)
                        put("winnerSeat", lt.winnerSeat.name)
                        put("winningTeam", lt.winningTeam.name)
                        val arr = JSONArray()
                        lt.plays.forEach { p ->
                            arr.put(JSONObject().apply {
                                put("s", p.seat.name)
                                put("c", encodeCompactCard(p.card))
                            })
                        }
                        put("plays", arr)
                    },
                )
            }
        }

        return obj.toString()
    }

    /**
     * Private hand for ONE seat. [handVersion] is the host's monotonic
     * state sequence at send time (M12): without it a stale hand
     * replayed on reconnect (same round, card already played) resurrected
     * that card in the guest's hand. Guests drop any version at/below
     * the last applied one; version 0 (legacy host) falls back to the
     * round check alone.
     */
    fun encodePrivateHand(
        seat: SeatId,
        cards: List<Card>,
        round: Int = 0,
        handVersion: Long = 0L,
    ): String {
        val obj = JSONObject()
        obj.put("type", "PRIVATE_HAND")
        obj.put("seat", seat.name)
        if (round > 0) obj.put("r", round)
        if (handVersion > 0L) obj.put("hv", handVersion)
        val arr = JSONArray()
        cards.take(13).forEach { arr.put(encodeCompactCard(it)) }
        obj.put("cards", arr)
        return obj.toString()
    }

    fun decodePrivateHand(json: String): Pair<SeatId, List<Card>>? = runCatching {
        if (json.length > OnlineProtocol.MAX_PACKET_BYTES) return null
        val obj = JSONObject(json)
        if (obj.optString("type") != "PRIVATE_HAND") return null
        val seat = SeatId.valueOf(obj.getString("seat"))
        val arr = obj.getJSONArray("cards")
        // A real hand is at most 13 cards; anything larger is corrupt
        // or hostile and must not replace the guest's hand.
        if (arr.length() > 13) return null
        val cards = mutableListOf<Card>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            decodeCardAny(arr.get(i))?.let { card ->
                if (seenIds.add(card.id)) cards.add(card)
            }
        }
        seat to cards
    }.getOrNull()

    fun extractPrivateHandRound(json: String): Int = runCatching {
        JSONObject(json).optInt("r", 0)
    }.getOrDefault(0)

    /** Monotonic hand version (M12); 0 for legacy unversioned hands. */
    fun extractPrivateHandVersion(json: String): Long = runCatching {
        JSONObject(json).optLong("hv", 0L).coerceAtLeast(0L)
    }.getOrDefault(0L)

    /**
     * Host escrow snapshot (online only, P0-1): the full authoritative
     * state — every hand, the undealt deck and the hidden trump card —
     * written by the host to `rooms/{code}/escrow`. Database rules let
     * only the current host read it (H1): migration transacts `hostId`
     * first, then the new host fetches it, so the seed is never broadcast
     * and no guest ever reads another seat's hand. The snapshot body
     * reuses the offline-save codec
     * (with its validation/repair on decode); the wrapper carries the
     * move/state sequence counters so a promoted host resumes the exact
     * stream position.
     */
    /**
     * Bookkeeping that lives outside [DakUiState] but must survive a
     * kill/resume exactly: the public play history (card memory / solver),
     * Show-Trump void deductions, the Daily Clean-Trump flag, and which
     * round/match stats have already been recorded (so a repaired
     * trick-13 summary records stats exactly once).
     */
    data class OfflineSaveExtras(
        val playedHistory: List<TrickPlay> = emptyList(),
        val showTrumpVoids: List<Pair<SeatId, Suit>> = emptyList(),
        val lostTrumpTrick: Boolean = false,
        val statsRecordedRound: Int = 0,
        val matchStatsRecorded: Boolean = false,
        /** False for legacy saves written before the history was persisted. */
        val hasPlayedHistory: Boolean = false,
    )

    data class DecodedOfflineSave(
        val state: DakUiState,
        val deckQueue: List<Card>,
        val extras: OfflineSaveExtras,
    )

    data class HostEscrow(
        val state: DakUiState,
        val deckQueue: List<Card>,
        val moveSeq: Long,
        val stateSeq: Long,
        val extras: OfflineSaveExtras = OfflineSaveExtras(),
    )

    fun encodeHostEscrow(
        state: DakUiState,
        deckQueue: List<Card>,
        moveSeq: Long,
        stateSeq: Long,
        extras: OfflineSaveExtras = OfflineSaveExtras(),
    ): String = JSONObject().apply {
        put("v", 1)
        put("moveSeq", moveSeq)
        put("stateSeq", stateSeq)
        put("snapshot", JSONObject(encodeFullOfflineMatch(state, deckQueue, extras)))
    }.toString()

    fun decodeHostEscrow(json: String, baseState: DakUiState): HostEscrow? = runCatching {
        val obj = JSONObject(json)
        if (obj.optInt("v", 0) != 1) return null
        val snapshot = obj.optJSONObject("snapshot") ?: return null
        val decoded = decodeFullOfflineMatch(snapshot.toString(), baseState) ?: return null
        HostEscrow(
            state = decoded.state,
            deckQueue = decoded.deckQueue,
            moveSeq = obj.optLong("moveSeq", 0L),
            stateSeq = obj.optLong("stateSeq", 0L),
            extras = decoded.extras,
        )
    }.getOrNull()

    /**
     * Merges sanitized Host public state into a Client's UI state (preserving the Client's own private hand and cached avatars).
     */
    fun applySanitizedPublicState(
        current: DakUiState,
        json: String,
        localSeat: SeatId,
        clockOffsetMs: Long = 0L,
    ): DakUiState = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "PUBLIC_STATE") return current

        if (json.length > 32_768) return current
        val incomingSeq = obj.optLong("stateSeq", obj.optLong("stateVersion", current.stateSeq))
        val phase = GamePhase.valueOf(obj.getString("phase"))
        // M13: round identity gates every preserve-local fallback below.
        // A checkpoint for a different round must never inherit the
        // previous round's trump card/suit or opponent hands.
        val incomingRound = obj.optInt("roundNumber", current.roundNumber)
        val sameRound = incomingRound == current.roundNumber
        val dealerSeat = SeatId.valueOf(obj.getString("dealerSeat"))
        val namesObj = obj.optJSONObject("playerNames")
        val names = if (namesObj != null) {
            SeatId.entries.associateWith { seat ->
                namesObj.optString(seat.name, current.playerNames[seat] ?: seat.name).take(OnlineProtocol.MAX_NAME_CHARS)
            }
        } else {
            current.playerNames
        }
        val teamsObj = obj.optJSONObject("teamNames")
        val teams = if (teamsObj != null) {
            mapOf(
                TeamId.X to teamsObj.optString("X", current.teamNames[TeamId.X] ?: "Team X").take(32),
                TeamId.Y to teamsObj.optString("Y", current.teamNames[TeamId.Y] ?: "Team Y").take(32),
            )
        } else {
            current.teamNames
        }

        // Reconstruct deterministic counter-clockwise right-hand bidding order from dealerSeat
        val orderArr = obj.optJSONArray("biddingOrder")
        val parsedOrder = if (orderArr != null && orderArr.length() == 4) {
            (0 until orderArr.length()).mapNotNull {
                runCatching { SeatId.valueOf(orderArr.getString(it)) }.getOrNull()
            }
        } else {
            emptyList()
        }
        // Duplicate/invalid seats are rejected: fall back to the
        // deterministic order for this dealer.
        val order = if (parsedOrder.size == 4 && parsedOrder.toSet().size == 4) {
            parsedOrder
        } else {
            com.barshon.dak.engine.DakRulesAndAi.getOrderStartingRightOf(dealerSeat)
        }

        val currentBidderIndex = obj.optInt("currentBidderIndex", 0)
        val parsedBidderSeat = obj.optString("currentBidderSeat")
            .takeIf { it.isNotEmpty() && it != "null" }
            ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
            ?: if (phase == GamePhase.BIDDING) order.getOrNull(currentBidderIndex) else null

        val bidsObj = obj.optJSONObject("bids")
        val bidsMap = when {
            bidsObj != null -> mutableMapOf<SeatId, BidEntry>().apply {
                for (seat in SeatId.entries) {
                    bidsObj.optJSONObject(seat.name)?.let { e ->
                        put(
                            seat,
                            BidEntry(
                                seat = seat,
                                action = BidActionType.valueOf(e.getString("action")),
                                amount = if (!e.has("amount") || e.isNull("amount")) {
                                    null
                                } else {
                                    e.getInt("amount").takeIf { it in 7..13 }
                                },
                                isAutoSeven = e.optBoolean("isAutoSeven", false),
                            ),
                        )
                    }
                }
            }
            phase == GamePhase.DEALING_WAVE_1 || !sameRound -> emptyMap()
            else -> current.bids
        }

        val trumpObj = obj.optJSONObject("trump")
        val isRevealed = trumpObj?.optBoolean("isRevealed", false) ?: false
        val incomingHiddenBy = trumpObj?.optString("hiddenBy")
            ?.takeIf { it.isNotEmpty() && it != "null" }
            ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
        val incomingSuit = if (isRevealed) {
            trumpObj?.optString("suit")?.takeIf { it.isNotEmpty() && it != "null" }
                ?.let { runCatching { Suit.valueOf(it) }.getOrNull() }
        } else {
            // Suit is public only after reveal; a pre-reveal suit field
            // is stale/crafted and must not leak into legal-card logic.
            null
        }
        val revealedCard = if (isRevealed && trumpObj?.has("revealedCard") == true) {
            decodeCardAny(trumpObj.get("revealedCard"))
        } else {
            null
        }
        val hasHiddenCard = trumpObj?.optBoolean("hasHiddenCard", false) ?: false
        val realRevealedCard = revealedCard?.takeIf { it.id != "hidden-masked" }
        // M13: preserve a locally known real trump card ONLY when it is
        // provably the same trump — same round, same hiddenBy seat, same
        // reveal state (and same suit when revealed). Checkpoint-first /
        // rejoin / new-round races previously carried the previous
        // round's revealed trump into the new round, corrupting
        // legal-card filtering. The bidder's own hidden card still
        // survives: same round + hiddenBy == local seat matches.
        val preservedTrumpCard = current.trump.hiddenCard
            ?.takeIf { it.id != "hidden-masked" }
            ?.takeIf {
                sameRound &&
                    incomingHiddenBy != null &&
                    incomingHiddenBy == current.trump.hiddenBy &&
                    isRevealed == current.trump.isRevealed &&
                    (!isRevealed || incomingSuit == null || incomingSuit == it.suit)
            }
        val placeholderHidden = when {
            realRevealedCard != null -> realRevealedCard
            // Revealed but card not in this checkpoint: keep the same
            // trump if already known, else stay masked face-down until
            // the authoritative card arrives — never show a wrong trump.
            isRevealed -> preservedTrumpCard
                ?: Card(id = "hidden-masked", suit = Suit.SPADES, rank = 2)
            hasHiddenCard -> preservedTrumpCard
                ?: Card(id = "hidden-masked", suit = Suit.SPADES, rank = 2)
            else -> null
        }

        val parsedTrickNumber = obj.optInt("trickNumber", 0)
        val trumpState = TrumpState(
            hiddenCard = placeholderHidden,
            hiddenBy = incomingHiddenBy,
            isRevealed = isRevealed,
            revealedBy = trumpObj?.optString("revealedBy")?.takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            revealedOnTrick = if (trumpObj != null && trumpObj.has("revealedOnTrick") && !trumpObj.isNull("revealedOnTrick")) {
                trumpObj.optInt("revealedOnTrick")
            } else {
                null
            },
            currentTrickNumber = parsedTrickNumber.coerceAtLeast(1),
            mustPlayRevealerSeat = trumpObj?.optString("mustPlayRevealerSeat")?.takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            revealStage = trumpObj?.optString("revealStage")?.let { runCatching { RevealStage.valueOf(it) }.getOrNull() }
                ?: RevealStage.NONE,
            isAnimatingReveal = false,
            cardInCenterSlot = trumpObj?.optBoolean("cardInCenterSlot", false) ?: false,
            suit = incomingSuit ?: preservedTrumpCard?.takeIf { isRevealed }?.suit,
        )

        val centerMap = mutableMapOf<Int, Card>()
        obj.optJSONObject("centerTrickCards")?.let { cObj ->
            val keys = cObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val idx = key.toIntOrNull() ?: continue
                if (idx in 0..3) {
                    decodeCardAny(cObj.get(key))?.let { centerMap[idx] = it }
                }
            }
        }

        val plays = mutableListOf<TrickPlay>()
        val seenPlaySeats = mutableSetOf<Int>()
        val playsArr = obj.optJSONArray("plays") ?: obj.optJSONArray("currentTrickPlays")
        playsArr?.let { arr ->
            for (i in 0 until minOf(arr.length(), 4)) {
                val item = arr.getJSONObject(i)
                val seatStr = item.optString("s").ifBlank { item.getString("seat") }
                val seat = SeatId.valueOf(seatStr)
                val rawCard = if (item.has("c")) item.get("c") else item.get("card")
                val card = decodeCardAny(rawCard) ?: continue
                if (seenPlaySeats.add(seat.seatIndex)) {
                    plays.add(TrickPlay(seat, card))
                    centerMap[seat.seatIndex] = card
                }
            }
        }
        if (plays.isEmpty() && centerMap.isNotEmpty()) {
            centerMap.entries.sortedBy { it.key }.forEach { (idx, card) ->
                plays.add(TrickPlay(SeatId.fromIndex(idx), card))
            }
        }

        val trickRes = obj.optJSONObject("trickResolution")?.let { r ->
            TrickResolution(
                winnerSeat = SeatId.valueOf(r.getString("winnerSeat")),
                winningTeam = TeamId.valueOf(r.getString("winningTeam")),
                winningCardId = r.getString("winningCardId"),
                sweeping = r.optBoolean("sweeping", false),
            )
        }

        val historyArr = obj.optJSONArray("roundHistory")
        val history = if (historyArr != null) {
            mutableListOf<RoundHistoryEntry>().apply {
                for (i in maxOf(0, historyArr.length() - 100) until historyArr.length()) {
                    val h = historyArr.getJSONObject(i)
                    add(
                        RoundHistoryEntry(
                            roundNumber = h.getInt("roundNumber"),
                            bid = h.getInt("bid"),
                            callingTeam = TeamId.valueOf(h.getString("callingTeam")),
                            trumpSuit = h.optString("trumpSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
                            deltaX = h.getInt("deltaX"),
                            deltaY = h.getInt("deltaY"),
                        ),
                    )
                }
            }
        } else {
            current.roundHistory
        }

        val lastTrick = obj.optJSONObject("lastCompletedTrick")?.let { lt ->
            val ltPlays = mutableListOf<TrickPlay>()
            val arr = lt.getJSONArray("plays")
            for (i in 0 until minOf(arr.length(), 4)) {
                val p = arr.getJSONObject(i)
                val seatStr = p.optString("s").ifBlank { p.getString("seat") }
                val rawCard = if (p.has("c")) p.get("c") else p.get("card")
                val card = decodeCardAny(rawCard) ?: continue
                ltPlays.add(TrickPlay(SeatId.valueOf(seatStr), card))
            }
            LastCompletedTrick(
                trickNumber = lt.getInt("trickNumber"),
                plays = ltPlays,
                winnerSeat = SeatId.valueOf(lt.getString("winnerSeat")),
                winningTeam = TeamId.valueOf(lt.getString("winningTeam")),
            )
        } ?: if (phase == GamePhase.DEALING_WAVE_1 || !sameRound) null else current.lastCompletedTrick

        val activeTurnSeat = obj.optString("activeTurnSeat")
            .takeIf { it.isNotEmpty() && it != "null" }
            ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
        val roundNumber = incomingRound
        val trickNumber = obj.optInt("trickNumber", 0)
        val isTrickResolving = obj.optBoolean("isTrickResolving", trickRes != null)
        val rawDeadline = obj.optLong("turnDeadlineEpochMs", 0L)
        val adjustedDeadline = if (rawDeadline > 0L) rawDeadline - clockOffsetMs else 0L
        val turnTotalSec = obj.optInt("turnTotalSec", 20).coerceIn(1, 20)

        val timer = obj.optJSONObject("turnTimer")?.let { t ->
            ActiveTurnTimer(
                seat = SeatId.valueOf(t.getString("seat")),
                totalSeconds = t.optInt("totalSeconds", 20),
                turnKey = t.getString("turnKey"),
                turnStartTimestamp = t.optLong("turnStartTimestamp", 0L),
                turnDeadlineEpochMs = t.optLong("turnDeadlineEpochMs", adjustedDeadline),
            )
        } ?: if (activeTurnSeat != null &&
            adjustedDeadline > 0L &&
            phase in setOf(GamePhase.BIDDING, GamePhase.HIDE_TRUMP, GamePhase.TRICK_PLAY) &&
            !isTrickResolving &&
            trickRes == null
        ) {
            ActiveTurnTimer(
                seat = activeTurnSeat,
                totalSeconds = turnTotalSec,
                turnKey = "${phase.name}-$roundNumber-$trickNumber-$currentBidderIndex-${plays.size}-${activeTurnSeat.name}-${trumpState.isRevealed}-$rawDeadline",
                turnStartTimestamp = (adjustedDeadline - turnTotalSec * 1000L).coerceAtLeast(0L),
                turnDeadlineEpochMs = adjustedDeadline,
            )
        } else {
            null
        }

        val tricksObj = obj.optJSONObject("roundTricksWon")
        val ptsObj = obj.optJSONObject("cumulativePoints")
        val winnerTeam = obj.optString("matchWinnerTeam")
            .takeIf { it.isNotEmpty() && it != "null" }
            ?.let { runCatching { TeamId.valueOf(it) }.getOrNull() }
        val rematchVotes = mutableSetOf<SeatId>().apply {
            obj.optJSONArray("rematchVotes")?.let { arr ->
                for (i in 0 until minOf(arr.length(), 4)) {
                    runCatching { SeatId.valueOf(arr.getString(i)) }.getOrNull()?.let { add(it) }
                }
            }
        }
        val remoteHumans = obj.optJSONArray("remoteHumanSeats")?.let { arr ->
            mutableSetOf<SeatId>().apply {
                for (i in 0 until minOf(arr.length(), 4)) {
                    runCatching { SeatId.valueOf(arr.getString(i)) }.getOrNull()?.let { add(it) }
                }
            }
        } ?: current.remoteHumanSeats

        val deadlinesMap = mutableMapOf<SeatId, Long>()
        obj.optJSONObject("peerDisconnectDeadlinesMs")?.let { dObj ->
            for (seat in SeatId.entries) {
                if (dObj.has(seat.name)) {
                    val dl = dObj.optLong(seat.name, 0L)
                    if (dl > 0L) deadlinesMap[seat] = dl
                }
            }
        }

        // Proxy marker via the existing seatReactions field (DakUiState
        // has no proxy field): proxy seats show the auto-play pill,
        // cleared when the seat leaves the proxy list. A live quick-chat
        // reaction is never overwritten by the marker.
        val proxySeats = extractProxySeats(json)
        val nextReactions = if (proxySeats == null) {
            current.seatReactions
        } else {
            val kept = current.seatReactions.filter { (seat, reaction) ->
                reaction.text != PROXY_REACTION_TEXT || seat in proxySeats
            }.toMutableMap()
            proxySeats.forEach { seat ->
                if (kept[seat] == null) {
                    kept[seat] = SeatReaction(
                        id = -1_000L - seat.seatIndex,
                        text = PROXY_REACTION_TEXT,
                    )
                }
            }
            kept.toMap()
        }

        current.copy(
            stateSeq = incomingSeq,
            turnStartTimestamp = timer?.turnStartTimestamp ?: 0L,
            turnDeadlineEpochMs = adjustedDeadline,
            pendingActionSeq = 0L,
            // Host checkpoint is authoritative: a stale local (offline)
            // pause must not block every card tap online.
            isPaused = false,
            roundSummaryDeadlineMs = obj.optLong("roundSummaryDeadlineMs", 0L),
            isWaitingForHostAck = false,
            isTrickResolving = isTrickResolving,
            phase = phase,
            roundNumber = roundNumber,
            dealerSeat = dealerSeat,
            playerNames = names,
            teamNames = teams,
            seatAvatarBase64 = current.seatAvatarBase64,
            biddingOrder = order,
            currentBidderIndex = currentBidderIndex,
            currentBidderSeat = parsedBidderSeat,
            bids = bidsMap,
            highestBid = if (!obj.has("highestBid") || obj.isNull("highestBid")) null else obj.optInt("highestBid").coerceIn(0, 10),
            highestBidder = obj.optString("highestBidder").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            activeTurnSeat = activeTurnSeat,
            trickNumber = trickNumber,
            leadSuit = obj.optString("leadSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
            trump = trumpState,
            centerTrickCards = centerMap,
            currentTrickPlays = plays,
            trickResolution = trickRes,
            roundTricksWon = mapOf(
                TeamId.X to (tricksObj?.optInt("X", 0) ?: 0).coerceIn(0, 13),
                TeamId.Y to (tricksObj?.optInt("Y", 0) ?: 0).coerceIn(0, 13),
            ),
            cumulativePoints = mapOf(
                TeamId.X to (ptsObj?.optInt("X", 0) ?: 0).coerceIn(-1000, 1000),
                TeamId.Y to (ptsObj?.optInt("Y", 0) ?: 0).coerceIn(-1000, 1000),
            ),
            roundHistory = history,
            matchTargetScore = obj.optInt("matchTargetScore", current.matchTargetScore)
                .let { if (it > 0) it.coerceIn(15, 500) else current.matchTargetScore.coerceIn(15, 500) },
            matchWinnerTeam = winnerTeam,
            rematchRequestedBySeats = rematchVotes,
            remoteHumanSeats = remoteHumans,
            peerDisconnectDeadlinesMs = deadlinesMap,
            seatReactions = nextReactions,
            lastCompletedTrick = lastTrick,
            turnTimer = timer,
            hands = SeatId.entries.associateWith { seat ->
                // M13: a guest only ever knows its OWN hand. Other seats
                // are cleared, never inherited — inheriting them carried
                // stale opponent hands (demoted host, previous round,
                // offline state) into this round's pure sync/migration.
                // The local hand survives a same-round checkpoint; on a
                // new round it survives only at a size the new round can
                // already have dealt (private hand may land first),
                // otherwise it is last round's leftovers and is cleared
                // until the versioned private hand arrives.
                if (seat != localSeat) {
                    emptyList()
                } else {
                    val localHand = current.hands[localSeat].orEmpty()
                    val plausibleNewRoundSize = when (phase) {
                        GamePhase.DEALING_WAVE_1, GamePhase.BIDDING -> localHand.size == 5
                        GamePhase.HIDE_TRUMP -> localHand.size in 4..5
                        GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3,
                        GamePhase.TRICK_PLAY -> localHand.size in 9..13
                        else -> false
                    }
                    if (sameRound || plausibleNewRoundSize) localHand else emptyList()
                }
            },
        )
    }.getOrDefault(current)

    /**
     * Full Offline Match Local Save Serializer (hands, deckQueue, scores, trump, center trick, bids, history).
     */
    fun encodeFullOfflineMatch(
        state: DakUiState,
        deckQueue: List<Card>,
        extras: OfflineSaveExtras = OfflineSaveExtras(),
    ): String {
        val obj = JSONObject()
        obj.put("phase", state.phase.name)
        obj.put("roundNumber", state.roundNumber)
        obj.put("dealerSeat", state.dealerSeat.name)
        obj.put("matchTargetScore", state.matchTargetScore)
        obj.put("currentBidderIndex", state.currentBidderIndex)
        obj.put("highestBid", state.highestBid ?: JSONObject.NULL)
        obj.put("highestBidder", state.highestBidder?.name ?: JSONObject.NULL)
        obj.put("activeTurnSeat", state.activeTurnSeat?.name ?: JSONObject.NULL)
        obj.put("trickNumber", state.trickNumber)
        obj.put("leadSuit", state.leadSuit?.name ?: JSONObject.NULL)
        // Transient animation state (P0-6): persisted for explicitness, but
        // decode never trusts it blindly — repairOfflineResume() completes
        // any pending transition deterministically from the card layout, so
        // saves written by older versions (without these fields) heal too.
        obj.put("isTrickResolving", state.isTrickResolving)
        state.trickResolution?.let { res ->
            obj.put(
                "trickResolution",
                JSONObject().apply {
                    put("winnerSeat", res.winnerSeat.name)
                    put("winningTeam", res.winningTeam.name)
                    put("winningCardId", res.winningCardId)
                    put("sweeping", res.sweeping)
                },
            )
        }

        val namesObj = JSONObject()
        state.playerNames.forEach { (seat, name) -> namesObj.put(seat.name, name) }
        obj.put("playerNames", namesObj)

        val teamsObj = JSONObject()
        state.teamNames.forEach { (team, name) -> teamsObj.put(team.name, name) }
        obj.put("teamNames", teamsObj)

        val handsObj = JSONObject()
        state.hands.forEach { (seat, cards) ->
            val arr = JSONArray()
            cards.forEach { arr.put(encodeCard(it)) }
            handsObj.put(seat.name, arr)
        }
        obj.put("hands", handsObj)

        val deckArr = JSONArray()
        deckQueue.forEach { deckArr.put(encodeCard(it)) }
        obj.put("deckQueue", deckArr)

        val orderArr = JSONArray()
        state.biddingOrder.forEach { orderArr.put(it.name) }
        obj.put("biddingOrder", orderArr)

        val bidsObj = JSONObject()
        state.bids.forEach { (seat, entry) ->
            bidsObj.put(
                seat.name,
                JSONObject().apply {
                    put("action", entry.action.name)
                    put("amount", entry.amount ?: JSONObject.NULL)
                    put("isAutoSeven", entry.isAutoSeven)
                },
            )
        }
        obj.put("bids", bidsObj)

        val trumpObj = JSONObject().apply {
            put("hiddenCard", state.trump.hiddenCard?.let(::encodeCard) ?: JSONObject.NULL)
            put("hiddenBy", state.trump.hiddenBy?.name ?: JSONObject.NULL)
            put("isRevealed", state.trump.isRevealed)
            put("revealedBy", state.trump.revealedBy?.name ?: JSONObject.NULL)
            put("revealedOnTrick", state.trump.revealedOnTrick ?: JSONObject.NULL)
            put("currentTrickNumber", state.trump.currentTrickNumber)
            put("mustPlayRevealerSeat", state.trump.mustPlayRevealerSeat?.name ?: JSONObject.NULL)
            put("revealStage", state.trump.revealStage.name)
            put("isAnimatingReveal", state.trump.isAnimatingReveal)
            put("cardInCenterSlot", state.trump.cardInCenterSlot)
            put("suit", state.trump.suit?.name ?: JSONObject.NULL)
        }
        obj.put("trump", trumpObj)

        val centerObj = JSONObject()
        state.centerTrickCards.forEach { (seatIdx, card) ->
            centerObj.put(seatIdx.toString(), encodeCard(card))
        }
        obj.put("centerTrickCards", centerObj)

        val playsArr = JSONArray()
        state.currentTrickPlays.forEach { play ->
            playsArr.put(JSONObject().apply {
                put("seat", play.seat.name)
                put("card", encodeCard(play.card))
            })
        }
        obj.put("currentTrickPlays", playsArr)

        state.lastCompletedTrick?.let { lt ->
            obj.put(
                "lastCompletedTrick",
                JSONObject().apply {
                    put("trickNumber", lt.trickNumber)
                    put("winnerSeat", lt.winnerSeat.name)
                    put("winningTeam", lt.winningTeam.name)
                    val arr = JSONArray()
                    lt.plays.forEach { p ->
                        arr.put(JSONObject().apply {
                            put("seat", p.seat.name)
                            put("card", encodeCard(p.card))
                        })
                    }
                    put("plays", arr)
                },
            )
        }

        val tricksObj = JSONObject().apply {
            put("X", state.roundTricksWon[TeamId.X] ?: 0)
            put("Y", state.roundTricksWon[TeamId.Y] ?: 0)
        }
        obj.put("roundTricksWon", tricksObj)

        val ptsObj = JSONObject().apply {
            put("X", state.cumulativePoints[TeamId.X] ?: 0)
            put("Y", state.cumulativePoints[TeamId.Y] ?: 0)
        }
        obj.put("cumulativePoints", ptsObj)

        val historyArr = JSONArray()
        state.roundHistory.forEach { h ->
            historyArr.put(JSONObject().apply {
                put("roundNumber", h.roundNumber)
                put("bid", h.bid)
                put("callingTeam", h.callingTeam.name)
                put("trumpSuit", h.trumpSuit?.name ?: JSONObject.NULL)
                put("deltaX", h.deltaX)
                put("deltaY", h.deltaY)
            })
        }
        obj.put("roundHistory", historyArr)

        state.lastRoundScore?.let { res ->
            obj.put(
                "lastRoundScore",
                JSONObject().apply {
                    put("callingTeam", res.callingTeam.name)
                    put("oppositeTeam", res.oppositeTeam.name)
                    put("bid", res.bid)
                    put("callingTricks", res.callingTricks)
                    put("oppositeTricks", res.oppositeTricks)
                    put("deltaX", res.deltaX)
                    put("deltaY", res.deltaY)
                    put("trumpSuit", res.trumpSuit?.name ?: JSONObject.NULL)
                },
            )
        }

        // Extras: play history / memory / stats bookkeeping (see
        // OfflineSaveExtras). Always written by current versions; legacy
        // saves simply lack these fields.
        obj.put("hasPlayedHistory", extras.hasPlayedHistory)
        val historyPlaysArr = JSONArray()
        extras.playedHistory.forEach { play ->
            historyPlaysArr.put(JSONObject().apply {
                put("seat", play.seat.name)
                put("card", encodeCard(play.card))
            })
        }
        obj.put("playedHistory", historyPlaysArr)
        val voidsArr = JSONArray()
        extras.showTrumpVoids.forEach { (seat, suit) ->
            voidsArr.put(JSONObject().apply {
                put("seat", seat.name)
                put("suit", suit.name)
            })
        }
        obj.put("showTrumpVoids", voidsArr)
        obj.put("lostTrumpTrick", extras.lostTrumpTrick)
        obj.put("statsRecordedRound", extras.statsRecordedRound)
        obj.put("matchStatsRecorded", extras.matchStatsRecorded)

        return obj.toString()
    }

    fun decodeFullOfflineMatch(
        json: String,
        baseState: DakUiState,
    ): DecodedOfflineSave? = runCatching {
        val obj = JSONObject(json)
        val phase = GamePhase.valueOf(obj.getString("phase"))
        if (phase == GamePhase.TITLE || phase == GamePhase.MATCH_OVER) return null

        val namesObj = obj.optJSONObject("playerNames")
        val names = SeatId.entries.associateWith { seat ->
            namesObj?.optString(seat.name, baseState.playerNames[seat] ?: "Bot")
                ?: (baseState.playerNames[seat] ?: "Bot")
        }
        val teamsObj = obj.optJSONObject("teamNames")
        val teams = mapOf(
            TeamId.X to (teamsObj?.optString("X", "Team X") ?: "Team X"),
            TeamId.Y to (teamsObj?.optString("Y", "Team Y") ?: "Team Y"),
        )

        val handsMap = mutableMapOf<SeatId, List<Card>>()
        val handsObj = obj.optJSONObject("hands")
        for (seat in SeatId.entries) {
            val arr = handsObj?.optJSONArray(seat.name)
            val list = mutableListOf<Card>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    list.add(decodeCard(arr.getJSONObject(i)))
                }
            }
            handsMap[seat] = list
        }

        val deckList = mutableListOf<Card>()
        obj.optJSONArray("deckQueue")?.let { dArr ->
            for (i in 0 until dArr.length()) {
                deckList.add(decodeCard(dArr.getJSONObject(i)))
            }
        }

        val order = mutableListOf<SeatId>()
        obj.optJSONArray("biddingOrder")?.let { oArr ->
            for (i in 0 until oArr.length()) {
                order.add(SeatId.valueOf(oArr.getString(i)))
            }
        }

        if (order.size != 4 || order.toSet().size != 4) return null

        val bidsMap = mutableMapOf<SeatId, BidEntry>()
        obj.optJSONObject("bids")?.let { bObj ->
            for (seat in SeatId.entries) {
                bObj.optJSONObject(seat.name)?.let { e ->
                    bidsMap[seat] = BidEntry(
                        seat = seat,
                        action = BidActionType.valueOf(e.getString("action")),
                        amount = if (e.isNull("amount")) null else e.getInt("amount"),
                        isAutoSeven = e.optBoolean("isAutoSeven", false),
                    )
                }
            }
        }

        val tObj = obj.optJSONObject("trump")
        val trumpState = if (tObj != null) {
            val hiddenCard = if (!tObj.isNull("hiddenCard")) decodeCard(tObj.getJSONObject("hiddenCard")) else null
            TrumpState(
                hiddenCard = hiddenCard,
                hiddenBy = tObj.optString("hiddenBy").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
                isRevealed = tObj.optBoolean("isRevealed", false),
                revealedBy = tObj.optString("revealedBy").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
                revealedOnTrick = if (!tObj.has("revealedOnTrick") || tObj.isNull("revealedOnTrick")) null else tObj.optInt("revealedOnTrick"),
                currentTrickNumber = tObj.optInt("currentTrickNumber", obj.optInt("trickNumber", 1).coerceAtLeast(1)),
                mustPlayRevealerSeat = tObj.optString("mustPlayRevealerSeat").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
                revealStage = tObj.optString("revealStage").let { runCatching { RevealStage.valueOf(it) }.getOrNull() }
                    ?: RevealStage.NONE,
                isAnimatingReveal = tObj.optBoolean("isAnimatingReveal", false),
                cardInCenterSlot = tObj.optBoolean("cardInCenterSlot", false),
                suit = tObj.optString("suit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
            )
        } else {
            TrumpState()
        }

        val centerMap = mutableMapOf<Int, Card>()
        obj.optJSONObject("centerTrickCards")?.let { cObj ->
            val keys = cObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val idx = key.toIntOrNull() ?: continue
                if (idx in 0..3) centerMap[idx] = decodeCard(cObj.getJSONObject(key))
            }
        }

        val plays = mutableListOf<TrickPlay>()
        obj.optJSONArray("currentTrickPlays")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                plays.add(TrickPlay(SeatId.valueOf(p.getString("seat")), decodeCard(p.getJSONObject("card"))))
            }
        }

        val lastTrick = obj.optJSONObject("lastCompletedTrick")?.let { lt ->
            val ltPlays = mutableListOf<TrickPlay>()
            val arr = lt.getJSONArray("plays")
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                ltPlays.add(TrickPlay(SeatId.valueOf(p.getString("seat")), decodeCard(p.getJSONObject("card"))))
            }
            LastCompletedTrick(
                trickNumber = lt.getInt("trickNumber"),
                plays = ltPlays,
                winnerSeat = SeatId.valueOf(lt.getString("winnerSeat")),
                winningTeam = TeamId.valueOf(lt.getString("winningTeam")),
            )
        }

        val tricksObj = obj.optJSONObject("roundTricksWon")
        val ptsObj = obj.optJSONObject("cumulativePoints")

        val history = mutableListOf<RoundHistoryEntry>()
        obj.optJSONArray("roundHistory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val h = arr.getJSONObject(i)
                history.add(
                    RoundHistoryEntry(
                        roundNumber = h.getInt("roundNumber"),
                        bid = h.getInt("bid"),
                        callingTeam = TeamId.valueOf(h.getString("callingTeam")),
                        trumpSuit = h.optString("trumpSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
                        deltaX = h.getInt("deltaX"),
                        deltaY = h.getInt("deltaY"),
                    ),
                )
            }
        }

        val lastScore = obj.optJSONObject("lastRoundScore")?.let { r ->
            RoundScoreResult(
                callingTeam = TeamId.valueOf(r.getString("callingTeam")),
                oppositeTeam = TeamId.valueOf(r.getString("oppositeTeam")),
                bid = r.getInt("bid"),
                callingTricks = r.getInt("callingTricks"),
                oppositeTricks = r.getInt("oppositeTricks"),
                deltaX = r.getInt("deltaX"),
                deltaY = r.getInt("deltaY"),
                trumpSuit = r.optString("trumpSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
            )
        }

        val savedTrickResolution = obj.optJSONObject("trickResolution")?.let { r ->
            TrickResolution(
                winnerSeat = SeatId.valueOf(r.getString("winnerSeat")),
                winningTeam = TeamId.valueOf(r.getString("winningTeam")),
                winningCardId = r.optString("winningCardId"),
                sweeping = r.optBoolean("sweeping", false),
            )
        }

        val restoredState = baseState.copy(
            phase = phase,
            matchMode = MatchMode.OFFLINE,
            localSeat = SeatId.SOUTH,
            roundNumber = obj.optInt("roundNumber", 1),
            dealerSeat = SeatId.valueOf(obj.getString("dealerSeat")),
            playerNames = names,
            teamNames = teams,
            matchTargetScore = obj.optInt("matchTargetScore", baseState.matchTargetScore),
            hands = handsMap,
            remainingDeckCount = deckList.size,
            dealFlights = emptyList(),
            biddingOrder = order,
            currentBidderIndex = obj.optInt("currentBidderIndex", 0),
            bids = bidsMap,
            highestBid = if (obj.isNull("highestBid")) null else obj.optInt("highestBid").coerceIn(0, 10),
            highestBidder = obj.optString("highestBidder").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            activeTurnSeat = obj.optString("activeTurnSeat").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            selectedCardId = null,
            trump = trumpState,
            isWaitingForHostAck = false,
            isTrickResolving = obj.optBoolean("isTrickResolving", false),
            currentBidderSeat = null,
            matchWinnerTeam = null,
            rematchRequestedBySeats = emptySet(),
            isPaused = false,
            offlinePauseMenuOpen = false,
            offlineResumePromptOpen = false,
            trickNumber = obj.optInt("trickNumber", 0),
            leadSuit = obj.optString("leadSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
            centerTrickCards = centerMap,
            currentTrickPlays = plays,
            lastCompletedTrick = lastTrick,
            trickResolution = savedTrickResolution,
            roundTricksWon = mapOf(
                TeamId.X to (tricksObj?.optInt("X", 0) ?: 0).coerceIn(0, 13),
                TeamId.Y to (tricksObj?.optInt("Y", 0) ?: 0).coerceIn(0, 13),
            ),
            cumulativePoints = mapOf(
                TeamId.X to (ptsObj?.optInt("X", 0) ?: 0).coerceIn(-1000, 1000),
                TeamId.Y to (ptsObj?.optInt("Y", 0) ?: 0).coerceIn(-1000, 1000),
            ),
            roundHistory = history,
            lastRoundScore = lastScore,
            turnTimer = null,
        )
        val extras = decodeOfflineSaveExtras(obj)
        if (!validateOfflineSaveExtras(extras, restoredState, deckList)) return null
        // P0-6 / P1-13: never hand the UI a raw decoded snapshot. Validate
        // the card accounting and complete any transition that was pending
        // when the save was taken (trick sweep, trump flip, trump-hide deal
        // waves). Invalid/corrupt saves return null -> caller discards the
        // save and starts fresh instead of soft-locking or crashing.
        val repaired = repairOfflineResume(restoredState, deckList) ?: return null
        DecodedOfflineSave(repaired.first, repaired.second, extras)
    }.getOrNull()

    private fun decodeOfflineSaveExtras(obj: JSONObject): OfflineSaveExtras {
        val plays = mutableListOf<TrickPlay>()
        obj.optJSONArray("playedHistory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                plays.add(TrickPlay(SeatId.valueOf(p.getString("seat")), decodeCard(p.getJSONObject("card"))))
            }
        }
        val voids = mutableListOf<Pair<SeatId, Suit>>()
        obj.optJSONArray("showTrumpVoids")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.getJSONObject(i)
                voids.add(SeatId.valueOf(v.getString("seat")) to Suit.valueOf(v.getString("suit")))
            }
        }
        return OfflineSaveExtras(
            playedHistory = plays,
            showTrumpVoids = voids,
            lostTrumpTrick = obj.optBoolean("lostTrumpTrick", false),
            statsRecordedRound = obj.optInt("statsRecordedRound", 0),
            matchStatsRecorded = obj.optBoolean("matchStatsRecorded", false),
            hasPlayedHistory = obj.optBoolean("hasPlayedHistory", false),
        )
    }

    /**
     * A persisted play history must agree with the rest of the save:
     * exact count for the trick number, consecutive seats within each
     * trick, canonical cards disjoint from hands/deck/hidden card, and the
     * current trick plays as its tail. Anything else is corrupt.
     */
    private fun validateOfflineSaveExtras(
        extras: OfflineSaveExtras,
        state: DakUiState,
        deck: List<Card>,
    ): Boolean {
        if (extras.statsRecordedRound !in 0..state.roundNumber) return false
        if (!extras.hasPlayedHistory) {
            // Legacy save: no history was persisted; memory rebuilds only
            // from the last/current trick and the solver stays off until
            // the counts line up again.
            return extras.playedHistory.isEmpty()
        }
        val expectedPlays = when (state.phase) {
            GamePhase.TRICK_PLAY ->
                if (state.trickNumber in 1..13) {
                    4 * (state.trickNumber - 1) + state.currentTrickPlays.size
                } else {
                    return false
                }
            GamePhase.ROUND_SUMMARY -> 52
            else -> 0
        }
        if (extras.playedHistory.size != expectedPlays) return false
        val historyCards = extras.playedHistory.map { it.card }
        if (historyCards.any { !isCanonicalCard(it) }) return false
        if (historyCards.map { it.id }.toSet().size != historyCards.size) return false
        for (i in 1 until extras.playedHistory.size) {
            if (i % 4 != 0 &&
                extras.playedHistory[i].seat != extras.playedHistory[i - 1].seat.nextRightSeat()
            ) {
                return false
            }
        }
        val inHandOrDeck = (state.hands.values.flatten() + deck).map { it.id }.toSet()
        if (historyCards.any { it.id in inHandOrDeck }) return false
        val hidden = state.trump.hiddenCard
        if (hidden != null && !state.trump.isRevealed &&
            historyCards.any { it.id == hidden.id }
        ) {
            return false
        }
        // Current trick plays are the tail of the history.
        val tail = extras.playedHistory.takeLast(state.currentTrickPlays.size)
        if (state.currentTrickPlays.isNotEmpty() &&
            tail.map { it.seat to it.card.id } !=
            state.currentTrickPlays.map { it.seat to it.card.id }
        ) {
            return false
        }
        return true
    }

    /**
     * True only for the one offline state that must NOT be persisted over
     * the last snapshot: mid wave-1 deal, where hands are still partial
     * and the complete pre-deal snapshot already on disk is the faithful
     * resume point (same deal, no re-roll).
     *
     * Every other transient state — trick resolution with 4 cards on the
     * table, trump-reveal flip, trump hidden / deal waves 2-3 — IS
     * persisted, and [repairOfflineResume] completes the pending
     * transition deterministically on decode. Skipping those saves (the
     * old behaviour) lost the last move and reopened replay exploits:
     * kill during trick resolution and replay the 4th card with full
     * knowledge, or kill during waves 2-3 and re-pick trump after seeing
     * the full hand.
     */
    fun isTransientOfflineSaveState(state: DakUiState): Boolean =
        state.phase == GamePhase.DEALING_WAVE_1 &&
            state.hands.values.any { it.size != 5 }

    private fun isCanonicalCard(card: Card): Boolean =
        card.rank in 2..14 && card.id == "${card.suit.name.lowercase()}-${card.rank}"

    /**
     * Validates a decoded offline save and completes any pending transition
     * so resume always lands on a consistent, playable state (P0-6), or
     * returns null for a corrupt/inconsistent save (P1-13) so the caller
     * discards it and starts fresh. Pure and deterministic: the same save
     * always repairs to the same state, and cards already dealt/played are
     * never re-rolled.
     *
     * Traps completed here:
     *  (a) save during trick resolution (4 cards on the table, nobody's
     *      turn) -> trick is collected, winner leads the next trick (or the
     *      round summary is produced after trick 13);
     *  (b) save during the trump-reveal flip (bidder a card short) -> the
     *      hidden card is returned to the bidder's hand;
     *  (c) save right after trump hide / during deal waves 2-3 -> the
     *      remaining deck is dealt out in the exact packet order and trick
     *      play starts with the correct first leader.
     */
    internal fun repairOfflineResume(
        state: DakUiState,
        deck: List<Card>,
    ): Pair<DakUiState, List<Card>>? {
        if (state.phase == GamePhase.TITLE || state.phase == GamePhase.MATCH_OVER) return null
        if (state.roundNumber < 1) return null
        if (state.matchTargetScore !in 15..500) return null
        val tricksX = state.roundTricksWon[TeamId.X] ?: 0
        val tricksY = state.roundTricksWon[TeamId.Y] ?: 0
        if (tricksX !in 0..13 || tricksY !in 0..13) return null
        if (state.highestBid != null && state.highestBid !in 7..13) return null
        if (state.bids.values.any { it.action == BidActionType.BID && (it.amount == null || it.amount !in 7..13) }) {
            return null
        }
        // Round history must be a plausible completed-round sequence and
        // the cumulative points exactly its sum; a corrupt-but-plausible
        // save that disagrees with itself is discarded, not resumed.
        if (state.roundHistory.size > state.roundNumber) return null
        var sumX = 0
        var sumY = 0
        state.roundHistory.forEachIndexed { index, h ->
            if (h.roundNumber != index + 1 || h.bid !in 7..13) return null
            val callingDelta = if (h.callingTeam == TeamId.X) h.deltaX else h.deltaY
            val oppositeDelta = if (h.callingTeam == TeamId.X) h.deltaY else h.deltaX
            val plausible = (callingDelta == h.bid && oppositeDelta == 5) ||
                (callingDelta == h.bid && oppositeDelta == -5) ||
                (callingDelta == -h.bid && oppositeDelta == 5)
            if (!plausible) return null
            sumX += h.deltaX
            sumY += h.deltaY
        }
        // During a round the history holds only completed rounds; at the
        // summary it also holds the round just finished. Cumulative points
        // include the finished round only in the summary (or in a
        // trick-13 resolution save whose history was already appended).
        val pointsX = state.cumulativePoints[TeamId.X] ?: 0
        val pointsY = state.cumulativePoints[TeamId.Y] ?: 0
        val historyIncludesCurrent =
            state.roundHistory.lastOrNull()?.roundNumber == state.roundNumber
        if (historyIncludesCurrent) {
            if (pointsX != sumX || pointsY != sumY) return null
        } else {
            if (state.roundHistory.size != state.roundNumber - 1) return null
            if (pointsX != sumX || pointsY != sumY) return null
        }
        // Bidding order is fully determined by the dealer; any other
        // permutation is corrupt (it would strand the auction).
        if (state.biddingOrder != DakRulesAndAi.getOrderStartingRightOf(state.dealerSeat)) {
            return null
        }
        if (state.currentBidderIndex !in 0..4) return null
        // Recorded bids must be exactly the seats that have acted, in
        // order, with strictly increasing bid amounts.
        val actedSeats = state.biddingOrder.take(state.currentBidderIndex.coerceAtMost(4))
        if (state.bids.keys != actedSeats.toSet()) return null
        var lastBidAmount = 6
        for (seat in actedSeats) {
            val entry = state.bids.getValue(seat)
            if (entry.seat != seat) return null
            if (entry.action == BidActionType.BID) {
                val amount = entry.amount ?: return null
                // Strictly increasing only while the auction is live; a
                // completed auction in a summary/escrow may carry the
                // next round's dealer (hence a rotated order).
                if ((state.phase == GamePhase.BIDDING ||
                        state.phase == GamePhase.DEALING_WAVE_1) &&
                    amount <= lastBidAmount
                ) {
                    return null
                }
                lastBidAmount = amount
            }
        }
        // Center cards / lead suit must agree with the authoritative plays.
        val playsForCenter = state.currentTrickPlays
        if (state.centerTrickCards != playsForCenter.associate { it.seat.seatIndex to it.card }) {
            return null
        }
        val expectedLead = playsForCenter.firstOrNull()?.card?.suit
        if (state.leadSuit != expectedLead) return null
        // Last completed trick must be internally consistent.
        state.lastCompletedTrick?.let { lt ->
            if (lt.plays.size != 4) return null
            if (lt.plays.map { it.seat }.toSet().size != 4) return null
            if (lt.winnerSeat.team != lt.winningTeam) return null
            if (lt.plays.none { it.seat == lt.winnerSeat }) return null
            for (i in 1 until lt.plays.size) {
                if (lt.plays[i].seat != lt.plays[i - 1].seat.nextRightSeat()) return null
            }
        }

        // ---- Card accounting: canonical ids, no duplicates anywhere. ----
        val hands = SeatId.entries.associateWith { state.hands[it].orEmpty() }
        val plays = state.currentTrickPlays
        val lastTrickCards = state.lastCompletedTrick?.plays?.map { it.card }.orEmpty()
        val inPlayCards = hands.values.flatten() + deck + plays.map { it.card }
        if (inPlayCards.any { !isCanonicalCard(it) }) return null
        if (inPlayCards.map { it.id }.toSet().size != inPlayCards.size) return null
        if (lastTrickCards.any { !isCanonicalCard(it) }) return null
        if (lastTrickCards.map { it.id }.toSet().size != lastTrickCards.size) return null
        // Already-collected cards must not reappear in a hand/deck/trick.
        if (lastTrickCards.any { lt -> inPlayCards.any { it.id == lt.id } }) return null
        if (plays.map { it.seat }.toSet().size != plays.size) return null
        // Trick plays must run consecutively in turn order from the leader.
        for (i in 1 until plays.size) {
            if (plays[i].seat != plays[i - 1].seat.nextRightSeat()) return null
        }

        val hidden = state.trump.hiddenCard
        if (hidden != null && !isCanonicalCard(hidden)) return null
        val hiddenInPlay = hidden != null && inPlayCards.any { it.id == hidden.id }
        val hiddenInLastTrick = hidden != null && lastTrickCards.any { it.id == hidden.id }
        // An unrevealed hidden card is set aside: it cannot be in a hand,
        // the deck, the current trick, or a completed trick.
        if (hidden != null && !state.trump.isRevealed && (hiddenInPlay || hiddenInLastTrick)) return null
        val hiddenSetAside = hidden != null && !hiddenInPlay && !hiddenInLastTrick

        val biddingOrder = state.biddingOrder

        // Baseline copy with every transient flag cleared; each phase below
        // fills in its own consistent turn/phase. Center cards are rebuilt
        // from the authoritative play list.
        val base = state.copy(
            hands = hands,
            biddingOrder = biddingOrder,
            matchTargetScore = state.matchTargetScore,
            remainingDeckCount = deck.size,
            dealFlights = emptyList(),
            selectedCardId = null,
            isWaitingForHostAck = false,
            isTrickResolving = false,
            trickResolution = null,
            isPaused = false,
            offlinePauseMenuOpen = false,
            offlineResumePromptOpen = false,
            matchWinnerTeam = null,
            rematchRequestedBySeats = emptySet(),
            centerTrickCards = plays.associate { it.seat.seatIndex to it.card },
            turnTimer = null,
            turnStartTimestamp = 0L,
            turnDeadlineEpochMs = 0L,
            trump = state.trump.copy(isAnimatingReveal = false),
        )

        return when (state.phase) {
            GamePhase.DEALING_WAVE_1, GamePhase.BIDDING ->
                repairBiddingResume(base, deck, hidden)
            GamePhase.HIDE_TRUMP, GamePhase.DEALING_WAVE_2, GamePhase.DEALING_WAVE_3 ->
                repairHideTrumpResume(base, deck, hidden, hiddenSetAside)
            GamePhase.TRICK_PLAY ->
                repairTrickPlayResume(base, deck, hidden, hiddenSetAside, tricksX, tricksY)
            GamePhase.ROUND_SUMMARY -> {
                if (deck.isNotEmpty() || plays.isNotEmpty()) return null
                if (hands.values.any { it.isNotEmpty() }) return null
                if (tricksX + tricksY != 13 || state.lastRoundScore == null) return null
                val score = state.lastRoundScore ?: return null
                if (score.callingTricks + score.oppositeTricks != 13) return null
                val callingTricks = if (score.callingTeam == TeamId.X) tricksX else tricksY
                if (score.callingTricks != callingTricks) return null
                val expected = DakRulesAndAi.calculateRoundScore(
                    callingTeam = score.callingTeam,
                    bid = score.bid,
                    tricksWonX = tricksX,
                    tricksWonY = tricksY,
                    trumpSuit = score.trumpSuit,
                )
                if (expected.deltaX != score.deltaX || expected.deltaY != score.deltaY) return null
                val lastHistory = state.roundHistory.lastOrNull() ?: return null
                if (lastHistory.roundNumber != state.roundNumber ||
                    lastHistory.bid != score.bid ||
                    lastHistory.callingTeam != score.callingTeam ||
                    lastHistory.deltaX != score.deltaX ||
                    lastHistory.deltaY != score.deltaY
                ) {
                    return null
                }
                base.copy(
                    activeTurnSeat = null,
                    currentBidderSeat = null,
                    leadSuit = null,
                    centerTrickCards = emptyMap(),
                    currentTrickPlays = emptyList(),
                    remainingDeckCount = 0,
                ) to emptyList()
            }
            GamePhase.TITLE, GamePhase.MATCH_OVER -> null
        }
    }

    private fun repairBiddingResume(
        base: DakUiState,
        deck: List<Card>,
        hidden: Card?,
    ): Pair<DakUiState, List<Card>>? {
        // Wave-1/bidding saves must carry the full deal: 5 cards each plus
        // the 32 undealt. A partial wave-1 save (legacy, mid-animation) has
        // cards that exist nowhere in the save, so it cannot be resumed
        // faithfully — discard it instead of re-rolling a seen deal. New
        // saves are written as a complete stable snapshot before wave 1 is
        // shown, so resume always returns the same hands.
        if (hidden != null || base.currentTrickPlays.isNotEmpty()) return null
        if (deck.size != 32 || base.hands.values.any { it.size != 5 }) return null

        // Recompute the standing bid from the recorded bids so a corrupt
        // highestBid/highestBidder pair can never disagree with history.
        val bidEntries = base.bids.values.filter { it.action == BidActionType.BID }
        val topBid = bidEntries.maxByOrNull { it.amount ?: 0 }
        val highestBid = topBid?.amount
        val highestBidder = topBid?.seat

        if (base.currentBidderIndex >= 4) {
            // Bidding actually finished; the save caught the phase flip.
            val bidder = highestBidder ?: return null
            return base.copy(
                phase = GamePhase.HIDE_TRUMP,
                currentBidderIndex = 4,
                currentBidderSeat = null,
                highestBid = highestBid,
                highestBidder = bidder,
                activeTurnSeat = bidder,
                trump = TrumpState(),
                trickNumber = 0,
                leadSuit = null,
            ) to deck
        }
        val idx = base.currentBidderIndex
        if (idx !in 0..3) return null
        val turnSeat = base.biddingOrder[idx]
        return base.copy(
            phase = GamePhase.BIDDING,
            currentBidderIndex = idx,
            currentBidderSeat = turnSeat,
            highestBid = highestBid,
            highestBidder = highestBidder,
            activeTurnSeat = turnSeat,
            trump = TrumpState(),
            trickNumber = 0,
            leadSuit = null,
        ) to deck
    }

    private fun repairHideTrumpResume(
        base: DakUiState,
        deck: List<Card>,
        hidden: Card?,
        hiddenSetAside: Boolean,
    ): Pair<DakUiState, List<Card>>? {
        val bidder = base.highestBidder ?: return null
        if (base.highestBid == null) return null
        if (base.currentBidderIndex != 4 || base.bids.size != 4) return null
        val topBidEntry = base.bids.values.filter { it.action == BidActionType.BID }
            .maxByOrNull { it.amount ?: 0 } ?: return null
        if (topBidEntry.seat != bidder || topBidEntry.amount != base.highestBid) return null
        if (base.currentTrickPlays.isNotEmpty()) return null

        if (hidden == null) {
            // Still waiting for the bidder to choose: only valid pre-hide.
            if (base.phase != GamePhase.HIDE_TRUMP) return null
            if (deck.size != 32 || base.hands.values.any { it.size != 5 }) return null
            return base.copy(
                phase = GamePhase.HIDE_TRUMP,
                currentBidderIndex = 4,
                currentBidderSeat = null,
                activeTurnSeat = bidder,
                trump = TrumpState(),
                trickNumber = 0,
                leadSuit = null,
            ) to deck
        }

        // Trump already hidden (trap c): finish waves 2+3 from the saved
        // deck in the exact packet order the live deal uses — wave 2 gives
        // every seat up to base+4 in deal order, then wave 3 up to base+8
        // (bidder base 4, everyone else base 5). Cards already in hands
        // stay put; nothing is re-rolled.
        if (!hiddenSetAside || base.trump.isRevealed) return null
        val dealOrder = DakRulesAndAi.getOrderStartingRightOf(base.dealerSeat)
        val newHands = SeatId.entries.associateWith { base.hands[it].orEmpty().toMutableList() }
        for (seat in SeatId.entries) {
            val baseSize = if (seat == bidder) 4 else 5
            if (newHands.getValue(seat).size !in baseSize..(baseSize + 8)) return null
        }
        val remaining = deck.toMutableList()
        for (waveTarget in listOf(4, 8)) {
            for (seat in dealOrder) {
                val baseSize = if (seat == bidder) 4 else 5
                while (newHands.getValue(seat).size < baseSize + waveTarget) {
                    if (remaining.isEmpty()) return null
                    newHands.getValue(seat).add(remaining.removeAt(0))
                }
            }
        }
        if (remaining.isNotEmpty()) return null

        val finalHands = SeatId.entries.associateWith { seat ->
            val hand = newHands.getValue(seat).toList()
            if (seat == base.localSeat) DakRulesAndAi.sortHand(hand) else hand
        }
        return base.copy(
            phase = GamePhase.TRICK_PLAY,
            hands = finalHands,
            currentBidderIndex = 4,
            currentBidderSeat = null,
            // First leader is the seat right of the bidder, as in the
            // pure engine's TrumpSelected event.
            activeTurnSeat = bidder.nextRightSeat(),
            trump = TrumpState(
                hiddenCard = hidden,
                hiddenBy = bidder,
                isRevealed = false,
                currentTrickNumber = 1,
                revealStage = RevealStage.HIDDEN,
                isAnimatingReveal = false,
                cardInCenterSlot = true,
                suit = hidden.suit,
            ),
            trickNumber = 1,
            leadSuit = null,
            centerTrickCards = emptyMap(),
            currentTrickPlays = emptyList(),
            lastCompletedTrick = null,
            roundTricksWon = mapOf(TeamId.X to 0, TeamId.Y to 0),
            remainingDeckCount = 0,
        ) to emptyList()
    }

    private fun repairTrickPlayResume(
        base: DakUiState,
        deck: List<Card>,
        hidden: Card?,
        hiddenSetAside: Boolean,
        tricksX: Int,
        tricksY: Int,
    ): Pair<DakUiState, List<Card>>? {
        val bidder = base.highestBidder ?: return null
        val bid = base.highestBid ?: return null
        if (base.currentBidderIndex != 4 || base.bids.size != 4) return null
        val topBidEntry = base.bids.values.filter { it.action == BidActionType.BID }
            .maxByOrNull { it.amount ?: 0 } ?: return null
        if (topBidEntry.seat != bidder || topBidEntry.amount != bid) return null
        if (base.trump.hiddenBy != null && base.trump.hiddenBy != bidder) return null
        if (deck.isNotEmpty()) return null
        if (base.trickNumber !in 1..13) return null
        if (hidden == null) return null

        var hands = base.hands
        var trump = base.trump.copy(
            hiddenBy = bidder,
            suit = base.trump.suit ?: hidden.suit,
            isAnimatingReveal = false,
        )
        if (trump.suit != hidden.suit) return null

        // Trap (b): save during the reveal flip/glide — the card is marked
        // revealed but has not landed back in the bidder's hand yet.
        // Complete the return so the bidder is not a card short forever.
        val revealInFlight = trump.isRevealed && hiddenSetAside &&
            (trump.revealStage == RevealStage.FLIPPING ||
                trump.revealStage == RevealStage.GLIDING_BACK ||
                trump.cardInCenterSlot)
        // Trick 13 auto-reveal: a save in the tiny window after trick 12
        // was collected but before the auto-reveal fired (or mid-flip)
        // must still return the card before anyone plays trick 13.
        val trick13AutoReveal = base.trickNumber == 13 && hiddenSetAside &&
            (!trump.isRevealed || revealInFlight)
        if (revealInFlight || trick13AutoReveal) {
            val bidderHand = hands[bidder].orEmpty() + hidden
            hands = hands + (bidder to
                if (bidder == base.localSeat) DakRulesAndAi.sortHand(bidderHand) else bidderHand)
            trump = trump.copy(
                isRevealed = true,
                revealedBy = trump.revealedBy ?: bidder,
                revealedOnTrick = trump.revealedOnTrick ?: base.trickNumber,
                revealStage = RevealStage.RETURNED,
                cardInCenterSlot = false,
                mustPlayRevealerSeat = if (trick13AutoReveal && !revealInFlight) {
                    null
                } else {
                    trump.mustPlayRevealerSeat
                },
            )
        } else if (trump.isRevealed) {
            trump = trump.copy(revealStage = RevealStage.RETURNED, cardInCenterSlot = false)
        } else {
            // Still hidden: the card must be the set-aside one.
            if (!hiddenSetAside) return null
            trump = trump.copy(
                revealStage = RevealStage.HIDDEN,
                cardInCenterSlot = true,
                revealedBy = null,
                revealedOnTrick = null,
                mustPlayRevealerSeat = null,
            )
        }
        trump = trump.copy(currentTrickNumber = base.trickNumber)

        // Hand sizes must match the trick number exactly: everyone started
        // trick N with 14-N cards, minus one if they already played, minus
        // one for the bidder while the trump card is still set aside.
        val plays = base.currentTrickPlays
        val playedSeats = plays.map { it.seat }.toSet()
        for (seat in SeatId.entries) {
            var expected = 14 - base.trickNumber
            if (seat in playedSeats) expected -= 1
            if (seat == bidder && !trump.isRevealed) expected -= 1
            if (hands[seat].orEmpty().size != expected) return null
        }

        val leadSuit = plays.firstOrNull()?.card?.suit
        val withTrump = base.copy(
            hands = hands,
            trump = trump,
            leadSuit = leadSuit,
            remainingDeckCount = 0,
        )

        if (plays.size == 4) {
            // Trap (a): save during trick resolution. Collect the trick
            // deterministically instead of resuming with 4 cards on the
            // table and nobody to move.
            val winner = DakRulesAndAi.determineTrickWinner(
                plays,
                if (trump.isRevealed) trump.suit else null,
            ) ?: return null
            val winnerSeat = winner.seat
            // The live flow increments roundTricksWon when resolution
            // starts, so a genuine mid-resolution save already counts this
            // trick; only add it if the save somehow predates that.
            val counted = when (tricksX + tricksY) {
                base.trickNumber -> tricksX to tricksY
                base.trickNumber - 1 -> {
                    if (winnerSeat.team == TeamId.X) (tricksX + 1) to tricksY
                    else tricksX to (tricksY + 1)
                }
                else -> return null
            }
            val completed = LastCompletedTrick(
                trickNumber = base.trickNumber,
                plays = plays,
                winnerSeat = winnerSeat,
                winningTeam = winnerSeat.team,
            )
            val collected = withTrump.copy(
                centerTrickCards = emptyMap(),
                currentTrickPlays = emptyList(),
                leadSuit = null,
                lastCompletedTrick = completed,
                roundTricksWon = mapOf(TeamId.X to counted.first, TeamId.Y to counted.second),
                trump = trump.copy(mustPlayRevealerSeat = null),
            )
            if (base.trickNumber == 13) {
                // Produce the round summary the sweep would have led to.
                val score = DakRulesAndAi.calculateRoundScore(
                    callingTeam = bidder.team,
                    bid = bid,
                    tricksWonX = counted.first,
                    tricksWonY = counted.second,
                    trumpSuit = trump.suit,
                )
                val history = if (base.roundHistory.lastOrNull()?.roundNumber == base.roundNumber) {
                    base.roundHistory
                } else {
                    base.roundHistory + RoundHistoryEntry(
                        roundNumber = base.roundNumber,
                        bid = bid,
                        callingTeam = bidder.team,
                        trumpSuit = trump.suit,
                        deltaX = score.deltaX,
                        deltaY = score.deltaY,
                    )
                }
                return collected.copy(
                    phase = GamePhase.ROUND_SUMMARY,
                    activeTurnSeat = null,
                    currentBidderSeat = null,
                    lastRoundScore = score,
                    cumulativePoints = mapOf(
                        TeamId.X to ((base.cumulativePoints[TeamId.X] ?: 0) + score.deltaX),
                        TeamId.Y to ((base.cumulativePoints[TeamId.Y] ?: 0) + score.deltaY),
                    ),
                    roundHistory = history,
                ) to emptyList()
            }
            val nextTrick = base.trickNumber + 1
            var nextTrump = collected.trump.copy(currentTrickNumber = nextTrick)
            var nextHands = collected.hands
            if (nextTrick == 13 && !nextTrump.isRevealed) {
                // The live flow auto-reveals before trick 13; mirror it so
                // the bidder leads/holds the returned card.
                val bidderHand = nextHands[bidder].orEmpty() + hidden
                nextHands = nextHands + (bidder to
                    if (bidder == base.localSeat) DakRulesAndAi.sortHand(bidderHand) else bidderHand)
                nextTrump = nextTrump.copy(
                    isRevealed = true,
                    revealedBy = bidder,
                    revealedOnTrick = 13,
                    revealStage = RevealStage.RETURNED,
                    cardInCenterSlot = false,
                    mustPlayRevealerSeat = null,
                )
            }
            return collected.copy(
                hands = nextHands,
                trump = nextTrump,
                trickNumber = nextTrick,
                activeTurnSeat = winnerSeat,
            ) to emptyList()
        }

        // Normal mid-trick save: tricks won so far must be exactly the
        // completed tricks, and the turn is derived from the leader so a
        // stale/null activeTurnSeat can never strand the match.
        if (tricksX + tricksY != base.trickNumber - 1) return null
        val leader = plays.firstOrNull()?.seat
            ?: base.lastCompletedTrick?.winnerSeat
            ?: bidder.nextRightSeat()
        var turnSeat = leader
        repeat(plays.size) { turnSeat = turnSeat.nextRightSeat() }
        if (hands[turnSeat].orEmpty().isEmpty()) return null
        // Keep the must-play-trump restriction only while it still applies
        // to the player about to move in the reveal trick.
        val mustPlay = trump.mustPlayRevealerSeat?.takeIf {
            trump.isRevealed && it == turnSeat && trump.revealedOnTrick == base.trickNumber
        }
        return withTrump.copy(
            activeTurnSeat = turnSeat,
            trump = trump.copy(mustPlayRevealerSeat = mustPlay),
        ) to emptyList()
    }

    sealed class AuthorityMove {
        abstract val seq: Long

        data class RoundDeal(
            val round: Int,
            val dealerIndex: Int,
            val hostSeatIndex: Int,
            val keepHistory: Boolean,
            val wave1BySeatIndex: Map<Int, List<Card>>,
            val playerNamesBySeatIndex: Map<Int, String>,
            val teamXName: String,
            val teamYName: String,
            val remoteHumanIndices: Set<Int>,
            override val seq: Long,
            // Match target for redacted deals (no seed packet to carry
            // it). 0 = unspecified (legacy packets).
            val targetScore: Int = 0,
        ) : AuthorityMove()

        data class Bid(
            val seatIndex: Int,
            val bid: Int,
            override val seq: Long,
        ) : AuthorityMove()

        data class Pass(
            val seatIndex: Int,
            override val seq: Long,
        ) : AuthorityMove()

        data class HideTrump(
            val seatIndex: Int,
            override val seq: Long,
        ) : AuthorityMove()

        data class Wave23Deal(
            val round: Int,
            val cards32: List<Card>,
            override val seq: Long,
        ) : AuthorityMove()

        data class PlayCard(
            val seatIndex: Int,
            val cardCode: String,
            val isShowTrump: Boolean,
            override val seq: Long,
        ) : AuthorityMove()

        data class ShowTrump(
            val seatIndex: Int,
            val hiddenCardCode: String,
            override val seq: Long,
        ) : AuthorityMove()

        data class HostMigrate(
            val newHostSeatIndex: Int,
            val newHostId: String,
            override val seq: Long,
        ) : AuthorityMove()
    }

    fun encodeShortCardCode(card: Card): String {
        val rankStr = when (card.rank) {
            14 -> "A"
            13 -> "K"
            12 -> "Q"
            11 -> "J"
            else -> card.rank.toString()
        }
        val suitChar = when (card.suit) {
            Suit.SPADES -> "S"
            Suit.HEARTS -> "H"
            Suit.CLUBS -> "C"
            Suit.DIAMONDS -> "D"
        }
        return "$rankStr$suitChar"
    }

    fun decodeShortCardCode(code: String): Card? {
        val clean = code.trim().uppercase()
        if (clean.length < 2) return null
        val suit = when (clean.last()) {
            'S' -> Suit.SPADES
            'H' -> Suit.HEARTS
            'C' -> Suit.CLUBS
            'D' -> Suit.DIAMONDS
            else -> return null
        }
        val rankStr = clean.dropLast(1)
        val rank = when (rankStr) {
            "A" -> 14
            "K" -> 13
            "Q" -> 12
            "J" -> 11
            else -> rankStr.toIntOrNull()?.takeIf { it in 2..10 } ?: return null
        }
        return Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank)
    }

    fun encodeAuthorityMove(move: AuthorityMove): String = when (move) {
        is AuthorityMove.RoundDeal -> JSONObject().apply {
            put("t", "RDEAL")
            put("r", move.round)
            put("d", move.dealerIndex)
            put("hs", move.hostSeatIndex)
            put("kh", move.keepHistory)
            put("tx", move.teamXName)
            put("ty", move.teamYName)
            put("seq", move.seq)
            val w1Obj = JSONObject()
            move.wave1BySeatIndex.forEach { (idx, cards) ->
                w1Obj.put(idx.toString(), cards.joinToString(",") { encodeShortCardCode(it) })
            }
            put("w1", w1Obj)
            val pnObj = JSONObject()
            move.playerNamesBySeatIndex.forEach { (idx, name) -> pnObj.put(idx.toString(), name) }
            put("pn", pnObj)
            val rhArr = JSONArray()
            move.remoteHumanIndices.forEach { rhArr.put(it) }
            put("rh", rhArr)
            if (move.targetScore > 0) put("ts", move.targetScore.coerceIn(15, 500))
        }.toString()

        is AuthorityMove.Bid -> JSONObject().apply {
            put("t", "BID")
            put("s", move.seatIndex)
            put("b", move.bid)
            put("seq", move.seq)
        }.toString()

        is AuthorityMove.Pass -> JSONObject().apply {
            put("t", "PASS")
            put("s", move.seatIndex)
            put("seq", move.seq)
        }.toString()

        is AuthorityMove.HideTrump -> JSONObject().apply {
            put("t", "HIDE")
            put("s", move.seatIndex)
            put("seq", move.seq)
        }.toString()

        is AuthorityMove.Wave23Deal -> JSONObject().apply {
            put("t", "W23")
            put("r", move.round)
            put("c", move.cards32.joinToString(",") { encodeShortCardCode(it) })
            put("seq", move.seq)
        }.toString()

        is AuthorityMove.PlayCard -> JSONObject().apply {
            put("t", "PLAY")
            put("s", move.seatIndex)
            put("c", move.cardCode)
            put("st", move.isShowTrump)
            put("seq", move.seq)
        }.toString()

        is AuthorityMove.ShowTrump -> JSONObject().apply {
            put("t", "SHOW")
            put("s", move.seatIndex)
            put("c", move.hiddenCardCode)
            put("seq", move.seq)
        }.toString()

        is AuthorityMove.HostMigrate -> JSONObject().apply {
            put("t", "HOST_MIG")
            put("hs", move.newHostSeatIndex)
            put("hid", move.newHostId)
            put("seq", move.seq)
        }.toString()
    }

    fun decodeAuthorityMove(json: String): AuthorityMove? = runCatching {
        if (json.length > OnlineProtocol.MAX_PACKET_BYTES) return null
        val obj = JSONObject(json)
        val t = obj.optString("t")
        if (t.isBlank()) return null
        val seq = obj.optLong("seq", 0L)
        when (t) {
            "RDEAL" -> {
                val w1 = mutableMapOf<Int, List<Card>>()
                obj.optJSONObject("w1")?.let { wObj ->
                    for (idx in 0..3) {
                        val raw = wObj.optString(idx.toString())
                        if (raw.isNotBlank()) {
                            w1[idx] = raw.split(',').take(5)
                                .mapNotNull { decodeShortCardCode(it) }
                        }
                    }
                }
                val pn = mutableMapOf<Int, String>()
                obj.optJSONObject("pn")?.let { pObj ->
                    for (idx in 0..3) {
                        val name = pObj.optString(idx.toString())
                        if (name.isNotBlank()) pn[idx] = name.take(OnlineProtocol.MAX_NAME_CHARS)
                    }
                }
                val rh = mutableSetOf<Int>()
                obj.optJSONArray("rh")?.let { arr ->
                    for (i in 0 until minOf(arr.length(), 4)) {
                        arr.getInt(i).takeIf { it in 0..3 }?.let { rh.add(it) }
                    }
                }
                AuthorityMove.RoundDeal(
                    round = obj.optInt("r", 1).coerceIn(1, 10_000),
                    dealerIndex = obj.optInt("d", 0).coerceIn(0, 3),
                    hostSeatIndex = obj.optInt("hs", 0).coerceIn(0, 3),
                    keepHistory = obj.optBoolean("kh", false),
                    wave1BySeatIndex = w1,
                    playerNamesBySeatIndex = pn,
                    teamXName = obj.optString("tx", "Team X").take(32),
                    teamYName = obj.optString("ty", "Team Y").take(32),
                    remoteHumanIndices = rh,
                    seq = seq,
                    targetScore = obj.optInt("ts", 0).let { if (it > 0) it.coerceIn(15, 500) else 0 },
                )
            }
            "BID" -> AuthorityMove.Bid(
                seatIndex = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
                bid = obj.getInt("b").takeIf { it in 7..13 } ?: return null,
                seq = seq,
            )
            "PASS" -> AuthorityMove.Pass(
                seatIndex = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
                seq = seq,
            )
            "HIDE" -> AuthorityMove.HideTrump(
                seatIndex = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
                seq = seq,
            )
            "W23" -> AuthorityMove.Wave23Deal(
                round = obj.optInt("r", 1).coerceIn(1, 10_000),
                cards32 = obj.optString("c").split(',').take(32)
                    .mapNotNull { decodeShortCardCode(it) },
                seq = seq,
            )
            "PLAY" -> AuthorityMove.PlayCard(
                seatIndex = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
                cardCode = obj.getString("c").take(8),
                isShowTrump = obj.optBoolean("st", false),
                seq = seq,
            )
            "SHOW" -> AuthorityMove.ShowTrump(
                seatIndex = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
                hiddenCardCode = obj.getString("c").take(8),
                seq = seq,
            )
            "HOST_MIG" -> AuthorityMove.HostMigrate(
                newHostSeatIndex = obj.getInt("hs").takeIf { it in 0..3 } ?: return null,
                newHostId = obj.getString("hid").take(128),
                seq = seq,
            )
            else -> null
        }
    }.getOrNull()

    /**
     * Encodes a pure `EngineAction` into a compact `< 60 byte` JSON wire
     * packet. Host emission redacts StartRound/SelectTrump/RevealTrump to
     * authority moves on BOTH channels (H2) — the SR seed / TRUMP card
     * forms below are never sent to guests; they remain only for local
     * action-history encoding. Bid/Pass/Play/Collect carry no secret.
     */
    fun encodeEngineAction(action: EngineAction, seq: Long = 0L): String = when (action) {
        is EngineAction.StartRound -> JSONObject().apply {
            put("t", "SR")
            put("sd", action.seed)
            put("d", action.dealerSeat)
            if (action.targetScore > 0) put("ts", action.targetScore.coerceIn(15, 500))
            if (action.roundNumber != 1) put("r", action.roundNumber)
            if (!action.keepHistory) put("kh", false)
            if (seq > 0L) put("seq", seq)
        }.toString()

        is EngineAction.PlaceBid -> JSONObject().apply {
            put("t", "BID")
            put("s", action.seat)
            put("b", action.bidAmount)
            if (seq > 0L) put("seq", seq)
        }.toString()

        is EngineAction.PassBid -> JSONObject().apply {
            put("t", "PASS")
            put("s", action.seat)
            if (seq > 0L) put("seq", seq)
        }.toString()

        is EngineAction.SelectTrump -> JSONObject().apply {
            put("t", "TRUMP")
            put("s", action.seat)
            val shortCard = action.cardId?.let(::decodeCompactCard)?.let(::encodeShortCardCode)
            if (shortCard != null) {
                put("c", shortCard)
            } else {
                put("u", action.suit.ordinal)
            }
            if (seq > 0L) put("seq", seq)
        }.toString()

        is EngineAction.RevealTrump -> JSONObject().apply {
            put("t", "SHOW")
            put("s", action.seat)
            if (seq > 0L) put("seq", seq)
        }.toString()

        is EngineAction.PlayCard -> JSONObject().apply {
            put("t", "PLAY")
            put("s", action.seat)
            put("c", encodeShortCardCode(action.card))
            if (seq > 0L) put("seq", seq)
        }.toString()

        is EngineAction.CollectTrick -> JSONObject().apply {
            put("t", "COL")
            if (seq > 0L) put("seq", seq)
        }.toString()
    }

    /**
     * Decodes a compact `< 60 byte` `EngineAction` wire packet (plus its monotonic `seq` number).
     */
    fun decodeEngineAction(json: String): Pair<Long, EngineAction>? = runCatching {
        if (json.length > OnlineProtocol.MAX_PACKET_BYTES) return null
        val obj = JSONObject(json)
        val t = obj.optString("t")
        if (t.isBlank()) return null
        val seq = obj.optLong("seq", 0L)
        val action: EngineAction = when (t) {
            "SR" -> EngineAction.StartRound(
                seed = obj.getLong("sd"),
                dealerSeat = obj.optInt("d", 0).coerceIn(0, 3),
                roundNumber = obj.optInt("r", 1).coerceIn(1, 10_000),
                targetScore = obj.optInt("ts", 0).let { if (it > 0) it.coerceIn(15, 500) else 0 },
                keepHistory = obj.optBoolean("kh", obj.optInt("r", 1) > 1),
            )
            "BID" -> EngineAction.PlaceBid(
                seat = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
                bidAmount = obj.getInt("b").takeIf { it in 7..13 } ?: return null,
            )
            "PASS" -> EngineAction.PassBid(
                seat = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
            )
            "TRUMP" -> {
                val seat = obj.getInt("s").takeIf { it in 0..3 } ?: return null
                val cardToken = obj.optString("c")
                val card = if (cardToken.isNotBlank()) decodeShortCardCode(cardToken) else null
                val suit = card?.suit
                    ?: Suit.entries.getOrNull(obj.optInt("u", 0))
                    ?: Suit.SPADES
                EngineAction.SelectTrump(
                    seat = seat,
                    suit = suit,
                    cardId = card?.id,
                )
            }
            "SHOW" -> EngineAction.RevealTrump(
                seat = obj.getInt("s").takeIf { it in 0..3 } ?: return null,
            )
            "PLAY" -> {
                val seat = obj.getInt("s").takeIf { it in 0..3 } ?: return null
                val card = decodeShortCardCode(obj.getString("c")) ?: return null
                EngineAction.PlayCard(
                    seat = seat,
                    card = card,
                )
            }
            "COL" -> EngineAction.CollectTrick
            else -> return null
        }
        seq to action
    }.getOrNull()

    fun encodeEngineActionHistory(actions: List<EngineAction>): String = JSONArray().apply {
        actions.forEachIndexed { idx, act ->
            put(encodeEngineAction(act, seq = (idx + 1).toLong()))
        }
    }.toString()

    fun decodeEngineActionHistory(json: String?): List<EngineAction> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            if (json.length > 262_144) return emptyList()
            val arr = JSONArray(json)
            if (arr.length() > 5_000) return emptyList()
            val result = ArrayList<EngineAction>(arr.length())
            for (i in 0 until arr.length()) {
                decodeEngineAction(arr.getString(i))?.second?.let { result.add(it) }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun encodeCompactCard(card: Card): String = "${card.suit.name.lowercase()}-${card.rank}"

    private fun decodeCardAny(raw: Any?): Card? {
        return when (raw) {
            is String -> decodeCompactCard(raw) ?: decodeShortCardCode(raw)
            is JSONObject -> decodeCard(raw)
            else -> null
        }
    }

    private fun decodeCompactCard(token: String): Card? {
        val parts = token.split('-')
        if (parts.size != 2) return null
        val suit = runCatching { Suit.valueOf(parts[0].uppercase()) }.getOrNull() ?: return null
        val rank = parts[1].toIntOrNull()?.takeIf { it in 2..14 } ?: return null
        return Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank)
    }

    private fun encodeCard(card: Card): JSONObject = JSONObject().apply {
        put("id", card.id)
        put("suit", card.suit.name)
        put("rank", card.rank)
    }

    private fun decodeCard(obj: JSONObject): Card {
        val suit = Suit.valueOf(obj.getString("suit"))
        val rank = obj.getInt("rank").takeIf { it in 2..14 }
            ?: throw IllegalArgumentException("rank out of range")
        // Id is derived, never trusted: a crafted id could duplicate a
        // real card or break hand identity checks. The one exception is
        // the masked-trump placeholder in offline saves, which must
        // stay masked (never become a real 2 of spades) on restore.
        val rawId = obj.optString("id")
        val id = if (rawId == "hidden-masked") rawId else "${suit.name.lowercase()}-$rank"
        return Card(id = id, suit = suit, rank = rank)
    }
}
