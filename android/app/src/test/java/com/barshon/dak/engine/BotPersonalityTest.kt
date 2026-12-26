package com.barshon.dak.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BotPersonalityTest {

    @Test
    fun thinkTimesVaryAndStayBounded() {
        val rng = Random(42)
        val times = (1..4000).map {
            BotPersonality.thinkTimeMs(GamePhase.TRICK_PLAY, 8, it % 4, random = rng)
        }
        assertTrue(times.all { it in 300L..3_400L })
        // Not robotic: wide spread, most brisk, some genuinely long.
        assertTrue(times.distinct().size > 500)
        assertTrue(times.count { it < 700L } > times.size / 4)
        assertTrue(times.count { it > 1_500L } > 40)
    }

    @Test
    fun forcedMoveIsNearInstant() {
        val rng = Random(7)
        val times = (1..500).map {
            BotPersonality.thinkTimeMs(GamePhase.TRICK_PLAY, 1, it % 4, random = rng)
        }
        assertTrue(times.all { it in 180L..900L })
        assertTrue(times.average() < 550.0)
    }

    @Test
    fun personalitiesDifferPerSeat() {
        val tempos = (0..3).map { BotPersonality.forSeat(it).tempo }
        assertEquals(4, tempos.distinct().size)
        assertNotEquals(BotPersonality.forSeat(0), BotPersonality.forSeat(1))
    }

    @Test
    fun reactionsAreSparingAndCooldownGated() {
        val rng = Random(99)
        assertNull(
            BotPersonality.reactionLine(
                BotPersonality.Moment.WON_TRICK, 1, cooldownOk = false, random = rng,
            ),
        )
        val spoken = (1..2000).count {
            BotPersonality.reactionLine(
                BotPersonality.Moment.WON_TRICK, it % 4, cooldownOk = true, random = rng,
            ) != null
        }
        // Roughly 5-25% of trick wins get a line, never most.
        assertTrue(spoken in 80..500)
    }
}
