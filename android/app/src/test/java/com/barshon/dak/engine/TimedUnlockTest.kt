package com.barshon.dak.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Timed-unlock math: 1-hour grant, +1-hour extension inside the per-item
 * 2-ads-per-hour cap, and clock-manipulation clamps.
 */
class TimedUnlockTest {

    private val now = 1_700_000_000_000L
    private val hour = TIMED_UNLOCK_DURATION_MS

    @Test
    fun `fresh grant runs one hour`() {
        assertEquals(now + hour, extendedUnlockExpiry(0L, now))
        assertEquals(now + hour, extendedUnlockExpiry(now - hour, now))
    }

    @Test
    fun `extending a live unlock adds an hour`() {
        val expiry = now + hour / 2
        assertEquals(expiry + hour, extendedUnlockExpiry(expiry, now))
    }

    @Test
    fun `extension is capped at two hours from now`() {
        assertEquals(now + 2 * hour, extendedUnlockExpiry(now + 2 * hour, now))
        // Manipulated far-future expiry cannot stack further.
        assertEquals(now + 2 * hour, extendedUnlockExpiry(now + 365L * 24 * hour, now))
    }

    @Test
    fun `far future expiry is clamped to two hours remaining`() {
        val manipulated = now + 365L * 24 * hour
        assertEquals(now + 2 * hour, clampUnlockExpiry(manipulated, now))
        assertEquals(120, minutesLeft(manipulated, now))
        assertTrue(isTimedUnlockActive(manipulated, now))
        // Startup clamp-and-persist writes the clamped expiry back, so it
        // really expires 2 hours later instead of re-clamping forever.
        val persisted = clampUnlockExpiry(manipulated, now)
        assertFalse(isTimedUnlockActive(persisted, now + 2 * hour))
    }

    @Test
    fun `expired unlock is inactive`() {
        assertFalse(isTimedUnlockActive(now - 1, now))
        assertFalse(isTimedUnlockActive(0L, now))
        assertEquals(0, minutesLeft(now - hour, now))
    }

    @Test
    fun `future ad views are clamped to now instead of blocking for the skew`() {
        val skewedView = now + 30L * 24 * hour
        val views = listOf(skewedView, skewedView)
        // Both count as "just watched": cap reached now, retry within 1 hour.
        assertFalse(canWatchAd(views, now))
        assertTrue(adRetryInMinutes(views, now) in 1..60)
        // Startup clamp-and-persist writes the clamped views back, so they
        // age out of the window normally instead of re-clamping forever.
        val persisted = adViewsInWindow(views, now)
        assertTrue(canWatchAd(persisted, now + hour + 1))
    }

    @Test
    fun `cap allows two views per item per rolling hour`() {
        assertTrue(canWatchAd(emptyList(), now))
        assertTrue(canWatchAd(listOf(now - 10 * 60_000L), now))
        assertFalse(canWatchAd(listOf(now - 10 * 60_000L, now - 5 * 60_000L), now))
        assertTrue(canWatchAd(listOf(now - hour - 1, now - hour - 2), now))
    }

    @Test
    fun `recording a view drops stale and clamps future views`() {
        val recorded = recordTimedUnlockAdView(
            listOf(now - 2 * hour, now + 24 * hour),
            now,
        )
        assertEquals(listOf(now, now), recorded)
    }

    @Test
    fun `monotonic anchor ignores wall clock wound back`() {
        val anchor = MonotonicClockAnchor(anchorWallMs = now, anchorElapsedMs = 100_000L)
        // 30 monotonic minutes pass while the wall clock is wound back a day.
        val effective = anchor.nowMs(
            wallMs = now - 24 * hour,
            elapsedMs = 100_000L + 30 * 60_000L,
        )
        assertEquals(now + 30 * 60_000L, effective)
    }

    @Test
    fun `monotonic anchor follows wall clock wound forward`() {
        val anchor = MonotonicClockAnchor(anchorWallMs = now, anchorElapsedMs = 100_000L)
        val effective = anchor.nowMs(wallMs = now + 5 * hour, elapsedMs = 100_000L)
        assertEquals(now + 5 * hour, effective)
    }
}
