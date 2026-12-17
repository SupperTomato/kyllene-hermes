package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.plugins.parseTurnStats
import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.sessions.SessionMessage
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A reply's timing: the wait for its first token, the speed it wrote at, and how long its turn worked. */
class ReplyTimingTest {

    private fun ev(type: String, vararg fields: Pair<String, String>) =
        GatewayEvent(type, buildJsonObject { fields.forEach { (k, v) -> put(k, v) } }, sessionId = "s", seq = null)

    @Test
    fun aWatchedTurnKnowsItsWaitItsWritingAndItsLength() {
        val state = ChatState()
            .reduce(ev("message.start"), now = 100.0)
            .reduce(ev("reasoning.delta", "text" to "Thinking"), now = 101.5)
            .reduce(ev("message.delta", "text" to "Hi"), now = 103.0)
            .reduce(ev("message.complete", "text" to "Hi"), now = 110.0)
        val reply = state.messages.filterIsInstance<ChatMessage.Assistant>().single()
        assertEquals(1.5, reply.firstTokenSeconds)
        assertEquals(8.5, reply.generationSeconds)
        assertEquals(10.0, reply.seconds)
        // The clock is reset for the next turn.
        assertNull(state.replyStartedAt)
        assertNull(state.replyFirstTokenAt)
    }

    @Test
    fun theWordsForSpeedAndLength() {
        assertEquals("42.1 tok/s", tokenRate(421, 10.0))
        assertEquals("150 tok/s", tokenRate(1500, 10.0))
        assertNull(tokenRate(0, 10.0))
        assertNull(tokenRate(100, null))
        assertEquals("14.5s", elapsedLabel(14.5))
        assertEquals("2m 03s", elapsedLabel(123.4))
        assertNull(elapsedLabel(null))
    }

    @Test
    fun aStoredTurnIsDatedFromItsPromptToItsLastStep() {
        val rows = listOf(
            SessionMessage(id = 1, role = "user", content = JsonPrimitive("Go"), timestamp = 1000.0),
            SessionMessage(id = 2, role = "assistant", content = JsonPrimitive("Done."), timestamp = 1012.5),
        )
        val reply = historyToMessages(rows).filterIsInstance<ChatMessage.Assistant>().single()
        assertEquals(12.5, reply.seconds)
        assertNull(turnLength(null, 5.0))
    }

    @Test
    fun aReadBackReplyKeepsWhatThisDeviceTimed() {
        val live = ChatMessage.Assistant("live-1", text = "Hi", reactionRowId = 7, usage = TurnUsage(10, 20, 0, 1), generationSeconds = 2.0, firstTokenSeconds = 0.5, seconds = 3.0)
        val stored = ChatMessage.Assistant("row-7", text = "Hi", reactionRowId = 7, seconds = 4.0)
        val kept = listOf<ChatMessage>(stored).keepWatchedTimings(listOf(live)).single() as ChatMessage.Assistant
        assertEquals(TurnUsage(10, 20, 0, 1), kept.usage)
        assertEquals(2.0, kept.generationSeconds)
        assertEquals(0.5, kept.firstTokenSeconds)
        assertEquals(3.0, kept.seconds)
    }

    @Test
    fun thePluginsTurnsFillInStoredReplies() {
        val stats = parseTurnStats("""{"turns":[{"ended_at":1010.0,"input":100,"output":50,"seconds":9.0,"settled":true},{"ended_at":null}]}""")
        assertEquals(1, stats.size)
        val reply = ChatMessage.Assistant("row-2", text = "Done", timestamp = 1012.0)
        val filled = listOf<ChatMessage>(reply).withTurnStats(stats).single() as ChatMessage.Assistant
        assertEquals(TurnUsage(100, 50, 0, 0), filled.usage)
        assertEquals(9.0, filled.seconds)
        // Too far apart to be the same turn.
        val other = listOf<ChatMessage>(reply.copy(timestamp = 2000.0)).withTurnStats(stats).single() as ChatMessage.Assistant
        assertNull(other.usage)
    }
}
