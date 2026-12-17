package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.voice.LiveTranscription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** A Wyoming server answered with an `error` event, or something it can't have meant. */
class WyomingException(message: String) : Exception(message)

/**
 * Speech-to-text and text-to-speech against self-hosted Wyoming servers: Whisper (wyoming-faster-whisper) writes down
 * 16-bit PCM, Piper voices text. A transcription is `transcribe` → `audio-start` → `audio-chunk`… → `audio-stop`,
 * answered by `transcript`; a server that streams its words sends them first, as `transcript-partial` (the whole text
 * so far) or `transcript-start` / `transcript-chunk` (the next words). A synthesis is `synthesize`, answered by
 * `audio-start`, `audio-chunk`s and `audio-stop`.
 */
class WyomingSpeech(private val connector: WyomingConnector) {

    /** What [pcm] says, the whole of it sent at once; [language] is a Whisper code (`en`), null for the server's own. */
    suspend fun transcribe(address: WyomingAddress, pcm: SpeechPcm, language: String?): String = withTimeout(TRANSCRIBE_MS) {
        val connection = connector.connect(address, CONNECT_MS)
        try {
            connection.send(WyomingEvent("transcribe", transcribeData(language)))
            val format = format(pcm.sampleRate, pcm.channels)
            connection.send(WyomingEvent("audio-start", format))
            val chunk = pcm.sampleRate * 2 * pcm.channels / CHUNKS_PER_SECOND
            var at = 0
            while (at < pcm.bytes.size) {
                val end = minOf(pcm.bytes.size, at + chunk)
                connection.send(WyomingEvent("audio-chunk", format, pcm.bytes.copyOfRange(at, end)))
                at = end
            }
            connection.send(WyomingEvent("audio-stop"))
            readTranscript(connection, onPartial = {}, onEnd = {})
        } finally {
            connection.close()
        }
    }

    /**
     * A transcription written down while it's spoken: [LiveTranscription.send] passes 16-bit mono PCM at [sampleRate]
     * on as it comes, [onPartial] gets the words so far where the server streams them, and [onEnd] fires if it hears the
     * speaker finish. [onFailed] hears once that the connection broke, before [LiveTranscription.finish] answers null.
     * Throws when the server can't be reached.
     */
    suspend fun live(
        address: WyomingAddress,
        sampleRate: Int,
        language: String?,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit,
        onFailed: () -> Unit,
    ): LiveTranscription {
        val connection = connector.connect(address, CONNECT_MS)
        try {
            connection.send(WyomingEvent("transcribe", transcribeData(language)))
            connection.send(WyomingEvent("audio-start", format(sampleRate, 1)))
        } catch (e: Throwable) {
            connection.close()
            throw e
        }
        return WyomingLiveTranscription(connection, format(sampleRate, 1), onPartial, onEnd, onFailed)
    }

    /**
     * Voices [text], in the Piper voice named [voice] (null: the server's own). [onStart] gets the audio's rate and
     * channels before the first sound, then [onAudio] each piece of 16-bit PCM as it comes. Throws when the server
     * can't be reached or fails.
     */
    suspend fun synthesize(
        address: WyomingAddress,
        text: String,
        voice: String?,
        onStart: (sampleRate: Int, channels: Int) -> Unit,
        onAudio: (ByteArray) -> Unit,
    ) = withTimeout(SYNTHESIZE_MS) {
        val connection = connector.connect(address, CONNECT_MS)
        try {
            connection.send(
                WyomingEvent(
                    "synthesize",
                    buildJsonObject {
                        put("text", text)
                        if (!voice.isNullOrBlank()) putJsonObject("voice") { put("name", voice.trim()) }
                    },
                ),
            )
            var rate = 0
            var channels = 1
            var started = false
            while (true) {
                val event = connection.receive()
                when (event.type) {
                    "audio-start" -> {
                        rate = event.int("rate") ?: rate
                        channels = event.int("channels") ?: channels
                        checkWidth(event)
                    }
                    "audio-chunk" -> {
                        checkWidth(event)
                        val payload = event.payload ?: continue
                        if (!started) {
                            started = true
                            onStart(event.int("rate") ?: rate.takeIf { it > 0 } ?: PIPER_RATE, event.int("channels") ?: channels)
                        }
                        onAudio(payload)
                    }
                    "audio-stop" -> return@withTimeout
                    "error" -> throw WyomingException(event.text("text") ?: "The speech server failed.")
                }
            }
        } finally {
            connection.close()
        }
    }

