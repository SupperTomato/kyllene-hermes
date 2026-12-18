package dev.hermeskotlin.core.voice

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AdaptiveReplyVolumeTest {
    private fun at(h: Int, m: Int = 0) = h * 60 + m

    @Test
    fun theNightCurveRampsInAndOut() {
        assertEquals(0f, AdaptiveReplyVolume.nightness(at(12)))
        assertEquals(0f, AdaptiveReplyVolume.nightness(at(21, 30)))
        assertEquals(0.5f, AdaptiveReplyVolume.nightness(at(22)))
        assertEquals(1f, AdaptiveReplyVolume.nightness(at(22, 30)))
        assertEquals(1f, AdaptiveReplyVolume.nightness(at(3)))
        assertEquals(1f, AdaptiveReplyVolume.nightness(at(6, 30)))
        assertEquals(0.5f, AdaptiveReplyVolume.nightness(at(7)))
        assertEquals(0f, AdaptiveReplyVolume.nightness(at(7, 30)))
    }

    @Test
    fun speechDropsMoreThanChimesAtNight() {
        assertEquals(AdaptiveReplyVolume.NIGHT_SPEECH_DB, AdaptiveReplyVolume.gainDb(at(2), null))
        assertEquals(AdaptiveReplyVolume.NIGHT_CHIME_DB, AdaptiveReplyVolume.gainDb(at(2), null, AdaptiveSound.Chime))
        assertEquals(0f, AdaptiveReplyVolume.gainDb(at(14), null))
    }

    @Test
    fun aNoisyRoomGetsLouderUpToTheCap() {
        assertEquals(0f, AdaptiveReplyVolume.gainDb(at(14), 0.01f))
        val middle = AdaptiveReplyVolume.gainDb(at(14), (AdaptiveReplyVolume.QUIET_NOISE + AdaptiveReplyVolume.LOUD_NOISE) / 2)
        assertTrue(abs(middle - AdaptiveReplyVolume.MAX_BOOST_DB / 2) < 0.01f, "$middle")
        assertEquals(AdaptiveReplyVolume.MAX_BOOST_DB, AdaptiveReplyVolume.gainDb(at(14), 0.9f))
        // Noise at night lifts the night's cut, never past the cap.
        assertEquals(0f, AdaptiveReplyVolume.gainDb(at(2), 0.9f))
    }

    @Test
    fun noiseIsALowPercentileOfQuietFramesOnly() {
        var now = 0L
        val tracker = RoomNoiseTracker { now }
        repeat(99) { now += 20; tracker.observe(0.02f, speech = false, appSound = false) }
        assertNull(tracker.floor)
        // Speech and the app's own sound don't count, however loud.
        repeat(500) { now += 20; tracker.observe(0.9f, speech = true, appSound = false) }
        repeat(500) { now += 20; tracker.observe(0.9f, speech = false, appSound = true) }
        repeat(30) { now += 20; tracker.observe(0.02f, speech = false, appSound = false) }
        assertEquals(0.02f, tracker.floor)
        // A door slam among the quiet frames doesn't move a low percentile.
        repeat(10) { now += 20; tracker.observe(0.8f, speech = false, appSound = false) }
        repeat(30) { now += 20; tracker.observe(0.02f, speech = false, appSound = false) }
        assertEquals(0.02f, tracker.floor)
    }

    @Test
    fun theWindowForgetsAQuietMorning() {
        var now = 0L
        val tracker = RoomNoiseTracker { now }
        repeat(200) { now += 20; tracker.observe(0.01f, speech = false, appSound = false) }
        now += RoomNoiseTracker.WINDOW_MS + 1
        repeat(200) { now += 20; tracker.observe(0.2f, speech = false, appSound = false) }
        assertEquals(0.2f, tracker.floor)
    }

    private fun pcm(vararg samples: Int): ByteArray = ByteArray(samples.size * 2).also { out ->
        samples.forEachIndexed { i, s -> out[2 * i] = (s and 0xFF).toByte(); out[2 * i + 1] = (s shr 8 and 0xFF).toByte() }
    }

    private fun samples(bytes: ByteArray): List<Int> = (0 until bytes.size / 2).map { ((bytes[2 * it].toInt() and 0xFF) or (bytes[2 * it + 1].toInt() shl 8)).toShort().toInt() }

    @Test
    fun aGainOfOneLeavesTheBytesAlone() {
        val chunk = pcm(100, -200, 300)
        assertSame(chunk, AdaptiveGain(1f).process(chunk))
    }

    @Test
    fun softerHalvesAndLouderNeverClips() {
        assertEquals(listOf(500, -1000), samples(AdaptiveGain(0.5f).process(pcm(1000, -2000))))
        val loud = samples(AdaptiveGain(2.8f).process(pcm(30_000, -30_000, 1_000)))
        assertTrue(loud[0] in 29_000..32_767 && loud[1] in -32_768..-29_000, "$loud")
        assertTrue(abs(loud[2] - 2_800) <= 2, "$loud")
    }

    @Test
    fun aSampleSplitBetweenChunksIsKeptWhole() {
        val gain = AdaptiveGain(0.5f)
        val whole = pcm(1000, 2000)
        val a = gain.process(whole.copyOfRange(0, 3))
        val b = gain.process(whole.copyOfRange(3, 4))
        assertEquals(listOf(500, 1000), samples(a + b))
    }

    @Test
    fun aWavClipIsScaledAndAnMp3IsNot() {
        val clip = SpokenAudio(wav(pcm(1000, -1000), 24_000), "audio/wav")
        val softer = adaptiveGainClip(clip, 0.5f)
        assertEquals(clip.bytes.size, softer.bytes.size)
        assertEquals(listOf(500, -500), samples(softer.bytes.copyOfRange(44, softer.bytes.size)))
        val mp3 = SpokenAudio(byteArrayOf(1, 2, 3), "audio/mpeg")
        assertSame(mp3, adaptiveGainClip(mp3, 0.5f))
    }
}
