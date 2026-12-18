package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.settings.DEFAULT_SPEECH_SERVER_MODEL
import dev.hermeskotlin.core.settings.DEFAULT_SPEECH_SERVER_VOICE
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.SpeechStream
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import dev.hermeskotlin.core.voice.speakableText
import dev.hermeskotlin.core.voice.speechChunks
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile

/*
 * Replies voiced by any server that speaks OpenAI's `POST /v1/audio/speech` (Kokoro-FastAPI, Speaches, LocalAI,
 * openedai-speech, or Magpie routing it): a third choice beside Hermes and Wyoming in Settings › Voice › Speech
 * engines. The behaviour follows redde's SpeechServer (streamed PCM at the reader's pace) and JarvisVoice's server
 * voice with the phone's own as its fallback; written anew for Luna (redde is FSL-1.1-MIT, JarvisVoice has no licence).
 */

/**
 * Where the speech server is and the key it takes. Kept only in the app's encrypted store, as the gateways' sign-ins
 * are ([SpeechServerCredentials]); never in AppSettings, a backup or a log, so [toString] hides both.
 */
class SpeechServerAccess(val address: String, val key: String) {
    /** `…/v1/audio/speech` for [address], whether or not it was typed with `/v1` or a scheme; null when blank. */
    val endpoint: String? get() = speechServerEndpoint(address)

    override fun toString(): String = "SpeechServerAccess(address=<hidden>, key=<hidden>)"

    override fun equals(other: Any?): Boolean = other is SpeechServerAccess && other.address == address && other.key == key

    override fun hashCode(): Int = address.hashCode() * 31 + key.hashCode()
}

/** The full speech URL for what was typed: `http://` added when no scheme is, `/v1/audio/speech` after the base. */
fun speechServerEndpoint(typed: String): String? {
    var base = typed.trim().trimEnd('/')
    if (base.isEmpty()) return null
    if ("://" !in base) base = "http://$base"
    if (base.endsWith("/audio/speech")) return base
    if (!base.endsWith("/v1")) base += "/v1"
    return "$base/audio/speech"
}

/**
 * The speech server's address and key in the app's [KeyValueStore], the encrypted one the gateways' credentials are
 * kept in (Android: AES-GCM with a Keystore key). Read once, then kept in memory.
 */
class SpeechServerCredentials(private val store: KeyValueStore) {
    private val lock = Mutex()
    @Volatile private var loaded = false
    @Volatile private var access: SpeechServerAccess? = null

    /** What's stored, or null when no address is. */
    suspend fun load(): SpeechServerAccess? {
        if (loaded) return access
        return lock.withLock {
            if (!loaded) {
                val address = store.get(ADDRESS_KEY).orEmpty()
                val key = store.get(KEY_KEY).orEmpty()
                access = if (address.isBlank()) null else SpeechServerAccess(address, key)
                loaded = true
            }
            access
        }
    }

    /** Keeps [address] and [key]; a blank address forgets both. */
    suspend fun save(address: String, key: String) = lock.withLock {
        val trimmed = address.trim()
        if (trimmed.isEmpty()) {
            store.remove(ADDRESS_KEY)
            store.remove(KEY_KEY)
            access = null
        } else {
            store.put(ADDRESS_KEY, trimmed)
            if (key.isBlank()) store.remove(KEY_KEY) else store.put(KEY_KEY, key.trim())
            access = SpeechServerAccess(trimmed, key.trim())
        }
        loaded = true
    }

    companion object {
        const val ADDRESS_KEY = "voice4.speech_server.address"
        const val KEY_KEY = "voice4.speech_server.key"
    }
}

/** The server answered with something other than speech, or not at all; the message names no address or key. */
class SpeechServerException(message: String) : Exception(message)

/**
 * Asks the speech server for [text] as 16-bit WAV and hands its PCM on as it streams in: [onStart] once with its rate
 * and channels, then [onAudio] piece by piece. A server that answers with another format (MP3, say) has its whole
 * answer given to [onOther] instead, when there is one; otherwise that's a failure.
 */