    private fun checkWidth(event: WyomingEvent) {
        val width = event.int("width") ?: return
        if (width != 2) throw WyomingException("The speech server sent $width-byte samples; only 16-bit audio plays.")
    }

    companion object {
        const val CONNECT_MS = 4_000L
        const val TRANSCRIBE_MS = 90_000L
        const val SYNTHESIZE_MS = 60_000L
        /** How long [LiveTranscription.finish] waits for the words once the audio has all gone. */
        const val FINISH_MS = 30_000L
        /** Audio goes in fifth-of-a-second chunks, as Home Assistant sends it. */
        private const val CHUNKS_PER_SECOND = 5
        private const val PIPER_RATE = 22_050

        internal fun format(sampleRate: Int, channels: Int): JsonObject = buildJsonObject {
            put("rate", sampleRate)
            put("width", 2)
            put("channels", channels)
        }

        private fun transcribeData(language: String?): JsonObject = buildJsonObject {
            if (!language.isNullOrBlank() && language != "auto") put("language", language)
        }

        /**
         * Reads the server's answer to a transcription: the `transcript`, after any streamed words (handed to
         * [onPartial] whole each time they grow). A server that ends its streamed words and then closes without a
         * `transcript` has said them all. `endpoint` / `voice-stopped` (the speaker is done) fire [onEnd].
         */
        internal suspend fun readTranscript(connection: WyomingConnection, onPartial: (String) -> Unit, onEnd: () -> Unit): String {
            val streamed = StringBuilder()
            var stopped = false
            while (true) {
                val event = try {
                    connection.receive()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (stopped) return streamed.toString().trim()
                    throw e
                }
                when (event.type) {
                    "transcript" -> return event.text("text")?.trim().orEmpty()
                    "transcript-partial" -> event.text("text")?.trim()?.takeIf { it.isNotEmpty() }?.let(onPartial)
                    "transcript-start" -> streamed.clear()
                    "transcript-chunk" -> {
                        streamed.append(event.text("text").orEmpty())
                        streamed.toString().trim().takeIf { it.isNotEmpty() }?.let(onPartial)
                    }
                    "transcript-stop" -> stopped = true
                    "endpoint", "voice-stopped" -> onEnd()
                    "error" -> throw WyomingException(event.text("text") ?: "The speech server failed.")
                }
            }
        }
    }
}

/** [WyomingSpeech.live]'s transcription: audio goes up as it's heard, the answer is read on a coroutine of its own. */
private class WyomingLiveTranscription(
    private val connection: WyomingConnection,
    private val format: JsonObject,
    onPartial: (String) -> Unit,
    onEnd: () -> Unit,
    private val onFailed: () -> Unit,
) : LiveTranscription {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val words = CompletableDeferred<String?>()
    private var closed = false

    init {
        scope.launch {
            val text = try {
                WyomingSpeech.readTranscript(connection, onPartial, onEnd)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!closed) onFailed()
                null
            }
            words.complete(text)
        }
    }

    override suspend fun send(pcm: ByteArray) {
        if (words.isCompleted || closed) return
        try {
            connection.send(WyomingEvent("audio-chunk", format, pcm))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (words.complete(null)) onFailed()
        }
    }

    override suspend fun finish(): String? {
        if (!words.isCompleted) {
            try {
                connection.send(WyomingEvent("audio-stop"))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (words.complete(null)) onFailed()
            }
        }
        val text = withTimeoutOrNull(WyomingSpeech.FINISH_MS) { words.await() }
        if (text == null && words.complete(null)) onFailed()
        close()
        return text
    }

    override suspend fun close() {
        closed = true
        connection.close()
        scope.cancel()
    }
}
