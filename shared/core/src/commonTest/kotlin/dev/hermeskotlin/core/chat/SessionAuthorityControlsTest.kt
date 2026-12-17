package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The session authority's own controls for one prompt and for Stop (hermes-agent tui_gateway/contracts/canonical.py):
 * `prompt.cancel` withdraws a queued prompt, and a person's Stop names the running turn's `execution_generation`,
 * holds the queue where the owner can (`queue_held` in `session.resume`), and follows a stale refusal once.
 */
class SessionAuthorityControlsTest {

    private lateinit var gateway: FakeGateway

    private fun params(method: String): List<JsonObject> = gateway.sent(method).map { it["params"]!!.jsonObject }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull

    private suspend fun runningChat(
        scope: CoroutineScope,
        resume: String = """{"session_id":"stored-1","running":true,"revision":4,"execution_generation":2}""",
        answer: (FakeGateway.Call) -> String? = { null },
    ): ChatSession {
        gateway = FakeGateway(scope, reconnects = false).apply {
            ready = { AUTHORITY_READY }
            this.answer = { call ->
                answer(call) ?: when (call.method) {
                    "session.resume" -> resume
                    "prompt.submit" -> """{"status":"queued","admission_id":"adm-2","execution_generation":2}"""
                    else -> "{}"
                }
            }
            http = { json("""{"session_id":"stored-1","messages":[]}""") }
            start(awaitConnected = true)
        }
        val client = (gateway.connection.state.first { it is ConnectionState.Connected } as ConnectionState.Connected).client
        client.ready.await()
        val chat = ChatSession(FakeGateway.URL, "stored-1", "Greeting", gateway.connection, SessionsApi(gateway.client), scope)
        chat.start()
        chat.state.first { it.runtimeSessionId == "stored-1" && it.historyLoaded && it.running }
        return chat
    }

    private fun queued(chat: ChatSession) = chat.state.value.messages.filterIsInstance<ChatMessage.User>().last()

    @Test
    fun aQueuedPromptIsWithdrawnWithPromptCancel() = runTest(timeout = 5.seconds) {
        val chat = runningChat(backgroundScope, answer = { call ->
            if (call.method == "prompt.cancel") {
                call.reply("""{"admission_id":"adm-2","status":"terminal","outcome":"cancelled","sequence":2,"authority_epoch":1,"execution_generation":null,"ref":{}}""")
            } else null
        })
        chat.submit("second", queue = true)
        val key = queued(chat).key

        assertEquals("second", chat.cancelQueued(key))

        val call = params("prompt.cancel").single()
        // Exactly PromptCancelParams' keys.
        assertEquals(setOf("session_id", "admission_id"), call.keys)
        assertEquals("adm-2", call.text("admission_id"))
        assertTrue(chat.state.value.messages.none { it.key == key })
    }

    @Test
    fun aPromptWhoseTurnStartedIsNotWithdrawn() = runTest(timeout = 5.seconds) {
        val chat = runningChat(backgroundScope, answer = { call ->
            if (call.method == "prompt.cancel") {
                call.reply("""{"admission_id":"adm-2","status":"started","outcome":null,"sequence":2,"authority_epoch":1,"execution_generation":3,"ref":{}}""")
            } else null
        })
        chat.submit("second", queue = true)
        val key = queued(chat).key

        assertNull(chat.cancelQueued(key))
        assertTrue(chat.state.value.messages.any { it.key == key })
        assertNotNull(chat.state.value.error)
    }

    @Test
    fun aPersonsStopHoldsTheQueueWhereTheOwnerCan() = runTest(timeout = 5.seconds) {
        val chat = runningChat(
            backgroundScope,
            resume = """{"session_id":"stored-1","running":true,"revision":4,"execution_generation":2,"queue_held":false}""",
        )

        chat.interrupt()

        val call = params("session.interrupt").single()
        assertEquals(2L, call["execution_generation"]?.jsonPrimitive?.longOrNull)
        assertEquals("true", call.text("hold_queue"))
    }

    @Test
    fun anOwnerFromBeforeTheHoldIsNotSentIt() = runTest(timeout = 5.seconds) {
        val chat = runningChat(backgroundScope)

        chat.interrupt()

        assertEquals(null, params("session.interrupt").single()["hold_queue"])
    }

    @Test
    fun aStaleGenerationIsFollowedOnceToTheTurnRunningNow() = runTest(timeout = 5.seconds) {
        var asked = 0
        val chat = runningChat(backgroundScope, answer = { call ->
            if (call.method == "session.interrupt" && asked++ == 0) {
                """{"jsonrpc":"2.0","id":${call.id},"error":{"code":4009,"message":"stale","data":{"reason":"stale_generation","execution_generation":3}}}"""
            } else null
        })

        chat.interrupt()

        assertEquals(listOf(2L, 3L), params("session.interrupt").map { it["execution_generation"]?.jsonPrimitive?.longOrNull })
        assertNull(chat.state.value.error)
    }

    private companion object {
        const val AUTHORITY_READY =
            """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}"""
    }
}
