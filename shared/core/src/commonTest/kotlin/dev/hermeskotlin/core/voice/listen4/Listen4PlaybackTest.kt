package dev.hermeskotlin.core.voice.listen4

import dev.hermeskotlin.core.voice.engines.SpeechPcm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Listen4PlaybackTest {
    private fun tone(ms: Int, level: Short = 8_000): ShortArray = ShortArray(16 * ms) { i -> if (i % 2 == 0) level else (-level).toShort() }

    private fun quiet(ms: Int): ShortArray = ShortArray(16 * ms)

    @Test
    fun stretchesAreCutAtAQuietMomentOnceLongEnough() {
        val chunker = Listen4Chunker(minMs = 8_000, maxMs = 25_000, quietMs = 500)
        // A pause before the minimum doesn't cut.
        assertTrue(chunker.add(tone(3_000) + quiet(1_000) + tone(5_000)).isEmpty())
        val cut = chunker.add(quiet(600))
        assertEquals(1, cut.size)
        assertTrue(cut.single().sound)
        assertEquals(16 * 9_500, cut.single().samples.size)
        // What came after the cut is only quiet.
        assertFalse(chunker.flush()!!.sound)
        assertNull(chunker.flush())
    }

    @Test
    fun aLongStretchWithoutPausesIsCutAtTheMaximum() {
        val chunker = Listen4Chunker(minMs = 8_000, maxMs = 25_000)
        val cuts = chunker.add(tone(26_000))
        assertEquals(1, cuts.size)
        assertEquals(16 * 25_000, cuts.single().samples.size)
        val rest = chunker.flush()!!
        assertEquals(16 * 1_000, rest.samples.size)
        assertTrue(rest.sound)
    }

    @Test
    fun silenceIsMarkedAndNeverWrittenDown() = runTest {
        val chunker = Listen4Chunker(minMs = 1_000, maxMs = 2_000)
        val silent = chunker.add(quiet(2_000)).first()
        assertFalse(silent.sound)
        val capture = MutableStateFlow(Listen4Capture())
        val heard = mutableListOf<Int>()
        val queue = Listen4TranscribeQueue(backgroundScope, capture, transcribe = { pcm -> heard += pcm.bytes.size; "words" })
        queue.add(silent)
        queue.drain()
        assertTrue(heard.isEmpty())
        assertEquals("", capture.value.transcript)
    }

    @Test
    fun stretchesAreWrittenDownInOrderAndJoined() = runTest {
        val capture = MutableStateFlow(Listen4Capture(Listen4CaptureState.Capturing(0L)))
        val said = ArrayDeque(listOf(" first part. ", "", "second part"))
        var failures = 0
        val queue = Listen4TranscribeQueue(backgroundScope, capture, transcribe = { pcm: SpeechPcm ->
            assertEquals(16_000, pcm.sampleRate)
            assertEquals(1, pcm.channels)
            said.removeFirst()
        }, onFailed = { failures++ })
        repeat(3) { queue.add(Listen4Chunk(tone(100), sound = true)) }
        queue.add(Listen4Chunk(tone(100), sound = true))
        // The fourth fails: kept going, told once.
        queue.drain()
        assertEquals("first part. second part", capture.value.transcript)
        assertEquals(0, capture.value.pending)
        assertEquals(1, failures)
        queue.close()
    }

    @Test
    fun aChunksPcmIsLittleEndianSixteenBit() {
        val pcm = Listen4Chunk(shortArrayOf(1, -2, 0x1234), sound = true).pcm
        assertEquals(listOf<Byte>(1, 0, -2, -1, 0x34, 0x12), pcm.bytes.toList())
    }

    @Test
    fun theDraftSaysWhatItIsAndNamesWhatWasPlaying() {
        assertEquals("", listen4Draft(Listen4Capture(transcript = "  ")))
        assertEquals("Transcript of audio playing on my phone:\n\nhello there", listen4Draft(Listen4Capture(transcript = " hello there ")))
        assertEquals(
            "Transcript of audio playing on my phone (A Talk – Someone, Podcasts):\n\nhello",
            listen4Draft(Listen4Capture(transcript = "hello", nowPlaying = "A Talk – Someone, Podcasts")),
        )
        assertEquals("a b", listen4Append("a ", " b"))
        assertEquals("b", listen4Append("", "b "))
    }
}
