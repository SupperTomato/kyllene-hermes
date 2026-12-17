package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.connection.*
import dev.hermeskotlin.core.rpc.*
import dev.hermeskotlin.core.sessions.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/** The gateway-events requests a chat makes (GatewayEvents3Session.kt) and the events ChatSession routes to them. */
class GatewayEvents3SessionTest {

    private lateinit var gateway: FakeGateway
    private var resumes = 0

    private fun params(method: String): List<JsonObject> = gateway.sent(method).map { it["params"]!!.jsonObject }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull

    private suspend fun chat(
        scope: CoroutineScope,
        authority: Boolean = false,
        resume: () -> String = { """{"session_id":"rt${++resumes}","running":false,"execution_generation":2}""" },
        clock: Clock = Clock.System,
        extra: (FakeGateway.Call) -> String? = { null },
    ): ChatSession {
        gateway = FakeGateway(scope, reconnects = false).apply {
            ready = {
                if (authority) """{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}"""
                else FakeGateway.QUIET_READY
            }
            answer = { call ->
                extra(call) ?: when (call.method) {
                    "session.resume" -> resume()
                    else -> "{}"
                }
            }
            http = { json("""{"session_id":"stored-1","messages":[{"id":1,"role":"user","content":"hello"},{"id":2,"role":"assistant","content":"Hi"}]}""") }
            start(awaitConnected = true)
        }
        val client = (gateway.connection.state.first { it is ConnectionState.Connected } as ConnectionState.Connected).client
        client.ready.await()
        val chat = ChatSession(FakeGateway.URL, "stored-1", "Greeting", gateway.connection, SessionsApi(gateway.client), scope, clock = clock)
        chat.start()
        chat.state.first { it.runtimeSessionId != null && it.historyLoaded }
        return chat
    }

    @Test
    fun aReclaimOfThisChatsRuntimeOpensTheStoredSessionAgain() = runTest {
        val chat = chat(backgroundScope)
        assertEquals("rt1", chat.state.value.runtimeSessionId)
        // Another chat's runtime: nothing happens.
        gateway.socket.push(event(GEV_SESSION_RECLAIMED, "", """{"session_id":"other","stored_session_id":"x","reason":"lru_evict"}"""))
        gateway.socket.push(event(GEV_SESSION_RECLAIMED, "", """{"session_id":"rt1","stored_session_id":"stored-1","reason":"idle_timeout"}"""))
        chat.state.first { it.runtimeSessionId == "rt2" && it.gev.reclaim == null }
        assertEquals(2, params("session.resume").size)
    }

    @Test
    fun aTerminalReadWaitsForATapAndSendsExactlyWhatWasShown() = runTest {
        val chat = chat(backgroundScope)
        gateway.socket.push("""{"jsonrpc":"2.0","id":"srq-1","method":"terminal.read","params":{"session_id":"rt1","count":10}}""")
        val read = chat.state.first { it.gev.terminalReads.isNotEmpty() }.gev.terminalReads.single()
        assertEquals(10, read.count)
        // Nothing went back on its own.
        assertTrue(gateway.socket.sent.value.none { it["id"]?.jsonPrimitive?.contentOrNull == "srq-1" })
        val value = gevTerminalReadPasted("ok")
        assertNull(chat.gevAnswerTerminalRead(read, value))
        val answer = gateway.socket.sent.value.single { it["id"]?.jsonPrimitive?.contentOrNull == "srq-1" }
        assertEquals(value, answer["result"]!!.jsonObject.text("value"))
        assertTrue(chat.state.value.gev.terminalReads.isEmpty())
    }

    @Test
    fun aTerminalReadForAnotherSessionIsNotShown() = runTest {
        val chat = chat(backgroundScope)
        gateway.socket.push("""{"jsonrpc":"2.0","id":"srq-2","method":"terminal.read","params":{"session_id":"elsewhere"}}""")
        gateway.socket.push(event("message.delta", "rt1", """{"text":"x"}"""))
        chat.state.first { it.messages.any { m -> m is ChatMessage.Assistant && m.text == "x" } }
        assertTrue(chat.state.value.gev.terminalReads.isEmpty())
    }

