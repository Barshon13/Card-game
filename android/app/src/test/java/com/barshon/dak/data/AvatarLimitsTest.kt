package com.barshon.dak.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v38: untrusted avatar payload limits + sample-size math (pure). */
class AvatarLimitsTest {

    @Test
    fun base64LengthCap() {
        assertTrue(AvatarLimits.isBase64LengthAllowed(1))
        assertTrue(AvatarLimits.isBase64LengthAllowed(16_384))
        assertFalse(AvatarLimits.isBase64LengthAllowed(16_385))
        assertFalse(AvatarLimits.isBase64LengthAllowed(0))
        assertFalse(AvatarLimits.isBase64LengthAllowed(-1))
    }

    @Test
    fun decodedByteCap() {
        assertTrue(AvatarLimits.isDecodedByteCountAllowed(7_500))
        assertTrue(AvatarLimits.isDecodedByteCountAllowed(12_288))
        assertFalse(AvatarLimits.isDecodedByteCountAllowed(12_289))
        assertFalse(AvatarLimits.isDecodedByteCountAllowed(0))
    }

    @Test
    fun dimensionCap() {
        assertTrue(AvatarLimits.areDimensionsAllowed(72, 72))
        assertTrue(AvatarLimits.areDimensionsAllowed(512, 512))
        assertFalse(AvatarLimits.areDimensionsAllowed(513, 72))
        assertFalse(AvatarLimits.areDimensionsAllowed(72, 4096))
        assertFalse(AvatarLimits.areDimensionsAllowed(0, 72))
        assertFalse(AvatarLimits.areDimensionsAllowed(-1, 72))
    }

    @Test
    fun sampleSizeBringsLongestEdgeWithinCap() {
        // Display cap 128.
        assertEquals(1, AvatarLimits.sampleSizeForMaxEdge(72, 72, 128))
        assertEquals(1, AvatarLimits.sampleSizeForMaxEdge(128, 64, 128))
        assertEquals(2, AvatarLimits.sampleSizeForMaxEdge(129, 64, 128))
        assertEquals(2, AvatarLimits.sampleSizeForMaxEdge(256, 256, 128))
        assertEquals(4, AvatarLimits.sampleSizeForMaxEdge(512, 512, 128))
        assertEquals(4, AvatarLimits.sampleSizeForMaxEdge(511, 10, 128))
        // Local cap 256.
        assertEquals(1, AvatarLimits.sampleSizeForMaxEdge(256, 256, 256))
        assertEquals(2, AvatarLimits.sampleSizeForMaxEdge(512, 512, 256))
        // Sponsor cap 1024.
        assertEquals(4, AvatarLimits.sampleSizeForMaxEdge(4096, 1024, 1024))
        // Invalid input is safe.
        assertEquals(1, AvatarLimits.sampleSizeForMaxEdge(0, 0, 128))
        assertEquals(1, AvatarLimits.sampleSizeForMaxEdge(512, 512, 0))
    }
}
