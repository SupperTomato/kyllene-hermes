package dev.hermeskotlin.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A reply's command transcript: its commands in order, with output, exit code, time and failures. */
class CommandLogTest {

    private val reply = ChatMessage.Assistant(
        key = "r1",
        tools = listOf(
            ToolActivity("t1", "terminal", input = "npm test", output = "ok", durationSeconds = 2.5, completed = true),
            ToolActivity("t2", "read_file", input = "src/App.kt", output = "fun main()", durationSeconds = 0.1, completed = true),
            ToolActivity("t3", "terminal", input = "make", output = "boom\n\nExit code 2", durationSeconds = 3.6, failed = true, completed = true),
            ToolActivity("t4", "execute_code", input = "print(1)", running = true),
        ),
    )

    @Test
    fun theMarkerCountsCommandsTheirTimeAndFailures() {
        assertEquals(CommandRunSummary(commands = 3, seconds = 6.1, failed = 1), CommandLog.summary(reply)?.let { it.copy(seconds = kotlin.math.round(it.seconds * 10) / 10.0) })
    }

    @Test
    fun aReplyWithoutCommandsHasNoMarker() {
        assertNull(CommandLog.summary(ChatMessage.Assistant("r2", tools = listOf(ToolActivity("t", "read_file")))))
    }

    @Test
    fun commandsOnlyLeavesOtherToolsOutAndKeepsTheOrder() {
        assertEquals(listOf("t1", "t3", "t4"), CommandLog.entries(reply, commandsOnly = true).map { it.id })
        assertEquals(listOf("t1", "t2", "t3", "t4"), CommandLog.entries(reply, commandsOnly = false).map { it.id })
    }

    @Test
    fun theExitCodeIsReadOffTheOutputAndASuccessReadsZero() {
        val (ok, failed, running) = CommandLog.entries(reply, commandsOnly = true)

        assertEquals(0, ok.exitCode)
        assertEquals(2, failed.exitCode)
        assertEquals("boom", failed.output)
        assertTrue(failed.failed)
        assertNull(running.exitCode)
        assertTrue(running.running)
    }
}
