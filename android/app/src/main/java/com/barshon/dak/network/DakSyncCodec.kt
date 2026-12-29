package com.barshon.dak.network

import com.barshon.dak.engine.ActiveTurnTimer
import com.barshon.dak.engine.BidActionType
import com.barshon.dak.engine.BidEntry
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakRules
import com.barshon.dak.engine.DakUiState
import com.barshon.dak.engine.GamePhase
import com.barshon.dak.engine.LastCompletedTrick
import com.barshon.dak.engine.RevealStage
import com.barshon.dak.engine.RoundHistoryEntry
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
/** Sanitized public state + private-hand sync codec. */
object DakSyncCodec {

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
                    realHidden?.let { put("revealedCard", DakCardCodec.encodeCompactCard(it)) }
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
                        put("c", DakCardCodec.encodeCompactCard(play.card))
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
                        put("c", DakCardCodec.encodeCompactCard(card))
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
                                put("c", DakCardCodec.encodeCompactCard(p.card))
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
        cards.take(13).forEach { arr.put(DakCardCodec.encodeCompactCard(it)) }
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
            DakCardCodec.decodeCardAny(arr.get(i))?.let { card ->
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
            com.barshon.dak.engine.DakRules.getOrderStartingRightOf(dealerSeat)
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
            DakCardCodec.decodeCardAny(trumpObj.get("revealedCard"))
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
                    DakCardCodec.decodeCardAny(cObj.get(key))?.let { centerMap[idx] = it }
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
                val card = DakCardCodec.decodeCardAny(rawCard) ?: continue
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
                val card = DakCardCodec.decodeCardAny(rawCard) ?: continue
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
        val proxySeats = DakPacketCodec.extractProxySeats(json)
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

}
