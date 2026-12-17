package dev.hermeskotlin.core.voice

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceCuesTest {

    private fun samples(pcm: ByteArray) = (pcm.indices step 2).map { (pcm[it].toInt() and 0xFF) or (pcm[it + 1].toInt() shl 8) }

    @Test
    fun eachCueIsTwoShortNotes() {
        // Two 70 ms notes at 24 kHz, 16-bit.
        assertEquals(2 * 1680 * 2, VoiceCue.YourTurn.pcm.size)
        assertEquals(VoiceCue.YourTurn.pcm.size, VoiceCue.GotIt.pcm.size)
    }

    @Test
    fun theyFadeInAndOutWithoutAClickAndStayQuiet() {
        val s = samples(VoiceCue.YourTurn.pcm)
        assertEquals(0, s.first())
        assertTrue(abs(s.last()) < 200)
        assertTrue(s.all { abs(it) <= 8_000 })
        assertTrue(s.any { abs(it) > 4_000 })
    }

    @Test
    fun yourTurnRisesAndGotItFalls() {
        // Zero crossings count the pitch of each half.
        fun crossings(part: List<Int>) = part.zipWithNext().count { (a, b) -> a < 0 && b >= 0 }
        val rise = samples(VoiceCue.YourTurn.pcm)
        val fall = samples(VoiceCue.GotIt.pcm)
        assertTrue(crossings(rise.take(rise.size / 2)) < crossings(rise.drop(rise.size / 2)))
        assertTrue(crossings(fall.take(fall.size / 2)) > crossings(fall.drop(fall.size / 2)))
    }
}
