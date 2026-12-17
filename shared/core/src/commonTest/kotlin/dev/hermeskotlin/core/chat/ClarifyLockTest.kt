package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * A batch clarify asked while another client held the chat comes back in the resume's `open_requests`; this device
 * never received it, so it answers with `clarify.lock` one question at a time (tui_gateway/methods_prompt.py), as
 * Desktop's batch card does. One received here still goes as the response frame (ClarifyRespondContractTest).
 */
class ClarifyLockTest {

    private class Opened(val gw: FakeGateway, val chat: ChatSession, val clarify: InputRequest.Clarify)

    private val batch =
        """{"id":"srq-5","method":"clarify","params":{"session_id":"rt1","questions":[""" +
            """{"qid":"q0","question":"Name?","choices":[]},{"qid":"q1","question":"Colour?","choices":["red","blue"]}]}}"""

    private suspend fun TestScope.resumed(lock: (FakeGateway.Call) -> String?): Opened {
        val gw = FakeGateway(backgroundScope, reconnects = false).apply {
            ready = { FakeGateway.QUIET_READY }
            answer = { call ->
                when (call.method) {
                    "session.resume" -> """{"session_id":"rt1","running":true,"open_requests":[$batch]}"""
                    "clarify.lock" -> lock(call)
                    else -> "{}"
                }
            }
            http = { json("""{"session_id":"stored-1","messages":[]}""") }
            start(awaitConnected = true)
        }
        val chat = ChatSession(FakeGateway.URL, "stored-1", "DM", gw.connection, SessionsApi(gw.client), backgroundScope)
        chat.start()
        val clarify = assertIs<InputRequest.Clarify>(chat.state.first { it.inputRequests.isNotEmpty() }.inputRequests.single())
        return Opened(gw, chat, clarify)
    }

    private fun FakeGateway.locks(): List<JsonObject> = sent("clarify.lock").map { it["params"]!!.jsonObject }

    private fun FakeGateway.responded(): Boolean = sent.any { it["id"]?.jsonPrimitive?.contentOrNull == "srq-5" && "result" in it }

    @Test
    fun eachAnswerIsLockedAndTheLastResolvesIt() = runTest(timeout = 5.seconds) {
        var calls = 0
        val opened = resumed { call ->
            calls++
            call.reply(if (calls == 1) """{"status":"ok","remaining":["q1"]}""" else """{"status":"ok","remaining":[]}""")
        }

        assertTrue(opened.chat.answer(opened.clarify, InputAnswers.clarify(opened.clarify, listOf(listOf("Ada"), listOf("blue")))))

        val locks = opened.gw.locks()
        assertEquals(listOf("q0", "q1"), locks.map { it["question_id"]?.jsonPrimitive?.contentOrNull })
        assertEquals(listOf("Ada", "blue"), locks.map { it["answer"]?.jsonPrimitive?.contentOrNull })
        // Exactly ClarifyLockParams' keys (profile is optional and left out).
        assertEquals(setOf("request_id", "question_id", "answer"), locks.first().keys)
        assertEquals("srq-5", locks.first()["request_id"]?.jsonPrimitive?.contentOrNull)
        assertFalse(opened.gw.responded())
        assertTrue(opened.chat.state.value.inputRequests.isEmpty())
    }

    @Test
    fun anExpiredRequestJustGoes() = runTest(timeout = 5.seconds) {
        val opened = resumed { call -> call.reply("""{"status":"expired"}""") }

        assertTrue(opened.chat.answer(opened.clarify, InputAnswers.clarify(opened.clarify, listOf(listOf("Ada"), listOf("red")))))

        assertEquals(1, opened.gw.locks().size)
        assertTrue(opened.chat.state.value.inputRequests.isEmpty())
    }

    @Test
    fun questionsLeftOpenAreCountedAndTheCardStays() = runTest(timeout = 5.seconds) {
        val opened = resumed { call -> call.reply("""{"status":"ok","remaining":["q2"]}""") }

        assertFalse(opened.chat.answer(opened.clarify, InputAnswers.clarify(opened.clarify, listOf(listOf("Ada"), listOf("red")))))

        assertEquals("1 question still needs an answer.", opened.chat.state.value.error)
        assertEquals(listOf(opened.clarify), opened.chat.state.value.inputRequests)
    }

    @Test
    fun aGatewayWithoutTheVerbGetsTheResponseFrame() = runTest(timeout = 5.seconds) {
        val opened = resumed { call -> call.error(-32601, "unknown method: clarify.lock") }

        assertTrue(opened.chat.answer(opened.clarify, InputAnswers.clarify(opened.clarify, listOf(listOf("Ada"), listOf("red")))))

        assertEquals(1, opened.gw.locks().size)
        opened.gw.socket.awaitSent { it["id"]?.jsonPrimitive?.contentOrNull == "srq-5" && "result" in it }
    }

    @Test
    fun cancellingEveryQuestionStaysTheResponseFrame() = runTest(timeout = 5.seconds) {
        val opened = resumed { call -> call.reply("""{"status":"ok","remaining":[]}""") }

        assertTrue(opened.chat.answer(opened.clarify, InputAnswers.clarifyCancel))

        assertTrue(opened.gw.locks().isEmpty())
        opened.gw.socket.awaitSent { it["id"]?.jsonPrimitive?.contentOrNull == "srq-5" && "result" in it }
    }
}
