package com.vincitikus.emulationstore.feedback

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Synthesises the app's sounds, so no audio files ship in the APK: short interface blips and a
 * slow ambient loop, all built from sine waves.
 */
object Tones {
    const val SampleRate = 22_050

    /** A note: frequency in Hz, start and length in seconds, loudness 0..1. */
    private data class Note(val hz: Double, val start: Double, val length: Double, val gain: Double = 1.0)

    enum class Effect { Move, Select, Back, Open, Success, Error }

    fun effect(effect: Effect): ShortArray = when (effect) {
        Effect.Move -> blips(Note(880.0, 0.0, 0.045, 0.5))
        Effect.Select -> blips(Note(660.0, 0.0, 0.06), Note(990.0, 0.05, 0.09))
        Effect.Back -> blips(Note(520.0, 0.0, 0.06), Note(390.0, 0.05, 0.09))
        Effect.Open -> blips(Note(440.0, 0.0, 0.07), Note(660.0, 0.05, 0.07), Note(880.0, 0.10, 0.12))
        Effect.Success -> blips(Note(523.25, 0.0, 0.10), Note(659.25, 0.09, 0.10), Note(783.99, 0.18, 0.10), Note(1046.5, 0.27, 0.25))
        Effect.Error -> blips(Note(220.0, 0.0, 0.12), Note(196.0, 0.13, 0.20))
    }

    /** Plucked notes with a fast attack and an exponential fade. */
    private fun blips(vararg notes: Note): ShortArray {
        val seconds = notes.maxOf { it.start + it.length } + 0.02
        val out = DoubleArray((seconds * SampleRate).toInt())
        for (note in notes) {
            val first = (note.start * SampleRate).toInt()
            val count = (note.length * SampleRate).toInt()
            for (i in 0 until count) {
                val t = i.toDouble() / SampleRate
                val envelope = min(1.0, t / 0.004) * exp(-t * 5.0 / note.length)
                val wave = sin(2 * PI * note.hz * t) + 0.25 * sin(2 * PI * note.hz * 2 * t)
                if (first + i < out.size) out[first + i] += wave * envelope * note.gain * 0.5
            }
        }
        return toPcm(out)
    }

    /**
     * A 32-second pad that loops seamlessly: four slow chords, each a stack of slightly detuned
     * sines that swell and fade into the next.
     */
    fun ambientLoop(): ShortArray {
        val chordSeconds = 8.0
        val chords = listOf(
            doubleArrayOf(110.00, 164.81, 220.00, 261.63, 329.63), // A minor
            doubleArrayOf(87.31, 130.81, 174.61, 220.00, 261.63), // F major
            doubleArrayOf(130.81, 196.00, 261.63, 329.63, 392.00), // C major
            doubleArrayOf(98.00, 146.83, 196.00, 246.94, 293.66), // G major
        )
        val total = (chordSeconds * chords.size * SampleRate).toInt()
        val out = DoubleArray(total)
        val chordSamples = (chordSeconds * SampleRate).toInt()
        // Each chord sounds for 1.5 slots, so it overlaps the next one (and the last wraps to the first).
        val span = (chordSamples * 1.5).toInt()
        chords.forEachIndexed { index, chord ->
            val first = index * chordSamples
            for (i in 0 until span) {
                val t = i.toDouble() / SampleRate
                val phase = i.toDouble() / span
                val envelope = sin(PI * phase).let { it * it }
                var sample = 0.0
                chord.forEachIndexed { voice, hz ->
                    val weight = 1.0 / (voice + 1.5)
                    sample += weight * (sin(2 * PI * hz * t) + sin(2 * PI * hz * 1.003 * t + voice))
                }
                out[(first + i) % total] += sample * envelope * 0.12
            }
        }
        return toPcm(out)
    }

    private fun toPcm(samples: DoubleArray): ShortArray =
        ShortArray(samples.size) { (samples[it].coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort() }

    /** Writes 16-bit mono PCM as a WAV file. */
    fun writeWav(file: File, pcm: ShortArray) {
        val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { pcm.forEach { putShort(it) } }.array()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(SampleRate); putInt(SampleRate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data.size)
        }.array()
        file.outputStream().use { out ->
            ByteArrayOutputStream(header.size + data.size).apply { write(header); write(data) }.writeTo(out)
        }
    }
}
