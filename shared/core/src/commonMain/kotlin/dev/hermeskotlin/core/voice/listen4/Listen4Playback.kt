package dev.hermeskotlin.core.voice.listen4

import dev.hermeskotlin.core.voice.engines.SpeechPcm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/*
 * listen4, [171]: what other apps play, written down on this phone. Android's playback capture (MediaProjection,
 * asked for every time, a notification up while it runs) hands the audio over; the speech model downloaded in
 * Settings › Voice writes it down a stretch at a time; the transcript stays on the phone until the user puts it in a
 * chat and sends it. Only apps that allow capture can be heard (most music and video apps for media; never calls).
 */

/** Where a capture stands. */
sealed interface Listen4CaptureState {
    data object Idle : Listen4CaptureState

    /** Android's consent is on screen. */
    data object Asking : Listen4CaptureState

    /** Capturing since [sinceMs] (epoch ms); [heardSound] once anything louder than silence came through. */
    data class Capturing(val sinceMs: Long, val heardSound: Boolean = false) : Listen4CaptureState

    /** Stopped; the last stretches are being written down. */
    data object Finishing : Listen4CaptureState

    /** Stopped and written down: the transcript waits for the user. */
    data object Done : Listen4CaptureState

    data class Failed(val problem: Listen4CaptureProblem, val detail: String? = null) : Listen4CaptureState
}

/** Why a capture couldn't start or go on. */
enum class Listen4CaptureProblem {
    /** Android's consent was refused. */
    Refused,

    /** No speech model is downloaded to write it down with. */
    NoModel,

    /** Playback capture couldn't be opened (no permission, Android 9 or older). */
    Capture,

    /** The speech model failed on it. */
    Transcription,
}

/** A capture and what has been written down so far. */
data class Listen4Capture(
    val state: Listen4CaptureState = Listen4CaptureState.Idle,
    val transcript: String = "",
    /** What a media app said it was playing when the capture started, where it could be read (title, artist, app). */
    val nowPlaying: String? = null,
    /** Stretches still waiting to be written down. */
    val pending: Int = 0,
)

/** The phone's playback capture, as Settings drives it. */
interface Listen4PlaybackCapture {
    /** Android 10+ with a speech-model engine in this build. */
    fun supported(): Boolean

    val capture: StateFlow<Listen4Capture>

    /** Asks Android's consent, then captures until [stop] (or [Listen4Chunker.MAX_CAPTURE_MS]). */
    fun start()

    fun stop()

    /** Forgets the transcript. */
    fun clear()

    /** Puts the transcript in a new chat's composer, unsent; false when there's nothing to put there. */
    fun toNewChat(): Boolean
}

/** A stretch of captured audio, 16 kHz mono; [sound] when any of it was louder than silence. */
class Listen4Chunk(val samples: ShortArray, val sound: Boolean) {
    val pcm: SpeechPcm get() = SpeechPcm(ByteArray(samples.size * 2).also { out ->
        for (i in samples.indices) {
            val s = samples[i].toInt()
            out[2 * i] = s.toByte()
            out[2 * i + 1] = (s shr 8).toByte()
        }
    }, SAMPLE_RATE, 1)

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}

/**
 * Cuts captured audio into stretches a speech model takes (Whisper: at most 30 s): at a quiet moment once at least
 * [minMs] has gathered, or at [maxMs] whatever is playing, so sentences are cut as rarely as can be.
 */
class Listen4Chunker(
    private val minMs: Long = 8_000,
    private val maxMs: Long = 25_000,
    private val quietMs: Long = 500,
    private val quietLevel: Float = 0.01f,
    private val soundLevel: Float = 0.02f,
) {
    private val rate = Listen4Chunk.SAMPLE_RATE
    private var buffer = ShortArray(rate * 30)
    private var size = 0
    private var quietFor = 0
    private var sound = false
    private val frame = rate / 50
    private var frameSum = 0.0
    private var frameCount = 0

    /** Adds [count] samples; the stretches that ended in them. */
    fun add(pcm: ShortArray, count: Int = pcm.size): List<Listen4Chunk> {
        val out = ArrayList<Listen4Chunk>(1)
        for (i in 0 until count) {
            if (size == buffer.size) buffer = buffer.copyOf(buffer.size * 2)
            val s = pcm[i]
            buffer[size++] = s
            val v = s / 32_768.0
            frameSum += v * v
            if (++frameCount == frame) {
                val level = sqrt(frameSum / frameCount).toFloat()
                if (level >= soundLevel) sound = true
                quietFor = if (level < quietLevel) quietFor + frameCount else 0
                frameSum = 0.0
                frameCount = 0
                val ms = size * 1000L / rate
                if (ms >= maxMs || (ms >= minMs && quietFor * 1000L / rate >= quietMs)) out += cut()
            }
        }
        return out
    }

    /** What's gathered, as a last stretch; null when there's nothing. */
    fun flush(): Listen4Chunk? = if (size == 0) null else cut()

    private fun cut(): Listen4Chunk {
        val chunk = Listen4Chunk(buffer.copyOf(size), sound)
        size = 0
        quietFor = 0
        sound = false
        frameSum = 0.0
        frameCount = 0
        return chunk
    }

    companion object {
        /** A capture stops by itself after an hour. */
        const val MAX_CAPTURE_MS = 60L * 60 * 1000
    }
}

/**
 * Writes captured stretches down one at a time, in order, with [transcribe] (the phone's speech model), skipping the
 * silent ones (Whisper makes words up from silence). [capture] follows the transcript and what's left to do.
 */
class Listen4TranscribeQueue(
    private val scope: CoroutineScope,
    private val capture: MutableStateFlow<Listen4Capture>,
    private val transcribe: suspend (SpeechPcm) -> String,
    private val onFailed: (String?) -> Unit = {},
) {
    private val queue = Channel<Listen4Chunk>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (chunk in queue) {
                try {
                    val words = transcribe(chunk.pcm).trim()
                    if (words.isNotEmpty()) capture.update { it.copy(transcript = listen4Append(it.transcript, words)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onFailed(e.message)
                } finally {
                    capture.update { it.copy(pending = (it.pending - 1).coerceAtLeast(0)) }
                }
            }
        }
    }

    /** Queues [chunk] when it holds any sound. */
    fun add(chunk: Listen4Chunk) {
        if (!chunk.sound) return
        capture.update { it.copy(pending = it.pending + 1) }
        queue.trySend(chunk)
    }

    /** Waits until everything queued is written down. */
    suspend fun drain() {
        capture.first { it.pending == 0 }
    }

    fun close() {
        queue.close()
    }
}

/** [transcript] with [words] after it, a space between. */
fun listen4Append(transcript: String, words: String): String = if (transcript.isBlank()) words.trim() else transcript.trimEnd() + " " + words.trim()

/** What goes in the new chat's composer: a line saying what it is, then the transcript. Blank when there's none. */
fun listen4Draft(capture: Listen4Capture): String {
    val text = capture.transcript.trim()
    if (text.isEmpty()) return ""
    val what = capture.nowPlaying?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
    return "Transcript of audio playing on my phone$what:\n\n$text"
}
