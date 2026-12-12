package com.barshon.dak.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit P1-7/P1-8 + FCM allowlist + leaderboard normalization. */
class BluetoothProtocolTest {

    @Test
    fun guestCannotSendHostOnlyPackets() {
        for (type in BluetoothProtocol.HOST_ONLY_TYPES) {
            assertFalse("guest must not send $type", BluetoothProtocol.isPacketAllowedForRole(true, type))
            assertTrue("guest may receive $type", BluetoothProtocol.isPacketAllowedForRole(false, type))
        }
        // Authority moves (compact `t`) are host-only too.
        assertFalse(BluetoothProtocol.isPacketAllowedForRole(true, "", "PLAY"))
        assertTrue(BluetoothProtocol.isPacketAllowedForRole(false, "", "PLAY"))
    }

    @Test
    fun hostDoesNotAcceptGuestPacketsAsAuthority() {
        for (type in BluetoothProtocol.GUEST_ONLY_TYPES) {
            assertTrue(BluetoothProtocol.isPacketAllowedForRole(true, type))
            assertFalse("host packet $type must not reach a guest", BluetoothProtocol.isPacketAllowedForRole(false, type))
        }
        assertTrue(BluetoothProtocol.isPacketAllowedForRole(true, "QUICK_CHAT"))
        assertTrue(BluetoothProtocol.isPacketAllowedForRole(false, "QUICK_CHAT"))
        // Unknown packets fail closed on both sides.
        assertFalse(BluetoothProtocol.isPacketAllowedForRole(true, "WHATEVER"))
        assertFalse(BluetoothProtocol.isPacketAllowedForRole(false, ""))
    }

    @Test
    fun reclaimTokenIsUnguessableAndHashVerified() {
        val token = BluetoothProtocol.generateReclaimToken()
        assertEquals(32, token.length)
        assertTrue(token.all { it in "0123456789abcdef" })
        val hash = BluetoothProtocol.reclaimTokenHash(token)
        assertTrue(BluetoothProtocol.reclaimTokenMatches(token, hash))
        assertFalse(BluetoothProtocol.reclaimTokenMatches(BluetoothProtocol.generateReclaimToken(), hash))
        assertFalse(BluetoothProtocol.reclaimTokenMatches(null, hash))
        assertFalse(BluetoothProtocol.reclaimTokenMatches("", hash))
        assertFalse(BluetoothProtocol.reclaimTokenMatches(token, null))
        // The stored hash is not itself a usable token.
        assertFalse(BluetoothProtocol.reclaimTokenMatches(hash, hash))
    }

    @Test
    fun fcmClickUrlAllowlistOnlyOwnDestinations() {
        assertTrue(BluetoothProtocol.isAllowedClickUrl("dak://join?code=ABCDEF"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("dak://room/ABCDEF"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("market://details?id=com.barshon.dak"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://play.google.com/store/apps/details?id=com.barshon.dak"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://sites.google.com/view/dak-2v2cardgame/home"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://barshon.me/"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://evil.example/phish"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("http://play.google.com/store/apps/details?id=com.barshon.dak"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://play.google.com.evil.example/store/apps/details"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://sites.google.com/view/someone-else"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("dak://evil"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("javascript:alert(1)"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl(null))
        assertFalse(BluetoothProtocol.isAllowedClickUrl(""))
    }

    @Test
    fun leaderboardPointsNormalizedToTarget50() {
        assertEquals(50, BluetoothProtocol.normalizedLeaderboardPoints(50, 50))
        assertEquals(50, BluetoothProtocol.normalizedLeaderboardPoints(500, 500))
        assertEquals(25, BluetoothProtocol.normalizedLeaderboardPoints(50, 100))
        assertEquals(0, BluetoothProtocol.normalizedLeaderboardPoints(-5, 50))
        assertEquals(50, BluetoothProtocol.normalizedLeaderboardPoints(15, 15))
    }
}
