package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.replycards.MemoryRecall
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MemoryRecallStateTest {
    @Test
    fun aRecallStatusIsKeptOnTheOpenReply() {
        val open = ChatState(messages = listOf(ChatMessage.User("u", "hi"), ChatMessage.Assistant("a", streaming = true)))
        val after = open.withMemoryRecall("🧠 Hindsight — recalled 4 memories")
        assertEquals(MemoryRecall.Note(4, listOf("Hindsight")), (after.messages.last() as ChatMessage.Assistant).memoryRecall)
        // Another status leaves it alone; with no open reply nothing changes.
        assertEquals(after, after.withMemoryRecall("thinking"))
        val closed = ChatState(messages = listOf(ChatMessage.Assistant("a")))
        assertEquals(closed, closed.withMemoryRecall("🧠 X — recalled 1 memory"))
    }

    @Test
    fun theReducerKeepsItThroughTheStatusEvent() {
        val open = ChatState(messages = listOf(ChatMessage.Assistant("a", streaming = true)), running = true)
        val event = GatewayEvent("status.update", buildJsonObject {
            put("kind", JsonPrimitive("lifecycle"))
            put("text", JsonPrimitive("🧠 Hindsight — recalled 2 memories"))
        }, sessionId = "rt", seq = null)
        val after = open.reduce(event)
        assertEquals(2, (after.messages.last() as ChatMessage.Assistant).memoryRecall?.count)
        assertNull((open.messages.last() as ChatMessage.Assistant).memoryRecall)
    }
}
