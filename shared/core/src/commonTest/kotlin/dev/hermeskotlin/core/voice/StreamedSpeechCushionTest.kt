package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamedSpeechCushionTest {
    /** 24 kHz mono 16-bit: 48 bytes a millisecond. */
    private val rate = 24_000 * 2
    private fun ms(n: Long) = ByteArray((n * rate / 1000).toInt())

    @Test
    fun aStreamKeepingUpStartsAfterTheOpeningCushion() {
        var now = 0L
        val cushion = StreamedSpeechCushion(rate, textChars = { 0 }, pace = StreamedSpeechPace(), clock = { now })
        // 100 ms of audio every 100 ms: real time.
        repeat(3) {
            now += 100
            assertNull(cushion.offer(ms(100), queuedMs = 0))
        }
        now += 100
        val out = assertNotNull(cushion.offer(ms(100), queuedMs = 0))
        assertEquals(ms(400).size, out.size)
        // Then it's written straight through.
        now += 100
        assertEquals(ms(100).size, cushion.offer(ms(100), queuedMs = 300)?.size)
    }

    @Test
    fun aSlowStreamWithTextStillToComeHoldsLonger() {
        var now = 0L
        // 200 characters at 65 ms a character is about 15 s of speech still to come.
        val cushion = StreamedSpeechCushion(rate, textChars = { 200 }, pace = StreamedSpeechPace(), clock = { now })
        var released: ByteArray? = null
        var heldMs = 0L
        // Half real time: 100 ms of audio every 200 ms.
        while (released == null && heldMs < 3_000) {
            now += 200
            heldMs += 100
            released = cushion.offer(ms(100), queuedMs = 0)
        }
        assertNotNull(released)
        // Far more than the 400 ms a stream keeping up waits for, and never past the cap.
        assertTrue(heldMs > 1_000, "held $heldMs ms")
        assertTrue(heldMs <= StreamedSpeechCushion.MAX_HOLD_MS + 100, "held $heldMs ms")
    }

    @Test
    fun aboutToRunDryItHoldsAgain() {
        var now = 0L
        val cushion = StreamedSpeechCushion(rate, clock = { now }, pace = StreamedSpeechPace())
        now += 400
        assertNotNull(cushion.offer(ms(400), queuedMs = 0))
        now += 100
        // The player has almost nothing left while the stream still comes: held again, not written.
        assertNull(cushion.offer(ms(100), queuedMs = 10))
        assertEquals(1, cushion.dryCount)
        assertTrue(cushion.holding)
        // The stream's end lets go of what's held.
        assertEquals(ms(100).size, cushion.finish()?.size)
        assertNull(cushion.finish())
    }

    @Test
    fun aLongPauseInTheStreamIsTheAgentWorkingNotAStall() {
        var now = 0L
        val cushion = StreamedSpeechCushion(rate, clock = { now }, pace = StreamedSpeechPace())
        now += 400
        assertNotNull(cushion.offer(ms(400), queuedMs = 0))
        // Three seconds of nothing, the player long empty: a new stretch with a plain breath, not a doubled one.
        now += 3_000
        assertNull(cushion.offer(ms(100), queuedMs = 0))
        now += 100
        val out = cushion.offer(ms(200), queuedMs = 0)
        assertEquals(ms(300).size, out?.size)
    }

    @Test
    fun theLeadGrowsWithEachDry() {
        assertEquals(250, StreamedSpeechLead.neededMs(250, 1.0, 0, 0, 2_500))
        // Half speed with 2 s to come: 1 s late, plus the breath.
        assertEquals(1_250, StreamedSpeechLead.neededMs(250, 0.5, 2_000, 0, 2_500))
        // A dry assumes a second more is coming and doubles the breath.
        assertEquals(1_000, StreamedSpeechLead.neededMs(250, 0.5, 0, 1, 2_500))
        assertEquals(2_500, StreamedSpeechLead.neededMs(250, 0.1, 10_000, 3, 2_500))
    }

    @Test
    fun thePaceIsLearnedButNotFromRunawaysOrShortLines() {
        val pace = StreamedSpeechPace()
        pace.learn(chars = 5, audioMs = 2_000)
        assertEquals(StreamedSpeechPace.DEFAULT_MS_PER_CHAR, pace.msPerChar)
        pace.learn(chars = 100, audioMs = 30_000)
        assertEquals(StreamedSpeechPace.DEFAULT_MS_PER_CHAR, pace.msPerChar)
        pace.learn(chars = 100, audioMs = 8_000)
        assertEquals(65.0 * 0.6 + 80.0 * 0.4, pace.msPerChar, 0.001)
        assertEquals(0L, pace.expectedMs(0))
    }

    @Test
    fun monoIsUpsampledToStereoAcrossChunks() {
        val up = StreamedPcmUpsampler(24_000, 48_000)
        // One sample, 1000, split across two chunks.
        assertContentEquals(ByteArray(0), up.convert(byteArrayOf(0xE8.toByte())))
        val first = up.convert(byteArrayOf(0x03))
        // No sample before it: both output frames hold it, left and right alike.
        assertContentEquals(byteArrayOf(0xE8.toByte(), 3, 0xE8.toByte(), 3, 0xE8.toByte(), 3, 0xE8.toByte(), 3), first)
        // The next, 2000, is reached through the halfway point 1500 (0x05DC).
        val second = up.convert(byteArrayOf(0xD0.toByte(), 0x07))
        assertContentEquals(byteArrayOf(0xDC.toByte(), 5, 0xDC.toByte(), 5, 0xD0.toByte(), 7, 0xD0.toByte(), 7), second)
    }

    @Test
    fun stereoInputKeepsItsChannels() {
        val up = StreamedPcmUpsampler(16_000, 48_000, inChannels = 2)
        val out = up.convert(byteArrayOf(10, 0, 20, 0))
        assertEquals(3 * 4, out.size)
        assertEquals(10, out[0].toInt())
        assertEquals(20, out[2].toInt())
    }

    @Test
    fun theTrackRateIsOneTheInputDivides() {
        assertEquals(48_000, StreamedPcmUpsampler.trackRate(24_000))
        assertEquals(48_000, StreamedPcmUpsampler.trackRate(16_000))
        assertEquals(44_100, StreamedPcmUpsampler.trackRate(22_050))
        assertEquals(11_025 * 3 + 1, StreamedPcmUpsampler.trackRate(11_025 * 3 + 1))
        assertFailsWith<IllegalArgumentException> { StreamedPcmUpsampler(22_050, 48_000) }
    }
}
