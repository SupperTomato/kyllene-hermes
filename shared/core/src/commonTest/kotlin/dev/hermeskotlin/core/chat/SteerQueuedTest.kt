package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.rpc.event
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Steering a queued prompt into the running turn: `prompt.steer_queued` (gateway/session_queued_controls.py), offered
 * only for the rows whose session authority `pending` entry lists `steer` in its `controls`.
 */
class SteerQueuedTest {

    // --- What the gateway offers ---

    @Test
    fun aPendingAdmissionListingSteerCanBeSteered() {
        val state = queuedState().reduce(info(pending("adm-2", controls = """["steer","replace"]""")))

        assertEquals(setOf("adm-2"), state.steerableAdmissions)
        assertTrue(state.canSteerQueued("local-2"))
    }

    @Test
    fun anOwnerWithoutTheVerbOrARowItWontSteerOffersNothing() {
        val older = queuedState().reduce(info(pending("adm-2", controls = null)))
        val refused = queuedState().reduce(info(pending("adm-2", controls = """["replace"]""")))
        val started = queuedState().reduce(info(pending("adm-2", controls = """["steer"]""", status = "started")))

        assertFalse(older.canSteerQueued("local-2"))
        assertFalse(refused.canSteerQueued("local-2"))
        assertFalse(started.canSteerQueued("local-2"))
    }

    @Test
    fun nothingRunningMeansNothingToSteerInto() {
        val idle = queuedState().reduce(info(pending("adm-2", controls = """["steer"]"""))).copy(running = false)

        assertFalse(idle.canSteerQueued("local-2"))
    }

    @Test
    fun theSteeredAdmissionsSettlementEndsNoTurn() {
        // `publish_transfers` settles a delivered transfer as `steered`, stamped with the admission and no generation.
        val running = queuedState().copy(startedAdmissions = listOf("adm-1"))
        val settled = GatewayEvent(
            "message.complete",
            Json.parseToJsonElement("""{"text":"","content":"","admission_id":"adm-2","outcome":"steered"}""").jsonObject,
            "stored-1",
            null,
            admissionId = "adm-2",
        )

        assertTrue(running.reduce(settled).running)
    }

    // --- The gateway call ---

    private lateinit var gateway: FakeGateway

    private fun params(method: String): List<JsonObject> = gateway.sent(method).map { it["params"]!!.jsonObject }

    private suspend fun queuedChat(scope: CoroutineScope, authority: Boolean, steer: (FakeGateway.Call) -> String?): ChatSession {
        gateway = FakeGateway(scope, reconnects = false).apply {
            ready = { if (authority) AUTHORITY_READY else FakeGateway.QUIET_READY }
            answer = { call ->
                when (call.method) {
                    "session.resume" -> """{"session_id":"stored-1","running":true,"revision":4,"execution_generation":2}"""
                    "prompt.submit" ->
                        if (authority) """{"status":"queued","admission_id":"adm-2","execution_generation":2}""" else """{"status":"queued"}"""
                    "prompt.steer_queued" -> steer(call)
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
        assertEquals(SendOutcome.Sent, chat.submit("second", queue = true))
        return chat
    }

    private fun queuedPrompt(chat: ChatSession) = chat.state.value.messages.filterIsInstance<ChatMessage.User>().last()

    private suspend fun publishPending(chat: ChatSession, controls: String?) {
        gateway.socket.push(event("session.info", "stored-1", """{"stored_session_id":"stored-1","pending":[${pending("adm-2", controls)}]}"""))
        chat.state.first { s -> controls?.contains("steer") != true || "adm-2" in s.steerableAdmissions }
    }

    @Test
    fun aSteerHandsTheQueuedAdmissionToTheRunningTurn() = runTest(timeout = 5.seconds) {
        val chat = queuedChat(backgroundScope, authority = true, steer = { call ->
            call.reply("""{"admission_id":"adm-2","status":"started","sequence":2,"outcome":null,"authority_epoch":1,"execution_generation":2,"ref":{}}""")
        })
        publishPending(chat, """["steer","replace"]""")
        val key = queuedPrompt(chat).key
        assertTrue(chat.state.value.canSteerQueued(key))

        assertTrue(chat.steerQueued(key))

        val call = params("prompt.steer_queued").single()
        // Exactly CanonicalSteerQueuedParams' keys; the contract refuses any other.
        assertEquals(setOf("session_id", "admission_id"), call.keys)
        assertEquals("stored-1", call["session_id"]?.jsonPrimitive?.contentOrNull)
        assertEquals("adm-2", call["admission_id"]?.jsonPrimitive?.contentOrNull)
        val prompt = chat.state.value.messages.first { it.key == key } as ChatMessage.User
        assertFalse(prompt.queued)
        assertTrue(prompt.steerInTurn)
        assertNotNull(prompt.steerAfter)
        assertFalse(chat.state.value.canSteerQueued(key))
        assertFalse(chat.state.value.canEditQueued(key))
        assertNull(chat.state.value.error)
    }

    @Test
    fun aRefusalLeavesItQueuedAndSaysWhy() = runTest(timeout = 5.seconds) {
        val chat = queuedChat(backgroundScope, authority = true, steer = { call -> call.error(4001, "steer_unavailable", "steer_unavailable") })
        publishPending(chat, """["steer"]""")
        val key = queuedPrompt(chat).key

        assertFalse(chat.steerQueued(key))

        assertTrue(queuedPrompt(chat).queued)
        assertTrue(chat.state.value.error!!.contains("stays in the queue"))
        // A passing refusal: it can be tried again.
        assertTrue(chat.state.value.canSteerQueued(key))
    }

    @Test
    fun aGatewayWithoutTheVerbStopsOfferingIt() = runTest(timeout = 5.seconds) {
        val chat = queuedChat(backgroundScope, authority = true, steer = { call -> call.error(-32601, "unknown method: prompt.steer_queued", "unknown_method") })
        publishPending(chat, """["steer"]""")
        val key = queuedPrompt(chat).key

        assertFalse(chat.steerQueued(key))

        assertTrue(queuedPrompt(chat).queued)
        assertFalse(chat.state.value.canSteerQueued(key))
    }

    @Test
    fun theLegacyGatewaySendsNothing() = runTest(timeout = 5.seconds) {
        val chat = queuedChat(backgroundScope, authority = false, steer = { "{}" })
        val key = queuedPrompt(chat).key

        assertFalse(chat.state.value.canSteerQueued(key))
        assertFalse(chat.steerQueued(key))
        assertTrue(params("prompt.steer_queued").isEmpty())
    }

    private companion object {
        const val AUTHORITY_READY =
            """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}"""

        fun queuedState() = ChatState(
            running = true,
            messages = listOf(
                ChatMessage.User("local-1", "first", rowId = 1, sentText = "first"),
                ChatMessage.Assistant("reply-1", "working", streaming = true),
                ChatMessage.User("local-2", "second", queued = true, sentText = "second", admissionId = "adm-2"),
            ),
        )

        fun pending(admission: String, controls: String?, status: String = "queued") =
            """{"admission_id":"$admission","ref":{"profile_id":"default","session_id":"stored-1"},"sequence":2,""" +
                """"status":"$status","outcome":null,"authority_epoch":1,"execution_generation":null,""" +
                """"input_id":"sub-2","text":"second"${controls?.let { ""","controls":$it""" }.orEmpty()}}"""

        fun info(vararg rows: String) =
            GatewayEvent("session.info", Json.parseToJsonElement("""{"pending":[${rows.joinToString(",")}]}""").jsonObject, "stored-1", null)
    }
}