class SpeechServerSpeech(private val client: () -> HttpClient?) {
    suspend fun synthesize(
        access: SpeechServerAccess,
        text: String,
        model: String,
        voice: String,
        onStart: (Int, Int) -> Unit,
        onAudio: (ByteArray) -> Unit,
        onOther: ((ByteArray, String) -> Unit)? = null,
    ) {
        val http = client() ?: throw SpeechServerException("No client for the speech server.")
        val url = access.endpoint ?: throw SpeechServerException("No speech server address.")
        val body = buildJsonObject {
            put("model", model.ifBlank { DEFAULT_SPEECH_SERVER_MODEL })
            put("input", text)
            put("voice", voice.ifBlank { DEFAULT_SPEECH_SERVER_VOICE })
            put("response_format", "wav")
        }.toString()
        http.preparePost(url) {
            if (access.key.isNotBlank()) header(HttpHeaders.Authorization, "Bearer ${access.key}")
            header(HttpHeaders.Accept, "audio/wav, audio/*")
            contentType(ContentType.Application.Json)
            setBody(body)
            timeout {
                requestTimeoutMillis = REQUEST_MS
                socketTimeoutMillis = SOCKET_MS
                connectTimeoutMillis = CONNECT_MS
            }
        }.execute { response ->
            if (!response.status.isSuccess()) throw SpeechServerException("The speech server answered ${response.status.value}.")
            val type = response.headers[HttpHeaders.ContentType].orEmpty().substringBefore(';').trim().lowercase()
            val channel = response.bodyAsChannel()
            val reader = WavStreamReader(onStart, onAudio)
            val other = ArrayList<ByteArray>()
            var otherBytes = 0
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = channel.readAvailable(buffer, 0, buffer.size)
                if (n < 0) break
                if (n == 0) continue
                val piece = buffer.copyOf(n)
                if (reader.notWav) {
                    otherBytes += n
                    if (otherBytes > MAX_OTHER_BYTES) throw SpeechServerException("The speech server's answer is too large.")
                    other += piece
                } else {
                    reader.feed(piece)
                    // Not a WAV after all: what was read so far is the start of something else.
                    if (reader.notWav) reader.takeUnread().let { other += it; otherBytes += it.size }
                }
            }
            if (reader.notWav || !reader.started) {
                val all = ByteArray(otherBytes).also { var at = 0; for (p in other) { p.copyInto(it, at); at += p.size } }
                val sink = onOther ?: throw SpeechServerException("The speech server didn't answer with WAV audio.")
                if (all.isEmpty()) throw SpeechServerException("The speech server answered with no audio.")
                sink(all, type.ifBlank { "audio/mpeg" })
            }
        }
    }

    companion object {
        const val CONNECT_MS = 4_000L
        const val SOCKET_MS = 15_000L
        const val REQUEST_MS = 120_000L
        const val MAX_OTHER_BYTES = 32 * 1024 * 1024
    }
}

/**
 * Reads a WAV file as it streams in: its header (RIFF, `fmt `, anything else skipped) and then the `data` chunk's PCM,
 * whatever length the header claims (a streaming server writes 0 or 0xFFFFFFFF there). Only 16-bit PCM is taken.
 */
class WavStreamReader(private val onStart: (Int, Int) -> Unit, private val onAudio: (ByteArray) -> Unit) {
    private var head = ByteArray(0)
    private var inData = false
    private var odd: Byte? = null

    /** The bytes so far aren't a 16-bit PCM WAV. */
    var notWav = false
        private set

    /** The header was read and the PCM has begun. */
    var started = false
        private set

    fun feed(bytes: ByteArray) {
        if (notWav || bytes.isEmpty()) return
        if (inData) {
            pcm(bytes)
            return
        }
        head += bytes
        parseHead()
    }

    /** What was held while the header was read, for a caller that finds it isn't a WAV. */
    fun takeUnread(): ByteArray = head.also { head = ByteArray(0) }

    private fun parseHead() {
        if (head.size >= 4 && head.decodeToString(0, 4) != "RIFF") {
            notWav = true
            return
        }
        if (head.size < 12) return
        if (head.decodeToString(8, 12) != "WAVE") {
            notWav = true
            return
        }
        var at = 12
        var rate = 0
        var channels = 0
        while (at + 8 <= head.size) {
            val id = head.decodeToString(at, at + 4)
            val size = int(head, at + 4)
            val body = at + 8
            if (id == "data") {
                if (rate <= 0 || channels <= 0) {
                    notWav = true
                    return
                }
                inData = true
                started = true
                onStart(rate, channels)
                val rest = head.copyOfRange(body, head.size)
                head = ByteArray(0)
                if (rest.isNotEmpty()) pcm(rest)
                return
            }
            // A chunk's size can't be trusted past the data chunk, but before it it must be whole.
            if (size < 0 || size > MAX_HEADER_CHUNK) {
                notWav = true
                return
            }
            if (body + size > head.size) return
            if (id == "fmt ") {
                val format = short(head, body)
                channels = short(head, body + 2)
                rate = int(head, body + 4)
                val bits = short(head, body + 14)
                if (format != 1 && format != 0xFFFE || bits != 16) {
                    notWav = true
                    return
                }
            }
            at = body + size + size % 2
        }
        if (head.size > MAX_HEADER) notWav = true
    }