    @Test
    fun lostTurnsAreSettledAndAHeldQueueLetGo() = runTest {
        val chat = chat(
            backgroundScope,
            authority = true,
            resume = {
                """{"session_id":"stored-1","running":false,"execution_generation":5,"queue_held":true,
                   "pending":[{"admission_id":"a1","status":"unknown","execution_generation":4,"text":"Deploy"},
                              {"admission_id":"a2","status":"queued","text":"Then test"}]}"""
            },
        )
        assertEquals(1, chat.state.value.gev.lostTurns.size)
        assertTrue(chat.state.value.gev.queueHeld)
        assertNull(chat.gevDiscardLostTurns())
        val resolved = params("prompt.resolve_unknown").single()
        assertEquals("a1", resolved.text("admission_id"))
        assertEquals("4", resolved.text("execution_generation"))
        assertTrue(chat.state.value.gev.lostTurns.isEmpty())
        assertNull(chat.gevResumeQueue())
        assertEquals(1, params("prompt.resume_queue").size)
        assertTrue(!chat.state.value.gev.queueHeld)
    }

    @Test
    fun pausingSubagentsAsksTheGatewayAndReadsItsAnswer() = runTest {
        val chat = chat(backgroundScope) { call ->
            when (call.method) {
                "delegation.status" -> """{"active":[],"paused":false,"max_spawn_depth":1,"max_concurrent_children":3}"""
                "delegation.pause" -> """{"paused":${call.param("paused")}}"""
                else -> null
            }
        }
        assertEquals(3, chat.gevDelegationStatus()?.maxConcurrentChildren)
        assertTrue(chat.gevSetDelegationPaused(true))
        assertEquals("true", params("delegation.pause").single().text("paused"))
    }

    @Test
    fun askingAgainWaitsForTheLimitAndGoesOnlyWhileNothingElseWasAsked() = runTest {
        val clock = object : Clock { override fun now(): Instant = Instant.fromEpochMilliseconds(testScheduler.currentTime) }
        val chat = chat(backgroundScope, clock = clock) { call -> if (call.method == "prompt.submit") """{"status":"started"}""" else null }
        chat.gevUpdate {
            it.copy(
                messages = it.messages + ChatMessage.User("u9", "Plan my week", sentText = "Plan my week"),
                gev = it.gev.copy(limitHit = GevLimitHit(testScheduler.currentTime + 10_000, "u9", "Plan my week")),
            )
        }
        chat.gevArmAskAgain(clock)
        assertTrue(chat.state.value.gev.limitHit!!.armed)
        testScheduler.advanceTimeBy(10_000 + GEV_ASK_AGAIN_MARGIN_MS - 1)
        testScheduler.runCurrent()
        assertTrue(gateway.sent("prompt.submit").isEmpty())
        testScheduler.advanceTimeBy(2)
        testScheduler.runCurrent()
        chat.state.first { it.gev.limitHit == null }
        gateway.socket.sent.first { sent -> sent.any { it.isCall("prompt.submit") } }
        assertEquals("Plan my week", gateway.sent("prompt.submit").single().param("text"))
    }

    @Test
    fun aCancelledAskAgainSendsNothing() = runTest {
        val clock = object : Clock { override fun now(): Instant = Instant.fromEpochMilliseconds(testScheduler.currentTime) }
        val chat = chat(backgroundScope, clock = clock)
        chat.gevUpdate {
            it.copy(
                messages = it.messages + ChatMessage.User("u9", "Plan my week", sentText = "Plan my week"),
                gev = it.gev.copy(limitHit = GevLimitHit(testScheduler.currentTime + 1_000, "u9", "Plan my week")),
            )
        }
        chat.gevArmAskAgain(clock)
        chat.gevCancelAskAgain()
        testScheduler.advanceTimeBy(5 * 60_000)
        testScheduler.runCurrent()
        assertTrue(gateway.sent("prompt.submit").isEmpty())
        assertTrue(chat.state.value.gev.limitHit!!.cancelled)
    }
}
