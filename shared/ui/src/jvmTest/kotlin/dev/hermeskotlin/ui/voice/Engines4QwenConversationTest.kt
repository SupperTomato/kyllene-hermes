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
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Engines4Settings
import dev.hermeskotlin.core.settings.LiveCallEngine
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.LiveText
import dev.hermeskotlin.core.voice.qwen.QWEN_LIVE_ENGINE
import dev.hermeskotlin.core.voice.qwen.QwenAudio
import dev.hermeskotlin.core.voice.qwen.QwenLiveCall
import dev.hermeskotlin.core.voice.qwen.QwenLivePlatform
import dev.hermeskotlin.core.voice.qwen.QwenLiveServer
import dev.hermeskotlin.core.voice.qwen.QwenLiveServers
import dev.hermeskotlin.core.voice.qwen.QwenSocket
import dev.hermeskotlin.core.voice.qwen.decodeQwenHistory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlin.test.assertNull

/**
 * A Qwen-Audio live call (Settings › Voice › Live call engine) runs through the same VoiceController and LiveConversation
 * as GPT-Live: the gateway isn't asked for a GPT-Live session, the voice's ask_hermes call is a Hermes turn in the chat,
 * and the reply goes back as the call's output.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class Engines4QwenConversationTest {

    private val gateway = GatewayUrl.parse("https://hermes.fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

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

    private class QwenServer : QwenSocket {
        val server = Channel<String>(Channel.UNLIMITED)
        override val incoming: ReceiveChannel<String> = server
        val sent = MutableStateFlow<List<JsonObject>>(emptyList())

        override fun send(text: String): Boolean {
            sent.update { it + Json.parseToJsonElement(text).jsonObject }
            return true
        }

        override fun close() {
            server.close()
        }
    }

    private class QuietAudio : QwenAudio {
        override fun start(onFrame: (ByteArray) -> Unit) = Unit
        override fun play(pcm: ByteArray) = Unit
        override fun flush() = Unit
        override fun speaking() = false
        override fun micLevel() = 0f
        override fun close() = Unit
    }

    private class Platform(val qwen: QwenServer, val scope: CoroutineScope) : QwenLivePlatform {
        val opened = MutableStateFlow<String?>(null)
        override fun newCall(url: String, key: String?, voice: String?) =
            QwenLiveCall(url, key, voice, { u, _ -> opened.value = u; qwen }, QuietAudio(), scope, startTimeoutMs = 60_000)

        override suspend fun check(url: String, key: String?): String? = null
    }

    private object NoRecorder : VoiceRecorder {
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit) =
            Recording(ByteArray(0), "audio/wav", heardSpeech = false)

        override fun finish() = Unit
    }

    private object Silent : SpeechPlayer {
        override suspend fun play(audio: SpokenAudio) = Unit
    }

    /** Paths the app asked the gateway for. */
    private val asked = MutableStateFlow<List<String>>(emptyList())

    private fun http() = createHttpClient(
        MockEngine(MockEngineConfig().apply {
            addHandler { request ->
                asked.update { it + request.url.encodedPath }
                when (request.url.encodedPath) {
                    "/api/auth/ws-ticket" -> respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, json)
                    else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            }
        }),
        PersistentCookiesStorage(InMemoryKeyValueStore()),
    )

    @Test
    fun aQwenCallHandsRequestsToHermesAndSaysTheReply() = runTest {
        val store = InMemoryKeyValueStore()
        QwenLiveServers(store).save(QwenLiveServer("qwen.fixture.example:8787", "token-fixture", ""))
        val qwen = QwenServer()
        val platform = Platform(qwen, CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job])))
        Engines4QwenLiveSource.store = { store }
        Engines4QwenLiveSource.platform = { platform }
        try {
            val client = http()
            val socket = Socket()
            val connection = GatewayConnection(AuthApi(client, PersistentCookiesStorage(InMemoryKeyValueStore())), { _, _ -> socket }, backgroundScope)
            connection.start(gateway)
            connection.state.first { it is ConnectionState.Connected }
            val session = ChatSession(gateway, null, null, connection, SessionsApi(client), backgroundScope)
            session.start()
            // No GPT-Live calls on this device at all: Qwen's are its own.
            val voice = VoiceController(AudioApi(client), NoRecorder, Silent, backgroundScope, backgroundScope)
            voice.options = VoiceOptions(liveEngine = LiveCallEngine.Qwen)
            voice.startChat(session, gateway, "work")
            assertEquals("ws://qwen.fixture.example:8787/v1/qwen/realtime", platform.opened.first { it != null })
            qwen.server.send("""{"type":"session.created","session":{"model":"qwen-audio-3.1-realtime-plus"}}""")
            qwen.sent.first { frames -> frames.any { it.str("type") == "session.update" } }
            qwen.server.send("""{"type":"session.updated","session":{}}""")
            voice.chat.first { it.live && it.phase == VoicePhase.Listening }
            // The gateway was never asked for GPT-Live.
            assertTrue(asked.value.none { "voice-live" in it })

            qwen.server.send("""{"type":"input_audio_buffer.committed","item_id":"i1"}""")
            qwen.server.send("""{"type":"response.function_call_arguments.done","call_id":"c1","name":"ask_hermes","arguments":"{\"request\":\"weather\"}"}""")
            qwen.server.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"i1","transcript":"Check the weather"}""")
            val submit = socket.submits.first { it.isNotEmpty() }.single()["params"]!!.jsonObject
            assertEquals("Check the weather", submit.str("text"))
            assertEquals("voice-live", submit.str("surface"))

            socket.event("message.start")
            socket.event("message.complete", """{"text":"It's sunny.","status":"complete"}""")
            val output = qwen.sent.first { frames -> frames.any { it.item()?.str("type") == "function_call_output" } }
                .first { it.item()?.str("type") == "function_call_output" }.item()!!
            assertEquals("c1", output.str("call_id"))
            assertEquals("It's sunny.", Json.parseToJsonElement(output.str("output")!!).jsonObject.str("hermes"))
            assertTrue(qwen.sent.value.any { it.str("type") == "response.create" })

            voice.stopChat()
            voice.chat.first { it.phase == VoicePhase.Off }
        } finally {
            Engines4QwenLiveSource.reset()
        }
    }

    @Test
    fun withoutAServerTheCallStaysGptLive() = runTest {
        Engines4QwenLiveSource.store = { InMemoryKeyValueStore() }
        try {
            assertNull(engines4QwenLiveFor(VoiceOptions(liveEngine = LiveCallEngine.Qwen)))
            assertNull(engines4QwenLiveFor(VoiceOptions()))
        } finally {
            Engines4QwenLiveSource.reset()
        }
    }

    @Test
    fun theAnswerCarriesTheHistoryAndTheRedialKeepsTheGap() {
        val platform = Platform(QwenServer(), CoroutineScope(Job()))
        val qwen = Engines4QwenLive(QwenLiveServer("qwen.fixture.example:8787", "k", "v"), "ws://qwen.fixture.example:8787/v1/qwen/realtime", platform)
        val history = listOf(LiveHistoryMessage("user", listOf(LiveText("input_text", "Hi"))))
        val answer = qwen.answer(history)
        assertEquals(QWEN_LIVE_ENGINE, answer.engine)
        assertEquals(history, decodeQwenHistory(answer.sdp))
        assertTrue((qwen.status as ApiResult.Success).value.live)
        assertTrue(qwen.calls.create() is QwenLiveCall)
        assertEquals(LiveCallEngine.Qwen, voiceOptionsOf(AppSettings(engines4 = Engines4Settings(LiveCallEngine.Qwen))).liveEngine)
        assertEquals(LiveCallEngine.GptLive, voiceOptionsOf(AppSettings()).liveEngine)
    }

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.item() = this["item"] as? JsonObject
}
