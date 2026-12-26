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
    fun resyncRequestIsGuestOnlyAndSnapshotIsHostOnly() {
        // Guest asks for a snapshot; only the host may send one
        // (PUBLIC_STATE checkpoint + PRIVATE_HAND own hand).
        assertTrue(
            BluetoothProtocol.isPacketAllowedForRole(true, "RESYNC_REQUEST"),
        )
        assertFalse(
            BluetoothProtocol.isPacketAllowedForRole(false, "RESYNC_REQUEST"),
        )
        assertFalse(
            BluetoothProtocol.isPacketAllowedForRole(true, "PUBLIC_STATE"),
        )
        assertTrue(
            BluetoothProtocol.isPacketAllowedForRole(false, "PUBLIC_STATE"),
        )
        assertFalse(
            BluetoothProtocol.isPacketAllowedForRole(true, "PRIVATE_HAND"),
        )
        assertTrue(
            BluetoothProtocol.isPacketAllowedForRole(false, "PRIVATE_HAND"),
        )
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
    fun fcmClickUrlBarshonMeOnlyOwnPagesAndNoUserInfo() {
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://barshon.me"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://barshon.me/index.html"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://barshon.me/dak-privacy.html"))
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://www.barshon.me/dak-privacy.html"))
        // Any other path on barshon.me is not a Dak destination.
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://barshon.me/evil"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://barshon.me/dak-privacy.html.evil"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://barshon.me/dak-privacy.html/extra"))
        // userInfo host-spoofing, in both directions.
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://barshon.me@evil.example/"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://user@barshon.me/"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://user:pass@play.google.com/store/apps/details?id=com.barshon.dak"))
    }

    @Test
    fun fcmClickUrlPlayAndSitesPathBoundary() {
        assertTrue(BluetoothProtocol.isAllowedClickUrl("https://sites.google.com/view/dak-2v2cardgame"))
        // Prefix lookalikes must not pass the boundary check.
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://play.google.com/store/apps/details-evil?id=com.barshon.dak"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://play.google.com/store/apps/details/extra"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://sites.google.com/view/dak-2v2cardgame-evil"))
        assertFalse(BluetoothProtocol.isAllowedClickUrl("https://sites.google.com/view/dak-2v2cardgameevil/home"))
    }

    @Test
    fun reclaimAcceptsPreviousTokenWhenRotationPacketWasLost() {
        val oldToken = BluetoothProtocol.generateReclaimToken()
        val newToken = BluetoothProtocol.generateReclaimToken()
        val oldHash = BluetoothProtocol.reclaimTokenHash(oldToken)
        val newHash = BluetoothProtocol.reclaimTokenHash(newToken)
        // Guest never received the rotated token: previous must reclaim.
        assertTrue(BluetoothProtocol.reclaimTokenMatchesAny(oldToken, newHash, oldHash))
        assertTrue(BluetoothProtocol.reclaimTokenMatchesAny(newToken, newHash, oldHash))
        assertFalse(
            BluetoothProtocol.reclaimTokenMatchesAny(
                BluetoothProtocol.generateReclaimToken(), newHash, oldHash,
            ),
        )
        assertFalse(BluetoothProtocol.reclaimTokenMatchesAny(null, newHash, oldHash))
        assertFalse(BluetoothProtocol.reclaimTokenMatchesAny(oldToken, null, null))
    }

    @Test
    fun nearbyPayloadSizeGuardRespectsBytesCap() {
        assertTrue(BluetoothProtocol.payloadFitsNearby(600))
        assertTrue(BluetoothProtocol.payloadFitsNearby(BluetoothProtocol.NEARBY_BYTES_LIMIT - 1_024))
        assertFalse(BluetoothProtocol.payloadFitsNearby(BluetoothProtocol.NEARBY_BYTES_LIMIT))
        assertFalse(BluetoothProtocol.payloadFitsNearby(40_000))
    }

    @Test
    fun peerCapsAndSendQueueBoundAreSane() {
        // BT decode caps: names match the local 32-char limit, avatars
        // allow legit <8KB thumbs (~10k b64 chars) with headroom, and
        // the per-endpoint send queue is bounded (M9).
        assertEquals(32, BluetoothProtocol.MAX_PEER_NAME_CHARS)
        assertTrue(BluetoothProtocol.MAX_PEER_AVATAR_CHARS >= 10_000)
        assertTrue(BluetoothProtocol.MAX_PEER_AVATAR_CHARS <= BluetoothProtocol.NEARBY_BYTES_LIMIT)
        assertTrue(BluetoothProtocol.SEND_QUEUE_CAPACITY in 8..256)
    }

    @Test
    fun endpointStallDetectionNeedsSustainedSilence() {
        assertFalse(BluetoothProtocol.isEndpointStalled(0L, 100_000L, 20_000L))
        assertFalse(BluetoothProtocol.isEndpointStalled(90_000L, 100_000L, 20_000L))
        assertFalse(BluetoothProtocol.isEndpointStalled(80_000L, 100_000L, 20_000L))
        assertTrue(BluetoothProtocol.isEndpointStalled(79_999L, 100_000L, 20_000L))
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
