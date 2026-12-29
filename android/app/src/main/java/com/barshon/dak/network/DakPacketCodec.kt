package com.barshon.dak.network

import com.barshon.dak.BuildConfig
import com.barshon.dak.engine.SeatId
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zero-dependency JSON wire protocol using Android SDK `org.json`
 * shared by both Firebase Realtime Database (`OnlineRoomManager`)
 * and Offline Nearby Connections (`NearbyBluetoothManager`).
 */
/** Client packets, lobby sync, seat tokens and packet metadata extractors. */
object DakPacketCodec {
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
}
.getOrNull()}
