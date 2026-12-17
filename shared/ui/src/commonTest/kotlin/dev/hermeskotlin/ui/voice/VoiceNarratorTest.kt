package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ToolActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceNarratorTest {

    private val prompt = ChatMessage.User("u1", "find me a tent")

    @Test
    fun theWaitIsAcknowledgedThenNarratedUntilTheReplyIsWritten() = runTest {
        val state = MutableStateFlow(ChatState(messages = listOf(prompt)))
        val said = mutableListOf<Pair<Long, String>>()
        val narrating = launch { narrateTurn(state, from = 1, say = { said += testScheduler.currentTime to it }, clock = { testScheduler.currentTime }) }

        advanceTimeBy(800)
        runCurrent()
        assertEquals(1, said.size)
        assertEquals(700L, said.single().first)

        // A long web search: its progress line once it has run four seconds.
        state.value = ChatState(messages = listOf(prompt, ChatMessage.Assistant("a1", tools = listOf(ToolActivity("t1", "web_search", running = true)))))
        advanceTimeBy(4_500)
        runCurrent()
        assertEquals(2, said.size)

        // The reply is written: no more lines, and the narrator is done.
        state.value = ChatState(messages = listOf(prompt, ChatMessage.Assistant("a1", text = "Here are three tents.")))
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(2, said.size)
        assertTrue(narrating.isCompleted)
    }

    @Test
    fun theRunningToolIsTheTurnsOwn() {
        val earlier = ChatMessage.Assistant("a0", tools = listOf(ToolActivity("t0", "terminal", running = true)))
        val chat = ChatState(messages = listOf(earlier, prompt, ChatMessage.Assistant("a1", tools = listOf(ToolActivity("t1", "read_file", running = false)))))
        assertNull(runningTool(chat, from = 2))
        assertEquals("terminal", runningTool(chat, from = 0))
    }
}
