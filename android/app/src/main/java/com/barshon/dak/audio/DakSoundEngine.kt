package com.barshon.dak.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.barshon.dak.engine.AudioTheme
import com.barshon.dak.engine.BackgroundSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

typealias SoundHapticsManager = DakSoundEngine

/**
 * Pure native procedural PCM audio & haptic feedback engine (zero external MP3/WAV assets required).
 * Synthesizes crisp card swishes, snaps, chimes, sweeps, countdown ticks, and Victory fanfare
 * across 3 selectable procedural Audio Themes: Classic Casino, Zen Wood, and Modern Minimalist.
 */
class DakSoundEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /**
     * Dedicated scope for short one-shot card/turn effects (taps, deals,
     * trick sweeps, fanfares). Kept separate from [scope] (background
     * music) so [stopAllSounds] can cancel pending effects without
     * touching the music loop.
     */
    private val sfxScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile var soundEnabled: Boolean = true
    @Volatile var vibrationEnabled: Boolean = true
    @Volatile var audioTheme: AudioTheme = AudioTheme.CLASSIC_CASINO
    @Volatile var musicEnabled: Boolean = true
    @Volatile var musicVolume: Float = 0.40f
    @Volatile private var currentBackgroundSong: BackgroundSong = BackgroundSong.CLASSIC_LOUNGE

    /**
     * Switches the background music track and restarts the loop with the new
     * song. No-op when the requested song is already playing.
     */
    fun setBackgroundSong(song: BackgroundSong) {
        if (currentBackgroundSong == song) return
        currentBackgroundSong = song
        synchronized(musicLock) {
            musicTrack?.let { track ->
                runCatching { track.stop() }
                runCatching { track.release() }
            }
            musicTrack = null
            isMusicStarting = false
        }
        if (musicEnabled && isAppForegrounded) {
            ensureMusicPlaying()
        }
    }

    private val musicLock = Any()
    private var musicTrack: AudioTrack? = null
    private var isAppForegrounded: Boolean = true
    private var isMusicStarting: Boolean = false

    fun updateMusicSettings(enabled: Boolean, volume: Float) {
        val clampedVol = volume.coerceIn(0f, 1f)
        musicEnabled = enabled
        musicVolume = clampedVol
        if (!enabled) {
            pauseMusicInternal()
        } else if (isAppForegrounded) {
            ensureMusicPlaying()
        }
    }

    fun pauseMusic() {
        isAppForegrounded = false
        pauseMusicInternal()
    }

    fun resumeMusic() {
        isAppForegrounded = true
        if (musicEnabled) {
            ensureMusicPlaying()
        }
    }

    fun release() {
        sfxScope.coroutineContext[Job]?.cancelChildren()
        synchronized(musicLock) {
            musicTrack?.let { track ->
                runCatching { track.stop() }
                runCatching { track.release() }
            }
            musicTrack = null
            isMusicStarting = false
        }
    }

    private fun pauseMusicInternal() {
        synchronized(musicLock) {
            musicTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    runCatching { track.pause() }
                }
            }
        }
    }

    private fun ensureMusicPlaying() {
        synchronized(musicLock) {
            val existing = musicTrack
            if (existing != null) {
                runCatching {
                    existing.setVolume(musicVolume.coerceIn(0f, 1f))
                    if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        existing.play()
                    }
                }
                return
            }
            if (isMusicStarting) return
            isMusicStarting = true
        }
        scope.launch {
            try {
                val sampleRate = 16000
                val loopSeconds = 8
                val totalSamples = sampleRate * loopSeconds
                val songToPlay = currentBackgroundSong
                val pcm = synthesizeSongLoop(songToPlay, sampleRate, totalSamples)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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
                track.setLoopPoints(0, totalSamples, -1)
                track.setVolume(musicVolume.coerceIn(0f, 1f))

                synchronized(musicLock) {
                    isMusicStarting = false
                    musicTrack = track
                    if (musicEnabled && isAppForegrounded) {
                        runCatching { track.play() }
                    }
                }
            } catch (_: Throwable) {
                synchronized(musicLock) {
                    isMusicStarting = false
                }
            }
        }
    }

    /**
     * One procedural song definition: 4 chords (2s each in the 8s loop), an
     * optional walking-bass root per chord, and an optional soft percussive
     * pulse grid (tabla-style membrane hits / synth arpeggio ticks).
     * Everything is synthesized in Kotlin — zero audio assets, copyright-free.
     */
    private data class SongSpec(
        val chords: Array<DoubleArray>,
        val bass: DoubleArray? = null,
        val pulseBeatsPerLoop: Int = 0,
        val pulseFreq: Double = 180.0,
        val gain: Double = 0.14,
        val shimmer: Boolean = false,
    )

    private fun songSpec(song: BackgroundSong): SongSpec = when (song) {
        BackgroundSong.CLASSIC_LOUNGE -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(130.81, 196.00, 246.94, 329.63), // Cmaj7
                doubleArrayOf(110.00, 164.81, 220.00, 261.63), // Am7
                doubleArrayOf(174.61, 220.00, 261.63, 329.63), // Fmaj7
                doubleArrayOf(196.00, 246.94, 293.66, 329.63), // G6
            ),
            gain = 0.14,
        )
        BackgroundSong.ZEN_GARDEN -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(146.83, 220.00, 293.66), // Dmaj pentatonic
                doubleArrayOf(123.47, 185.00, 246.94), // Bm
                doubleArrayOf(98.00, 146.83, 196.00), // Gmaj
                doubleArrayOf(164.81, 246.94, 329.63), // Emaj
            ),
            gain = 0.12,
        )
        BackgroundSong.MIDNIGHT_JAZZ -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(146.83, 174.61, 220.00, 261.63, 329.63), // Dm9
                doubleArrayOf(196.00, 246.94, 293.66, 349.23), // G13
                doubleArrayOf(130.81, 196.00, 246.94, 329.63, 392.00), // Cmaj9
                doubleArrayOf(220.00, 277.18, 349.23, 415.30), // A7#5
            ),
            bass = doubleArrayOf(73.42, 98.00, 65.41, 110.00),
            gain = 0.13,
        )
        BackgroundSong.ROYAL_CASINO_VELVET -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(174.61, 220.00, 261.63, 329.63), // Fmaj7
                doubleArrayOf(130.81, 196.00, 246.94, 329.63), // Cmaj7
                doubleArrayOf(146.83, 174.61, 220.00, 261.63), // Dm7
                doubleArrayOf(116.54, 174.61, 220.00, 261.63), // Bbmaj7
            ),
            gain = 0.13,
            shimmer = true,
        )
        BackgroundSong.GOLDEN_TABLA -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(130.81, 196.00, 261.63, 329.63), // C drone + pentatonic
                doubleArrayOf(130.81, 196.00, 220.00, 293.66),
                doubleArrayOf(130.81, 196.00, 246.94, 349.23),
                doubleArrayOf(130.81, 196.00, 261.63, 392.00),
            ),
            pulseBeatsPerLoop = 16,
            pulseFreq = 180.0,
            gain = 0.12,
        )
        BackgroundSong.DEEP_EMERALD -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(130.81, 155.56, 196.00), // Cm
                doubleArrayOf(103.83, 130.81, 155.56), // Ab
                doubleArrayOf(87.31, 103.83, 130.81), // Fm
                doubleArrayOf(98.00, 123.47, 146.83), // G
            ),
            bass = doubleArrayOf(65.41, 51.91, 43.65, 49.00),
            gain = 0.13,
        )
        BackgroundSong.HIGH_STAKES_SYNTH -> SongSpec(
            chords = arrayOf(
                doubleArrayOf(110.00, 164.81, 220.00, 261.63), // Am
                doubleArrayOf(87.31, 130.81, 174.61, 220.00), // F
                doubleArrayOf(130.81, 196.00, 261.63, 329.63), // C
                doubleArrayOf(98.00, 146.83, 196.00, 246.94), // G
            ),
            bass = doubleArrayOf(55.00, 43.65, 65.41, 49.00),
            pulseBeatsPerLoop = 16,
            pulseFreq = 440.0,
            gain = 0.12,
        )
    }

    private fun synthesizeSongLoop(song: BackgroundSong, sampleRate: Int, totalSamples: Int): ShortArray {
        val spec = songSpec(song)
        val chords = spec.chords
        val chordSamples = totalSamples / chords.size
        val beatSamples = if (spec.pulseBeatsPerLoop > 0) totalSamples / spec.pulseBeatsPerLoop else 0
        return ShortArray(totalSamples) { i ->
            val t = i.toDouble() / sampleRate
            val chordIdx = (i / chordSamples).coerceIn(0, chords.lastIndex)
            val localPos = (i % chordSamples).toDouble() / chordSamples
            // Smooth sine-bell envelope per chord for gentle breathing ambience
            val chordEnv = 0.55 + 0.45 * sin(PI * localPos).coerceAtLeast(0.0)
            // Soft pulse shimmer synchronized to integer loop cycles so loop seam is seamless
            val lfo = 0.85 + 0.15 * sin(2.0 * PI * 0.5 * t)
            var sum = 0.0
            val freqs = chords[chordIdx]
            for (f in freqs) {
                sum += sin(2.0 * PI * f * t) * 0.78 + sin(2.0 * PI * (f * 2.0) * t) * 0.14
                if (spec.shimmer) {
                    sum += sin(2.0 * PI * (f * 1.005) * t) * 0.10
                }
            }
            var normalized = (sum / freqs.size) * chordEnv * lfo
            // Walking bass root under each chord
            spec.bass?.let { bassNotes ->
                val bassFreq = bassNotes[chordIdx]
                normalized += sin(2.0 * PI * bassFreq * t) * 0.30 * chordEnv
            }
            // Soft percussive pulse grid (tabla membrane / synth tick), aligned to
            // the loop so the seam stays seamless; strong beat every 4th tick.
            if (beatSamples > 0) {
                val beatIdx = i / beatSamples
                val tBeat = (i % beatSamples).toDouble() / sampleRate
                val beatGain = if (beatIdx % 4 == 0) 1.0 else 0.55
                normalized += sin(2.0 * PI * spec.pulseFreq * t) *
                    exp(-tBeat * 45.0) * 0.55 * beatGain
                if (beatIdx % 2 == 1) {
                    normalized += sin(2.0 * PI * (spec.pulseFreq * 1.78) * t) *
                        exp(-tBeat * 60.0) * 0.22
                }
            }
            // Keep base gain gentle so music stays relaxing beneath card SFX
            (normalized * spec.gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    /**
     * Cancels any pending one-shot card/turn sound effects (e.g. a delayed
     * second note of a theme preview, a queued fanfare, or a trick sweep
     * still waiting out its delay) so nothing from a finished match keeps
     * playing after returning Home. Background music is app-wide ambience
     * managed via [updateMusicSettings]/[resumeMusic] and is intentionally
     * left playing.
     */
    fun stopAllSounds() {
        sfxScope.coroutineContext[Job]?.cancelChildren()
    }

    fun playAudioThemePreview() {
        if (!soundEnabled) return
        sfxScope.launch {
            playCardDeal()
            delay(120L)
            playTrickWin()
        }
    }

    fun playCardTap() {
        if (!soundEnabled) return
        when (audioTheme) {
            AudioTheme.CLASSIC_CASINO -> playPcmAsync(durationMs = 42) { sampleRate, n ->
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
            AudioTheme.ZEN_WOOD -> playPcmAsync(durationMs = 54) { sampleRate, n ->
                ShortArray(n) { i ->
                    val t = i.toDouble() / sampleRate
                    val env = exp(-t * 62.0)
                    // Resonant hollow woodblock knock (fundamental + warm 2.75x woody overtone)
                    val fundamental = sin(2.0 * PI * (430.0 - 95.0 * (i.toDouble() / n)) * t) * 0.78
                    val overtone = sin(2.0 * PI * 1180.0 * t) * exp(-t * 145.0) * 0.26
                    ((fundamental + overtone) * env * 0.27 * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
            AudioTheme.MODERN_MINIMALIST -> playPcmAsync(durationMs = 26) { sampleRate, n ->
                ShortArray(n) { i ->
                    val t = i.toDouble() / sampleRate
                    val env = exp(-t * 175.0)
                    // Clean glassy micro-click
                    val ping = sin(2.0 * PI * (1380.0 - 220.0 * (i.toDouble() / n)) * t) * 0.85
                    val sheen = sin(2.0 * PI * 2760.0 * t) * exp(-t * 240.0) * 0.15
                    ((ping + sheen) * env * 0.21 * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
        }
    }

    fun playCardDeal() {
        if (!soundEnabled) return
        when (audioTheme) {
            AudioTheme.CLASSIC_CASINO -> playPcmAsync(durationMs = 56) { sampleRate, n ->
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
            AudioTheme.ZEN_WOOD -> playPcmAsync(durationMs = 68) { sampleRate, n ->
                val rng = Random(17)
                var lp = 0.0
                ShortArray(n) { i ->
                    val p = i.toDouble() / n
                    val t = i.toDouble() / sampleRate
                    val attack = (t / 0.010).coerceAtMost(1.0)
                    val env = attack * exp(-t * 46.0)
                    // Soft warm wooden slide + gentle bamboo resonance
                    val white = rng.nextDouble() * 2.0 - 1.0
                    lp = lp * 0.78 + white * 0.22
                    val bamboo = sin(2.0 * PI * (295.0 + 85.0 * p) * t) * 0.48
                    val knock = sin(2.0 * PI * 590.0 * t) * exp(-t * 110.0) * 0.18
                    ((lp * 0.45 + bamboo + knock) * env * 0.24 * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
            AudioTheme.MODERN_MINIMALIST -> playPcmAsync(durationMs = 40) { sampleRate, n ->
                val rng = Random(23)
                var lp = 0.0
                ShortArray(n) { i ->
                    val p = i.toDouble() / n
                    val t = i.toDouble() / sampleRate
                    val attack = (t / 0.005).coerceAtMost(1.0)
                    val env = attack * exp(-t * 88.0)
                    // Crisp airy UI flick with subtle high shimmer
                    val white = rng.nextDouble() * 2.0 - 1.0
                    lp = lp * 0.42 + white * 0.58
                    val airTone = sin(2.0 * PI * (720.0 + 340.0 * p) * t) * 0.34
                    ((lp * 0.46 + airTone) * env * 0.19 * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
        }
    }

    fun playBidPop() = when (audioTheme) {
        AudioTheme.CLASSIC_CASINO -> playChord(doubleArrayOf(523.25, 659.25), durationMs = 70, volume = 0.22f)
        AudioTheme.ZEN_WOOD -> playChord(doubleArrayOf(392.0, 587.33), durationMs = 88, volume = 0.21f)
        AudioTheme.MODERN_MINIMALIST -> playChord(doubleArrayOf(659.25, 987.77), durationMs = 52, volume = 0.17f)
    }

    fun playTrumpHide() = when (audioTheme) {
        AudioTheme.CLASSIC_CASINO -> playChord(doubleArrayOf(392.0, 523.25), durationMs = 115, volume = 0.22f)
        AudioTheme.ZEN_WOOD -> playChord(doubleArrayOf(329.63, 440.0), durationMs = 135, volume = 0.21f)
        AudioTheme.MODERN_MINIMALIST -> playChord(doubleArrayOf(523.25, 783.99), durationMs = 85, volume = 0.17f)
    }

    fun playTrumpReveal() {
        if (!soundEnabled) return
        when (audioTheme) {
            AudioTheme.CLASSIC_CASINO -> playSequenceAsync(
                notes = listOf(
                    523.25 to 90,
                    659.25 to 90,
                    783.99 to 110,
                    1046.50 to 210,
                ),
                stepOverlapMs = 35,
                volume = 0.25f,
            )
            AudioTheme.ZEN_WOOD -> playSequenceAsync(
                notes = listOf(
                    392.00 to 105,
                    440.00 to 105,
                    587.33 to 125,
                    783.99 to 230,
                ),
                stepOverlapMs = 40,
                volume = 0.23f,
            )
            AudioTheme.MODERN_MINIMALIST -> playSequenceAsync(
                notes = listOf(
                    659.25 to 68,
                    880.00 to 72,
                    1318.51 to 170,
                ),
                stepOverlapMs = 28,
                volume = 0.19f,
            )
        }
    }

    fun playTrickWin() = when (audioTheme) {
        AudioTheme.CLASSIC_CASINO -> playChord(doubleArrayOf(587.33, 880.0), durationMs = 140, volume = 0.23f)
        AudioTheme.ZEN_WOOD -> playSequenceAsync(
            notes = listOf(440.00 to 85, 587.33 to 135),
            stepOverlapMs = 35,
            volume = 0.22f,
        )
        AudioTheme.MODERN_MINIMALIST -> playChord(doubleArrayOf(783.99, 1174.66), durationMs = 95, volume = 0.18f)
    }

    fun playTrickSweep() {
        if (!soundEnabled) return
        when (audioTheme) {
            AudioTheme.CLASSIC_CASINO -> playPcmAsync(durationMs = 160) { sampleRate, n ->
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
            AudioTheme.ZEN_WOOD -> playPcmAsync(durationMs = 185) { sampleRate, n ->
                val rng = Random(31)
                var lp = 0.0
                ShortArray(n) { i ->
                    val p = i.toDouble() / n
                    val t = i.toDouble() / sampleRate
                    val env = sin(PI * p).coerceAtLeast(0.0) * exp(-t * 7.5)
                    val white = rng.nextDouble() * 2.0 - 1.0
                    lp = lp * 0.82 + white * 0.18
                    val warmSweep = sin(2.0 * PI * (330.0 - 110.0 * p) * t) * 0.55
                    ((lp * 0.45 + warmSweep) * env * 0.23 * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
            AudioTheme.MODERN_MINIMALIST -> playPcmAsync(durationMs = 110) { sampleRate, n ->
                val rng = Random(37)
                var lp = 0.0
                ShortArray(n) { i ->
                    val p = i.toDouble() / n
                    val t = i.toDouble() / sampleRate
                    val env = sin(PI * p).coerceAtLeast(0.0) * exp(-t * 13.0)
                    val white = rng.nextDouble() * 2.0 - 1.0
                    lp = lp * 0.50 + white * 0.50
                    val softWhoosh = sin(2.0 * PI * (640.0 - 260.0 * p) * t) * 0.40
                    ((lp * 0.42 + softWhoosh) * env * 0.17 * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
        }
    }

    fun playCountdownTick() {
        if (!soundEnabled) return
        val baseFreq = when (audioTheme) {
            AudioTheme.CLASSIC_CASINO -> 980.0
            AudioTheme.ZEN_WOOD -> 660.0
            AudioTheme.MODERN_MINIMALIST -> 1240.0
        }
        playPcmAsync(durationMs = 28) { sampleRate, n ->
            ShortArray(n) { i ->
                val t = i.toDouble() / sampleRate
                val env = exp(-t * 140.0)
                val sample = sin(2.0 * PI * baseFreq * t) * env * 0.16 * Short.MAX_VALUE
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
        sfxScope.launch {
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
        sfxScope.launch {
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
        try {
            delay(durationMs.toLong() + 50L)
        } finally {
            // A cancelled effect (see stopAllSounds) must still stop and
            // release its track instead of leaking a playing AudioTrack.
            runCatching { track.stop() }
            track.release()
        }
    }
}
