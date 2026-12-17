package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelFallbackTest {

    private fun event(type: String, payload: String = "{}") =
        GatewayEvent(type, HermesJson.parseToJsonElement(payload), sessionId = "rt", seq = null)

    private val attached = ChatState(model = "primary-model", attachment = Attachment.Attached("rt"))

    private fun ChatState.turn(model: String, text: String = "Hi") = reduce(event("message.start"))
        .reduce(event("message.delta", """{"text":"$text"}"""))
        .reduce(event("message.complete", """{"text":"$text","usage":{"model":"$model","input":10,"output":5}}"""))

    private val fallbackLine =
        """{"kind":"fallback","text":"⚠️ Model fallback: primary-model via magpie could not respond (rate limited); using small-model via magpie."}"""

    @Test
    fun aReplyIsLabelledWithTheModelTheGatewayNamed() {
        val reply = attached.turn("primary-model").messages.last() as ChatMessage.Assistant
        assertEquals("primary-model", reply.answeredBy)
        assertFalse(reply.answeredByFallback)
    }

    @Test
    fun aCompletionWithoutAModelLabelsNothing() {
        val state = attached.reduce(event("message.start")).reduce(event("message.delta", """{"text":"Hi"}"""))
            .reduce(event("message.complete", """{"text":"Hi"}"""))
        assertNull((state.messages.last() as ChatMessage.Assistant).answeredBy)
    }

    @Test
    fun theFallbackLineStaysAsANoticeAndMarksTheReplyItWrote() {
        val state = attached.reduce(event("message.start")).reduce(event("status.update", fallbackLine))
        assertEquals("small-model", state.activeModelFallback?.model)
        assertTrue(state.messages.any { it is ChatMessage.Notice && "Model fallback" in it.text })
        val done = state.reduce(event("message.delta", """{"text":"Hi"}"""))
            .reduce(event("message.complete", """{"text":"Hi","usage":{"model":"small-model"}}"""))
        // The notice came mid-turn, so it sits after the reply it marks.
        val reply = done.messages.last { it is ChatMessage.Assistant } as ChatMessage.Assistant
        assertEquals("small-model", reply.answeredBy)
        assertTrue(reply.answeredByFallback)
        // Still on the fallback: the mark stays for the next turn.
        assertNotNull(done.activeModelFallback)
        assertEquals("primary-model", done.model)
    }

    @Test
    fun theSessionInfoDoesNotTakeTheFallbackAsTheChatsOwnModel() {
        val state = attached.reduce(event("status.update", fallbackLine))
            .reduce(event("session.info", """{"model":"small-model"}"""))
        assertEquals("primary-model", state.model)
    }

    @Test
    fun theRestoredLineClearsTheMarkAndStaysAsANotice() {
        val state = attached.reduce(event("status.update", fallbackLine)).reduce(
            event("status.update", """{"kind":"lifecycle","text":"✅ Primary model restored: primary-model via magpie; fallback small-model via magpie is no longer active."}"""),
        )
        assertNull(state.activeModelFallback)
        assertTrue(state.messages.any { it is ChatMessage.Notice && "Primary model restored" in it.text })
    }

    @Test
    fun aTurnServedByTheOwnModelClearsAStuckMark() {
        val state = attached.reduce(event("status.update", fallbackLine)).turn("primary-model")
        assertNull(state.activeModelFallback)
        assertFalse((state.messages.last() as ChatMessage.Assistant).answeredByFallback)
    }

    @Test
    fun aNewLiveSessionEndsTheMark() {
        val state = attached.reduce(event("status.update", fallbackLine)).copy(attachment = Attachment.Attached("rt2"))
        assertNull(state.activeModelFallback)
    }

    @Test
    fun errorLifecycleLinesStayButPlainOnesDoNot() {
        val state = attached
            .reduce(event("status.update", """{"kind":"lifecycle","text":"❌ API failed after 3 retries"}"""))
            .reduce(event("status.update", """{"kind":"lifecycle","text":"Retrying in 2s"}"""))
            .reduce(event("status.update", """{"kind":"status","text":"✅ something"}"""))
        val notices = state.messages.filterIsInstance<ChatMessage.Notice>().map { it.text }
        assertEquals(listOf("❌ API failed after 3 retries"), notices)
        assertNull(state.activeModelFallback)
    }

    @Test
    fun theSameLineTwiceInARowIsOneNotice() {
        val state = attached.reduce(event("status.update", fallbackLine)).reduce(event("status.update", fallbackLine))
        assertEquals(1, state.messages.count { it is ChatMessage.Notice })
    }

    @Test
    fun answeringModelsCountsRepliesPerModel() {
        val state = attached.turn("primary-model").turn("primary-model")
            .reduce(event("status.update", fallbackLine)).turn("small-model")
        assertEquals(
            listOf(AnsweringModel("primary-model", 2, false), AnsweringModel("small-model", 1, true)),
            state.answeringModels(),
        )
    }

    @Test
    fun theFallbackModelIsReadFromTheLine() {
        assertEquals("gpt-x", fallbackModelIn("⚠️ Model fallback: a via b could not respond (x); using gpt-x via openrouter."))
        assertEquals("gpt-y", fallbackModelIn("⚠️ Provider fallback: a unavailable; using gpt-y."))
        assertNull(fallbackModelIn("⚠️ Model fallback happened"))
    }
}
