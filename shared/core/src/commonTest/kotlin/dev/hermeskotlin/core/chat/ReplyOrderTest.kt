package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.sessions.SessionMessage
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A reply keeps the order the model worked in: what it said before each call, not three piles. */
class ReplyOrderTest {

    private fun ev(type: String, vararg fields: Pair<String, String>) = GatewayEvent(
        type,
        buildJsonObject { fields.forEach { (k, v) -> put(k, v) } },
        sessionId = "s",
        seq = null,
    )

    private fun ChatState.feed(vararg events: GatewayEvent): ChatState = events.fold(this) { state, event -> state.reduce(event, now = 1000.0) }

    private val ChatState.reply get() = messages.filterIsInstance<ChatMessage.Assistant>().last()

    @Test
    fun aLiveTurnListsItsWordsAndCallsInTheOrderTheyCame() {
        val state = ChatState().feed(
            ev("message.start"),
            ev("reasoning.delta", "text" to "Look first."),
            ev("message.delta", "text" to "Checking the folder."),
            ev("tool.start", "tool_id" to "t1", "name" to "terminal"),
            ev("tool.complete", "tool_id" to "t1"),
            ev("tool.start", "tool_id" to "t2", "name" to "read_file"),
            ev("tool.complete", "tool_id" to "t2"),
            ev("reasoning.delta", "text" to " Now the file."),
            ev("message.delta", "text" to " Found it."),
            ev("tool.start", "tool_id" to "t3", "name" to "patch"),
            ev("message.delta", "text" to " Done."),
        )
        val blocks = state.reply.replyBlocks()!!
        assertEquals(
            listOf("R:Look first.", "T:Checking the folder.", "C:t1,t2", "R: Now the file.", "T: Found it.", "C:t3", "T: Done."),
            blocks.map { it.describe() },
        )
    }

    @Test
    fun aReplyWithoutCallsOrAnchorsShowsAsBefore() {
        assertNull(ChatMessage.Assistant("a", text = "Hi").replyBlocks())
        // Built before anchors existed (or by a preview): calls but no anchors.
        assertNull(ChatMessage.Assistant("a", text = "Hi", tools = listOf(ToolActivity("t", "terminal"))).replyBlocks())
    }

    @Test
    fun aRewrittenTextDropsTheOrderRatherThanCutItWrong() {
        val reply = ChatMessage.Assistant("a", text = "Before the call.").withToolAnchor("t")
            .copy(tools = listOf(ToolActivity("t", "terminal")))
        // Carried on after the call: kept.
        assertEquals(reply.toolAnchors, reply.toolAnchors.keptAcross(reply.text, "Before the call. After it."))
        // Rewritten before the call: dropped, and the reply shows as three piles.
        assertEquals(emptyList(), reply.toolAnchors.keptAcross(reply.text, "Something else entirely."))
        assertNull(reply.copy(text = "Something else entirely.").replyBlocks())
    }

    @Test
    fun anchorsFollowTheSameWordsWithOtherSpacing() {
        val from = "One.\n\nTwo."
        val anchors = listOf(ToolAnchor("t", from.length, 0, from.takeLast(12)))
        val to = "One.Two. Three."
        val moved = anchors.movedOnto(from, to)
        assertEquals(8, moved.single().textAt)
        val reply = ChatMessage.Assistant("a", text = to, tools = listOf(ToolActivity("t", "x")), toolAnchors = moved)
        assertEquals(listOf("T:One.Two.", "C:t", "T: Three."), reply.replyBlocks()!!.map { it.describe() })
    }

    @Test
    fun aCallWithoutAnAnchorJoinsTheLastRunOfCalls() {
        val reply = ChatMessage.Assistant(
            "a",
            text = "Start. End.",
            tools = listOf(ToolActivity("t1", "x"), ToolActivity("t2", "y")),
            toolAnchors = listOf(ToolAnchor("t1", 6, 0, "Start.")),
        )
        assertEquals(listOf("T:Start.", "C:t1,t2", "T: End."), reply.replyBlocks()!!.map { it.describe() })
    }

    @Test
    fun storedStepsKeepTheirOrder() {
        val call = { id: String -> buildJsonObject {
            put("id", id)
            put("type", "function")
            put("function", buildJsonObject { put("name", "terminal"); put("arguments", "{}") })
        } }
        val rows = listOf(
            SessionMessage(id = 1, role = "user", content = JsonPrimitive("Go"), timestamp = 1.0),
            SessionMessage(id = 2, role = "assistant", content = JsonPrimitive("Looking."), toolCalls = buildJsonArray { add(call("c1")) }, timestamp = 2.0),
            SessionMessage(id = 3, role = "tool", content = JsonPrimitive("ok"), toolCallId = "c1", timestamp = 3.0),
            SessionMessage(id = 4, role = "assistant", content = JsonPrimitive("All done."), timestamp = 4.0),
        )
        val reply = historyToMessages(rows).filterIsInstance<ChatMessage.Assistant>().single()
        assertEquals(listOf("T:Looking.", "C:c1", "T:\n\nAll done."), reply.replyBlocks()!!.map { it.describe() })
    }

    @Test
    fun onlyAReplyThatSpokeBetweenItsCallsChangesShape() {
        val calls = ReplyBlock.Tools(listOf(ToolActivity("t", "x")))
        assertEquals(false, listOf(ReplyBlock.Reasoning("r"), calls, ReplyBlock.Text("a")).interleaved())
        assertEquals(true, listOf(ReplyBlock.Text("a"), calls, ReplyBlock.Text("b")).interleaved())
        assertEquals(true, listOf(ReplyBlock.Reasoning("r"), calls, ReplyBlock.Reasoning("s"), calls, ReplyBlock.Text("b")).interleaved())
        assertEquals(false, listOf<ReplyBlock>(ReplyBlock.Text("a")).interleaved())
    }

    private fun ReplyBlock.describe(): String = when (this) {
        is ReplyBlock.Reasoning -> "R:$text"
        is ReplyBlock.Text -> "T:$text"
        is ReplyBlock.Tools -> "C:" + tools.joinToString(",") { it.id }
    }
}
