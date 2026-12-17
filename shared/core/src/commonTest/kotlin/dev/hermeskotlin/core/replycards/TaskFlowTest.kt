package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.chat.TurnOutcome
import dev.hermeskotlin.core.replycards.TaskFlow.Kind
import dev.hermeskotlin.core.replycards.TaskFlow.State
import kotlin.test.Test
import kotlin.test.assertEquals

class TaskFlowTest {
    private val prompt = ChatMessage.User("u", "Fix the build\nplease")

    @Test
    fun aFinishedTaskIsPromptThinkingToolsAnswer() {
        val reply = ChatMessage.Assistant(
            "a",
            text = "Fixed it.",
            reasoning = "Look at the log first",
            tools = listOf(
                ToolActivity("1", "read_file", completed = true),
                ToolActivity("2", "terminal", completed = true),
                ToolActivity("3", "patch", completed = true, failed = true),
                ToolActivity("4", "browser_navigate", completed = true),
            ),
        )
        val steps = TaskFlow.steps(prompt, reply)
        assertEquals(listOf(Kind.Prompt, Kind.Thinking, Kind.ReadFile, Kind.Terminal, Kind.WriteFile, Kind.Browser, Kind.Reply), steps.map { it.kind })
        assertEquals("Fix the build", steps[0].label)
        assertEquals(State.Failed, steps[4].state)
        assertEquals(State.Done, steps.last().state)
        assertEquals(steps.lastIndex, TaskFlow.current(steps))
    }

    @Test
    fun aRunningTaskFollowsItsLiveStep() {
        val reply = ChatMessage.Assistant("a", streaming = true, tools = listOf(ToolActivity("1", "web_search", completed = true), ToolActivity("2", "clarify", running = true)))
        val steps = TaskFlow.steps(prompt, reply, waitingOnUser = true)
        assertEquals(State.Waiting, steps[2].state)
        assertEquals(State.Queued, steps.last().state)
        assertEquals(2, TaskFlow.current(steps))
        assertEquals(State.Running, TaskFlow.steps(prompt, reply)[2].state)
    }

    @Test
    fun aStoppedTurnStopsItsUnfinishedCalls() {
        val reply = ChatMessage.Assistant("a", outcome = TurnOutcome.Interrupted, tools = listOf(ToolActivity("1", "execute_code", running = true)))
        val steps = TaskFlow.steps(null, reply)
        assertEquals(listOf(Kind.Code, Kind.Reply), steps.map { it.kind })
        assertEquals(listOf(State.Stopped, State.Stopped), steps.map { it.state })
    }

    @Test
    fun longLines() {
        val long = "x".repeat(50_000)
        val steps = TaskFlow.steps(ChatMessage.User("u", long), ChatMessage.Assistant("a", text = long, reasoning = long, tools = listOf(ToolActivity("1", long, input = long, completed = true))))
        assertEquals(120, steps[0].label.length)
    }
}
