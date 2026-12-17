package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.RpcTransport
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.LiveAnswer
import dev.hermeskotlin.core.voice.LiveCall
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A live call that survives a network drop: [LiveConversation] with a [LiveRedial]. */
class LiveRedialTest {

    private val gateway = GatewayUrl.parse("https://hermes.example.ts.net")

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

    /** A call whose link the test drops ([drop]), unlike one closed here. */
    private class RedialCall(val name: String) : LiveCall {
        private val incoming = Channel<String>(Channel.UNLIMITED)
        override val events: ReceiveChannel<String> = incoming
        val sent = MutableStateFlow<List<JsonObject>>(emptyList())
        var closed = false
        var lost = false
        var up = true
        var mutedNow = false
        var connects = 0

        override suspend fun connect(answer: suspend (offerSdp: String) -> String) {
            connects++
            answer("v=0 $name\r\n")
        }

        override fun send(event: String): Boolean {
            sent.update { it + Json.parseToJsonElement(event).jsonObject }
            return true
        }

        override fun speaking() = false
        override fun micLevel() = 0f
        override fun linked() = up
        override fun dropped() = lost
        override fun setMuted(muted: Boolean) {
            mutedNow = muted
        }

        override fun close() {
            closed = true
            incoming.close()
        }

        fun receive(event: String) {
            incoming.trySend(event)
        }

        /** The link failed: its events end, not closed here. */
        fun drop() {
            lost = true
            incoming.close()
        }

        fun said(type: String) = sent.value.filter { it["type"]?.jsonPrimitive?.contentOrNull == type }
    }

    private class FakeGap(private val heard: String?) : LiveCallGap {
        var begun = 0
        var paused = 0
        var cancelled = 0
        override fun begin(scope: CoroutineScope) {
            begun++
        }

        override suspend fun pause() {
            paused++
        }

        override suspend fun words(): String? = heard

        override fun cancel() {
            cancelled++
        }
    }

    private suspend fun TestScope.session(): ChatSession {
        val client = createHttpClient(
            MockEngine(MockEngineConfig().apply {
                addHandler { request ->
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    if (request.url.encodedPath == "/api/auth/ws-ticket") respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, json)
                    else respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            }),
            PersistentCookiesStorage(InMemoryKeyValueStore()),
        )
        val connection = GatewayConnection(AuthApi(client, PersistentCookiesStorage(InMemoryKeyValueStore())), { _, _ -> Socket() }, backgroundScope)
        connection.start(gateway)
        connection.state.first { it is ConnectionState.Connected }
        return ChatSession(gateway, null, null, connection, SessionsApi(client), backgroundScope)
    }

    private val started = """{"type":"session.started","session":{"id":"live"}}"""

    private suspend fun until(check: () -> Boolean) {
        repeat(2_000) {
            if (check()) return
            delay(10)
        }
        error("Timed out")
    }

    @Test
    fun aDroppedCallGoesOnAsANewSessionWithTheCallSoFarAndHearsWhatWasSaidMeanwhile() = runTest {
        val session = session()
        val state = MutableStateFlow(VoiceChatState(VoicePhase.Connecting, live = true))
        val first = RedialCall("first")
        val second = RedialCall("second")
        val histories = mutableListOf<List<LiveHistoryMessage>>()
        val replaced = mutableListOf<LiveAnswer?>()
        val newCalls = mutableListOf<LiveCall>()
        val gap = FakeGap("and then left at the lights")
        val redial = LiveRedial(
            newCall = { second },
            answer = { offer, history ->
                histories += history
                LiveAnswer("v=0 answer to $offer", releaseId = "r2")
            },
            onNewCall = { newCalls += it },
            onReplaced = { replaced += it },
            gap = gap,
            delayMs = { 0 },
        )
        val conversation = LiveConversation(first, session, state, redial = redial)
        val run = backgroundScope.async { conversation.run { first.connect { conversation.answered(LiveAnswer("v=0 first", releaseId = "r1")) } } }
        first.receive(started)
        first.receive("""{"type":"session.input_transcript.delta","delta":"Turn right at the bridge","start_ms":0,"end_ms":900}""")
        first.receive("""{"type":"session.output_transcript.delta","delta":"Okay, right at the bridge.","start_ms":1000,"end_ms":1900}""")
        state.first { it.caption == "Okay, right at the bridge." }

        first.drop()
        until { replaced.isNotEmpty() }
        // A new session for the same call: given the call so far, on a new call, the dropped session let go of.
        assertEquals(1, second.connects)
        assertEquals(listOf<LiveCall>(second), newCalls)
        assertEquals(listOf("r1"), replaced.map { it?.releaseId })
        val history = histories.single().flatMap { message -> message.content.map { message.role to it.text } }
        assertEquals(listOf("user" to "Turn right at the bridge", "assistant" to "Okay, right at the bridge."), history)
        assertEquals(1, gap.begun)
        assertEquals(1, gap.paused)
        assertEquals("r2", conversation.answer?.releaseId)
        assertTrue(first.closed)

        // Once it's up it hears it's back, with the words said while it was down.
        second.receive(started)
        val note = second.sent.first { sent -> sent.any { it["type"]?.jsonPrimitive?.contentOrNull == "session.commentary.append" } }
            .single { it["type"]?.jsonPrimitive?.contentOrNull == "session.commentary.append" }["content"]!!.jsonPrimitive.content
        assertTrue("new session for the same call" in note, note)
        assertTrue("and then left at the lights" in note, note)
        assertTrue(first.said("session.commentary.append").isEmpty())
        // Its events are read: the call goes on.
        second.receive("""{"type":"session.output_transcript.delta","delta":"Then left.","start_ms":0,"end_ms":500}""")
        state.first { it.caption?.endsWith("Then left.") == true }
        assertNull(state.value.error)
        assertFalse(run.isCompleted)
        run.cancel()
    }

