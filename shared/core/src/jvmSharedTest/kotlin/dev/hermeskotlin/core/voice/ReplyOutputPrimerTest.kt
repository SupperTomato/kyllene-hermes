package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The primer's timing with a fake silence and a fake clock; whether Samsung moves the process is the phone's to show. */
class ReplyOutputPrimerTest {
    private class FakeSilence : PrimingSilence {
        var closed = 0
        override fun close() {
            closed++
        }
    }

    /** A clock that runs the backstops when told to, as a ScheduledExecutor would at their time. */
    private class FakeScheduler {
        var now = 0L
        private val tasks = mutableListOf<Triple<Long, () -> Unit, BooleanArray>>()

        fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            val cancelled = booleanArrayOf(false)
            tasks += Triple(now + delayMs, action, cancelled)
            return { cancelled[0] = true }
        }

        fun advance(ms: Long) {
            now += ms
            tasks.filter { it.first <= now && !it.third[0] }.forEach { it.third[0] = true; it.second() }
        }

        val pending: Int get() = tasks.count { !it.third[0] }
    }

    private val opened = mutableListOf<FakeSilence>()
    private val clock = FakeScheduler()
    private val primer = ReplyOutputPrimer({ FakeSilence().also { opened += it } }, clock::schedule, maxMs = 20_000)

    @Test
    fun aReplyStartsOneSilenceAndItsFirstAudioStopsIt() {
        assertTrue(primer.begin())
        assertTrue(primer.priming)
        // A second word of the same reply doesn't start another.
        assertTrue(primer.begin())
        assertEquals(1, opened.size)
        clock.advance(1_600)
        primer.firstAudio()
        assertFalse(primer.priming)
        assertEquals(1, opened.single().closed)
        // The backstop went with it.
        assertEquals(0, clock.pending)
    }

    @Test
    fun aReplyThatNeverSoundsStopsAtTheBackstop() {
        primer.begin()
        clock.advance(19_999)
        assertTrue(primer.priming)
        clock.advance(1)
        assertFalse(primer.priming)
        assertEquals(1, opened.single().closed)
    }

    @Test
    fun anOldBackstopNeverStopsANewerSilence() {
        primer.begin()
        clock.advance(5_000)
        primer.end()
        primer.begin()
        assertEquals(2, opened.size)
        // The first silence's backstop time passes: the second one plays on.
        clock.advance(15_000)
        assertTrue(primer.priming)
        clock.advance(5_000)
        assertFalse(primer.priming)
        assertEquals(listOf(1, 1), opened.map { it.closed })
    }

    @Test
    fun stoppingTwiceOrWithoutASilenceIsHarmless() {
        primer.end()
        primer.firstAudio()
        primer.begin()
        primer.end()
        primer.end()
        primer.firstAudio()
        assertEquals(1, opened.single().closed)
        assertEquals(1, primer.started)
    }

    @Test
    fun aSilenceThatCantOpenIsNoPriming() {
        val none = ReplyOutputPrimer({ null }, clock::schedule)
        assertFalse(none.begin())
        assertFalse(none.priming)
        val broken = ReplyOutputPrimer({ error("no track") }, clock::schedule)
        assertFalse(broken.begin())
        assertEquals(0, clock.pending)
    }

    @Test
    fun aCloseThatThrowsStillLetsTheNextReplyPrime() {
        var first = true
        val primer = ReplyOutputPrimer({
            if (first) {
                first = false
                PrimingSilence { error("track gone") }
            } else {
                FakeSilence().also { opened += it }
            }
        }, clock::schedule)
        primer.begin()
        primer.firstAudio()
        assertTrue(primer.begin())
        assertEquals(1, opened.size)
    }
}