    /** PCM on its way, kept to whole 16-bit samples. */
    private fun pcm(bytes: ByteArray) {
        val all = odd?.let { byteArrayOf(it) + bytes } ?: bytes
        val whole = all.size - all.size % 2
        odd = if (whole < all.size) all[all.size - 1] else null
        if (whole > 0) onAudio(if (whole == all.size) all else all.copyOf(whole))
    }

    private companion object {
        const val MAX_HEADER = 64 * 1024
        const val MAX_HEADER_CHUNK = 32 * 1024

        fun int(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or (b[at + 1].toInt() and 0xFF shl 8) or
            (b[at + 2].toInt() and 0xFF shl 16) or (b[at + 3].toInt() and 0xFF shl 24)

        fun short(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or (b[at + 1].toInt() and 0xFF shl 8)
    }
}

/**
 * A reply voiced by the speech server while it's written, as [WyomingSpeechStream] does for Piper: each finished
 * sentence is asked for as soon as it's there, and their PCM goes out as one stream. A server that fails before any
 * sound sends [SpeechStreamEvent.Fallback], so the reply is read the other way (the phone's own voice); one that fails
 * later ends the speech there. A sentence the server answers in another format than WAV ends it too.
 */
internal class SpeechServerSpeechStream(
    private val server: SpeechServerSpeech,
    private val access: SpeechServerAccess,
    private val model: String,
    private val voice: String,
    private val onFailed: () -> Unit,
) : SpeechStream {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val out = Channel<SpeechStreamEvent>(Channel.UNLIMITED)
    private val sentences = Channel<String>(Channel.UNLIMITED)
    private val raw = StringBuilder()
    private var queued = 0

    override val events: Flow<SpeechStreamEvent> = out.receiveAsFlow()

    init {
        scope.launch {
            var started = false
            var format: Pair<Int, Int>? = null
            try {
                for (sentence in sentences) {
                    server.synthesize(
                        access, sentence, model, voice,
                        onStart = { rate, channels ->
                            val first = format
                            if (first == null) {
                                format = rate to channels
                                out.trySend(SpeechStreamEvent.Start(rate, channels))
                                started = true
                            } else if (first != rate to channels) {
                                throw SpeechServerException("The speech server changed its audio format mid-reply.")
                            }
                        },
                        onAudio = { out.trySend(SpeechStreamEvent.Audio(it)) },
                    )
                }
                out.trySend(SpeechStreamEvent.End)
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                onFailed()
                out.trySend(if (started) SpeechStreamEvent.End else SpeechStreamEvent.Fallback)
            } catch (_: Exception) {
                onFailed()
                out.trySend(if (started) SpeechStreamEvent.End else SpeechStreamEvent.Fallback)
            } finally {
                out.close()
            }
        }
    }

    override suspend fun append(text: String) {
        raw.append(text)
        queue(complete = false)
    }

    override suspend fun finish() {
        queue(complete = true)
        sentences.close()
    }

    override suspend fun close() {
        sentences.close()
        scope.cancel()
        out.close()
    }

    private fun queue(complete: Boolean) {
        val speakable = speakableText(raw.toString())
        if (speakable.length <= queued) return
        val rest = speakable.substring(queued)
        val end = if (complete) rest.length else speechServerSentenceEnd(rest)
        if (end <= 0) return
        for (piece in speechChunks(rest.substring(0, end), maxChars = PIECE_CHARS, firstChars = PIECE_CHARS)) sentences.trySend(piece)
        queued += end
    }

    private companion object {
        const val PIECE_CHARS = 400
    }
}

/** Where the last finished sentence in [text] ends (after its stop and the space after it); 0 for none yet. */
internal fun speechServerSentenceEnd(text: String, longest: Int = 400): Int {
    var end = 0
    for (i in 0 until text.length - 1) {
        if (text[i] in ".!?。！？" && text[i + 1].isWhitespace()) end = i + 2
    }
    if (end == 0 && text.length > longest) end = text.lastIndexOf(' ', longest).takeIf { it > 0 }?.plus(1) ?: 0
    return end
}
