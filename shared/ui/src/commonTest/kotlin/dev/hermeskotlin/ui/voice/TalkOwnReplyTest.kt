package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TalkReceipt
import dev.hermeskotlin.core.connection.*
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.RpcTransport
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Talk reads only its own reply (Settings › Voice; upstream PR #638), through the real chat and voice. */
class TalkOwnReplyTest {
    private val gateway = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** A legacy gateway's socket: creates the chat and takes prompts; the test plays the turns' events. */
    private class Socket : RpcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED).apply {
            trySend("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""")
        }
        val submits = MutableStateFlow<List<JsonObject>>(emptyList())
        override val incoming: Flow<String> = inbound.receiveAsFlow()

        override suspend fun send(text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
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

    private class Setup(val socket: Socket, val voice: VoiceController, val spoken: SharedLog, val mic: HeldMicrophone, val session: ChatSession)

    private suspend fun TestScope.talk(ownReply: Boolean, beforeTalk: suspend (Socket, ChatSession) -> Unit = { _, _ -> }): Setup {
        val spoken = SharedLog()
        val client = createHttpClient(
            MockEngine { request ->
                when (request.url.encodedPath) {
                    "/api/auth/ws-ticket" -> respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, json)
                    "/api/audio/transcribe" -> respond("""{"ok":true,"transcript":"Is the build green?"}""", HttpStatusCode.OK, json)
                    "/api/audio/speak" -> {
                        spoken.add(Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject["text"]!!.jsonPrimitive.content)
                        respond("""{"ok":true,"data_url":"data:audio/mpeg;base64,AAAA","mime_type":"audio/mpeg"}""", HttpStatusCode.OK, json)
                    }
                    else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            },
            PersistentCookiesStorage(InMemoryKeyValueStore()),
        )
        val socket = Socket()
        val connection = GatewayConnection(AuthApi(client, PersistentCookiesStorage(InMemoryKeyValueStore())), { _, _ -> socket }, backgroundScope)
        connection.start(gateway)
        connection.state.first { it is ConnectionState.Connected }
        val session = ChatSession(gateway, null, null, connection, SessionsApi(client), backgroundScope)
        session.start()
        beforeTalk(socket, session)
        val mic = HeldMicrophone()
        val voice = VoiceController(AudioApi(client), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk, talkOwnReply = ownReply)
        voice.startChat(session, gateway, null)
        // The press that started Talk records at once; Send sends it.
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.talk()
        return Setup(socket, voice, spoken, mic, session)
    }

    @Test
    fun itsOwnFinalIsReadOnceAndTalkIsReadyAgain() = runTest {
        val setup = talk(ownReply = true)
        setup.socket.submits.first { it.isNotEmpty() }
        setup.socket.event("message.start")
        setup.socket.event("message.complete", """{"text":"Yes, the build is green.","status":"complete"}""")
        setup.voice.chat.first { it.waitingToTalk }
        assertEquals(listOf("Yes, the build is green."), setup.spoken.all)
        assertNull(setup.voice.chat.value.error)
        setup.voice.stopChat()
    }

    @Test
    fun aRequestSentWhileAnotherTurnRanIsntMatchedSoNothingIsRead() = runTest {
        val setup = talk(ownReply = true) { socket, session ->
            // The chat is used from another device meanwhile: its turn is running when Talk sends.
            session.send("first")
            socket.submits.first { it.isNotEmpty() }
            socket.event("message.start")
            session.state.first { it.running }
        }
        setup.socket.submits.first { it.size == 2 }
        setup.socket.event("message.complete", """{"text":"The other device's answer.","status":"complete"}""")
        setup.socket.event("message.start")
        setup.socket.event("message.complete", """{"text":"Yours, perhaps.","status":"complete"}""")
        val ready = setup.voice.chat.first { it.waitingToTalk }
        assertTrue(setup.spoken.all.isEmpty(), "Nothing read: ${setup.spoken.all}")
        assertTrue(ready.error?.contains("matched") == true, "Says why: ${ready.error}")
        setup.voice.stopChat()
    }

    @Test
    fun offItReadsTheReplyAsBefore() = runTest {
        val setup = talk(ownReply = false)
        setup.socket.submits.first { it.isNotEmpty() }
        setup.socket.event("message.start")
        setup.socket.event("message.complete", """{"text":"Yes, the build is green.","status":"complete"}""")
        setup.voice.chat.first { it.waitingToTalk }
        assertEquals(listOf("Yes, the build is green."), setup.spoken.all)
        setup.voice.stopChat()
    }

    @Test
    fun onlyTalkWithTheSettingOnGetsAReceipt() {
        val talk = VoiceChatState(VoicePhase.Listening, inputMode = VoiceInputMode.Talk)
        assertTrue(TalkOwnReply.receiptFor(talk, VoiceOptions(talkOwnReply = true), null) != null)
        assertNull(TalkOwnReply.receiptFor(talk, VoiceOptions(), null))
        assertNull(TalkOwnReply.receiptFor(talk.copy(inputMode = VoiceInputMode.PushToTalk), VoiceOptions(talkOwnReply = true), null))
        assertNull(TalkOwnReply.receiptFor(talk.copy(live = true), VoiceOptions(talkOwnReply = true), null))
        assertNull(TalkOwnReply.receiptFor(talk, VoiceOptions(talkOwnReply = true), "cut in"))
    }

    @Test
    fun theSessionAuthoritysQueuedRequestIsWaitedForThoughTheChatShowsIdle() {
        val idle = ChatState()
        val receipt = TalkReceipt()
        assertTrue(TalkOwnReply.settled(idle, null))
        assertTrue(TalkOwnReply.settled(idle, receipt))
        assertFalse(TalkOwnReply.settled(idle.copy(running = true), receipt))
    }

    @Test
    fun theSettingIsOffByDefaultAndPhoneOnly() {
        assertFalse(AppSettings().talkOwnReplyOnly)
        assertFalse(AppSettings().talkHeadsetOutOfView)
        assertFalse(voiceOptionsOf(AppSettings()).talkOwnReply)
        assertTrue(voiceOptionsOf(AppSettings(talkOwnReplyOnly = true)).talkOwnReply)
        assertFalse(voiceOptionsOf(AppSettings(talkOwnReplyOnly = true), phone = false).talkOwnReply)
    }
}
