package dev.hermeskotlin.core.voice

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SilentMicWatchTest {
    private val frameMs = 20L

    private fun zeros() = ShortArray(320)

    /** Speech far quieter than anyone talks: a 200 Hz tone peaking at [peak] steps of 32,767. */
    private fun quiet(peak: Int, offset: Int = 0) = ShortArray(320) { (peak * sin(2 * PI * 200 * (it + offset) / 16_000.0)).toInt().toShort() }

    @Test
    fun fiveSecondsOfZerosIsADeadMicrophone() {
        val watch = SilentMicWatch()
        var elapsed = 0L
        var dead = false
        while (!dead) {
            elapsed += frameMs
            dead = watch.frame(SilentMicWatch.peakOf(zeros()), elapsed)
            assertTrue(elapsed <= SilentMicWatch.SILENT_WINDOW_MS)
        }
        assertEquals(SilentMicWatch.SILENT_WINDOW_MS, elapsed)
        assertTrue(watch.dead)
    }

    @Test
    fun quietSpeechNeverTripsIt() {
        val watch = SilentMicWatch()
        var elapsed = 0L
        repeat(1_000) { i ->
            elapsed += frameMs
            // A whisper at -60 dBFS between long stretches of zeros: still a working microphone.
            val frame = if (i % 50 == 0) quiet(32, i * 320) else zeros()
            assertFalse(watch.frame(SilentMicWatch.peakOf(frame), elapsed))
        }
        assertTrue(watch.alive)
        assertFalse(watch.dead)
    }

    @Test
    fun soundLateInTheWindowStillCounts() {
        val watch = SilentMicWatch()
        var elapsed = 0L
        repeat(240) {
            elapsed += frameMs
            watch.frame(0, elapsed)
        }
        elapsed += frameMs
        assertFalse(watch.frame(SilentMicWatch.peakOf(quiet(5)), elapsed))
        // Once alive, zeros never decide again.
        repeat(500) {
            elapsed += frameMs
            assertFalse(watch.frame(0, elapsed))
        }
    }

    @Test
    fun oneBitOfDitherIsStillDigitalSilence() {
        val watch = SilentMicWatch(windowMs = 100)
        val dither = ShortArray(320) { if (it % 2 == 0) 1 else -1 }
        var elapsed = 0L
        repeat(5) {
            elapsed += frameMs
            watch.frame(SilentMicWatch.peakOf(dither), elapsed)
        }
        assertTrue(watch.dead)
    }

    @Test
    fun noAudioAtAllForTheWindowIsDeadToo() {
        val watch = SilentMicWatch()
        assertFalse(watch.nothingFor(4_000))
        assertTrue(watch.nothingFor(5_000))
        // A microphone that sent frames is judged by them, not by a pause in them.
        val other = SilentMicWatch()
        other.frame(400, 20)
        assertFalse(other.nothingFor(10_000))
    }

    @Test
    fun peakOfTakesTheLargestSampleBySize() {
        assertEquals(0, SilentMicWatch.peakOf(zeros()))
        assertEquals(32_768, SilentMicWatch.peakOf(shortArrayOf(5, Short.MIN_VALUE, 7)))
        assertEquals(9, SilentMicWatch.peakOf(shortArrayOf(-9, 3, 100), count = 2))
    }
}
