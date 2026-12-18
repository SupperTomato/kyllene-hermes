package dev.hermeskotlin.core.wear

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.NativeSession
import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.bots.BotChats
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.profiles.*
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.event
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.wearlink.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The watch reads only a recorded request's own final reply (talkwatch4, upstream PR #644), through the real relay and
 * chat over a fake legacy gateway. It follows Settings › Voice › Talk reads only its own reply (off by default).
 */
class WatchOwnReplyTest {
    private class Outbox : WatchOutbox {
        val messages = mutableListOf<Pair<String, JsonObject>>()
        override suspend fun send(node: String, path: String, data: ByteArray): Boolean {
            synchronized(messages) { messages += path to WearJson.decode<JsonObject>(data)!! }
            return true
        }
        override suspend fun stream(node: String, path: String, data: ByteArray): Boolean = true
        fun replies(askId: String) = synchronized(messages) {
            messages.filter { it.first == WearPaths.REPLY && it.second["askId"]?.jsonPrimitive?.content == askId }.map { it.second }
        }
    }

    private class Setup(val relay: WatchRelay, val gateway: FakeGateway, val outbox: Outbox, val transcribed: () -> Int)

    private suspend fun TestScope.setup(ownReply: Boolean): Setup {
        var transcriptions = 0
        val gateway = FakeGateway(backgroundScope).apply {
            ready = { FakeGateway.QUIET_READY }
            http = { request ->
                when (request.url.encodedPath) {
                    "/api/audio/transcribe" -> {
                        transcriptions++
                        json("""{"transcript":"Is the build green?"}""")
                    }
                    else -> json("""{"session_id":"ordinary","messages":[]}""")
                }
            }
            answer = { call ->
                when (call.method) {
                    "session.resume" -> """{"session_id":"runtime","running":false}"""
                    "prompt.submit" -> """{"status":"streaming"}"""
                    else -> "{}"
                }
            }
        }
        gateway.start()
        val store = InMemoryKeyValueStore()
        val tokens = NativeTokens(store).apply { set(FakeGateway.URL, NativeSession("test-access", "test-refresh")) }
        val auth = AuthApi(gateway.client, PersistentCookiesStorage(store), tokens)
        val gateways = GatewayRepository(store).apply { save(SavedGateway(FakeGateway.URL.value)) }
        val sessions = SessionsApi(gateway.client)
        val bots = BotsApi(gateway.connection)
        val settings = SettingsStore(store, backgroundScope)
        settings.settings.filterNotNull().first()
        settings.update { it.copy(talkOwnReplyOnly = ownReply) }
        val outbox = Outbox()
        val relay = WatchRelay(gateways, auth, ProfileStore(store), gateway.connection, sessions, AudioApi(gateway.client),
            ChatHost(gateway.connection, sessions, backgroundScope), backgroundScope, outbox, bots, BotChats(bots), settings, ProfilesApi(gateway.client))
        return Setup(relay, gateway, outbox) { transcriptions }
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    /** As [until], saying what was waited for and what the gateway was sent, should it never come. */
    private suspend fun Setup.until(what: String, condition: () -> Boolean) {
        if (withTimeoutOrNull(10_000) { while (!condition()) delay(10); true } == null) {
            val methods = gateway.sent.mapNotNull { it["method"]?.jsonPrimitive?.contentOrNull }
            throw AssertionError("Never: $what. Sent: $methods; running: ${relay.session.value?.state?.value?.running}")
        }
    }

    private fun recorded(id: String) = WatchAsk(id, chatId = "ordinary", speak = false)

    private fun JsonObject.str(name: String) = this[name]?.jsonPrimitive?.contentOrNull

    @Test
    fun aRecordedAskIsDoneWithItsOwnFinalOnce() = runTest {
        val s = setup(ownReply = true)
        s.relay.ask("watch", recorded("rec"), ByteArray(32))
        until { s.gateway.sent("prompt.submit").isNotEmpty() }
        s.gateway.socket.push(event("message.start", "runtime"))
        s.gateway.socket.push(event("message.complete", "runtime", """{"text":"It is green.","status":"complete"}"""))
        until { s.outbox.replies("rec").any { it.str("phase") == "Done" } }
        val done = s.outbox.replies("rec").filter { it.str("phase") == "Done" }
        assertEquals(1, done.size)
        assertEquals("It is green.", done.single().str("text"))
        // A replay of the same final tells the watch nothing more.
        s.gateway.socket.push(event("message.complete", "runtime", """{"text":"It is green.","status":"complete"}"""))
        delay(200)
        assertEquals(1, s.outbox.replies("rec").count { it.str("phase") == "Done" })
    }

    @Test
    fun aStopThatCameBeforeItsRecordingMeansTheAskIsNeverSent() = runTest {
        val s = setup(ownReply = false)
        // Stop is a message; the recording comes on a channel and lands after it.
        s.relay.stop("early")
        s.relay.ask("watch", recorded("early"), ByteArray(32))
        until { !s.relay.busy.value }
        delay(200)
        assertEquals(0, s.transcribed())
        assertTrue(s.gateway.sent("prompt.submit").isEmpty())
        assertTrue(s.outbox.replies("early").isEmpty())
    }

    @Test
    fun stopDuringItsOwnTurnStopsThatTurnAndNothingOfItIsReadAfter() = runTest {
        val s = setup(ownReply = true)
        s.relay.ask("watch", recorded("mine"), ByteArray(32))
        until { s.gateway.sent("prompt.submit").isNotEmpty() }
        s.gateway.socket.push(event("message.start", "runtime"))
        s.until("the turn running") { s.relay.session.value?.state?.value?.running == true }
        // The start event itself seen: on the legacy gateway only a turn seen to start is its own to stop.
        delay(300)
        s.relay.stop("mine")
        s.until("its own turn interrupted") { s.gateway.sent("session.interrupt").isNotEmpty() }
        s.gateway.socket.push(event("message.complete", "runtime", """{"text":"Too late.","status":"complete"}"""))
        delay(300)
        assertFalse(s.outbox.replies("mine").any { it.str("text") == "Too late." })
    }

    @Test
    fun withTheSwitchOffARecordedAskReadsTheLastReplyAsBefore() = runTest {
        val s = setup(ownReply = false)
        s.relay.ask("watch", recorded("plain"), ByteArray(32))
        until { s.gateway.sent("prompt.submit").isNotEmpty() }
        s.gateway.socket.push(event("message.start", "runtime"))
        s.gateway.socket.push(event("message.complete", "runtime", """{"text":"Plain reply.","status":"complete"}"""))
        until { s.outbox.replies("plain").any { it.str("phase") == "Done" } }
        assertEquals("Plain reply.", s.outbox.replies("plain").last { it.str("phase") == "Done" }.str("text"))
    }
}
