package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.RpcTransport
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.LiveCall
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.ui.JvmOnly
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A live call's greeting, the session's release at hang-up, a credential fallback's notice and the silence hang-up. */
class LiveCallsPortConversationTest {
    private val gateway = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Socket : RpcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED).apply {
            trySend("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""")
        }
        override val incoming: Flow<String> = inbound.receiveAsFlow()

        override suspend fun send(text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
            val id = message["id"] ?: return
            inbound.trySend("""{"jsonrpc":"2.0","id":$id,"result":{}}""")
        }

        override suspend fun close(code: Short, reason: String) = Unit
    }

    private class FakeCall : LiveCall {
        private val incoming = Channel<String>(Channel.UNLIMITED)
        override val events: ReceiveChannel<String> = incoming
        val sent = MutableStateFlow<List<JsonObject>>(emptyList())
        var closed = false

        override suspend fun connect(answer: suspend (offerSdp: String) -> String) {
            answer("v=0 offer\r\n")
        }

        override fun send(event: String): Boolean {
            sent.update { it + Json.parseToJsonElement(event).jsonObject }
            return true
        }

        override fun speaking() = false
        override fun micLevel() = 0f
        override fun setMuted(muted: Boolean) = Unit

        override fun close() {
            closed = true
            incoming.close()
        }

        fun receive(event: String) {
            incoming.trySend(event)
        }

        fun said(type: String) = sent.value.filter { it["type"]?.jsonPrimitive?.contentOrNull == type }.map { (it["content"] as JsonPrimitive).content }
    }

    private object NoRecorder : VoiceRecorder {
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit) =
            Recording(ByteArray(0), "audio/wav", heardSpeech = false)

        override fun finish() = Unit
    }

    private object Silent : SpeechPlayer {
        override suspend fun play(audio: SpokenAudio) = Unit
    }

    /** The gateway: GPT-Live on, its session answer [answer]'s extra fields; what was posted where, kept. */
    private class Gateway(answer: String) {
        val posts = MutableStateFlow<Map<String, String>>(emptyMap())
        val client = createHttpClient(
            MockEngine { request ->
                val path = request.url.encodedPath
                posts.update { it + (path to request.body.toByteArray().decodeToString()) }
                val body = when (path) {
                    "/api/auth/ws-ticket" -> """{"ticket":"T","ttl_seconds":30}"""
                    "/api/audio/voice-live/status" -> """{"ok":true,"mode":"gpt-live","available":true,"greeting":true}"""
                    "/api/audio/voice-live/session" -> """{"ok":true,$answer"transport":{"type":"webrtc","sdp":"v=0 answer\r\n"}}"""
                    else -> """{"ok":true}"""
                }
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
            PersistentCookiesStorage(InMemoryKeyValueStore()),
        )
    }

    private suspend fun TestScope.session(g: Gateway): ChatSession {
        val connection = GatewayConnection(AuthApi(g.client, PersistentCookiesStorage(InMemoryKeyValueStore())), { _, _ -> Socket() }, backgroundScope)
        connection.start(gateway)
        connection.state.first { it is ConnectionState.Connected }
        return ChatSession(gateway, null, null, connection, SessionsApi(g.client), backgroundScope).also { it.start() }
    }

    @Test
    fun theVoiceSaysTheGreetingOnceItsUpAndTheSessionIsReleasedAtHangUp() = runTest {
        val g = Gateway(""""release_id":"rel-7","greeting":"Hey, I'm listening.",""")
        val call = FakeCall()
        val voice = VoiceController(AudioApi(g.client), NoRecorder, Silent, backgroundScope, backgroundScope) { call }
        voice.startChat(session(g), gateway, "work")
        voice.chat.first { it.live && it.phase == VoicePhase.Listening }
        // Nothing before the voice is up: it would drop it.
        assertTrue(call.said("session.commentary.append").isEmpty())
        call.receive("""{"type":"session.started","session":{"id":"live-1"}}""")
        call.sent.first { sent -> sent.any { it["type"]?.jsonPrimitive?.contentOrNull == "session.commentary.append" } }
        assertEquals(listOf("Hey, I'm listening."), call.said("session.commentary.append"))

        voice.stopChat()
        voice.chat.first { it.phase == VoicePhase.Off }
        val release = g.posts.first { "/api/audio/voice-live/release" in it }.getValue("/api/audio/voice-live/release")
        val body = Json.parseToJsonElement(release).jsonObject
        assertEquals("rel-7", body["release_id"]!!.jsonPrimitive.content)
        assertEquals("gpt-live", body["engine"]!!.jsonPrimitive.content)
        assertTrue(call.closed)
    }

    @Test
    fun aCallWithoutAReleaseIdReleasesNothingAndACallerOpenerWinsOverTheGreeting() = runTest {
        val g = Gateway(""""greeting":"Hello!",""")
        val call = FakeCall()
        val voice = VoiceController(AudioApi(g.client), NoRecorder, Silent, backgroundScope, backgroundScope) { call }
        voice.startChat(session(g), gateway, "work", opener = dev.hermeskotlin.core.phone.CallReason("Build 42 failed"))
        voice.chat.first { it.live && it.phase == VoicePhase.Listening }
        call.receive("""{"type":"session.started","session":{"id":"live-1"}}""")
        call.sent.first { sent -> sent.any { it["type"]?.jsonPrimitive?.contentOrNull == "session.commentary.append" } }
        val said = call.said("session.commentary.append").single()
        assertTrue("Build 42 failed" in said, said)
        voice.stopChat()
        voice.chat.first { it.phase == VoicePhase.Off }
        assertNull(g.posts.value["/api/audio/voice-live/release"])
    }

    @JvmOnly
    @Test
    fun aCallMovedOffTheSignInSaysSo() = runTest {
        val g = Gateway(""""auth_fallback":{"from":"subscription","to":"api_key","reason":"quota"},""")
        val voice = VoiceController(AudioApi(g.client), NoRecorder, Silent, backgroundScope, backgroundScope) { FakeCall() }
        voice.startChat(session(g), gateway, "work")
        val notice = assertNotNull(voice.chat.first { it.live && it.error != null }.error)
        assertTrue("ChatGPT" in notice && "OpenAI" in notice && "GPT-Live" in notice, notice)
        voice.stopChat()
    }

    @JvmOnly
    @Test
    fun aSilentCallHangsUpAfterTheSetSecondsAndSaysWhy() = runTest {
        val g = Gateway("")
        val call = FakeCall()
        val voice = VoiceController(
            AudioApi(g.client), NoRecorder, Silent, backgroundScope, backgroundScope,
            liveClock = { testScheduler.currentTime },
        ) { call }
        voice.startChat(session(g), gateway, "work", extras = LiveCallExtras(silenceSeconds = 3))
        voice.chat.first { it.live && it.phase == VoicePhase.Listening }
        call.receive("""{"type":"session.started","session":{"id":"live-1"}}""")
        val ended = voice.chat.first { it.phase == VoicePhase.Off }
        assertTrue(call.closed)
        assertTrue(ended.error?.contains("3 seconds of silence") == true, ended.error)
    }
}
