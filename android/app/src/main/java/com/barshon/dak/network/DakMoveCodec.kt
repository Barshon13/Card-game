package com.barshon.dak.network

import com.barshon.dak.engine.Card
import com.barshon.dak.engine.EngineAction
import com.barshon.dak.engine.Suit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zero-dependency JSON wire protocol using Android SDK `org.json`
 * shared by both Firebase Realtime Database (`OnlineRoomManager`)
 * and Offline Nearby Connections (`NearbyBluetoothManager`).
 */
/** Authority moves + engine-action wire codec. */
object DakMoveCodec {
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
                w1Obj.put(idx.toString(), cards.joinToString(",") { DakCardCodec.encodeShortCardCode(it) })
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
            put("c", move.cards32.joinToString(",") { DakCardCodec.encodeShortCardCode(it) })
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
                                .mapNotNull { DakCardCodec.decodeShortCardCode(it) }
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
                    .mapNotNull { DakCardCodec.decodeShortCardCode(it) },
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
            val shortCard = action.cardId?.let(DakCardCodec::decodeCompactCard)?.let(DakCardCodec::encodeShortCardCode)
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
            put("c", DakCardCodec.encodeShortCardCode(action.card))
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
                val card = if (cardToken.isNotBlank()) DakCardCodec.decodeShortCardCode(cardToken) else null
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
                val card = DakCardCodec.decodeShortCardCode(obj.getString("c")) ?: return null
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
}
