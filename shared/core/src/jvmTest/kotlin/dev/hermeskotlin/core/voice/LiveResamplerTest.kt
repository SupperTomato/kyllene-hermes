package dev.hermeskotlin.core.voice

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A desktop microphone's audio, as the gateway's live words take it: 16 kHz mono. */
class LiveResamplerTest {

    private fun pcm(samples: List<Short>): ByteArray = ByteArray(samples.size * 2).also { out ->
        samples.forEachIndexed { i, s ->
            out[i * 2] = (s.toInt() and 255).toByte()
            out[i * 2 + 1] = (s.toInt() shr 8).toByte()
        }
    }

    private fun samples(bytes: ByteArray): List<Int> =
        (bytes.indices step 2).map { ((bytes[it].toInt() and 255) or (bytes[it + 1].toInt() shl 8)).toShort().toInt() }

    @Test
    fun fortyEightKilohertzStereoComesOutAThirdAsLongInMono() {
        val resampler = LiveResampler()
        var total = 0
        // A second of 10 ms frames: 480 stereo samples each, the same tone on both sides.
        repeat(100) { frame ->
            val tone = (0 until 480).flatMap { i ->
                val v = (sin(2 * PI * 440 * (frame * 480 + i) / 48_000.0) * 10_000).toInt().toShort()
                listOf(v, v)
            }
            total += samples(resampler.of(pcm(tone), 48_000, 2)).size
        }
        assertTrue(total in 15_990..16_010, "$total samples")
    }

    @Test
    fun theChannelsAreAveraged() {
        val out = samples(LiveResampler().of(pcm(listOf<Short>(1_000, 3_000, 1_000, 3_000, 1_000, 3_000, 1_000, 3_000)), 16_000, 2))
        assertTrue(out.all { abs(it - 2_000) <= 1 }, "$out")
    }

    @Test
    fun sixteenKilohertzMonoPassesThroughAcrossFrames() {
        val resampler = LiveResampler()
        val first = samples(resampler.of(pcm(listOf<Short>(0, 100, 200)), 16_000, 1))
        val second = samples(resampler.of(pcm(listOf<Short>(300, 400)), 16_000, 1))
        // Each frame's last sample waits for the next one's first, to run on into it.
        assertEquals(listOf(0, 100, 200, 300), first + second)
    }
}
