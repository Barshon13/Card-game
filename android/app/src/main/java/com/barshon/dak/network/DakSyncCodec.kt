package com.barshon.dak.network

import com.barshon.dak.engine.ActiveTurnTimer
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.BidEntry
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.LastCompletedTrick
import com.barshon.dak.engine.MatchMode
import com.barshon.dak.engine.RevealStage
import com.barshon.dak.engine.RoundHistoryEntry
import com.barshon.dak.engine.RoundScoreResult
import com.barshon.dak.engine.SeatId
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
        ) : ClientPacket()
        data class Bid(val seat: SeatId, val amount: Int) : ClientPacket()
        data class Pass(val seat: SeatId) : ClientPacket()
        data class HideTrump(val seat: SeatId, val cardId: String) : ClientPacket()
        data class PlayCard(val seat: SeatId, val cardId: String) : ClientPacket()
        data class ShowTrump(val seat: SeatId) : ClientPacket()
        data class QuickChat(val seat: SeatId, val text: String) : ClientPacket()
        data class RematchVote(val seat: SeatId) : ClientPacket()
    }

    fun encodeClientPacket(packet: ClientPacket, sentServerTs: Long = 0L): String {
        val obj = JSONObject()
        if (sentServerTs > 0L) {
            obj.put("ts", sentServerTs)
        }
        when (packet) {
            is ClientPacket.JoinHello -> {
                obj.put("type", "JOIN_HELLO")
                obj.put("playerId", packet.playerId)
                obj.put("playerName", packet.playerName)
                obj.put("username", packet.playerName)
                if (!packet.avatarBase64.isNullOrBlank()) {
                    obj.put("avatarBase64", packet.avatarBase64)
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
        }
        return obj.toString()
    }

    fun extractClientPacketTs(json: String): Long = runCatching {
        JSONObject(json).optLong("ts", 0L)
    }.getOrDefault(0L)

    fun extractHostServerTs(json: String): Long = runCatching {
        JSONObject(json).optLong("hostServerTs", 0L)
    }.getOrDefault(0L)

    fun decodeClientPacket(json: String): ClientPacket? = runCatching {
        val obj = JSONObject(json)
        when (obj.optString("type")) {
            "JOIN_HELLO", "JOIN" -> ClientPacket.JoinHello(
                playerId = obj.optString("playerId").ifBlank { "peer_${obj.optString("username", "friend")}" },
                playerName = obj.optString("playerName").ifBlank { obj.optString("username", "Friend") },
                avatarBase64 = obj.optString("avatarBase64").takeIf { it.isNotBlank() && it != "null" },
            )
            "BID" -> ClientPacket.Bid(
                seat = SeatId.valueOf(obj.getString("seat")),
                amount = obj.getInt("amount"),
            )
            "PASS" -> ClientPacket.Pass(seat = SeatId.valueOf(obj.getString("seat")))
            "HIDE_TRUMP" -> ClientPacket.HideTrump(
                seat = SeatId.valueOf(obj.getString("seat")),
                cardId = obj.getString("cardId"),
            )
            "PLAY_CARD" -> ClientPacket.PlayCard(
                seat = SeatId.valueOf(obj.getString("seat")),
                cardId = obj.getString("cardId"),
            )
            "SHOW_TRUMP" -> ClientPacket.ShowTrump(seat = SeatId.valueOf(obj.getString("seat")))
            "QUICK_CHAT" -> ClientPacket.QuickChat(
                seat = SeatId.valueOf(obj.getString("seat")),
                text = obj.getString("text"),
            )
            "REMATCH_VOTE" -> ClientPacket.RematchVote(seat = SeatId.valueOf(obj.getString("seat")))
            else -> null
        }
    }.getOrNull()

    data class LobbySyncPayload(
        val format: com.barshon.dak.engine.PrivateFormat,
        val teamXName: String,
        val teamYName: String,
        val joinedSeats: Map<SeatId, String>,
        val presence: Map<SeatId, Boolean>,
        val assignedSeatsByPlayerId: Map<String, SeatId>,
        val seatAvatars: Map<SeatId, String> = emptyMap(),
    )

    fun encodeLobbySync(payload: LobbySyncPayload): String {
        val obj = JSONObject()
        obj.put("type", "LOBBY_SYNC")
        obj.put("format", payload.format.name)
        obj.put("teamXName", payload.teamXName)
        obj.put("teamYName", payload.teamYName)
        val seatsObj = JSONObject()
        payload.joinedSeats.forEach { (seat, name) -> seatsObj.put(seat.name, name) }
        obj.put("joinedSeats", seatsObj)
        val presenceObj = JSONObject()
        payload.presence.forEach { (seat, online) -> presenceObj.put(seat.name, online) }
        obj.put("presence", presenceObj)
        val assignedObj = JSONObject()
        payload.assignedSeatsByPlayerId.forEach { (pid, seat) -> assignedObj.put(pid, seat.name) }
        obj.put("assignedSeats", assignedObj)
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
        val teamX = obj.optString("teamXName", "Team X")
        val teamY = obj.optString("teamYName", "Team Y")
        val joined = mutableMapOf<SeatId, String>()
        obj.optJSONObject("joinedSeats")?.let { sObj ->
            for (seat in SeatId.entries) {
                if (sObj.has(seat.name)) joined[seat] = sObj.getString(seat.name)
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
            while (keys.hasNext()) {
                val pid = keys.next()
                runCatching { SeatId.valueOf(aObj.getString(pid)) }.getOrNull()?.let { assigned[pid] = it }
            }
        }
        val avatars = mutableMapOf<SeatId, String>()
        obj.optJSONObject("seatAvatars")?.let { avObj ->
            for (seat in SeatId.entries) {
                avObj.optString(seat.name).takeIf { it.isNotBlank() && it != "null" }?.let {
                    avatars[seat] = it
                }
            }
        }
        LobbySyncPayload(format, teamX, teamY, joined, presence, assigned, avatars)
    }.getOrNull()

    fun encodeDeckList(cards: List<Card>): String = JSONArray().apply {
        cards.forEach { put(encodeCard(it)) }
    }.toString()

    fun decodeDeckList(json: String): List<Card>? = runCatching {
        val arr = JSONArray(json)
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
        obj.optString("reason", "A player left the match").ifBlank { "A player left the match" }
    }.getOrNull()

    fun extractStateVersion(json: String): Long = runCatching {
        JSONObject(json).optLong("stateVersion", 0L)
    }.getOrDefault(0L)

    /**
     * Serializes sanitized public game state (never leaks opponent hands or unrevealed trump card).
     * When `includeStaticMeta` is false, omits static playerNames/teamNames/roundHistory to keep packets minimal.
     */
    fun encodeSanitizedPublicState(
        state: DakUiState,
        includeStaticMeta: Boolean = true,
        hostServerTs: Long = 0L,
    ): String {
        val obj = JSONObject()
        obj.put("type", "PUBLIC_STATE")
        obj.put("stateVersion", state.stateVersion)
        obj.put("turnStartTimestamp", state.turnStartTimestamp)
        if (hostServerTs > 0L) {
            obj.put("hostServerTs", hostServerTs)
        }
        obj.put("roundSummaryDeadlineMs", state.roundSummaryDeadlineMs)
        obj.put("isTrickResolving", state.isTrickResolving)
        obj.put("phase", state.phase.name)
        obj.put("roundNumber", state.roundNumber)
        obj.put("dealerSeat", state.dealerSeat.name)
        obj.put("currentBidderIndex", state.currentBidderIndex)
        obj.put("highestBid", state.highestBid ?: JSONObject.NULL)
        obj.put("highestBidder", state.highestBidder?.name ?: JSONObject.NULL)
        obj.put("activeTurnSeat", state.activeTurnSeat?.name ?: JSONObject.NULL)
        obj.put("trickNumber", state.trickNumber)
        obj.put("leadSuit", state.leadSuit?.name ?: JSONObject.NULL)
        obj.put("matchWinnerTeam", state.matchWinnerTeam?.name ?: JSONObject.NULL)

        val rematchArr = JSONArray()
        state.rematchRequestedBySeats.forEach { rematchArr.put(it.name) }
        obj.put("rematchVotes", rematchArr)

        val remoteHumansArr = JSONArray()
        state.remoteHumanSeats.forEach { remoteHumansArr.put(it.name) }
        obj.put("remoteHumanSeats", remoteHumansArr)

        val pingsObj = JSONObject()
        state.peerPingMs.forEach { (seat, ms) -> pingsObj.put(seat.name, ms) }
        obj.put("peerPingMs", pingsObj)

        val deadlinesObj = JSONObject()
        state.peerDisconnectDeadlinesMs.forEach { (seat, deadline) -> deadlinesObj.put(seat.name, deadline) }
        obj.put("peerDisconnectDeadlinesMs", deadlinesObj)

        if (includeStaticMeta) {
            val namesObj = JSONObject()
            state.playerNames.forEach { (seat, name) -> namesObj.put(seat.name, name) }
            obj.put("playerNames", namesObj)

            val teamsObj = JSONObject()
            state.teamNames.forEach { (team, name) -> teamsObj.put(team.name, name) }
            obj.put("teamNames", teamsObj)

            if (state.seatAvatarBase64.isNotEmpty()) {
                val avatarsObj = JSONObject()
                state.seatAvatarBase64.forEach { (seat, b64) ->
                    if (b64.isNotBlank()) avatarsObj.put(seat.name, b64)
                }
                obj.put("seatAvatarBase64", avatarsObj)
            }
        }

        val countsObj = JSONObject()
        state.hands.forEach { (seat, cards) -> countsObj.put(seat.name, cards.size) }
        obj.put("handCounts", countsObj)

        if (state.phase == GamePhase.DEALING_WAVE_1 || state.phase == GamePhase.BIDDING || includeStaticMeta) {
            val biddingOrderArr = JSONArray()
            state.biddingOrder.forEach { biddingOrderArr.put(it.name) }
            obj.put("biddingOrder", biddingOrderArr)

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
        }

        val trumpObj = JSONObject().apply {
            put("isRevealed", state.trump.isRevealed)
            put("hiddenBy", state.trump.hiddenBy?.name ?: JSONObject.NULL)
            put("revealedBy", state.trump.revealedBy?.name ?: JSONObject.NULL)
            put("mustPlayRevealerSeat", state.trump.mustPlayRevealerSeat?.name ?: JSONObject.NULL)
            put("revealStage", state.trump.revealStage.name)
            put("cardInCenterSlot", state.trump.cardInCenterSlot)
            put("hasHiddenCard", state.trump.hiddenCard != null)
            // Strict sanitization: expose suit & exact card ONLY once revealed
            if (state.trump.isRevealed && state.trump.hiddenCard != null) {
                put("suit", state.trump.suit?.name ?: state.trump.hiddenCard.suit.name)
                put("revealedCard", encodeCard(state.trump.hiddenCard))
            }
        }
        obj.put("trump", trumpObj)

        val centerObj = JSONObject()
        state.centerTrickCards.forEach { (seatIdx, card) ->
            centerObj.put(seatIdx.toString(), encodeCard(card))
        }
        obj.put("centerTrickCards", centerObj)

        val playsArr = JSONArray()
        state.currentTrickPlays.forEach { play ->
            playsArr.put(
                JSONObject().apply {
                    put("seat", play.seat.name)
                    put("card", encodeCard(play.card))
                },
            )
        }
        obj.put("currentTrickPlays", playsArr)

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
            val historyArr = JSONArray()
            state.roundHistory.forEach { h ->
                historyArr.put(
                    JSONObject().apply {
                        put("roundNumber", h.roundNumber)
                        put("bid", h.bid)
                        put("callingTeam", h.callingTeam.name)
                        put("trumpSuit", h.trumpSuit?.name ?: JSONObject.NULL)
                        put("deltaX", h.deltaX)
                        put("deltaY", h.deltaY)
                    },
                )
            }
            obj.put("roundHistory", historyArr)
        }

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

        state.turnTimer?.let { timer ->
            obj.put(
                "turnTimer",
                JSONObject().apply {
                    put("seat", timer.seat.name)
                    put("totalSeconds", timer.totalSeconds)
                    put("turnKey", timer.turnKey)
                    put("turnStartTimestamp", timer.turnStartTimestamp)
                },
            )
        }

        return obj.toString()
    }

    fun encodePrivateHand(seat: SeatId, cards: List<Card>): String {
        val obj = JSONObject()
        obj.put("type", "PRIVATE_HAND")
        obj.put("seat", seat.name)
        val arr = JSONArray()
        cards.forEach { arr.put(encodeCard(it)) }
        obj.put("cards", arr)
        return obj.toString()
    }

    fun decodePrivateHand(json: String): Pair<SeatId, List<Card>>? = runCatching {
        val obj = JSONObject(json)
        val seat = SeatId.valueOf(obj.getString("seat"))
        val arr = obj.getJSONArray("cards")
        val cards = mutableListOf<Card>()
        for (i in 0 until arr.length()) {
            cards.add(decodeCard(arr.getJSONObject(i)))
        }
        seat to cards
    }.getOrNull()

    /**
     * Merges sanitized Host public state into a Client's UI state (preserving the Client's own private hand).
     */
    fun applySanitizedPublicState(
        current: DakUiState,
        json: String,
        localSeat: SeatId,
    ): DakUiState = runCatching {
        val obj = JSONObject(json)
        if (obj.optString("type") != "PUBLIC_STATE") return current

        val namesObj = obj.optJSONObject("playerNames")
        val names = if (namesObj != null) {
            SeatId.entries.associateWith { seat ->
                namesObj.optString(seat.name, current.playerNames[seat] ?: seat.name)
            }
        } else {
            current.playerNames
        }
        val teamsObj = obj.optJSONObject("teamNames")
        val teams = if (teamsObj != null) {
            mapOf(
                TeamId.X to teamsObj.optString("X", current.teamNames[TeamId.X] ?: "Team X"),
                TeamId.Y to teamsObj.optString("Y", current.teamNames[TeamId.Y] ?: "Team Y"),
            )
        } else {
            current.teamNames
        }
        val avatarsObj = obj.optJSONObject("seatAvatarBase64")
        val syncedAvatars = if (avatarsObj != null) {
            mutableMapOf<SeatId, String>().apply {
                for (seat in SeatId.entries) {
                    avatarsObj.optString(seat.name).takeIf { it.isNotBlank() && it != "null" }?.let {
                        put(seat, it)
                    }
                }
                current.localAvatarBase64?.takeIf { it.isNotBlank() }?.let { put(localSeat, it) }
            }
        } else {
            current.seatAvatarBase64
        }

        val orderArr = obj.optJSONArray("biddingOrder")
        val order = if (orderArr != null) {
            mutableListOf<SeatId>().apply {
                for (i in 0 until orderArr.length()) {
                    add(SeatId.valueOf(orderArr.getString(i)))
                }
            }
        } else {
            current.biddingOrder
        }

        val bidsObj = obj.optJSONObject("bids")
        val bidsMap = if (bidsObj != null) {
            mutableMapOf<SeatId, BidEntry>().apply {
                for (seat in SeatId.entries) {
                    bidsObj.optJSONObject(seat.name)?.let { e ->
                        put(
                            seat,
                            BidEntry(
                                seat = seat,
                                action = BidActionType.valueOf(e.getString("action")),
                                amount = if (e.isNull("amount")) null else e.getInt("amount"),
                                isAutoSeven = e.optBoolean("isAutoSeven", false),
                            ),
                        )
                    }
                }
            }
        } else {
            current.bids
        }

        val trumpObj = obj.optJSONObject("trump")
        val isRevealed = trumpObj?.optBoolean("isRevealed", false) ?: false
        val revealedCard = if (isRevealed && trumpObj?.has("revealedCard") == true) {
            decodeCard(trumpObj.getJSONObject("revealedCard"))
        } else {
            null
        }
        val hasHiddenCard = trumpObj?.optBoolean("hasHiddenCard", false) ?: false
        val placeholderHidden = if (!isRevealed && hasHiddenCard) {
            Card(id = "hidden-masked", suit = Suit.SPADES, rank = 2)
        } else {
            revealedCard
        }

        val trumpState = TrumpState(
            hiddenCard = placeholderHidden,
            hiddenBy = trumpObj?.optString("hiddenBy")?.takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            isRevealed = isRevealed,
            revealedBy = trumpObj?.optString("revealedBy")?.takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            mustPlayRevealerSeat = trumpObj?.optString("mustPlayRevealerSeat")?.takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            revealStage = trumpObj?.optString("revealStage")?.let { runCatching { RevealStage.valueOf(it) }.getOrNull() }
                ?: RevealStage.NONE,
            isAnimatingReveal = false,
            cardInCenterSlot = trumpObj?.optBoolean("cardInCenterSlot", false) ?: false,
            suit = trumpObj?.optString("suit")?.takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
        )

        val centerMap = mutableMapOf<Int, Card>()
        obj.optJSONObject("centerTrickCards")?.let { cObj ->
            val keys = cObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val idx = key.toIntOrNull() ?: continue
                if (idx in 0..3) {
                    centerMap[idx] = decodeCard(cObj.getJSONObject(key))
                }
            }
        }

        val plays = mutableListOf<TrickPlay>()
        val seenPlaySeats = mutableSetOf<Int>()
        obj.optJSONArray("currentTrickPlays")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val seat = SeatId.valueOf(item.getString("seat"))
                val card = decodeCard(item.getJSONObject("card"))
                if (seenPlaySeats.add(seat.seatIndex)) {
                    plays.add(TrickPlay(seat, card))
                    if (seat.seatIndex !in centerMap) {
                        centerMap[seat.seatIndex] = card
                    }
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
                for (i in 0 until historyArr.length()) {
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

        val timer = obj.optJSONObject("turnTimer")?.let { t ->
            ActiveTurnTimer(
                seat = SeatId.valueOf(t.getString("seat")),
                totalSeconds = t.optInt("totalSeconds", 20),
                turnKey = t.getString("turnKey"),
                turnStartTimestamp = t.optLong("turnStartTimestamp", obj.optLong("turnStartTimestamp", 0L)),
            )
        }

        val tricksObj = obj.optJSONObject("roundTricksWon")
        val ptsObj = obj.optJSONObject("cumulativePoints")
        val isTrickResolving = obj.optBoolean("isTrickResolving", trickRes != null)
        val winnerTeam = obj.optString("matchWinnerTeam")
            .takeIf { it.isNotEmpty() && it != "null" }
            ?.let { runCatching { TeamId.valueOf(it) }.getOrNull() }
        val rematchVotes = mutableSetOf<SeatId>().apply {
            obj.optJSONArray("rematchVotes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    runCatching { SeatId.valueOf(arr.getString(i)) }.getOrNull()?.let { add(it) }
                }
            }
        }
        val remoteHumans = obj.optJSONArray("remoteHumanSeats")?.let { arr ->
            mutableSetOf<SeatId>().apply {
                for (i in 0 until arr.length()) {
                    runCatching { SeatId.valueOf(arr.getString(i)) }.getOrNull()?.let { add(it) }
                }
            }
        } ?: current.remoteHumanSeats

        val mergedPings = current.peerPingMs.toMutableMap()
        obj.optJSONObject("peerPingMs")?.let { pObj ->
            for (seat in SeatId.entries) {
                if (pObj.has(seat.name)) {
                    mergedPings[seat] = pObj.optInt(seat.name, 65).coerceIn(1, 3000)
                }
            }
        }

        val deadlinesMap = mutableMapOf<SeatId, Long>()
        obj.optJSONObject("peerDisconnectDeadlinesMs")?.let { dObj ->
            for (seat in SeatId.entries) {
                if (dObj.has(seat.name)) {
                    val dl = dObj.optLong(seat.name, 0L)
                    if (dl > 0L) deadlinesMap[seat] = dl
                }
            }
        }

        current.copy(
            stateVersion = obj.optLong("stateVersion", current.stateVersion),
            turnStartTimestamp = obj.optLong("turnStartTimestamp", current.turnStartTimestamp),
            roundSummaryDeadlineMs = obj.optLong("roundSummaryDeadlineMs", 0L),
            isWaitingForHostAck = false,
            isTrickResolving = isTrickResolving,
            phase = GamePhase.valueOf(obj.getString("phase")),
            roundNumber = obj.optInt("roundNumber", current.roundNumber),
            dealerSeat = SeatId.valueOf(obj.getString("dealerSeat")),
            playerNames = names,
            teamNames = teams,
            seatAvatarBase64 = syncedAvatars,
            biddingOrder = order,
            currentBidderIndex = obj.optInt("currentBidderIndex", 0),
            bids = bidsMap,
            highestBid = if (obj.isNull("highestBid")) null else obj.optInt("highestBid"),
            highestBidder = obj.optString("highestBidder").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            activeTurnSeat = obj.optString("activeTurnSeat").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            trickNumber = obj.optInt("trickNumber", 0),
            leadSuit = obj.optString("leadSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
            trump = trumpState,
            centerTrickCards = centerMap,
            currentTrickPlays = plays,
            trickResolution = trickRes,
            roundTricksWon = mapOf(
                TeamId.X to (tricksObj?.optInt("X", 0) ?: 0),
                TeamId.Y to (tricksObj?.optInt("Y", 0) ?: 0),
            ),
            cumulativePoints = mapOf(
                TeamId.X to (ptsObj?.optInt("X", 0) ?: 0),
                TeamId.Y to (ptsObj?.optInt("Y", 0) ?: 0),
            ),
            roundHistory = history,
            matchWinnerTeam = winnerTeam,
            rematchRequestedBySeats = rematchVotes,
            remoteHumanSeats = remoteHumans,
            peerPingMs = mergedPings,
            peerDisconnectDeadlinesMs = deadlinesMap,
            lastCompletedTrick = lastTrick,
            turnTimer = timer,
            hands = current.hands.toMutableMap().apply {
                // Keep local seat's private hand untouched
                this[localSeat] = current.hands[localSeat].orEmpty()
            },
        )
    }.getOrDefault(current)

    /**
     * Full Offline Match Local Save Serializer (hands, deckQueue, scores, trump, center trick, bids, history).
     */
    fun encodeFullOfflineMatch(state: DakUiState, deckQueue: List<Card>): String {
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
            put("mustPlayRevealerSeat", state.trump.mustPlayRevealerSeat?.name ?: JSONObject.NULL)
            put("revealStage", state.trump.revealStage.name)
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

        return obj.toString()
    }

    fun decodeFullOfflineMatch(
        json: String,
        baseState: DakUiState,
    ): Pair<DakUiState, List<Card>>? = runCatching {
        val obj = JSONObject(json)
        val phase = GamePhase.valueOf(obj.getString("phase"))
        if (phase == GamePhase.TITLE) return null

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
                mustPlayRevealerSeat = tObj.optString("mustPlayRevealerSeat").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
                revealStage = tObj.optString("revealStage").let { runCatching { RevealStage.valueOf(it) }.getOrNull() }
                    ?: RevealStage.NONE,
                isAnimatingReveal = false,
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
            highestBid = if (obj.isNull("highestBid")) null else obj.optInt("highestBid"),
            highestBidder = obj.optString("highestBidder").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            activeTurnSeat = obj.optString("activeTurnSeat").takeIf { it.isNotEmpty() && it != "null" }?.let(SeatId::valueOf),
            selectedCardId = null,
            trump = trumpState,
            isWaitingForHostAck = false,
            isTrickResolving = false,
            isPaused = false,
            offlinePauseMenuOpen = false,
            offlineResumePromptOpen = false,
            trickNumber = obj.optInt("trickNumber", 0),
            leadSuit = obj.optString("leadSuit").takeIf { it.isNotEmpty() && it != "null" }?.let(Suit::valueOf),
            centerTrickCards = centerMap,
            currentTrickPlays = plays,
            lastCompletedTrick = lastTrick,
            trickResolution = null,
            roundTricksWon = mapOf(
                TeamId.X to (tricksObj?.optInt("X", 0) ?: 0),
                TeamId.Y to (tricksObj?.optInt("Y", 0) ?: 0),
            ),
            cumulativePoints = mapOf(
                TeamId.X to (ptsObj?.optInt("X", 0) ?: 0),
                TeamId.Y to (ptsObj?.optInt("Y", 0) ?: 0),
            ),
            roundHistory = history,
            lastRoundScore = lastScore,
            turnTimer = null,
        )
        restoredState to deckList
    }.getOrNull()

    private fun encodeCard(card: Card): JSONObject = JSONObject().apply {
        put("id", card.id)
        put("suit", card.suit.name)
        put("rank", card.rank)
    }

    private fun decodeCard(obj: JSONObject): Card = Card(
        id = obj.getString("id"),
        suit = Suit.valueOf(obj.getString("suit")),
        rank = obj.getInt("rank"),
    )
}