    @Test
    fun aRefusedNewSessionEndsTheCallAsADropDidBefore() = runTest {
        val session = session()
        val state = MutableStateFlow(VoiceChatState(VoicePhase.Connecting, live = true))
        val first = RedialCall("first")
        val second = RedialCall("second")
        var tries = 0
        val gap = FakeGap(null)
        val redial = LiveRedial(
            newCall = { second },
            answer = { _, _ ->
                tries++
                throw LiveRedialRefused("No OpenAI key")
            },
            gap = gap,
            delayMs = { 0 },
        )
        val conversation = LiveConversation(first, session, state, redial = redial)
        val run = backgroundScope.async { conversation.run { first.connect { conversation.answered(LiveAnswer("v=0 first")) } } }
        first.receive(started)
        first.drop()
        assertNotNull(run.await())
        // Not tried again: the gateway said no.
        assertEquals(1, tries)
        assertTrue(second.closed)
        assertTrue(gap.cancelled > 0)
    }

    @Test
    fun aFailedTryIsTriedAgainUpToTheLimit() = runTest {
        val session = session()
        val state = MutableStateFlow(VoiceChatState(VoicePhase.Connecting, live = true))
        val first = RedialCall("first")
        val made = mutableListOf<RedialCall>()
        var tries = 0
        val waits = mutableListOf<Int>()
        val redial = LiveRedial(
            newCall = { RedialCall("next").also(made::add) },
            answer = { _, _ ->
                tries++
                error("No network yet")
            },
            delayMs = { waits += it; 0 },
        )
        val conversation = LiveConversation(first, session, state, redial = redial)
        val run = backgroundScope.async { conversation.run { first.connect { conversation.answered(LiveAnswer("v=0 first")) } } }
        first.receive(started)
        first.drop()
        assertNotNull(run.await())
        assertEquals(1 + LIVE_REDIAL_RETRIES, tries)
        assertEquals((0..LIVE_REDIAL_RETRIES).toList(), waits)
        assertTrue(made.all { it.closed })
    }

    @Test
    fun aSessionAnsweredOnAFailedTryIsLetGoAndTheDroppedOneStaysTheCalls() = runTest {
        val session = session()
        val state = MutableStateFlow(VoiceChatState(VoicePhase.Connecting, live = true))
        val first = RedialCall("first")
        val released = mutableListOf<String?>()
        var tries = 0
        val failing = object : LiveCall by RedialCall("next") {
            override suspend fun connect(answer: suspend (offerSdp: String) -> String) {
                answer("v=0 next\r\n")
                error("The answer couldn't be applied.")
            }
        }
        val redial = LiveRedial(
            newCall = { failing },
            answer = { _, _ -> LiveAnswer("v=0 answer", releaseId = "r${++tries + 1}") },
            onReplaced = { released += it?.releaseId },
            retries = 1,
            delayMs = { 0 },
        )
        val conversation = LiveConversation(first, session, state, redial = redial)
        val run = backgroundScope.async { conversation.run { first.connect { conversation.answered(LiveAnswer("v=0 first", releaseId = "r1")) } } }
        first.receive(started)
        first.drop()
        assertNotNull(run.await())
        // Both answered tries are let go; the dropped session is the call's, for the hang-up to let go.
        assertEquals(listOf<String?>("r2", "r3"), released)
        assertEquals("r1", conversation.answer?.releaseId)
    }

    @Test
    fun aCallClosedHereOrBeforeItStartedIsNotDialledAgain() = runTest {
        val session = session()
        val state = MutableStateFlow(VoiceChatState(VoicePhase.Connecting, live = true))
        // Closed here (earphones taken out): not lost.
        val first = RedialCall("first")
        var dialled = 0
        val redial = LiveRedial(newCall = { dialled++; null }, answer = { _, _ -> error("unused") }, delayMs = { 0 })
        val conversation = LiveConversation(first, session, state, redial = redial)
        val run = backgroundScope.async { conversation.run { first.connect { conversation.answered(LiveAnswer("v=0 first")) } } }
        first.receive(started)
        state.first { it.phase == VoicePhase.Listening }
        first.close()
        assertNotNull(run.await())
        // Lost before the session ever started: a call that never got going ends as it did.
        val other = RedialCall("other")
        val again = LiveConversation(other, session, MutableStateFlow(VoiceChatState()), redial = redial)
        val second = backgroundScope.async { again.run { other.connect { again.answered(LiveAnswer("v=0 other")) } } }
        other.drop()
        assertNotNull(second.await())
        assertEquals(0, dialled)
    }

