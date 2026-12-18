package dev.hermeskotlin.core.voice

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** handsfree4's "mm-hm": its timing, its hums, and taking them out of what was written down. */
class Handsfree4BackchannelTest {
    private class Clock(var t: Long = 0)

    /** Feeds [ms] of 20 ms frames at [level]; true if a hum was asked for in them. */
    private fun Handsfree4Backchannel.feed(clock: Clock, ms: Long, level: Float): Boolean {
        var fired = false
        var left = ms
        while (left > 0) {
            clock.t += 20
            left -= 20
            if (level(level)) fired = true
        }
        return fired
    }

    @Test
    fun aHumComesInAPauseAfterTalkingAWhile() {
        val clock = Clock()
        val b = Handsfree4Backchannel(endSilenceMs = 1_250, ledger = Handsfree4BackchannelLedger(), now = { clock.t })
        assertFalse(b.feed(clock, 200, 0.005f))
        // Talking: no hum, however long.
        assertFalse(b.feed(clock, 3_000, 0.2f))
        // A pause too early in the turn: none.
        assertFalse(b.feed(clock, 400, 0.005f))
        assertFalse(b.feed(clock, 4_000, 0.2f))
        // Past six seconds of talking, a pause of 250 ms brings one.
        assertTrue(b.feed(clock, 300, 0.005f))
        assertEquals(1, b.played)
        // Not again soon, even in the next pause.
        assertFalse(b.feed(clock, 4_000, 0.2f))
        assertFalse(b.feed(clock, 400, 0.005f))
        assertEquals(1, b.played)
    }

    @Test
    fun noHumWhereTheTurnMayBeEnding() {
        val clock = Clock()
        val b = Handsfree4Backchannel(endSilenceMs = 1_250, ledger = Handsfree4BackchannelLedger(), now = { clock.t })
        b.feed(clock, 100, 0.005f)
        b.feed(clock, 7_000, 0.2f)
        // The words so far end as a sentence does: this pause may be the end.
        b.words("and that's all I wanted to say.")
        assertFalse(b.feed(clock, 400, 0.005f))
        b.words("and then we went to the")
        b.feed(clock, 1_000, 0.2f)
        assertTrue(b.feed(clock, 400, 0.005f))
    }

    @Test
    fun aShortTurnEndingSilenceLeavesNoRoomForOne() {
        assertEquals(500, Handsfree4Backchannel.pauseCeilingMs(1_250))
        assertEquals(300, Handsfree4Backchannel.pauseCeilingMs(500))
        val clock = Clock()
        val b = Handsfree4Backchannel(endSilenceMs = 400, ledger = Handsfree4BackchannelLedger(), now = { clock.t })
        b.feed(clock, 100, 0.005f)
        b.feed(clock, 7_000, 0.2f)
        // Ceiling 240 ms, below the 250 ms a pause needs.
        assertFalse(b.feed(clock, 400, 0.005f))
    }

    @Test
    fun theLedgerKeepsAGapAndACap() {
        val ledger = Handsfree4BackchannelLedger(minGapMs = 20_000, perMinute = 2)
        assertTrue(ledger.allows(0))
        ledger.record(0)
        assertFalse(ledger.allows(19_999))
        assertTrue(ledger.allows(20_000))
        ledger.record(20_000)
        assertFalse(ledger.allows(45_000))
        assertTrue(ledger.allows(60_000))
    }

    @Test
    fun humsTheMicrophoneHeardBackAreTakenOut() {
        assertEquals("So we went to the beach and it rained.", handsfree4StripBackchannels("So we went to the beach mm-hmm and it rained.", 1))
        assertEquals("I think so.", handsfree4StripBackchannels("Mhm. I think so.", 1))
        // Only as many as played.
        assertEquals("hmm, let me think hmm", handsfree4StripBackchannels("hmm, let me think hmm", 0))
        assertEquals("let me think hmm", handsfree4StripBackchannels("hmm, let me think hmm", 1))
        // Words that merely contain the letters stay.
        assertEquals("the hummingbird hummed", handsfree4StripBackchannels("the hummingbird hummed", 2))
        assertEquals("", handsfree4StripBackchannels("Mm-hmm.", 1))
    }

    @Test
    fun theHumsAreShortSoftAndClickFree() {
        for (variant in 0 until Handsfree4Hum.VARIANTS) {
            val pcm = Handsfree4Hum.clip(variant)
            val samples = pcm.size / 2
            val seconds = samples.toDouble() / VOICE_CUE_SAMPLE_RATE
            assertTrue(seconds in 0.2..0.7, "variant $variant lasts $seconds s")
            fun at(i: Int) = ((pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)).toShort().toInt()
            val peak = (0 until samples).maxOf { abs(at(it)) }
            assertTrue(peak in 4_000..5_000, "peak $peak")
            // Starts and ends near silence.
            assertTrue(abs(at(0)) < 200 && abs(at(samples - 1)) < 200)
        }
        // Made once.
        assertTrue(Handsfree4Hum.clip(0) === Handsfree4Hum.clip(3))
    }
}
