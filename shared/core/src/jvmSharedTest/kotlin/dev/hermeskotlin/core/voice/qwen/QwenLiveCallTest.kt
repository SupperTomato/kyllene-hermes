package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.voice.LiveEvent
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.LiveText
import dev.hermeskotlin.core.voice.parseLiveEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class QwenLiveCallTest {
    private class FakeSocket : QwenSocket {
        val server = Channel<String>(Channel.UNLIMITED)
        override val incoming: ReceiveChannel<String> = server
        val sent: MutableList<String> = Collections.synchronizedList(ArrayList())
        var closed = false

        override fun send(text: String): Boolean {
            if (closed) return false
            sent += text
            return true
        }

        override fun close() {
            closed = true
            server.close()
        }

        fun types() = sent.map { Json.parseToJsonElement(it).jsonObject["type"]!!.jsonPrimitive.content }
    }

    private class FakeAudio : QwenAudio {
        var frames: ((ByteArray) -> Unit)? = null
        val played = ArrayList<ByteArray>()
        var flushes = 0
        var closed = false
        var startFails = false

        override fun start(onFrame: (ByteArray) -> Unit) {
            if (startFails) error("The microphone isn't available.")
            frames = onFrame
        }

        override fun play(pcm: ByteArray) {
            played += pcm
        }

        override fun flush() {
            flushes++
        }

        override fun speaking() = played.isNotEmpty()
        override fun micLevel() = 0.4f
        override fun close() {
            closed = true
        }
    }

    private class Sockets(val socket: FakeSocket) : QwenSockets {
        var url: String? = null
        var key: String? = null
        var fails: Exception? = null

        override suspend fun open(url: String, key: String?): QwenSocket {
            fails?.let { throw it }
            this.url = url
            this.key = key
            return socket
        }
    }

    private fun TestScope.callScope() = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job]))

    private val history = listOf(LiveHistoryMessage("user", listOf(LiveText("input_text", "Hi"))))

    @Test
    fun aCallOpensWithItsHistoryAndStreamsTheMicrophoneOnceUp() = runTest {
        val socket = FakeSocket()
        val sockets = Sockets(socket)
        val audio = FakeAudio()
        val call = QwenLiveCall("ws://qwen.fixture.example:8787/v1/qwen/realtime", "token-fixture", null, sockets, audio, callScope())
        var offered: String? = null
        val connecting = launch { call.connect { offer -> offered = offer; encodeQwenHistory(history) } }
        runCurrent()
        assertEquals(QWEN_LIVE_OFFER, offered)
        assertEquals("token-fixture", sockets.key)
        socket.server.send("""{"type":"session.created","session":{"model":"qwen-audio-3.1-realtime-plus"}}""")
        runCurrent()
        assertEquals(listOf("session.update"), socket.types())
        socket.server.send("""{"type":"session.updated","session":{}}""")
        runCurrent()
        connecting.join()
        assertEquals(listOf("session.update", "conversation.item.create"), socket.types())
        assertEquals(LiveEvent.Started, parseLiveEvent(call.events.receive()))
        audio.frames!!(byteArrayOf(1, 2, 3, 4))
        assertEquals("input_audio_buffer.append", socket.types().last())
        // Muted, nothing goes up.
        call.setMuted(true)
        audio.frames!!(byteArrayOf(5, 6))
        assertEquals(3, socket.sent.size)
        assertEquals(0f, call.micLevel())
        call.setMuted(false)
        assertEquals(0.4f, call.micLevel())
        call.close()
        assertTrue(socket.closed)
        assertTrue(audio.closed)
        assertFalse(call.dropped())
    }

    @Test
    fun theVoicePlaysAndCuttingInDropsWhatsQueued() = runTest {
        val (call, socket, audio) = upCall()
        socket.server.send("""{"type":"response.created","response":{"id":"r1"}}""")
        socket.server.send("""{"type":"response.audio.delta","response_id":"r1","delta":"AAEC"}""")
        runCurrent()
        assertEquals(1, audio.played.size)
        assertTrue(call.speaking())
        socket.server.send("""{"type":"input_audio_buffer.speech_started","item_id":"i2","audio_start_ms":10}""")
        socket.server.send("""{"type":"response.audio.delta","response_id":"r1","delta":"AAEC"}""")
        runCurrent()
        assertEquals(1, audio.flushes)
        assertEquals(1, audio.played.size)
        call.close()
    }

    @Test
    fun aHandoffWaitingForWordsGoesAfterTheHold() = runTest {
        val (call, socket, _) = upCall()
        socket.server.send("""{"type":"input_audio_buffer.committed","item_id":"i1"}""")
        socket.server.send("""{"type":"response.function_call_arguments.done","call_id":"c1","name":"ask_hermes","arguments":"{\"request\":\"my agenda\"}"}""")
        runCurrent()
        assertTrue(call.events.tryReceive().isFailure)
        advanceTimeBy(QwenLiveBridge.HOLD_MS + 1)
        runCurrent()
        val events = generateSequence { call.events.tryReceive().getOrNull() }.map(::parseLiveEvent).toList()
        assertEquals(LiveEvent.Delegation("c1"), events.last())
        // Hermes's answer goes back as the call's output.
        assertTrue(call.send(dev.hermeskotlin.core.voice.LiveCommands.commentary("s1", "c1", "Two meetings.")))
        assertEquals(listOf("conversation.item.create", "response.create"), socket.types().takeLast(2))
        call.close()
    }

    @Test
    fun theServerClosingIsADropToDialAgain() = runTest {
        val (call, socket, _) = upCall()
        socket.server.close()
        runCurrent()
        assertTrue(call.events.receiveCatching().let { it.isClosed || parseLiveEvent(it.getOrThrow()) == LiveEvent.Started })
        assertTrue(call.dropped())
        call.close()
    }

    @Test
    fun aRefusedSetupSaysWhy() = runTest {
        val socket = FakeSocket()
        val call = QwenLiveCall("ws://qwen.fixture.example/v1/qwen/realtime", null, "nobody", Sockets(socket), FakeAudio(), callScope())
        val failure = launch {
            val error = assertFailsWith<IllegalStateException> { call.connect { encodeQwenHistory(emptyList()) } }
            assertEquals("Unknown voice: nobody", error.message)
        }
        runCurrent()
        socket.server.send("""{"type":"session.created","session":{}}""")
        socket.server.send("""{"type":"error","error":{"type":"server_error","message":"Unknown voice: nobody"}}""")
        runCurrent()
        failure.join()
        assertTrue(socket.closed)
    }

    @Test
    fun aServerThatNeverAnswersTimesOutAndOneThatCantBeReachedSaysSo() = runTest {
        val silent = QwenLiveCall("ws://qwen.fixture.example/v1/qwen/realtime", null, null, Sockets(FakeSocket()), FakeAudio(), callScope(), startTimeoutMs = 5_000)
        val timedOut = launch {
            assertEquals(QwenLiveCall.SETUP_TIMEOUT, assertFailsWith<IllegalStateException> { silent.connect { "[]" } }.message)
        }
        advanceTimeBy(5_001)
        runCurrent()
        timedOut.join()

        val sockets = Sockets(FakeSocket()).apply { fails = java.io.IOException("Failed to connect: Connection refused") }
        val unreachable = QwenLiveCall("ws://qwen.fixture.example/v1/qwen/realtime", null, null, sockets, FakeAudio(), callScope())
        val error = assertFailsWith<IllegalStateException> { unreachable.connect { "[]" } }
        assertTrue("isn’t running" in error.message!!)
    }

    @Test
    fun aMicrophoneThatWontOpenEndsTheCall() = runTest {
        val socket = FakeSocket()
        val audio = FakeAudio().apply { startFails = true }
        val call = QwenLiveCall("ws://qwen.fixture.example/v1/qwen/realtime", null, null, Sockets(socket), audio, callScope())
        val connecting = launch {
            assertEquals("The microphone isn't available.", assertFailsWith<IllegalStateException> { call.connect { "[]" } }.message)
        }
        runCurrent()
        socket.server.send("""{"type":"session.created","session":{}}""")
        socket.server.send("""{"type":"session.updated","session":{}}""")
        runCurrent()
        connecting.join()
        assertTrue(socket.closed)
        assertTrue(audio.closed)
    }

    @Test
    fun checkingAServerOpensASessionAndClosesIt() = runTest {
        val ok = FakeSocket().apply { server.trySend("""{"type":"session.created","session":{}}""") }
        assertEquals(null, checkQwenServer(Sockets(ok), "ws://qwen.fixture.example/v1/qwen/realtime", "k"))
        assertTrue(ok.closed)
        val refused = FakeSocket().apply { server.trySend("""{"type":"error","error":{"type":"server_error","message":"Bad key"}}""") }
        assertEquals("Bad key", checkQwenServer(Sockets(refused), "ws://qwen.fixture.example/v1/qwen/realtime", "k"))
        val unreachable = Sockets(FakeSocket()).apply { fails = java.io.IOException("HTTP 401 Unauthorized") }
        assertTrue("key" in checkQwenServer(unreachable, "ws://qwen.fixture.example/v1/qwen/realtime", "k")!!)
    }

    private data class Up(val call: QwenLiveCall, val socket: FakeSocket, val audio: FakeAudio)

    private suspend fun TestScope.upCall(): Up {
        val socket = FakeSocket()
        val audio = FakeAudio()
        val call = QwenLiveCall("ws://qwen.fixture.example/v1/qwen/realtime", null, null, Sockets(socket), audio, callScope())
        val connecting = launch { call.connect { "[]" } }
        runCurrent()
        socket.server.send("""{"type":"session.created","session":{}}""")
        socket.server.send("""{"type":"session.updated","session":{}}""")
        runCurrent()
        connecting.join()
        assertEquals(LiveEvent.Started, parseLiveEvent(call.events.receive()))
        return Up(call, socket, audio)
    }
}
