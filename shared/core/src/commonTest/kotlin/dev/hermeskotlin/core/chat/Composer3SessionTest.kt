package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.rpc.param
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** composer3's session calls: Redirect (`session.redirect`, with the steer's fallbacks) and a reaction with any emoji. */
class Composer3SessionTest {

    private val url = FakeGateway.URL

    private suspend fun TestScope.chat(running: Boolean, answers: (FakeGateway.Call) -> String?): Pair<ChatSession, FakeGateway> {
        val gw = FakeGateway(backgroundScope, reconnects = false).apply {
            answer = { call ->
                answers(call) ?: when (call.method) {
                    "session.resume" -> """{"session_id":"rt1","running":$running}"""
                    "prompt.submit" -> """{"status":"queued"}"""
                    else -> "{}"
                }
            }
            http = {
                json("""{"session_id":"stored-1","messages":[{"id":1,"role":"user","content":"hello"},{"id":2,"role":"assistant","content":"Hi! What next?"}]}""")
            }
            start(awaitConnected = true)
        }
        val chat = ChatSession(url, "stored-1", "Busy", gw.connection, SessionsApi(gw.client), backgroundScope)
        chat.start()
        chat.state.first { it.runtimeSessionId == "rt1" && it.historyLoaded && it.running == running }
        return chat to gw
    }

    @Test
    fun redirectGoesBySessionRedirect() = runTest(timeout = 10.seconds) {
        val (chat, gw) = chat(running = true) { call ->
            if (call.method == "session.redirect") """{"status":"redirected","text":"${call.param("text")}"}""" else null
        }

        assertEquals(SendOutcome.Sent, chat.steer("no, use tabs", redirect = true))

        assertEquals("no, use tabs", gw.sent("session.redirect").single().param("text"))
        assertTrue(gw.sent("session.steer").isEmpty())
        assertTrue(gw.sent("prompt.submit").isEmpty())
        assertTrue(chat.state.value.messages.any { it is ChatMessage.User && it.text == "no, use tabs" && !it.pending })
    }

    @Test
    fun anAgentThatCantRedirectIsSteeredInstead() = runTest(timeout = 10.seconds) {
        val (chat, gw) = chat(running = true) { call ->
            when (call.method) {
                "session.redirect" -> call.error(4010, "agent does not support active-turn redirect")
                "session.steer" -> """{"status":"queued","text":"x"}"""
                else -> null
            }
        }

        assertEquals(SendOutcome.Sent, chat.steer("stop that, do this", redirect = true))

        assertEquals(1, gw.sent("session.redirect").size)
        assertEquals("stop that, do this", gw.sent("session.steer").single().param("text"))
        assertEquals(1, chat.state.value.messages.count { it is ChatMessage.User && it.text == "stop that, do this" })
    }

    @Test
    fun anOlderGatewayWithoutRedirectIsSteeredInstead() = runTest(timeout = 10.seconds) {
        val (chat, gw) = chat(running = true) { call ->
            when (call.method) {
                "session.redirect" -> call.error(-32601, "Method not found")
                "session.steer" -> """{"status":"queued","text":"x"}"""
                else -> null
            }
        }

        assertEquals(SendOutcome.Sent, chat.steer("other way", redirect = true))
        assertEquals(1, gw.sent("session.steer").size)
    }

    @Test
    fun aRejectedRedirectGoesAsTheNextPrompt() = runTest(timeout = 10.seconds) {
        val (chat, gw) = chat(running = true) { call ->
            if (call.method == "session.redirect") """{"status":"rejected","text":"x"}""" else null
        }

        chat.steer("after this", redirect = true)

        assertEquals("after this", gw.sent("prompt.submit").single().param("text"))
    }

    @Test
    fun anyEmojiIsSavedAsTheReactionWithNoFollowUp() = runTest(timeout = 10.seconds) {
        val (chat, gw) = chat(running = false) { call ->
            if (call.method == "message.react") """{"row_id":2,"reactions":[{"author":"user","emoji":"🎉"}]}""" else null
        }

        chat.reactWithEmoji("row-2", "🎉") { true }

        val call = gw.sent("message.react").single()
        assertEquals("🎉", call.param("emoji"))
        assertEquals("2", call.param("row_id"))
        assertEquals("🎉", chat.state.value.messages.filterIsInstance<ChatMessage.Assistant>().single { it.key == "row-2" }.userReaction)
        assertTrue(gw.sent("prompt.submit").isEmpty())
    }
}
