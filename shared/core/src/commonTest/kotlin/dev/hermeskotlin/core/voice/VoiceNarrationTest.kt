package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.voice.VoiceNarrationLine.Ack
import dev.hermeskotlin.core.voice.VoiceNarrationLine.Progress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class VoiceNarrationTest {

    private var now = 0L
    private val gate = VoiceAckGate { now }

    /** Ticks the gate until [until] ms, every poll, with [tool] running; the lines it said, by when. */
    private fun run(until: Long, tool: String? = null, text: Boolean = false): List<Pair<Long, VoiceNarrationLine>> {
        val said = mutableListOf<Pair<Long, VoiceNarrationLine>>()
        while (now < until) {
            now += VOICE_NARRATION_POLL_MS
            gate.tick(tool, text)?.let { said += now to it }
        }
        return said
    }

    @Test
    fun aQuietTurnIsAcknowledgedOnceAfterAMoment() {
        gate.arm()
        assertEquals(listOf(700L to Ack(VoiceAckKind.Default)), run(until = 2_000))
    }

    @Test
    fun aToolStartingIsAcknowledgedAtOnceInItsKind() {
        gate.arm()
        assertEquals(listOf(100L to Ack(VoiceAckKind.Web)), run(until = 300, tool = "web_search"))
        gate.arm()
        assertEquals(Ack(VoiceAckKind.Code), run(until = now + 200, tool = "terminal").single().second)
        gate.arm()
        // An MCP server's tool is read past its prefix.
        assertEquals(Ack(VoiceAckKind.Web), run(until = now + 200, tool = "mcp__search__web_fetch").single().second)
    }

    @Test
    fun replyTextBeforeTheMomentSaysNothingThisTurn() {
        gate.arm()
        assertEquals(emptyList(), run(until = 400))
        assertEquals(emptyList(), run(until = 30_000, text = true))
        assertFalse(gate.watching)
    }

    @Test
    fun aLongToolGetsProgressLinesAtMostEveryTenSecondsNeverTheSameTwiceInARow() {
        gate.arm()
        val said = run(until = 30_000, tool = "web_search")
        assertEquals(
            listOf(
                100L to Ack(VoiceAckKind.Web),
                4_100L to Progress(VoiceProgressKind.Search, later = false),
                14_100L to Progress(VoiceProgressKind.Search, later = true),
                24_100L to Progress(VoiceProgressKind.Search, later = false),
            ),
            said,
        )
    }

    @Test
    fun theLinesStopOnceTheReplyIsWritten() {
        gate.arm()
        run(until = 5_000, tool = "terminal")
        assertEquals(emptyList(), run(until = 40_000, tool = "terminal", text = true))
    }

    @Test
    fun aQuietStretchBetweenShortToolsGetsALineForTheNewest() {
        gate.arm()
        run(until = 1_000)
        run(until = 3_000, tool = "read_file")
        val said = run(until = 13_000)
        assertEquals(listOf(12_700L to Progress(VoiceProgressKind.Default, later = false)), said)
    }

    @Test
    fun noLineStartsOverOneStillBeingSaid() {
        gate.arm()
        now = 700
        gate.tick(null, false)
        now = 20_000
        assertNull(gate.tick("web_search", false, lineBusy = true))
    }

    @Test
    fun stoppedItSaysNothingMore() {
        gate.arm()
        gate.stop()
        assertEquals(emptyList(), run(until = 30_000, tool = "terminal"))
    }
}
