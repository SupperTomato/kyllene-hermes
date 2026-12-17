package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.settings.Markdown3RevealSpeed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Markdown3RevealPacerTest {

    @Test
    fun textAlreadyThereShowsAtOnce() {
        val pacer = Markdown3RevealPacer(500, Markdown3RevealSpeed.Standard)
        assertEquals(500, pacer.step(500, 0, streaming = true))
    }

    @Test
    fun aChunkIsLetOutOverTheGapNotAtOnce() {
        val pacer = Markdown3RevealPacer(0, Markdown3RevealSpeed.Standard)
        pacer.step(0, 0, true)
        val first = pacer.step(120, 16, true)
        assertTrue(first < 120, "the whole chunk showed at once: $first")
        var shown = first
        var t = 16L
        while (t < 400) {
            t += 33
            val next = pacer.step(120, t, true)
            assertTrue(next >= shown, "the text went backwards")
            shown = next
        }
        assertEquals(120, shown, "a chunk is out well within the gap's spread")
    }

    @Test
    fun arrivedTextNeverWaitsLongerThanTheSpeedAllows() {
        for (speed in listOf(Markdown3RevealSpeed.Slow, Markdown3RevealSpeed.Standard, Markdown3RevealSpeed.Fast)) {
            val pacer = Markdown3RevealPacer(0, speed)
            pacer.step(0, 0, true)
            // A long pause before a big chunk makes the pace slow; the hold limit still lets it all out in time.
            pacer.step(1_000, 10_000, true)
            assertEquals(1_000, pacer.step(1_000, 10_000 + speed.maxHoldMs, true), "$speed held text past ${speed.maxHoldMs} ms")
        }
    }

    @Test
    fun aBurstPastTheLagBudgetShowsAtOnce() {
        val pacer = Markdown3RevealPacer(0, Markdown3RevealSpeed.Slow)
        pacer.step(0, 0, true)
        assertEquals(5_000, pacer.step(5_000, 50, true))
    }

    @Test
    fun theRestDrainsQuicklyWhenTheTurnEnds() {
        val pacer = Markdown3RevealPacer(0, Markdown3RevealSpeed.Slow)
        pacer.step(0, 0, true)
        pacer.step(600, 100, true)
        var t = 100L
        var shown = 0
        while (t <= 100 + 400) {
            t += 33
            shown = pacer.step(600, t, streaming = false)
        }
        assertEquals(600, shown)
    }

    @Test
    fun aShorterReplacementIsNotOverrun() {
        val pacer = Markdown3RevealPacer(100, Markdown3RevealSpeed.Standard)
        assertEquals(40, pacer.step(40, 10, true))
    }

    @Test
    fun aCutNeverSplitsWhatReadsAsOneCharacter() {
        val family = "a\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67b"
        for (n in 0..family.length) {
            val end = markdown3SafeCut(family, n)
            assertTrue(end == 0 || end == 1 || end >= family.length - 1, "cut inside the family emoji at $end")
        }
        val thumbs = "\uD83D\uDC4D\uD83C\uDFFD!"
        assertEquals(4, markdown3SafeCut(thumbs, 2))
        val accent = "e\u0301x"
        assertEquals(2, markdown3SafeCut(accent, 1))
    }
}
