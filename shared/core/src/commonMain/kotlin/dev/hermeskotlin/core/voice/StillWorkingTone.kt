package dev.hermeskotlin.core.voice

import kotlin.math.PI
import kotlin.math.sin

/**
 * The voice chat's "still working" sound: one very short, quiet, low tone (G4, 392 Hz, 180 ms) that fades in and out
 * so it doesn't click, at about 7% of full scale, well under the voice. 16-bit little-endian mono PCM at
 * [VOICE_CUE_SAMPLE_RATE].
 */
val stillWorkingTonePcm: ByteArray by lazy {
    val count = VOICE_CUE_SAMPLE_RATE * STILL_WORKING_TONE_MS / 1000
    val pcm = ByteArray(count * 2)
    for (i in 0 until count) {
        val envelope = sin(PI * i / count)
        val sample = (sin(2 * PI * STILL_WORKING_HZ * i / VOICE_CUE_SAMPLE_RATE) * envelope * STILL_WORKING_AMPLITUDE).toInt()
        pcm[2 * i] = sample.toByte()
        pcm[2 * i + 1] = (sample shr 8).toByte()
    }
    pcm
}

/**
 * When the still-working tone sounds: after [firstMs] of the agent working in silence (no voice, no narration line, no
 * one talking), then every [everyMs] while it stays silent. Pure, so it's tested without a clock.
 */
class StillWorkingSchedule(private val firstMs: Long = FIRST_MS, private val everyMs: Long = EVERY_MS) {
    private var quietSince = -1L
    private var lastTone = -1L

    /** Whether a tone is due at [nowMs]; [quiet]: the agent works and nothing is sounding. */
    fun due(quiet: Boolean, nowMs: Long): Boolean {
        if (!quiet) {
            quietSince = -1
            lastTone = -1
            return false
        }
        if (quietSince < 0) quietSince = nowMs
        val due = if (lastTone < 0) nowMs - quietSince >= firstMs else nowMs - lastTone >= everyMs
        if (due) lastTone = nowMs
        return due
    }

    companion object {
        const val FIRST_MS = 4_000L
        const val EVERY_MS = 10_000L
    }
}

const val STILL_WORKING_TONE_MS = 180
private const val STILL_WORKING_HZ = 392.0
private const val STILL_WORKING_AMPLITUDE = 2_400.0
