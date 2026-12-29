package com.barshon.dak.network

import com.barshon.dak.engine.EngineAction
import com.barshon.dak.engine.Suit

/**
 * Canonical inbound move: the single entry type for applying a remote
 * gameplay move. Engine actions go through the pure reducer;
 * authority-only moves (deal waves, redacted show-trump, host
 * migration) carry host-only data the reducer cannot derive, so they
 * keep their own apply path behind this seam. Animation/pacing stays
 * in the ViewModel, outside the reducer.
 */
sealed interface CanonicalMove {
    data class Engine(val action: EngineAction) : CanonicalMove
    data class Authority(val move: DakMoveCodec.AuthorityMove) : CanonicalMove
}

/**
 * Gameplay [DakPacketCodec.ClientPacket] -> canonical engine move, or
 * null for lobby/chat/control packets (not moves) and unparseable
 * card ids.
 */
fun DakPacketCodec.ClientPacket.toCanonicalMove(): CanonicalMove? = when (this) {
    is DakPacketCodec.ClientPacket.Bid ->
        CanonicalMove.Engine(EngineAction.PlaceBid(seat = seat.seatIndex, bidAmount = amount))
    is DakPacketCodec.ClientPacket.Pass ->
        CanonicalMove.Engine(EngineAction.PassBid(seat = seat.seatIndex))
    is DakPacketCodec.ClientPacket.HideTrump -> {
        val suit = Suit.entries.firstOrNull { cardId.startsWith(it.name.lowercase() + "-") }
        suit?.let {
            CanonicalMove.Engine(
                EngineAction.SelectTrump(seat = seat.seatIndex, suit = it, cardId = cardId),
            )
        }
    }
    is DakPacketCodec.ClientPacket.PlayCard ->
        DakCardCodec.decodeCompactCard(cardId)?.let { card ->
            CanonicalMove.Engine(EngineAction.PlayCard(seat = seat.seatIndex, card = card))
        }
    is DakPacketCodec.ClientPacket.ShowTrump ->
        CanonicalMove.Engine(EngineAction.RevealTrump(seat = seat.seatIndex))
    else -> null
}
