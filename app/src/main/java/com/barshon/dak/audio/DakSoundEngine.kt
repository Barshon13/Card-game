package com.barshon.dak.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

typealias SoundHapticsManager = DakSoundEngine

/**
 * Pure native procedural PCM audio & haptic feedback engine (zero external MP3/WAV assets required).
 * Synthesizes crisp card swishes, snaps, chimes, sweeps, countdown ticks, and Victory fanfare.
 */
class DakSoundEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile var soundEnabled: Boolean = true
    @Volatile var vibrationEnabled: Boolean = true

    fun playCardTap() {
        if (!soundEnabled) return
        playPcmAsync(durationMs = 42) { sampleRate, n ->
            val rng = Random(7)
            ShortArray(n) { i ->
                val t = i.toDouble() / sampleRate
                val env = exp(-t * 95.0)
                val freq = 960.0 - 520.0 * (i.toDouble() / n)
                val body = sin(2.0 * PI * freq * t) * 0.72
                val crisp = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 170.0) * 0.35
                ((body + crisp) * env * 0.28 * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }

    fun playCardDeal() {
        if (!soundEnabled) return
        playPcmAsync(durationMs = 56) { sampleRate, n ->
            val rng = Random(13)
            var lp = 0.0
            ShortArray(n) { i ->
                val t = i.toDouble() / sampleRate
                val attack = (t / 0.008).coerceAtMost(1.0)
                val env = attack * exp(-t * 58.0)
                val white = rng.nextDouble() * 2.0 - 1.0
                lp = lp * 0.58 + white * 0.42
                val whisper = sin(2.0 * PI * (360.0 + 180.0 * (i.toDouble() / n)) * t) * 0.25
                ((lp * 0.75 + whisper) * env * 0.24 * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }

    fun playBidPop() = playChord(doubleArrayOf(523.25, 659.25), durationMs = 70, volume = 0.22f)

    fun playTrumpHide() = playChord(doubleArrayOf(392.0, 523.25), durationMs = 115, volume = 0.22f)

    fun playTrumpReveal() {
        if (!soundEnabled) return
        playSequenceAsync(
            notes = listOf(
                523.25 to 90,
                659.25 to 90,
                783.99 to 110,
                1046.50 to 210,
            ),
            stepOverlapMs = 35,
            volume = 0.25f,
        )
    }

    fun playTrickWin() = playChord(doubleArrayOf(587.33, 880.0), durationMs = 140, volume = 0.23f)

    fun playTrickSweep() {
        if (!soundEnabled) return
        playPcmAsync(durationMs = 160) { sampleRate, n ->
            val rng = Random(29)
            var lp = 0.0
            ShortArray(n) { i ->
                val p = i.toDouble() / n
                val t = i.toDouble() / sampleRate
                val env = sin(PI * p).coerceAtLeast(0.0) * exp(-t * 9.0)
                val white = rng.nextDouble() * 2.0 - 1.0
                lp = lp * 0.65 + white * 0.35
                val glide = sin(2.0 * PI * (480.0 - 200.0 * p) * t) * 0.35
                ((lp * 0.65 + glide) * env * 0.24 * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }

    fun playCountdownTick() {
        if (!soundEnabled) return
        playPcmAsync(durationMs = 28) { sampleRate, n ->
            ShortArray(n) { i ->
                val t = i.toDouble() / sampleRate
                val env = exp(-t * 140.0)
                val sample = sin(2.0 * PI * 980.0 * t) * env * 0.16 * Short.MAX_VALUE
                sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
    }

    fun playVictoryFanfare() {
        if (!soundEnabled) return
        playSequenceAsync(
            notes = listOf(
                523.25 to 120, // C5
                659.25 to 120, // E5
                783.99 to 140, // G5
                1046.50 to 360, // C6 sustain
            ),
            stepOverlapMs = 25,
            volume = 0.28f,
            addHarmonicFifth = true,
        )
    }

    fun playDefeatTone() {
        if (!soundEnabled) return
        playSequenceAsync(
            notes = listOf(
                440.00 to 140, // A4
                392.00 to 140, // G4
                329.63 to 260, // E4
            ),
            stepOverlapMs = 20,
            volume = 0.20f,
        )
    }

    fun playPrivacyAlertTone() {
        if (!soundEnabled) return
        playSequenceAsync(
            notes = listOf(
                880.00 to 95,
                698.46 to 95,
                880.00 to 130,
            ),
            stepOverlapMs = 15,
            volume = 0.26f,
        )
    }

    fun hapticClick() = haptic(15L)

    fun hapticTurnOrReveal() = haptic(35L)

    fun haptic(durationMs: Long = 15L) {
        if (!vibrationEnabled) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amp = if (durationMs >= 30L) 195 else 135
                vibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs.coerceAtLeast(8L), amp)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs.coerceAtLeast(8L))
            }
        } catch (_: Throwable) {
            // Safe no-op on devices without vibrator hardware
        }
    }

    private fun playChord(freqs: DoubleArray, durationMs: Int, volume: Float) {
        if (!soundEnabled) return
        playPcmAsync(durationMs) { sampleRate, sampleCount ->
            val invFreqCount = 1.0 / freqs.size.coerceAtLeast(1)
            ShortArray(sampleCount) { i ->
                val t = i.toDouble() / sampleRate
                val env = exp(-t * 14.0)
                var sum = 0.0
                for (f in freqs) {
                    sum += sin(2.0 * PI * f * t)
                }
                (sum * invFreqCount * env * volume * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
        }
    }

    private fun playSequenceAsync(
        notes: List<Pair<Double, Int>>,
        stepOverlapMs: Int,
        volume: Float,
        addHarmonicFifth: Boolean = false,
    ) {
        scope.launch {
            try {
                val sampleRate = 22050
                val totalMs = notes.sumOf { it.second } - stepOverlapMs * (notes.size - 1).coerceAtLeast(0)
                val totalSamples = ((sampleRate * totalMs.coerceAtLeast(60)) / 1000)
                val mix = DoubleArray(totalSamples)

                var offsetSamples = 0
                for ((idx, pair) in notes.withIndex()) {
                    val (freq, durMs) = pair
                    val len = (sampleRate * durMs) / 1000
                    val decayRate = if (idx == notes.lastIndex) 6.5 else 13.0
                    for (j in 0 until len) {
                        val pos = offsetSamples + j
                        if (pos >= totalSamples) break
                        val t = j.toDouble() / sampleRate
                        val attack = (t / 0.008).coerceAtMost(1.0)
                        val env = attack * exp(-t * decayRate)
                        var sig = sin(2.0 * PI * freq * t) * 0.78 + sin(2.0 * PI * freq * 2.0 * t) * 0.22
                        if (addHarmonicFifth && idx == notes.lastIndex) {
                            sig = sig * 0.72 + sin(2.0 * PI * (freq * 0.74915) * t) * 0.28
                        }
                        mix[pos] += sig * env
                    }
                    offsetSamples += ((sampleRate * (durMs - stepOverlapMs).coerceAtLeast(20)) / 1000)
                }

                val pcm = ShortArray(totalSamples) { i ->
                    (mix[i] * volume * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
                writeAndPlayPcm(sampleRate, totalMs, pcm)
            } catch (_: Throwable) {
                // Safe no-op under audio load
            }
        }
    }

    private fun playPcmAsync(
        durationMs: Int,
        generator: (sampleRate: Int, sampleCount: Int) -> ShortArray,
    ) {
        scope.launch {
            try {
                val sampleRate = 22050
                val sampleCount = (sampleRate * durationMs) / 1000
                if (sampleCount <= 0) return@launch
                val pcm = generator(sampleRate, sampleCount)
                writeAndPlayPcm(sampleRate, durationMs, pcm)
            } catch (_: Throwable) {
                // Ignore audio track allocation failures under high load
            }
        }
    }

    private suspend fun writeAndPlayPcm(sampleRate: Int, durationMs: Int, pcm: ShortArray) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(pcm, 0, pcm.size)
        track.play()
        delay(durationMs.toLong() + 50L)
        runCatching { track.stop() }
        track.release()
    }
}
