package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.rpc.param
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflineOutboxTest {

    private val url = FakeGateway.URL

    @Test
    fun aPromptWrittenOfflineWaitsAndGoesOnceTheLinkIsBack() = runTest {
        val gateway = FakeGateway(backgroundScope).apply {
            http = { json("""{"messages":[]}""") }
            answer = { call ->
                when (call.method) {
                    "session.resume" -> """{"session_id":"rt1","running":false}"""
                    "prompt.submit" -> """{"status":"started"}"""
                    else -> "{}"
                }
            }
        }
        val connection = gateway.start()
        val host = ChatHost(connection, SessionsApi(gateway.client), backgroundScope)
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.first { it != null }
        val store = InMemoryKeyValueStore()
        val outbox = OfflineOutbox(store, connection, host, settings, backgroundScope, clock = { testScheduler.currentTime })
        outbox.start()
        val chat = host.open(url, "stored-1", null)
        chat.state.first { it.runtimeSessionId == "rt1" }

        // Connected: nothing is kept, the chat sends as before.
        assertFalse(outbox.offer(chat, "now"))

        connection.stop()
        assertTrue(outbox.offer(chat, "first"))
        assertTrue(outbox.offer(chat, "second"))
        assertEquals(listOf("first", "second"), outbox.waitingFor(chat).map { it.text })
        // Kept across restarts.
        assertTrue(store.get("offline_outbox").orEmpty().contains("second"))
        assertTrue(gateway.sent("prompt.submit").isEmpty())

        connection.start(url)
        connection.state.first { it is ConnectionState.Connected }
        outbox.entries.first { it.isEmpty() }
        assertEquals(listOf("first", "second"), gateway.sent("prompt.submit").map { it.param("text") })
        assertEquals(null, store.get("offline_outbox"))
    }

    @Test
    fun editTakesAWaitingPromptBackSoItNeverGoes() = runTest {
        val gateway = FakeGateway(backgroundScope).apply {
            http = { json("""{"messages":[]}""") }
            answer = { call -> if (call.method == "session.resume") """{"session_id":"rt1","running":false}""" else "{}" }
        }
        val connection = gateway.start()
        val host = ChatHost(connection, SessionsApi(gateway.client), backgroundScope)
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.first { it != null }
        val outbox = OfflineOutbox(InMemoryKeyValueStore(), connection, host, settings, backgroundScope)
        outbox.start()
        val chat = host.open(url, "stored-1", null)
        chat.state.first { it.runtimeSessionId == "rt1" }
        connection.stop()
        outbox.offer(chat, "never mind")
        val id = outbox.waitingFor(chat).single().id

        assertEquals("never mind", outbox.withdraw(id))
        assertTrue(outbox.entries.value.isEmpty())
        connection.start(url)
        connection.state.first { it is ConnectionState.Connected }
        repeat(20) { yield() }
        assertTrue(gateway.sent("prompt.submit").isEmpty())
    }

    @Test
    fun withTheSettingOffNothingIsKept() = runTest {
        val gateway = FakeGateway(backgroundScope).apply {
            http = { json("""{"messages":[]}""") }
            answer = { call -> if (call.method == "session.resume") """{"session_id":"rt1","running":false}""" else "{}" }
        }
        val connection = gateway.start()
        val host = ChatHost(connection, SessionsApi(gateway.client), backgroundScope)
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.first { it != null }
        settings.update { it.copy(offlineOutbox = false) }
        settings.settings.first { it?.offlineOutbox == false }
        val outbox = OfflineOutbox(InMemoryKeyValueStore(), connection, host, settings, backgroundScope)
        val chat = host.open(url, "stored-1", null)
        connection.stop()
        assertFalse(outbox.offer(chat, "hello"))
    }
}
