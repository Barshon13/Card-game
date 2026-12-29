package com.barshon.dak.network

import com.barshon.dak.engine.EngineAction
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.Suit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CanonicalMoveTest {

    @Test
    fun `gameplay client packets map to canonical engine moves`() {
        assertEquals(
            CanonicalMove.Engine(EngineAction.PlaceBid(seat = SeatId.WEST.seatIndex, bidAmount = 8)),
            DakPacketCodec.ClientPacket.Bid(SeatId.WEST, 8).toCanonicalMove(),
        )
        assertEquals(
            CanonicalMove.Engine(EngineAction.PassBid(seat = SeatId.NORTH.seatIndex)),
            DakPacketCodec.ClientPacket.Pass(SeatId.NORTH).toCanonicalMove(),
        )
        val hide = DakPacketCodec.ClientPacket.HideTrump(SeatId.EAST, "hearts-9").toCanonicalMove()
        assertEquals(
            CanonicalMove.Engine(
                EngineAction.SelectTrump(seat = SeatId.EAST.seatIndex, suit = Suit.HEARTS, cardId = "hearts-9"),
            ),
            hide,
        )
        val play = DakPacketCodec.ClientPacket.PlayCard(SeatId.SOUTH, "spades-14").toCanonicalMove()
        val action = (play as CanonicalMove.Engine).action as EngineAction.PlayCard
        assertEquals(SeatId.SOUTH.seatIndex, action.seat)
        assertEquals("spades-14", action.card.id)
        assertEquals(
            CanonicalMove.Engine(EngineAction.RevealTrump(seat = SeatId.WEST.seatIndex)),
            DakPacketCodec.ClientPacket.ShowTrump(SeatId.WEST).toCanonicalMove(),
        )
    }

    @Test
    fun `control packets and bad card ids are not moves`() {
        assertNull(DakPacketCodec.ClientPacket.QuickChat(SeatId.SOUTH, "hi").toCanonicalMove())
        assertNull(DakPacketCodec.ClientPacket.PlayCard(SeatId.SOUTH, "bogus").toCanonicalMove())
        assertNull(DakPacketCodec.ClientPacket.HideTrump(SeatId.SOUTH, "bogus-9").toCanonicalMove())
    }
}
