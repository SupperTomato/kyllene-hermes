package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.connection.*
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
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A GPT-Live call on a ChatGPT sign-in (the frameless dialect) hands requests over without their words: each handoff
 * is paired with one settled utterance, never the last request in the chat (upstream PR #740).
 */
class LiveFramelessHandoffTest {

    private val gateway = GatewayUrl.parse("https://hermes.fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** The gateway's socket: creates the chat and takes prompts; the test plays the turn's events. */
    private class Socket : RpcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED).apply {
            trySend("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""")
        }
        val submits = MutableStateFlow<List<JsonObject>>(emptyList())
        override val incoming: Flow<String> = inbound.receiveAsFlow()

        override suspend fun send(text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
            if (message["method"] == null && message["result"] != null) return
            val id = message["id"] ?: return
            val result = when (message["method"]?.jsonPrimitive?.contentOrNull) {
                "session.create" -> """{"session_id":"rt9","stored_session_id":"stored-9","message_count":0,"messages":[],"info":{}}"""
                "prompt.submit" -> """{"status":"streaming"}""".also { submits.update { it + message } }
                else -> "{}"
            }
            inbound.trySend("""{"jsonrpc":"2.0","id":$id,"result":$result}""")
        }

        override suspend fun close(code: Short, reason: String) = Unit

        fun event(type: String, payload: String = "{}") {
            inbound.trySend("""{"jsonrpc":"2.0","method":"event","params":{"type":"$type","session_id":"rt9","payload":$payload}}""")
        }
    }

    private class FakeCall : LiveCall {
        private val incoming = Channel<String>(Channel.UNLIMITED)
        override val events: ReceiveChannel<String> = incoming
        val sent = MutableStateFlow<List<JsonObject>>(emptyList())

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
            incoming.close()
        }

        fun receive(event: String) {
            incoming.trySend(event)
        }
    }

    private object NoRecorder : VoiceRecorder {
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit) =
            Recording(ByteArray(0), "audio/wav", heardSpeech = false)

        override fun finish() = Unit
    }

    private object Silent : SpeechPlayer {
        override suspend fun play(audio: SpokenAudio) = Unit
    }

    private fun http() = createHttpClient(
        MockEngine(MockEngineConfig().apply {
            addHandler { request ->
                when (request.url.encodedPath) {
                    "/api/auth/ws-ticket" -> respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, json)
                    "/api/audio/voice-live/status" ->
                        respond("""{"ok":true,"mode":"gpt-live","available":true,"reason":null,"model":"gpt-live-1","voice":"marin"}""", HttpStatusCode.OK, json)
                    "/api/audio/voice-live/session" -> respond(
                        """{"ok":true,"protocol":"frameless_bidi","session":{"id":"live-1"},"transport":{"type":"webrtc","sdp":"v=0 answer\r\n"}}""",
                        HttpStatusCode.OK,
                        json,
                    )
                    else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            }
        }),
        PersistentCookiesStorage(InMemoryKeyValueStore()),
    )

    private data class Call(val socket: Socket, val call: FakeCall, val voice: VoiceController)

    private suspend fun TestScope.framelessCall(): Call {
        val client = http()
        val socket = Socket()
        val connection = GatewayConnection(AuthApi(client, PersistentCookiesStorage(InMemoryKeyValueStore())), { _, _ -> socket }, backgroundScope)
        connection.start(gateway)
        connection.state.first { it is ConnectionState.Connected }
        val session = ChatSession(gateway, null, null, connection, SessionsApi(client), backgroundScope)
        session.start()
        val call = FakeCall()
        val voice = VoiceController(AudioApi(client), NoRecorder, Silent, backgroundScope, backgroundScope) { call }
        voice.startChat(session, gateway, "work")
        voice.chat.first { it.live && it.phase == VoicePhase.Listening }
        return Call(socket, call, voice)
    }

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.text() = this["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content
    private fun handoff(id: String) = """{"type":"delegation.created","item":{"type":"delegation","target":"client","id":"$id"}}"""

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun aHandoffWaitsForTheRestOfTheRequestAcrossAnAcknowledgement() = runTest {
        val (socket, call, voice) = framelessCall()
        call.receive("""{"type":"input_transcript.added","item":{"text":"Check the weather"}}""")
        call.receive(handoff("d1"))
        advanceTimeBy(800)
        call.receive("""{"type":"output_transcript.added","item":{"text":"Okay"}}""")
        call.receive("""{"type":"input_transcript.added","item":{"text":" in Lisbon"}}""")
        advanceTimeBy(1_000)
        runCurrent()
        // Not handed over halfway through the sentence.
        assertTrue(socket.submits.value.isEmpty())
        val submit = socket.submits.first { it.isNotEmpty() }.single()["params"]!!.jsonObject
        assertEquals("Check the weather in Lisbon", submit.str("text"))
        voice.stopChat()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun aHandoffBeforeAnyWordsNeverReplaysThePreviousRequest() = runTest {
        val (socket, call, voice) = framelessCall()
        call.receive(handoff("d1"))
        advanceTimeBy(400)
        assertTrue(socket.submits.value.isEmpty())
        call.receive("""{"type":"input_transcript.added","item":{"text":"My agenda"}}""")
        val first = socket.submits.first { it.isNotEmpty() }.single()["params"]!!.jsonObject
        assertEquals("My agenda", first.str("text"))
        socket.event("message.start")
        socket.event("message.complete", """{"text":"No meetings.","status":"complete"}""")
        call.sent.first { frames -> frames.any { it.str("channel") == "speakable" } }
        call.receive("""{"type":"output_transcript.added","item":{"text":"No meetings."}}""")
        call.receive(handoff("d2"))
        advanceTimeBy(400)
        assertEquals(1, socket.submits.value.size)
        call.receive("""{"type":"input_transcript.added","item":{"text":"The weather"}}""")
        val second = socket.submits.first { it.size == 2 }.last()["params"]!!.jsonObject
        assertEquals("The weather", second.str("text"))
        voice.stopChat()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun aHandoffWithoutTheirWordsAsksForARepeatInsteadOfSubmitting() = runTest {
        val (socket, call, voice) = framelessCall()
        call.receive("""{"type":"output_transcript.added","item":{"text":"Okay"}}""")
        call.receive(handoff("d1"))
        advanceTimeBy(8_500)
        runCurrent()
        assertTrue(socket.submits.value.isEmpty())
        val response = call.sent.value.single { it.str("channel") == "speakable" }
        assertEquals("d1", response.str("delegation_item_id"))
        assertTrue("repeat" in response.text())
        voice.stopChat()
    }

    @Test
    fun muteUsesPauseAndResumeAndTheResultGoesBackToTheSameItem() = runTest {
        val (socket, call, voice) = framelessCall()
        voice.toggleMute()
        voice.toggleMute()
        val mutes = call.sent.value.mapNotNull { it.str("type") }.filter { "input_audio" in it }
        assertEquals(listOf("input_audio.pause", "input_audio.resume"), mutes)
        call.receive("""{"type":"input_transcript.added","item":{"text":"Check the weather"},"start_ms":0,"end_ms":800}""")
        call.receive("""{"type":"delegation.created","item":{"type":"delegation","target":"client","id":"item1","handoff_id":"other"}}""")
        val submit = socket.submits.first { it.isNotEmpty() }.single()["params"]!!.jsonObject
        assertEquals("Check the weather", submit.str("text"))
        assertEquals("voice-live", submit.str("surface"))
        voice.chat.first { it.phase == VoicePhase.Thinking }
        socket.event("message.start")
        socket.event("tool.start", """{"tool_id":"t1","name":"web_search","context":"weather"}""")
        socket.event("message.delta", """{"text":"It's sunny. "}""")
        socket.event("tool.complete", """{"tool_id":"t1"}""")
        socket.event("message.complete", """{"text":"It's sunny.","status":"complete"}""")
        val result = call.sent.first { frames -> frames.any { it.str("channel") == "speakable" } }.first { it.str("channel") == "speakable" }
        assertEquals("delegation.context.append", result.str("type"))
        assertEquals("item1", result.str("delegation_item_id"))
        assertEquals("It's sunny.", result.text())
        voice.stopChat()
        voice.chat.first { it.phase == VoicePhase.Off }
    }
}
