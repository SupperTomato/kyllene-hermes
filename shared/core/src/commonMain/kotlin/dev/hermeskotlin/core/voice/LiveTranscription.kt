package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.rpc.ticketProtocols
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The rate of what [VoiceRecorder.recordLive] hands over as it hears it. */
const val LIVE_SAMPLE_RATE = 16_000

/**
 * What a live transcript is for: the gateway gates the composer's dictation by `stt.streaming` and the voice chat's
 * turns by `voice.streaming_stt` (`?purpose=conversation`).
 */
enum class LiveTranscriptPurpose { Dictation, Conversation }

/**
 * What's said, written down while it's still being said (`/api/audio/transcribe-stream`, Desktop's live dictation):
 * the audio goes up as it's heard, so the words show as they come and are ready moments after the speaker stops,
 * rather than once the whole recording has gone up and been transcribed.
 */
interface LiveTranscription {
    /** More of what's heard: 16-bit little-endian mono PCM at the rate it was opened with. */
    suspend fun send(pcm: ByteArray)

    /**
     * That's all of it: the whole transcript, blank when no words were in it, or null when the gateway couldn't write
     * it down (no live speech-to-text, only display words, a provider error, a dropped socket), so the recording goes
     * up whole as before.
     */
    suspend fun finish(): String?

    /** Stops at once: nothing is written down. */
    suspend fun close()
}

/** Opens [LiveTranscription]s; null when this gateway can't (an older one, no socket, or no live words at all). */
fun interface LiveTranscriptions {
    /**
     * One for PCM at [sampleRate]. [onPartial] gets the words so far, all of them, each time they change. [onEnd] fires
     * once if the gateway hears the speaker finish before [LiveTranscription.finish] is called (a gateway that can't
     * never does): the listen can stop there, and [LiveTranscription.finish] has the words.
     */
    suspend fun open(
        url: GatewayUrl,
        profile: String?,
        sampleRate: Int,
        purpose: LiveTranscriptPurpose,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit,
    ): LiveTranscription?
}

/**
 * [LiveTranscriptions] over the gateway's socket, which takes a fresh single-use ticket in its subprotocol list as
 * `/api/audio/speak-stream` does, and `?profile=`, so the profile's own speech-to-text writes it down.
 *
 * A gateway whose provider has no live wire says so straight away. Then, as Desktop does, its re-transcribing preview
 * (`?mode=preview`) still shows the words as they're said, while the recording goes up whole for the text itself. What
 * a gateway couldn't do is remembered for a while ([RECHECK]), so the next listen doesn't ask again first.
 */
