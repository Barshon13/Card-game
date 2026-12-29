package com.barshon.dak.network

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
/** Offline save / host-escrow serializer. */
object DakOfflineSaveCodec {
     /**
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
        // decode never trusts it blindly — DakResumeRepair.repairOfflineResume() completes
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
            cards.forEach { arr.put(DakCardCodec.encodeCard(it)) }
            handsObj.put(seat.name, arr)
        }
        obj.put("hands", handsObj)

        val deckArr = JSONArray()
        deckQueue.forEach { deckArr.put(DakCardCodec.encodeCard(it)) }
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
            put("hiddenCard", state.trump.hiddenCard?.let(DakCardCodec::encodeCard) ?: JSONObject.NULL)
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
            centerObj.put(seatIdx.toString(), DakCardCodec.encodeCard(card))
        }
        obj.put("centerTrickCards", centerObj)

        val playsArr = JSONArray()
        state.currentTrickPlays.forEach { play ->
            playsArr.put(JSONObject().apply {
                put("seat", play.seat.name)
                put("card", DakCardCodec.encodeCard(play.card))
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
                            put("card", DakCardCodec.encodeCard(p.card))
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
                put("card", DakCardCodec.encodeCard(play.card))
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
                    list.add(DakCardCodec.decodeCard(arr.getJSONObject(i)))
                }
            }
            handsMap[seat] = list
        }

        val deckList = mutableListOf<Card>()
        obj.optJSONArray("deckQueue")?.let { dArr ->
            for (i in 0 until dArr.length()) {
                deckList.add(DakCardCodec.decodeCard(dArr.getJSONObject(i)))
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
            val hiddenCard = if (!tObj.isNull("hiddenCard")) DakCardCodec.decodeCard(tObj.getJSONObject("hiddenCard")) else null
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
                if (idx in 0..3) centerMap[idx] = DakCardCodec.decodeCard(cObj.getJSONObject(key))
            }
        }

        val plays = mutableListOf<TrickPlay>()
        obj.optJSONArray("currentTrickPlays")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                plays.add(TrickPlay(SeatId.valueOf(p.getString("seat")), DakCardCodec.decodeCard(p.getJSONObject("card"))))
            }
        }

        val lastTrick = obj.optJSONObject("lastCompletedTrick")?.let { lt ->
            val ltPlays = mutableListOf<TrickPlay>()
            val arr = lt.getJSONArray("plays")
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                ltPlays.add(TrickPlay(SeatId.valueOf(p.getString("seat")), DakCardCodec.decodeCard(p.getJSONObject("card"))))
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
        val repaired = DakResumeRepair.repairOfflineResume(restoredState, deckList) ?: return null
        DecodedOfflineSave(repaired.first, repaired.second, extras)
    }.getOrNull()

    private fun decodeOfflineSaveExtras(obj: JSONObject): OfflineSaveExtras {
        val plays = mutableListOf<TrickPlay>()
        obj.optJSONArray("playedHistory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                plays.add(TrickPlay(SeatId.valueOf(p.getString("seat")), DakCardCodec.decodeCard(p.getJSONObject("card"))))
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
}
