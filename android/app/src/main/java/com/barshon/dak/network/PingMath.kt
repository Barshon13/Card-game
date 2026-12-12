package com.barshon.dak.network

/**
 * Pure ping math for Bluetooth (Nearby) latency display.
 *
 * RTT is always measured on the SENDER's clock only: the PING carries the
 * sender's `elapsedRealtime`, the peer echoes it back untouched in PONG,
 * and the sender subtracts. No cross-device clock comparison ever happens,
 * so clock offset between phones cannot inflate the value.
 */
object PingMath {
    const val MIN_PING_MS = 1
    const val MAX_PING_MS = 2500

    /** Round-trip time from the sender's own timestamps. */
    fun rttMs(sentElapsedMs: Long, receivedElapsedMs: Long): Int =
        (receivedElapsedMs - sentElapsedMs).toInt().coerceIn(MIN_PING_MS, MAX_PING_MS)

    /**
     * EMA smoothing (α = 1/2). The previous α = 1/4 with a 4s ping interval
     * kept one queued/slow sample on screen for ~16s+, so guests looked
     * permanently laggy after a single hiccup. α = 1/2 with a 2s interval
     * still ignores one-off spikes but recovers within a few seconds.
     */
    fun smooth(previousMs: Int?, sampleMs: Int): Int {
        val clamped = sampleMs.coerceIn(MIN_PING_MS, MAX_PING_MS)
        if (previousMs == null) return clamped
        return ((previousMs + clamped) / 2).coerceIn(MIN_PING_MS, MAX_PING_MS)
    }
}
