package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.voice.LiveAudioOutput
import dev.hermeskotlin.core.voice.LiveCall
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A text WebSocket to a Qwen server. [incoming] ends when the socket closes, for any reason. */
interface QwenSocket {
    val incoming: ReceiveChannel<String>

    /** False when the socket is closed. */
    fun send(text: String): Boolean

    fun close()
}

/** Opens [QwenSocket]s; [key] goes as `Authorization: Bearer`, and never in the address. */
fun interface QwenSockets {
    suspend fun open(url: String, key: String?): QwenSocket
}

/**
 * The device's side of a Qwen call's sound: the microphone as 16 kHz 16-bit mono chunks with the device's echo
 * cancelling (the voice comes out of the speaker), and the voice's 24 kHz PCM played as it comes.
 */
interface QwenAudio {
    /** Opens the microphone; [onFrame] gets each chunk on the audio's own thread. Throws when it can't. */
    fun start(onFrame: (ByteArray) -> Unit)

    fun play(pcm: ByteArray)

    /** Drops what's queued to play: the person cut in. */
    fun flush()

    /** The voice is making sound now; polled. */
    fun speaking(): Boolean

    /** The microphone's level, 0..1; polled. */
    fun micLevel(): Float

    val audioOutput: LiveAudioOutput? get() = null

    /** Android's call controls route this call: leave the routing alone. */
    fun useSystemAudioRouting() = Unit

    /** Earphones taken out end the call: told once. */
    fun onOutputLost(lost: () -> Unit) = Unit

    fun close()
}

/** Qwen calls on this device ([qwenLivePlatform]). */
interface QwenLivePlatform {
    /** A new call to [url] with [key] (null: none), in [voice] (null: the server's default), not connected yet. */
    fun newCall(url: String, key: String?, voice: String?): LiveCall

    /**
     * Opens a session with the server and closes it again: null when it set one up, else why not, in a sentence.
     * Nothing is recorded or played.
     */
    suspend fun check(url: String, key: String?): String?
}

/** This device's sockets and sound for Qwen calls; null where it can't make them. */
expect fun qwenLivePlatform(): QwenLivePlatform?

/** The engine name a Qwen call's summary and record carry. */
const val QWEN_LIVE_ENGINE = "qwen-audio"

/** What a Qwen call gives [LiveCall.connect]'s answer in place of an SDP offer: it has none. */
const val QWEN_LIVE_OFFER = "qwen-audio"

private val historyJson = Json { ignoreUnknownKeys = true }
private val historyList = ListSerializer(LiveHistoryMessage.serializer())

/**
 * A Qwen call's "answer": the history the call opens with. [LiveCall.connect]'s answer carries it, so a Qwen call
 * dials, redials and comes back from standby through the same steps as a GPT-Live one.
 */
fun encodeQwenHistory(history: List<LiveHistoryMessage>): String = historyJson.encodeToString(historyList, history)

fun decodeQwenHistory(text: String): List<LiveHistoryMessage> =
    runCatching { historyJson.decodeFromString(historyList, text) }.getOrDefault(emptyList())
