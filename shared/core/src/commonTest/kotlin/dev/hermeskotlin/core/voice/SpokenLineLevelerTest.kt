package dev.hermeskotlin.core.voice

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SpokenLineLevelerTest {
    private val rate = 24_000

    /** [seconds] of a 220 Hz tone at [db] dBFS RMS, as 16-bit little-endian PCM. */
    private fun tone(db: Double, seconds: Double): ByteArray {
        val amplitude = 10.0.pow(db / 20) * sqrt(2.0)
        val n = (rate * seconds).toInt()
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (amplitude * sin(2 * PI * 220 * i / rate) * 32767).toInt().coerceIn(-32768, 32767)
            out[2 * i] = (v and 0xFF).toByte()
            out[2 * i + 1] = (v shr 8 and 0xFF).toByte()
        }
        return out
    }

    private fun Double.pow(x: Double) = kotlin.math.exp(x * kotlin.math.ln(this))

    private fun rmsDb(pcm: ByteArray, from: Int = 0): Double {
        var sum = 0.0
        val n = pcm.size / 2
        for (i in from until n) {
            val v = ((pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)).toShort() / 32768.0
            sum += v * v
        }
        return 10 * log10(sum / (n - from))
    }

    private fun peak(pcm: ByteArray): Int {
        var p = 0
        for (i in 0 until pcm.size / 2) p = maxOf(p, kotlin.math.abs(((pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)).toShort().toInt()))
        return p
    }

    @Test
    fun aNormalLineGoesThroughBitForBit() {
        val leveler = SpokenLineLeveler(rate)
        val chunk = tone(-18.0, 0.5)
        assertSame(chunk, leveler.process(chunk))
        assertEquals(1f, leveler.gain)
    }

    @Test
    fun aQuietLineIsRaisedToTheTarget() {
        val leveler = SpokenLineLeveler(rate)
        val out = leveler.process(tone(-36.0, 1.0))
        val level = rmsDb(out)
        assertTrue(level > -25.5 && level < -22.5, "levelled to $level dB")
        assertNotNull(leveler.levelDb)
    }

    @Test
    fun noLineIsRaisedMoreThanTheMostItMayBe() {
        val out = SpokenLineLeveler(rate).process(tone(-48.0, 1.0))
        val level = rmsDb(out)
        assertTrue(level < -48.0 + SpokenLineLeveler.MAX_GAIN_DB + 0.5, "raised to $level dB")
        assertTrue(level > -48.0 + SpokenLineLeveler.MAX_GAIN_DB - 1.0, "raised to $level dB")
    }

    @Test
    fun aLoudPassageAfterAQuietStartNeverClips() {
        val leveler = SpokenLineLeveler(rate)
        leveler.process(tone(-36.0, 0.6))
        val loud = leveler.process(tone(-6.0, 0.6))
        assertTrue(peak(loud) < 32767 * SpokenLineLeveler.TOP + 2, "peak ${peak(loud)}")
    }

    @Test
    fun silenceAloneIsLeftAsItIs() {
        val silence = ByteArray(rate)
        assertSame(silence, SpokenLineLeveler(rate).process(silence))
    }

    @Test
    fun aChunkCanEndHalfWayThroughASample() {
        val pcm = tone(-36.0, 0.4)
        val whole = SpokenLineLeveler(rate).process(pcm)
        val leveler = SpokenLineLeveler(rate)
        val split = leveler.process(pcm.copyOfRange(0, 4801)) + leveler.process(pcm.copyOfRange(4801, pcm.size))
        assertEquals(whole.size, split.size)
        assertTrue(rmsDb(split) > -26.0)
    }

    @Test
    fun theLimiterBendsOnlyPastItsKnee() {
        assertEquals(0.5f, SpokenLineLeveler.limit(0.5f))
        assertTrue(SpokenLineLeveler.limit(1.5f) < 1f)
        assertTrue(SpokenLineLeveler.limit(-1.5f) > -1f)
    }

    @Test
    fun aQuietWavClipIsLevelledAndAnyOtherClipIsLeftAlone() {
        val pcm = tone(-36.0, 0.5)
        val clip = SpokenAudio(wav(pcm, rate), "audio/wav")
        val levelled = levelSpokenClip(clip)
        assertTrue(rmsDb(levelled.bytes.copyOfRange(44, levelled.bytes.size)) > -26.0)
        assertContentEquals(clip.bytes.copyOfRange(0, 44), levelled.bytes.copyOfRange(0, 44))
        val mp3 = SpokenAudio(byteArrayOf(1, 2, 3), "audio/mpeg")
        assertSame(mp3, levelSpokenClip(mp3))
        val normal = SpokenAudio(wav(tone(-18.0, 0.3), rate), "audio/wav")
        assertSame(normal, levelSpokenClip(normal))
    }
}
