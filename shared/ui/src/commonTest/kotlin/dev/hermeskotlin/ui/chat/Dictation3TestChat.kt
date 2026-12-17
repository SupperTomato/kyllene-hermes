package dev.hermeskotlin.ui.chat

import androidx.lifecycle.ViewModelStore
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.DraftStore
import dev.hermeskotlin.core.chat.LastChatStore
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import kotlinx.coroutines.flow.first
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.journey.JourneyApi
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.models.ModelsApi
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.pet.PetApi
import dev.hermeskotlin.core.profiles.*
import dev.hermeskotlin.core.rpc.RpcTransport
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.slash.SlashApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A chat view model for the dictation3 tests: a gateway that answers nothing in particular, a phone recognizer the test
 * drives ([recognizer]), a recorder the test hands recordings to ([recorder]) and no speaker. [close] after each test.
 */
internal class Dictation3TestChat(private val dispatcher: TestDispatcher) {
    val gateway = SavedGateway("https://hermes.example.ts.net")
    val recognizer = TestRecognizer()
    val recorder = TestRecorder()
    val scope = CoroutineScope(dispatcher)
    private val viewModels = ViewModelStore()

    /** Every frame the app sent on the gateway socket. */
    val sent = mutableListOf<String>()

    /** Paths the app asked the gateway's HTTP API for. */
    val requests = mutableListOf<String>()

    /** What `/api/audio/transcribe` answers; null: an error. */
    var transcript: String? = "words"

    /** The RPC methods the app called, in order. */
    fun methods(): List<String> = sent.mapNotNull { Json.parseToJsonElement(it).jsonObject["method"]?.jsonPrimitive?.content }

    /** Connects the last [viewModel]'s gateway, which then takes calls. */
    suspend fun connect() {
        connection.start(gateway.gatewayUrl)
        connection.state.first { it is ConnectionState.Connected }
    }

    fun close() {
        viewModels.clear()
        scope.cancel()
    }

    /** The phone's recognizer, driven by the test: words so far, then the end. */
    class TestRecognizer : DeviceDictation {
        private var onPartial: (String) -> Unit = {}
        private var result = CompletableDeferred<String>()

        /** The language the last listen was asked for. */
        var language: String? = null

        override fun available() = true

        override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
            this.language = language
            this.onPartial = onPartial
            result = CompletableDeferred()
            return result.await()
        }

        override fun finish() = Unit

        fun partial(words: String) = onPartial(words)

        fun done(words: String) = result.complete(words)
    }

    /** The microphone, driven by the test: a recording ends with what [give] hands it. */
    class TestRecorder : VoiceRecorder {
        private var result = CompletableDeferred<Recording>()
        var finished = 0

        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
            result = CompletableDeferred()
            onLevel(0.5f)
            return result.await()
        }

        override fun finish() {
            finished++
        }

        fun give(recording: Recording) = result.complete(recording)
    }

    private object NoPlayer : SpeechPlayer {
        override suspend fun play(audio: SpokenAudio) = Unit
    }

    /** A gateway socket that says it's ready and answers every call with an empty result. */
    private inner class ReadyGateway : RpcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED).apply {
            trySend("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""")
        }

        override val incoming: Flow<String> = inbound.receiveAsFlow()

        override suspend fun send(text: String) {
            sent += text
            val call = Json.parseToJsonElement(text).jsonObject
            val id = call["id"] ?: return
            val result = when (call["method"]?.jsonPrimitive?.content) {
                "session.resume", "session.create" -> """{"session_id":"rt1"}"""
                "file.attach" -> """{"attached":true,"ref_text":"@file:voice-memo.wav"}"""
                else -> "{}"
            }
            inbound.send("""{"jsonrpc":"2.0","id":$id,"result":$result}""")
        }

        override suspend fun close(code: Short, reason: String) {
            inbound.close()
        }
    }

    lateinit var connection: GatewayConnection
        private set

    fun viewModel(drafts: DraftStore = DraftStore(InMemoryKeyValueStore()), settings: (AppSettings) -> AppSettings = { it }): ChatViewModel {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val engine = MockEngineConfig()
        engine.dispatcher = dispatcher
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        engine.addHandler { request ->
            requests += request.url.encodedPath
            when (request.url.encodedPath) {
                "/api/auth/ws-ticket" -> respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, json)
                "/api/audio/transcribe" -> transcript?.let { respond("""{"transcript":"$it"}""", HttpStatusCode.OK, json) }
                    ?: respond("""{"detail":"no"}""", HttpStatusCode.InternalServerError, json)
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }
        val client = createHttpClient(MockEngine(engine), cookies)
        connection = GatewayConnection(AuthApi(client, cookies), { _, _ -> ReadyGateway() }, scope)
        val sessions = SessionsApi(client)
        val vm = ChatViewModel(
            connection, ChatHost(connection, sessions, scope), LastChatStore(InMemoryKeyValueStore()), drafts,
            ModelsApi(connection), MediaApi(client), SlashApi(connection), sessions, ProfilesApi(client),
            SettingsStore(InMemoryKeyValueStore(), scope).apply { update(settings) }, PetApi(connection), JourneyApi(client), AudioApi(client),
            recorder, NoPlayer, scope, BotsApi(connection), { null },
            object : VoiceKeepAlive {
                override fun hold(onEnd: () -> Unit, onLost: () -> Unit) = false
                override fun release() = Unit
            },
            recognizer,
            { _, _ -> null },
        )
        viewModels.put("chat", vm)
        return vm
    }
}
