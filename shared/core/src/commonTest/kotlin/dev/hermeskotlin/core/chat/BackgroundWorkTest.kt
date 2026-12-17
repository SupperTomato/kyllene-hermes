package dev.hermeskotlin.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackgroundWorkTest {

    @Test
    fun onlyRunningProcessesAndLiveSubagentsCount() {
        val processes = listOf(process("a", running = true), process("b", running = false), process("c", running = true))
        val agents = listOf(Subagent(id = "s1", status = SubagentStatus.Running), Subagent(id = "s2", status = SubagentStatus.Queued),
            Subagent(id = "s3", status = SubagentStatus.Done), Subagent(id = "s4", status = SubagentStatus.Unwatched))
        val work = backgroundWorkOf(processes, agents)
        assertEquals(BackgroundWork(processes = 2, subagents = 2), work)
        assertEquals(4, work.total)
        assertTrue(work.any)
    }

    @Test
    fun notKnownYetIsNone() {
        assertFalse(backgroundWorkOf(null, emptyList()).any)
    }

    private fun process(id: String, running: Boolean) =
        BackgroundProcess(id = id, command = "sleep", cwd = null, pid = null, running = running, uptimeSeconds = null, exitCode = null, output = "")
}