class GatewayLiveTranscriptions(
    private val client: HttpClient,
    private val auth: AuthApi,
    private val clock: TimeSource = TimeSource.Monotonic,
) : LiveTranscriptions {
    /** Where the live wire was refused, by gateway, profile and purpose, and since when. */
    private val noWire = mutableMapOf<String, TimeMark>()

    override suspend fun open(
        url: GatewayUrl,
        profile: String?,
        sampleRate: Int,
        purpose: LiveTranscriptPurpose,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit,
    ): LiveTranscription? {
        val key = "$url\n${profile.orEmpty()}\n$purpose"
        suspend fun preview() = socket(url, profile, purpose, preview = true, onPartial = onPartial, onEnd = {})
            ?.also { it.begin(sampleRate, endpoint = false) }
            ?.let { PreviewTranscription(it, sampleRate) }
        val refused = noWire[key]?.takeIf { it.elapsedNow() < RECHECK }
        if (refused != null) return preview()
        val live = socket(url, profile, purpose, preview = false, onPartial = onPartial, onEnd = onEnd) ?: return null
        live.begin(sampleRate, endpoint = true)
        return FallbackTranscription(live, sampleRate, refused = { noWire[key] = clock.markNow() }, fallback = ::preview)
    }

    private suspend fun socket(
        url: GatewayUrl,
        profile: String?,
        purpose: LiveTranscriptPurpose,
        preview: Boolean,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit,
    ): KtorLiveTranscription? {
        val ticket = (auth.mintWsTicket(url) as? ApiResult.Success)?.value?.ticket ?: return null
        val query = buildList {
            profile?.let { add("profile=" + it.encodeURLParameter()) }
            if (purpose == LiveTranscriptPurpose.Conversation) add("purpose=conversation")
            if (preview) add("mode=preview")
        }.joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
        val session = try {
            client.webSocketSession(url.siblingSocketUrl("api/audio/transcribe-stream") + query) {
                header(HttpHeaders.SecWebSocketProtocol, ticketProtocols(ticket))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return KtorLiveTranscription(session.incoming, session.outgoing, session, onPartial, onEnd) { session.close() }
    }

    private companion object {
        /** How long a gateway's "no live wire" holds before it's asked again: its config may have changed. */
        val RECHECK = 10.minutes
    }
}

/**
 * The live wire, until the gateway says it has none ([KtorLiveTranscription.failedEarly]): then what was heard so far
 * goes to the preview [fallback] opens instead, for words on the screen, and [finish] leaves the text to the
 * recording. Fed from one coroutine at a time.
 */
internal class FallbackTranscription(
    private val live: KtorLiveTranscription,
    sampleRate: Int,
    /** The gateway said it has no live wire: remembered, so the next listen goes to the preview at once. */
    private val refused: () -> Unit,
    private val fallback: suspend () -> LiveTranscription?,
) : LiveTranscription {
    /** Kept until the live wire has shown it works, for a preview to start from the first word. */
    private var heard: MutableList<ByteArray>? = mutableListOf()
    private var heardBytes = 0
    private val keepBytes = sampleRate * 2 * PREVIEW_MAX_S
    private var preview: LiveTranscription? = null
    private var switched = false

    override suspend fun send(pcm: ByteArray) {
        if (!switched && live.failedEarly) {
            switched = true
            refused()
            preview = fallback()
            heard?.forEach { preview?.send(it) }
            heard = null
        }
        if (switched) {
            preview?.send(pcm)
            return
        }
        live.send(pcm)
        if (live.answered) heard = null
        heard?.let { kept ->
            if (heardBytes + pcm.size <= keepBytes) {
                kept += pcm
                heardBytes += pcm.size
            }
        }
    }

    override suspend fun finish(): String? {
        if (!switched) return live.finish().also { if (live.failedEarly) refused() }
        preview?.close()
        return null
    }

    override suspend fun close() {
        live.close()
        preview?.close()
    }

    companion object {
        /** speech/transcription/preview.py PREVIEW_MAX_AUDIO_S: past it the preview stops refreshing its words. */
        const val PREVIEW_MAX_S = 30
    }
}

/** Display-only words from the gateway's preview: the text is always the recording's, so [finish] is null. */
internal class PreviewTranscription(private val socket: KtorLiveTranscription, sampleRate: Int) : LiveTranscription {
    private var sentBytes = 0
    private val capBytes = sampleRate * 2 * FallbackTranscription.PREVIEW_MAX_S

    override suspend fun send(pcm: ByteArray) {
        // The preview stops refreshing past its cap; nothing more is worth sending it.
        if (sentBytes + pcm.size > capBytes) return
        sentBytes += pcm.size
        socket.send(pcm)
    }

    override suspend fun finish(): String? {
        socket.close()
        return null
    }

    override suspend fun close() = socket.close()
}

/**
 * [LiveTranscription] over a socket's frames, read in [scope]. A gateway without live speech-to-text answers with an
 * error straight away; from then on nothing more is sent, and [finish] says so. One that has heard the speaker finish
 * says so ([onEnd]) and reads no more audio, so none is sent.
 */
internal class KtorLiveTranscription(
    private val incoming: ReceiveChannel<Frame>,
    private val outgoing: SendChannel<Frame>,
    scope: CoroutineScope,
    private val onPartial: (String) -> Unit,
    private val onEnd: () -> Unit = {},
    private val closeSocket: suspend () -> Unit,
) : LiveTranscription {
    /** The transcript once the gateway has it; null when it couldn't, or the socket went first. */
    private val result = CompletableDeferred<String?>()

    /** Done once no more audio goes up: the gateway heard the speaker finish, or the caller is done. */
    private val audioOver = CompletableDeferred<Unit>()

    /** The gateway said something back: a partial, the end, or the words. */
    @kotlin.concurrent.Volatile var answered = false
        private set

    /** The gateway refused the live wire before it had said anything else, as one with none does at once. */
    @kotlin.concurrent.Volatile var failedEarly = false
        private set

    init {
        scope.launch {
            try {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue
                    when (val heard = parseTranscriptFrame(frame.readText())) {
                        is TranscriptFrame.Partial -> {
                            answered = true
                            onPartial(heard.text)
                        }
                        TranscriptFrame.End -> {
                            answered = true
                            if (audioOver.complete(Unit)) onEnd()
                        }
                        is TranscriptFrame.Final -> {
                            answered = true
                            result.complete(heard.transcript)
                            break
                        }
                        is TranscriptFrame.Failed -> {
                            if (!answered) failedEarly = true
                            break
                        }
                        null -> Unit
                    }
                }
            } catch (_: Exception) {
                // A dropped socket has nothing more to say; OkHttp says so with a CancellationException.
            } finally {
                result.complete(null)
            }
        }
    }

    /**
     * The audio's rate, which the gateway needs before any of it, and, with [endpoint], the ask to hear when the
     * speaker has finished (a gateway that can't ignores it).
     */
    internal suspend fun begin(sampleRate: Int, endpoint: Boolean = true) = sendQuietly(
        Frame.Text(
            buildJsonObject {
                put("sample_rate", sampleRate)
                if (endpoint) put("endpoint", true)
            }.toString(),
        ),
    )

    override suspend fun send(pcm: ByteArray) {
        if (!result.isCompleted && !audioOver.isCompleted) sendQuietly(Frame.Binary(true, pcm))
    }

    override suspend fun finish(): String? {
        audioOver.complete(Unit)
        if (!result.isCompleted) sendQuietly(Frame.Text(buildJsonObject { put("eos", true) }.toString()))
        return try {
            withTimeoutOrNull(FINAL_MS) { result.await() }
        } finally {
            close()
        }
    }

    override suspend fun close() {
        audioOver.complete(Unit)
        try {
            closeSocket()
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
        }
    }

    /** A socket already gone has nothing to say back; [result] ends on its own. */
    private suspend fun sendQuietly(frame: Frame) {
        try {
            outgoing.send(frame)
        } catch (_: Exception) {
            // Only the caller's own cancellation goes on up.
            currentCoroutineContext().ensureActive()
        }
    }

    private companion object {
        /** The words come moments after the end; past this, the recording goes up whole instead. */
        const val FINAL_MS = 5_000L
    }
}

/** The gateway's text frames while it writes down what's said. */
internal sealed interface TranscriptFrame {
    /** All the words so far. */
    data class Partial(val text: String) : TranscriptFrame

    /** The speaker has finished: the gateway reads no more audio, and the transcript follows. */
    data object End : TranscriptFrame

    data class Final(val transcript: String) : TranscriptFrame

    data class Failed(val message: String) : TranscriptFrame
}

/** `partial`, `endpoint`, `final` and `error`; anything else is ignored. */
internal fun parseTranscriptFrame(text: String): TranscriptFrame? {
    val json = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
    fun string(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull
    return when (string("type")) {
        "partial" -> TranscriptFrame.Partial(string("text").orEmpty())
        "endpoint" -> TranscriptFrame.End
        "final" -> TranscriptFrame.Final(string("transcript").orEmpty())
        "error" -> TranscriptFrame.Failed(string("message").orEmpty())
        else -> null
    }
}

/**
 * What a listen hears, on its way to a [LiveTranscription]. Until [start] it keeps only the last [preRollBytes], what
 * led up to the first word; from then on all of it goes to [out], those first. Fed from one thread at a time (the
 * recorder's), read from another.
 */
class HeardAudio(private val preRollBytes: Int) {
    private val held = ArrayDeque<ByteArray>()
    private var heldBytes = 0
    @kotlin.concurrent.Volatile private var started = false

    /** What's to be sent, in order; closed once the listen is over. */
    val out = Channel<ByteArray>(Channel.UNLIMITED)

    fun add(pcm: ByteArray) {
        if (started) {
            out.trySend(pcm)
            return
        }
        held.addLast(pcm)
        heldBytes += pcm.size
        // Only as much as the pre-roll needs: the oldest goes once the rest is enough without it.
        while (held.size > 1 && heldBytes - held.first().size >= preRollBytes) heldBytes -= held.removeFirst().size
    }

    /** Speech was heard: what led up to it goes first, and everything after it follows. */
    fun start() {
        if (started) return
        // On the recorder's thread, as [add] is (from its onSpeech), so nothing comes between.
        held.forEach { out.trySend(it) }
        held.clear()
        heldBytes = 0
        started = true
    }

    /** The listen is over. */
    fun end() {
        out.close()
    }
}
