package com.barshon.dak.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * Human-like bot table behaviour (Aces/Callbridge lesson: bots feel
 * human through varied tempo, occasional hesitation and sparing table
 * talk — not through weaker play).
 *
 * Pure and testable: no Android, no hidden information. Personalities
 * are per-seat and stable within a match, so each bot has a recognisable
 * tempo instead of every bot ticking on the same clock.
 */
object BotPersonality {

    data class Personality(
        val tempo: Float,        // <1 faster, >1 slower
        val chattiness: Float,   // 0..1 reaction probability scale
        val hesitation: Float,   // chance of a long think on hard spots
    )

    // v46: tempos clustered tightly (was 0.82-1.15) — per-seat flavour
    // stays, but the table pace feels consistent instead of one bot
    // snapping and the next stalling.
    private val personalities = listOf(
        Personality(tempo = 0.95f, chattiness = 0.5f, hesitation = 0.03f),
        Personality(tempo = 1.05f, chattiness = 1.0f, hesitation = 0.06f),
        Personality(tempo = 1.0f, chattiness = 0.75f, hesitation = 0.04f),
        Personality(tempo = 0.98f, chattiness = 0.35f, hesitation = 0.07f),
    )

    fun forSeat(seatIndex: Int): Personality =
        personalities[((seatIndex % personalities.size) + personalities.size) % personalities.size]

    /**
     * Think time for one bot decision. Log-normal spread (most moves
     * brisk, a few genuinely long), scaled by decision difficulty:
     * forced/single-legal moves are near-instant like a human who has
     * no choice; close bids, trump choices and many legal cards take
     * longer. Bounded so the table never stalls.
     */
    fun thinkTimeMs(
        phase: GamePhase,
        legalCount: Int,
        seatIndex: Int,
        difficulty: BotDifficulty = BotDifficulty.HARD,
        random: Random = Random.Default,
    ): Long {
        val p = forSeat(seatIndex)
        if (legalCount <= 1 && phase == GamePhase.TRICK_PLAY) {
            // Forced move: still paced to the card-throw animation
            // (~450ms) so it never feels like an instant snap.
            return (random.nextLong(420L, 640L) * p.tempo).toLong().coerceIn(400L, 720L)
        }
        val base = when (phase) {
            GamePhase.BIDDING -> 760.0
            GamePhase.HIDE_TRUMP -> 820.0
            GamePhase.TRICK_PLAY -> 700.0
            else -> 600.0
        }
        val choiceFactor = 1.0 + (legalCount.coerceIn(2, 13) - 2) * 0.018
        // Box-Muller gaussian -> log-normal multiplier, median 1.
        val u1 = random.nextDouble(1e-9, 1.0)
        val u2 = random.nextDouble(0.0, 1.0)
        val gauss = kotlin.math.sqrt(-2.0 * ln(u1)) *
            kotlin.math.cos(2.0 * Math.PI * u2)
        // v46: narrow log-normal spread (sigma 0.38 -> 0.15) and a mild
        // hesitation bump — consistent smooth tempo, no 300ms snaps
        // next to 3.4s stalls.
        var ms = base * choiceFactor * p.tempo * exp(gauss * 0.15)
        if (random.nextFloat() < p.hesitation) ms *= random.nextDouble(1.3, 1.6)
        if (difficulty == BotDifficulty.EASY) ms *= 1.06
        return ms.toLong().coerceIn(480L, 1_800L)
    }

    enum class Moment {
        WON_TRICK, PARTNER_WON_TRICK, LOST_BIG_TRICK, HIGH_BID,
        TRUMP_REVEALED_BY_ME, PARTNER_SIGNALLED, ROUND_WON, ROUND_LOST,
    }

    private val lines: Map<Moment, List<String>> = mapOf(
        Moment.WON_TRICK to listOf("Nice! 👏", "🔥", "😎", "Got it!"),
        Moment.PARTNER_WON_TRICK to listOf("Well played! 👏", "👍", "Yes!"),
        Moment.LOST_BIG_TRICK to listOf("Ouch 😅", "😬", "Hmm…"),
        Moment.HIGH_BID to listOf("Bold! 😮", "🔥", "Let's see!"),
        Moment.TRUMP_REVEALED_BY_ME to listOf("Trump! 🃏", "Here it is! 😎"),
        Moment.PARTNER_SIGNALLED to listOf("Got it 👍", "👀"),
        Moment.ROUND_WON to listOf("GG! 🎉", "Well played all 👏"),
        Moment.ROUND_LOST to listOf("GG 👏", "Next round! 💪"),
    )

    /**
     * Sparing, contextual table talk. Returns a line or null (most
     * moments stay silent, like a real table). [cooldownOk] is the
     * caller's per-seat rate limit so bots never spam.
     */
    fun reactionLine(
        moment: Moment,
        seatIndex: Int,
        cooldownOk: Boolean,
        random: Random = Random.Default,
    ): String? {
        if (!cooldownOk) return null
        val p = forSeat(seatIndex)
        val chance = when (moment) {
            Moment.WON_TRICK -> 0.16f
            Moment.PARTNER_WON_TRICK -> 0.14f
            Moment.LOST_BIG_TRICK -> 0.20f
            Moment.HIGH_BID -> 0.30f
            Moment.TRUMP_REVEALED_BY_ME -> 0.35f
            Moment.PARTNER_SIGNALLED -> 0.10f
            Moment.ROUND_WON, Moment.ROUND_LOST -> 0.45f
        } * p.chattiness
        if (random.nextFloat() > chance) return null
        return lines[moment]?.random(random)
    }
}
