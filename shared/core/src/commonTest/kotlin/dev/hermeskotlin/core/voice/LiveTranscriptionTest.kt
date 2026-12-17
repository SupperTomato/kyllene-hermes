package dev.hermeskotlin.core.voice

import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveTranscriptionTest {

    @Test
    fun theGatewaysFramesAreRead() {
        assertEquals(TranscriptFrame.Partial("book a"), parseTranscriptFrame("""{"type":"partial","text":"book a"}"""))
        assertEquals(TranscriptFrame.End, parseTranscriptFrame("""{"type":"endpoint"}"""))
        assertEquals(TranscriptFrame.Final("Book a table."), parseTranscriptFrame("""{"type":"final","transcript":"Book a table.","provider":"openai"}"""))
        assertEquals(TranscriptFrame.Failed("no live STT for the configured provider"), parseTranscriptFrame("""{"type":"error","message":"no live STT for the configured provider"}"""))
        assertNull(parseTranscriptFrame("""{"type":"later"}"""))
        assertNull(parseTranscriptFrame("not json"))
    }

    @Test
    fun theAudioGoesUpAsItsHeardAndTheWordsComeBackOnceItEnds() = runTest {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        val outgoing = Channel<Frame>(Channel.UNLIMITED)
        val partials = mutableListOf<String>()
        var socketClosed = false
        val stream = KtorLiveTranscription(incoming, outgoing, backgroundScope, { partials += it }) { socketClosed = true }

        stream.begin(16_000)
        stream.send(byteArrayOf(1, 2))
        incoming.send(Frame.Text("""{"type":"partial","text":"book a"}"""))
        stream.send(byteArrayOf(3, 4))
        incoming.send(Frame.Text("""{"type":"partial","text":"book a table"}"""))
        incoming.send(Frame.Text("""{"type":"final","transcript":"Book a table.","provider":"openai"}"""))

        assertEquals("Book a table.", stream.finish())
        assertEquals(listOf("book a", "book a table"), partials)
        // The rate first, asking to hear when the speaker has finished, then the audio as it came, then the end.
        assertEquals("""{"sample_rate":16000,"endpoint":true}""", (outgoing.receive() as Frame.Text).readText())
        assertContentEquals(byteArrayOf(1, 2), (outgoing.receive() as Frame.Binary).readBytes())
        assertContentEquals(byteArrayOf(3, 4), (outgoing.receive() as Frame.Binary).readBytes())
        assertEquals("""{"eos":true}""", (outgoing.receive() as Frame.Text).readText())
        assertTrue(socketClosed)
    }

    /** A gateway without live speech-to-text says so at once: nothing more goes up, and the recording goes up whole. */
    @Test
    fun aGatewayThatCantWriteItDownSaysSoAtOnce() = runTest {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        val outgoing = Channel<Frame>(Channel.UNLIMITED)
        val stream = KtorLiveTranscription(incoming, outgoing, backgroundScope, {}) {}
        incoming.send(Frame.Text("""{"type":"error","message":"no live STT for the configured provider"}"""))
        incoming.close()

        stream.begin(16_000, endpoint = false)
        // Runs the reader too: advanceUntilIdle leaves backgroundScope alone.
        testScheduler.runCurrent()
        stream.send(byteArrayOf(1, 2))

        assertTrue(stream.failedEarly)
        assertNull(stream.finish())
        assertEquals("""{"sample_rate":16000}""", (outgoing.receive() as Frame.Text).readText())
        // No audio after the error, and no end either: the gateway has gone.
        assertTrue(outgoing.tryReceive().isFailure)
    }

    @Test
    fun aSocketThatGoesBeforeTheWordsSendsTheRecordingUpWhole() = runTest {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        val stream = KtorLiveTranscription(incoming, Channel(Channel.UNLIMITED), backgroundScope, {}) {}
        incoming.send(Frame.Text("""{"type":"partial","text":"book"}"""))
        // OkHttp fails a socket the gateway closed with a cancellation of its own; it isn't the caller's.
        incoming.cancel(CancellationException("WebSocket session closed with code NORMAL."))

        assertNull(stream.finish())
        // It had answered: a dropped socket isn't a gateway with no live words.
        assertFalse(stream.failedEarly)
    }

    @Test
    fun theWordsWaitedForAreGivenUpOnInTime() = runTest {
        val stream = KtorLiveTranscription(Channel(), Channel(Channel.UNLIMITED), backgroundScope, {}) {}

        // Nothing ever comes back: the recording goes up whole instead.
        assertNull(stream.finish())
    }

    /** The gateway hears the speaker finish: the listen is told once, no more audio goes up, and the words follow. */
    @Test
    fun theGatewayCanSayTheSpeakerHasFinished() = runTest {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        val outgoing = Channel<Frame>(Channel.UNLIMITED)
        var ends = 0
        // Read in the test's own scope, so the end is read before what's sent after it.
        val stream = KtorLiveTranscription(incoming, outgoing, this, {}, { ends++ }) {}

        stream.begin(16_000)
        stream.send(byteArrayOf(1, 2))
        incoming.send(Frame.Text("""{"type":"endpoint"}"""))
        incoming.send(Frame.Text("""{"type":"endpoint"}"""))
        testScheduler.runCurrent()
        stream.send(byteArrayOf(3, 4))
        incoming.send(Frame.Text("""{"type":"final","transcript":"Book it."}"""))

        assertEquals("Book it.", stream.finish())
        assertEquals(1, ends)
        outgoing.receive()
        assertContentEquals(byteArrayOf(1, 2), (outgoing.receive() as Frame.Binary).readBytes())
        // Nothing after the end: the eos follows.
        assertEquals("""{"eos":true}""", (outgoing.receive() as Frame.Text).readText())
    }

    /**
     * No live wire: what was heard so far goes to the preview instead, which shows the words while the recording
     * gives the text; and the refusal is remembered.
     */
    @Test
    fun aRefusedLiveWireFallsBackToThePreviewFromTheFirstWord() = runTest {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        val live = KtorLiveTranscription(incoming, Channel(Channel.UNLIMITED), backgroundScope, {}) {}
        val preview = RecordingTranscription()
        var refused = 0
        val stream = FallbackTranscription(live, 16_000, refused = { refused++ }, fallback = { preview })

        stream.send(byteArrayOf(1))
        incoming.send(Frame.Text("""{"type":"error","message":"no live STT for the configured provider"}"""))
        // Runs the reader too: advanceUntilIdle leaves backgroundScope alone.
        testScheduler.runCurrent()
        stream.send(byteArrayOf(2))
        stream.send(byteArrayOf(3))

        assertNull(stream.finish())
        assertEquals(listOf<Byte>(1, 2, 3), preview.sent)
        assertTrue(preview.closed)
        assertEquals(1, refused)
    }

    /** A live wire that works keeps nothing back for a preview that won't be needed. */
    @Test
    fun aWorkingLiveWireHasTheWords() = runTest {
        val incoming = Channel<Frame>(Channel.UNLIMITED)
        val live = KtorLiveTranscription(incoming, Channel(Channel.UNLIMITED), backgroundScope, {}) {}
        var opened = 0
        val stream = FallbackTranscription(live, 16_000, refused = {}, fallback = { opened++; RecordingTranscription() })

        incoming.send(Frame.Text("""{"type":"partial","text":"hi"}"""))
        // Runs the reader too: advanceUntilIdle leaves backgroundScope alone.
        testScheduler.runCurrent()
        stream.send(byteArrayOf(1))
        incoming.send(Frame.Text("""{"type":"final","transcript":"Hi."}"""))

        assertEquals("Hi.", stream.finish())
        assertEquals(0, opened)
    }

    @Test
    fun thePreviewOnlyShowsWordsAndStopsAtItsCap() = runTest {
        val outgoing = Channel<Frame>(Channel.UNLIMITED)
        val socket = KtorLiveTranscription(Channel(), outgoing, backgroundScope, {}) {}
        val preview = PreviewTranscription(socket, sampleRate = 8)

        // 30 s at 8 Hz, 2 bytes a sample: 480 bytes, then nothing more.
        preview.send(ByteArray(400))
        preview.send(ByteArray(80))
        preview.send(ByteArray(2))

        assertNull(preview.finish())
        assertEquals(2, generateSequence { outgoing.tryReceive().getOrNull() }.count())
    }

    @Test
    fun onlyTheMomentBeforeTheFirstWordIsKept() {
        val heard = HeardAudio(preRollBytes = 4)
        heard.add(byteArrayOf(1, 1))
        heard.add(byteArrayOf(2, 2))
        heard.add(byteArrayOf(3, 3))
        heard.add(byteArrayOf(4, 4))

        // Speech: the last 4 bytes before it go first, then everything after it.
        heard.start()
        heard.add(byteArrayOf(5, 5))
        heard.end()

        val sent = generateSequence { heard.out.tryReceive().getOrNull() }.toList()
        assertEquals(listOf(listOf<Byte>(3, 3), listOf<Byte>(4, 4), listOf<Byte>(5, 5)), sent.map { it.toList() })
        assertTrue(heard.out.isClosedForReceive)
    }

    @Test
    fun aListenNobodySpeaksInSendsNothing() {
        val heard = HeardAudio(preRollBytes = 4)
        heard.add(byteArrayOf(1, 1))
        heard.end()

        assertNull(heard.out.tryReceive().getOrNull())
    }

    private class RecordingTranscription : LiveTranscription {
        val sent = mutableListOf<Byte>()
        var closed = false
        override suspend fun send(pcm: ByteArray) {
            sent += pcm.toList()
        }

        override suspend fun finish(): String? = null

        override suspend fun close() {
            closed = true
        }
    }
}
