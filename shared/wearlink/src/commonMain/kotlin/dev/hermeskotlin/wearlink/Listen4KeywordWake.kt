package dev.hermeskotlin.wearlink

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.serialization.Serializable
import kotlin.coroutines.CoroutineContext

/*
 * listen4: a keyword model listens for the wake phrase instead of the speech recognizer. The engine here is pure
 * Kotlin over three small seams (the model, the microphone, the audio tap), so the phone (androidApp: sherpa-onnx and
 * AudioRecord) and, later, the watch (wearApp's WatchWakeEngine has the same shape as [Listen4WakeEngine]) can share it.
 */

/** How one keyword listen ended; the same four outcomes as the watch's `WakeHeard`. */
enum class Listen4WakeResult {
    /** A phrase was heard ([Listen4WakeHeard.phrase] says which). */
    Heard,

    /** The window passed without one. */
    NotHeard,

    /** No model to listen with (not downloaded, didn't load), or none of the phrases can be spelled in its words. */
    Unavailable,

    /** The microphone couldn't be opened or stopped giving audio: worth another go later. */
    Failed,
}

/** One listen's outcome, and the phrase heard (as typed in Settings) when it was. */
data class Listen4WakeHeard(val result: Listen4WakeResult, val phrase: String? = null)

/**
 * What listens for the wake phrase. The same shape as wearApp's `WatchWakeEngine` (available, then one listen of at
 * most a window for a list of phrases), so the watch can wrap one in a few lines: it must listen only on the device
 * itself, record and send nothing, and let the microphone go when [listen] returns or is cancelled.
 */
interface Listen4WakeEngine {
    /** Whether it can listen here at all. */
    fun available(): Boolean

    /** One listen, at most [windowMs], for [phrases] anywhere in what's said. */
    suspend fun listen(phrases: List<String>, windowMs: Long): Listen4WakeHeard
}

/** How readily the keyword model takes something it heard for a phrase. */
@Serializable
enum class Listen4KeywordSensitivity(
    /** The model's trigger probability: lower hears more (and mishears more). */
    val threshold: Float,
    /** How strongly a phrase's pieces are favoured while decoding. */
    val boost: Float,
) {
    /** Catches a quiet or far phrase; wakes now and then on something else. */
    Relaxed(0.15f, 2.0f),

    /** sherpa-onnx's own defaults, a little boosted. */
    Normal(0.25f, 1.5f),

    /** Wakes only on a clear phrase. */
    Strict(0.35f, 1.0f),
}

/** A keyword model that can be fed audio (sherpa-onnx's keyword spotter on the phone). */
interface Listen4KeywordModel {
    /** Whether its files are here and it loads. */
    fun ready(): Boolean

    /**
     * A stream listening for [phrases] (as typed), or null when none can be spelled in the model's words. Phrases it
     * can't spell are left out.
     */
    fun open(phrases: List<String>, sensitivity: Listen4KeywordSensitivity): Listen4KeywordStream?
}

/** One running keyword listen. Not thread-safe: one feeder at a time. */
interface Listen4KeywordStream : AutoCloseable {
    /** Feeds [count] samples of [samples] (16 kHz mono, -1..1); returns the phrase heard in them, as typed, if any. */
    fun accept(samples: FloatArray, count: Int): String?
}

/** The microphone, 16 kHz mono 16-bit, for the keyword model. */
interface Listen4AudioSource {
    /** Opens it; null when it can't be (no permission, busy). */
    fun open(): Listen4AudioInput?
}

/** An open microphone. */
interface Listen4AudioInput : AutoCloseable {
    /** Reads up to [buffer]'s size, blocking at most about a tenth of a second; the count, or -1 when it failed. */
    fun read(buffer: ShortArray): Int
}

/**
 * The wake phrase heard by a keyword model: the microphone ([mic]) is read a tenth of a second at a time and fed to
 * [model]; nothing is kept or sent, except what [onAudio] does with the samples (the phone's Voice Match keeps the
 * last few seconds in memory to check the voice). The blocking reads run on [io].
 */
class Listen4KeywordWakeEngine(
    private val model: Listen4KeywordModel,
    private val mic: Listen4AudioSource,
    private val sensitivity: () -> Listen4KeywordSensitivity = { Listen4KeywordSensitivity.Normal },
    private val onAudio: (ShortArray, Int) -> Unit = { _, _ -> },
    private val io: CoroutineContext = Dispatchers.Default,
) : Listen4WakeEngine {
    override fun available(): Boolean = runCatching { model.ready() }.getOrDefault(false)

    override suspend fun listen(phrases: List<String>, windowMs: Long): Listen4WakeHeard = withContext(io) {
        if (phrases.isEmpty()) return@withContext Listen4WakeHeard(Listen4WakeResult.NotHeard)
        if (!available()) return@withContext Listen4WakeHeard(Listen4WakeResult.Unavailable)
        val stream = try {
            model.open(phrases, sensitivity())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return@withContext Listen4WakeHeard(Listen4WakeResult.Unavailable)
        try {
            val input = mic.open() ?: return@withContext Listen4WakeHeard(Listen4WakeResult.Failed)
            try {
                withTimeoutOrNull(windowMs) { hear(stream, input) } ?: Listen4WakeHeard(Listen4WakeResult.NotHeard)
            } finally {
                // The microphone goes back now: heard, timed out or cancelled.
                runCatching { input.close() }
            }
        } finally {
            runCatching { stream.close() }
        }
    }

    private suspend fun hear(stream: Listen4KeywordStream, input: Listen4AudioInput): Listen4WakeHeard {
        val pcm = ShortArray(CHUNK)
        val samples = FloatArray(CHUNK)
        var empty = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(pcm)
            if (count < 0) return Listen4WakeHeard(Listen4WakeResult.Failed)
            if (count == 0) {
                // A microphone that keeps giving nothing has stopped: give up rather than spin.
                if (++empty > MAX_EMPTY_READS) return Listen4WakeHeard(Listen4WakeResult.Failed)
                yield()
                continue
            }
            empty = 0
            onAudio(pcm, count)
            for (i in 0 until count) samples[i] = pcm[i] / 32_768f
            stream.accept(samples, count)?.let { return Listen4WakeHeard(Listen4WakeResult.Heard, it) }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        /** A tenth of a second at [SAMPLE_RATE]. */
        const val CHUNK = 1_600

        /** About a second of reads that gave nothing. */
        const val MAX_EMPTY_READS = 200
    }
}

/** The command phrases spotted while you talk in a voice chat (listen4), English, as the keyword model hears them. */
object Listen4CallPhrases {
    /** Sends what's been said so far at once. */
    const val SEND_NOW = "send now"

    /** Keeps the turn open past the next pause. */
    const val HOLD_ON = "hold on"

    val all: List<String> = listOf(SEND_NOW, HOLD_ON)
}
