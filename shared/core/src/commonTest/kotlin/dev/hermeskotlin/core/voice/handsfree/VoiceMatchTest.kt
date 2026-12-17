package dev.hermeskotlin.core.voice.handsfree

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceMatchTest {
    @Test
    fun cosineSaysHowAlikeTwoVoicesPoint() {
        assertEquals(1f, VoiceMatchMath.cosine(floatArrayOf(1f, 2f, 3f), floatArrayOf(2f, 4f, 6f)), 1e-5f)
        assertEquals(0f, VoiceMatchMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-5f)
        assertEquals(-1f, VoiceMatchMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(-3f, 0f)), 1e-5f)
        // Different sizes or nothing at all match nothing.
        assertEquals(0f, VoiceMatchMath.cosine(floatArrayOf(1f), floatArrayOf(1f, 0f)))
        assertEquals(0f, VoiceMatchMath.cosine(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f)))
    }

    @Test
    fun theVoicePrintWeighsEverySentenceTheSameHoweverLoud() {
        val profile = VoiceMatchMath.profile(listOf(floatArrayOf(10f, 0f), floatArrayOf(0f, 1f)))
        assertEquals(profile[0], profile[1], 1e-5f)
        assertEquals(1f, VoiceMatchMath.cosine(profile, floatArrayOf(1f, 1f)), 1e-5f)
    }

    @Test
    fun aVoiceIsJudgedAgainstThePrintAtTheThreshold() {
        val print = floatArrayOf(1f, 0f)
        assertEquals(VoiceMatchVerdict.Accepted, VoiceMatchMath.evaluate(print, floatArrayOf(0.9f, 0.3f), 0.5f, 1_000).verdict)
        val other = VoiceMatchMath.evaluate(print, floatArrayOf(0.2f, 0.9f), 0.5f, 1_000)
        assertEquals(VoiceMatchVerdict.DifferentSpeaker, other.verdict)
        assertFalse(other.passes)
        assertTrue(other.score!! < 0.5f)
        // Too little speech to tell is turned away too, and says so.
        assertEquals(VoiceMatchVerdict.TooShort, VoiceMatchMath.evaluate(print, floatArrayOf(1f, 0f), 0.5f, 200).verdict)
        // Nothing enrolled, or no model: everyone passes, as without Voice Match.
        assertTrue(VoiceMatchMath.evaluate(null, floatArrayOf(1f, 0f), 0.5f, 1_000).passes)
        assertTrue(VoiceMatchMath.evaluate(print, null, 0.5f, 1_000).passes)
    }

    @Test
    fun speechIsMeasuredByItsLevel() {
        val second = FloatArray(16_000) { if (it < 8_000) sin(it / 5.0).toFloat() * 0.3f else 0f }
        assertEquals(500L, voiceMatchSpeechMs(second))
    }

    @Test
    fun pcmBecomesSamples() {
        val samples = voiceMatchSamples(byteArrayOf(0, 0x40, 0, 0xC0.toByte(), 0xFF.toByte(), 0x7F))
        assertEquals(0.5f, samples[0])
        assertEquals(-0.5f, samples[1])
        assertEquals(32_767f / 32_768f, samples[2])
    }

    @Test
    fun theRingKeepsTheLastSecondsInOrder() {
        val ring = VoiceMatchRing(sampleRate = 10, windowMs = 1_000)
        ring.add(ShortArray(7) { (it + 1).toShort() }, 7)
        assertEquals(7, ring.snapshot().size)
        ring.add(ShortArray(7) { (it + 8).toShort() }, 7)
        val kept = ring.snapshot().map { (it * 32_768f).toInt() }
        assertEquals((5..14).toList(), kept)
        ring.clear()
        assertEquals(0, ring.snapshot().size)
    }

    @Test
    fun aCutInHoldsTheReplyOnlyOnceTheEnrolledVoiceIsHeard() = runTest {
        var accept = true
        val asked = mutableListOf<Int>()
        val check = VoiceMatchCutIn({ use, samples -> asked += samples.size; assertEquals(VoiceMatchUse.CutIn, use); accept }, this, waitMs = 500, context = Dispatchers.Unconfined)
        assertNull(check.verdict(0, { ByteArray(0) }, done = false))
        check.tripped(1_000)
        assertTrue(check.checking)
        assertNull(check.verdict(1_200, { ByteArray(3_200) }, done = false), "not yet 500 ms of them")
        assertNull(check.verdict(1_500, { ByteArray(16_000) }, done = false), "asked now, answered with the next frame")
        assertEquals(true, check.verdict(1_520, { ByteArray(16_000) }, done = false))
        assertEquals(listOf(8_000), asked)
        assertFalse(check.checking)
        // Another voice: turned away, and checked sooner when they stop first.
        accept = false
        check.tripped(3_000)
        assertNull(check.verdict(3_100, { ByteArray(3_200) }, done = true))
        assertEquals(false, check.verdict(3_120, { ByteArray(3_200) }, done = true))
        check.close()
    }

    @Test
    fun aCheckThatFailsLetsThemThrough() = runTest {
        val check = VoiceMatchCutIn({ _, _ -> error("model gone") }, this, waitMs = 0, context = Dispatchers.Unconfined)
        check.tripped(0)
        assertNull(check.verdict(0, { ByteArray(10) }, done = false))
        assertEquals(true, check.verdict(20, { ByteArray(10) }, done = false))
    }
}
