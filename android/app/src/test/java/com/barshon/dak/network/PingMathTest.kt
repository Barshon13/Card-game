package com.barshon.dak.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PingMathTest {
    @Test
    fun `rtt is sender-clock round trip`() {
        assertEquals(120, PingMath.rttMs(sentElapsedMs = 10_000L, receivedElapsedMs = 10_120L))
    }

    @Test
    fun `rtt clamps to display range`() {
        assertEquals(PingMath.MIN_PING_MS, PingMath.rttMs(10_000L, 10_000L))
        assertEquals(PingMath.MAX_PING_MS, PingMath.rttMs(10_000L, 99_000L))
        // A stale/echoed timestamp from before a reboot must not go negative.
        assertEquals(PingMath.MIN_PING_MS, PingMath.rttMs(10_000L, 5_000L))
    }

    @Test
    fun `first sample is taken as-is`() {
        assertEquals(80, PingMath.smooth(previousMs = null, sampleMs = 80))
    }

    @Test
    fun `smoothing recovers quickly after one slow sample`() {
        // One 1600ms hiccup on a healthy 80ms link, then healthy samples:
        // display must be back near healthy within 3 samples (6s at 2s ping),
        // not stuck red for ~16s as with the old alpha=1/4 + 4s interval.
        var shown = PingMath.smooth(null, 80)
        shown = PingMath.smooth(shown, 1600)
        repeat(3) { shown = PingMath.smooth(shown, 80) }
        assertTrue("shown=$shown should recover below 200ms", shown < 200)
    }

    @Test
    fun `sustained lag still shows`() {
        var shown = PingMath.smooth(null, 80)
        repeat(4) { shown = PingMath.smooth(shown, 900) }
        assertTrue("shown=$shown should reflect sustained lag", shown > 700)
    }
}
