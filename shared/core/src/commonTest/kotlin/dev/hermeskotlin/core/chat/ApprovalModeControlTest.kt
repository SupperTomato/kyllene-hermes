package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/** The chat top bar's approval-mode switch, over `config.get` / `config.set approvals.mode` (tui_gateway/methods_config*.py). */
class ApprovalModeControlTest {

    private lateinit var gateway: FakeGateway

    private suspend fun TestScope.chat(answer: (FakeGateway.Call) -> String?): ChatSession {
        gateway = FakeGateway(backgroundScope, reconnects = false).apply {
            ready = { FakeGateway.QUIET_READY }
            this.answer = { call -> if (call.method == "session.resume") """{"session_id":"rt1","running":false}""" else answer(call) }
            http = { json("""{"session_id":"stored-1","messages":[]}""") }
            start(awaitConnected = true)
        }
        val chat = ChatSession(FakeGateway.URL, "stored-1", "Chat", gateway.connection, SessionsApi(gateway.client), backgroundScope)
        chat.start()
        chat.state.first { it.runtimeSessionId == "rt1" }
        return chat
    }

    @Test
    fun unknownValuesReadAsManual() {
        assertEquals(ApprovalMode.Smart, ApprovalMode.fromWire("smart"))
        assertEquals(ApprovalMode.Off, ApprovalMode.fromWire(" OFF "))
        assertEquals(ApprovalMode.Manual, ApprovalMode.fromWire("ask"))
        assertEquals(ApprovalMode.Manual, ApprovalMode.fromWire(null))
    }

    @Test
    fun theModeIsReadFromTheGateway() = runTest(timeout = 5.seconds) {
        val chat = chat { call -> if (call.method == "config.get") call.reply("""{"value":"smart"}""") else "{}" }

        assertEquals(ApprovalMode.Smart, chat.readApprovalMode())
        val params = gateway.sent("config.get").single()["params"]!!.jsonObject
        assertEquals("approvals.mode", params["key"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun aGatewayThatCantSayShowsNothing() = runTest(timeout = 5.seconds) {
        val chat = chat { call -> if (call.method == "config.get") call.error(5001, "no approval mode") else "{}" }

        assertNull(chat.readApprovalMode())
    }

    @Test
    fun settingItSendsTheWordAndTakesWhatTheGatewaySettledOn() = runTest(timeout = 5.seconds) {
        val chat = chat { call -> if (call.method == "config.set") call.reply("""{"key":"approvals.mode","value":"off"}""") else "{}" }

        assertEquals(ApprovalMode.Off, chat.writeApprovalMode(ApprovalMode.Off))
        val params = gateway.sent("config.set").single()["params"]!!.jsonObject
        assertEquals("approvals.mode", params["key"]?.jsonPrimitive?.contentOrNull)
        assertEquals("off", params["value"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun aRefusedSetChangesNothing() = runTest(timeout = 5.seconds) {
        val chat = chat { call -> if (call.method == "config.set") call.error(4002, "unknown approval mode") else "{}" }

        assertNull(chat.writeApprovalMode(ApprovalMode.Smart))
    }
}
