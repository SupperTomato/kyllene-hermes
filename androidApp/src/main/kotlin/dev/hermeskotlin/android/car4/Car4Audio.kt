package dev.hermeskotlin.android.car4

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/** A request recorded with the car's microphone, as the gateway's transcription takes it: 16-bit mono PCM in a WAV. */
object Car4Wav {
    /** [pcm] (16-bit little-endian mono at [sampleRate]) with a WAV header in front. */
    fun of(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun int(value: Int) = repeat(4) { out.write((value ushr (8 * it)) and 0xFF) }
        fun short(value: Int) = repeat(2) { out.write((value ushr (8 * it)) and 0xFF) }
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        int(36 + pcm.size)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        int(16)
        short(1) // PCM
        short(1) // mono
        int(sampleRate)
        int(sampleRate * 2) // bytes a second
        short(2) // bytes a frame
        short(16) // bits a sample
        out.write("data".toByteArray(Charsets.US_ASCII))
        int(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }

    /** The loudness of 16-bit little-endian PCM [bytes] (the first [length]), 0 to 32767. */
    fun rms(bytes: ByteArray, length: Int = bytes.size): Double {
        val samples = length / 2
        if (samples == 0) return 0.0
        var sum = 0.0
        for (i in 0 until samples) {
            val sample = ((bytes[2 * i + 1].toInt() shl 8) or (bytes[2 * i].toInt() and 0xFF)).toShort().toDouble()
            sum += sample * sample
        }
        return sqrt(sum / samples)
    }
}

/**
 * When a request spoken in the car has ended, from the loudness of each piece read off the microphone: after speech
 * then [silenceMs] of quiet, or at [maxMs]; with no speech within [waitMs], it ends with nothing heard. Nothing has to
 * be tapped while driving.
 */
class Car4Endpointer(
    private val speechLevel: Double = 900.0,
    private val silenceMs: Long = 1_500,
    private val waitMs: Long = 8_000,
    private val maxMs: Long = 30_000,
    /** Speech has to last this long to count, so a bump or a click doesn't start the wait for quiet. */
    private val minSpeechMs: Long = 250,
) {
    enum class State { Waiting, Hearing, Ended, NothingHeard }

    private var elapsed = 0L
    private var loudFor = 0L
    private var quietFor = 0L
    private var heard = false

    var state: State = State.Waiting
        private set

    /** One piece of [ms] at loudness [rms]; the state after it. */
    fun feed(rms: Double, ms: Long): State {
        if (state == State.Ended || state == State.NothingHeard) return state
        elapsed += ms
        if (rms >= speechLevel) {
            loudFor += ms
            quietFor = 0
            if (loudFor >= minSpeechMs) heard = true
        } else {
            quietFor += ms
            if (!heard) loudFor = 0
        }
        state = when {
            heard && (quietFor >= silenceMs || elapsed >= maxMs) -> State.Ended
            !heard && elapsed >= waitMs -> State.NothingHeard
            heard -> State.Hearing
            else -> State.Waiting
        }
        return state
    }
}