    @Test
    fun aLinkDownPastTheGraceIsTakenAsADrop() = runTest {
        val session = session()
        val state = MutableStateFlow(VoiceChatState(VoicePhase.Connecting, live = true))
        val first = RedialCall("first")
        val second = RedialCall("second")
        val redial = LiveRedial(newCall = { second }, answer = { _, _ -> LiveAnswer("v=0 two") }, graceMs = 6_000, delayMs = { 0 })
        val conversation = LiveConversation(first, session, state, now = { testScheduler.currentTime }, redial = redial)
        val run = backgroundScope.async { conversation.run { first.connect { conversation.answered(LiveAnswer("v=0 first")) } } }
        first.receive(started)
        state.first { it.phase == VoicePhase.Listening }
        first.up = false
        testScheduler.advanceTimeBy(3_000)
        testScheduler.runCurrent()
        // A stall it may recover from isn't a drop yet.
        assertEquals(0, second.connects)
        testScheduler.advanceTimeBy(3_500)
        testScheduler.runCurrent()
        assertTrue(first.closed)
        assertEquals(1, second.connects)
        run.cancel()
    }

    @Test
    fun theRecapKeepsTheCallsTurnsInOrder() {
        val turns = liveRecapTurns(
            listOf(
                LiveFragment(LiveFragment.Speaker.User, "Turn ", 0, 1),
                LiveFragment(LiveFragment.Speaker.User, "right", 1, 2),
                LiveFragment(LiveFragment.Speaker.Assistant, " Okay. ", 2, 3),
                LiveFragment(LiveFragment.Speaker.User, "  ", 3, 4),
            ),
        )
        assertEquals(listOf(LiveFragment.Speaker.User to "Turn right", LiveFragment.Speaker.Assistant to "Okay."), turns)
    }

    @Test
    fun theRejoinNoteQuotesTheGapWordsSafely() {
        val bare = liveRejoinNote(null)
        assertTrue("wasn't heard" in bare, bare)
        val quoted = liveRejoinNote("say \"hi\" [now]")
        assertTrue("'hi' (now)" in quoted, quoted)
        assertEquals(2, quoted.count { it == '[' })
    }

    @Test
    fun aRequestOfTheDroppedSessionGoesOutAsTheCallsOwn() {
        val event = """{"type":"session.commentary.append","event_id":"say_1","delegation_id":"d1","content":"Done."}"""
        assertEquals(event, withoutStaleDelegation(event, emptySet()))
        assertEquals(event, withoutStaleDelegation(event, setOf("d2")))
        val stripped = Json.parseToJsonElement(withoutStaleDelegation(event, setOf("d1"))).jsonObject
        assertEquals(JsonNull, stripped["delegation_id"])
        assertEquals(JsonPrimitive("Done."), stripped["content"])
    }

    @Test
    fun onlyNetworkFailuresAreTriedAgain() {
        assertTrue(liveRedialRetries(ApiResult.Unavailable("offline")))
        assertTrue(liveRedialRetries(ApiResult.Failed(504, "gateway timeout")))
        assertFalse(liveRedialRetries(ApiResult.Failed(503, "no credential")))
        assertFalse(liveRedialRetries(ApiResult.Failed(429, "quota")))
        assertFalse(liveRedialRetries(ApiResult.SessionExpired))
        assertEquals(listOf(0L, 2_000L, 4_000L, 8_000L), (0..3).map(::liveRedialDelayMs))
    }

    @Test
    fun theGapIsRecordedUntilTheNewCallIsAnsweredThenWrittenDown() = runTest {
        val finished = CompletableDeferred<Unit>()
        val recorder = object : VoiceRecorder {
            var activity: VoiceActivity? = null
            override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
                this.activity = activity
                finished.await()
                return Recording(byteArrayOf(1, 2), "audio/wav", heardSpeech = true)
            }

            override fun finish() {
                finished.complete(Unit)
            }
        }
        val transcribed = mutableListOf<Recording>()
        val gap = RecorderLiveCallGap(recorder, transcribe = { transcribed += it; " and then? " })
        gap.begin(this)
        testScheduler.runCurrent()
        // No pause ends it: only the new call taking the microphone does.
        assertEquals(0L, recorder.activity!!.idleMs)
        gap.pause()
        assertTrue(transcribed.isEmpty())
        assertEquals("and then?", gap.words())
        assertEquals(1, transcribed.size)
        // Once.
        assertNull(gap.words())
    }
}
