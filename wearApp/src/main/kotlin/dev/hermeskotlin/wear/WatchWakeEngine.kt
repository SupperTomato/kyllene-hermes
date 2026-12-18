package dev.hermeskotlin.wear

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.hermeskotlin.wearlink.WatchWakeWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** How one listen for the wake phrase ended. */
enum class WakeHeard {
    /** A phrase was heard at the start of what was said. */
    Heard,

    /** The time passed, or something else was said. */
    NotHeard,

    /** Nothing here can listen (no on-device recognizer). */
    Unavailable,

    /** The recognizer failed (the microphone busy, the service gone): worth another go at the next window. */
    Failed,
}

/**
 * What hears the wake phrase on the watch. Kept small so another engine (a keyword model, engines4) can stand in for
 * the recognizer: it must listen only on the watch itself, record and send nothing, and let the microphone go when
 * [listen] returns or is cancelled.
 */
interface WatchWakeEngine {
    /** Whether it can listen here at all. */
    fun available(): Boolean

    /** One listen, at most [windowMs], for [phrases] at the start of what's said. */
    suspend fun listen(phrases: List<String>, windowMs: Long): WakeHeard
}

/**
 * The watch's own on-device recognizer (`SpeechRecognizer.createOnDeviceSpeechRecognizer`, Android 12+). Never a
 * recognizer that may send audio away: where the watch has no on-device one, nothing listens. Words are matched as they
 * come ([WatchWakeWords]); none of them, nor the audio, leave the watch.
 */
class AndroidWatchWakeEngine(private val context: Context) : WatchWakeEngine {
    override fun available(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    override suspend fun listen(phrases: List<String>, windowMs: Long): WakeHeard = withContext(Dispatchers.Main.immediate) {
        if (phrases.isEmpty()) return@withContext WakeHeard.NotHeard
        if (!available() || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@withContext WakeHeard.Unavailable
        val recognizer = try {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } catch (_: RuntimeException) {
            return@withContext WakeHeard.Unavailable
        }
        try {
            withTimeoutOrNull(windowMs) {
                suspendCancellableCoroutine { done ->
                    val once = AtomicBoolean(false)
                    fun end(result: WakeHeard) {
                        if (once.compareAndSet(false, true)) done.resume(result)
                    }
                    fun words(bundle: Bundle?): List<String> = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onPartialResults(partialResults: Bundle?) {
                            if (words(partialResults).any { WatchWakeWords.heard(it, phrases) }) end(WakeHeard.Heard)
                        }

                        override fun onResults(results: Bundle?) {
                            end(if (words(results).any { WatchWakeWords.heard(it, phrases) }) WakeHeard.Heard else WakeHeard.NotHeard)
                        }

                        override fun onError(error: Int) {
                            end(
                                when (error) {
                                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> WakeHeard.NotHeard
                                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> WakeHeard.Unavailable
                                    else -> WakeHeard.Failed
                                },
                            )
                        }

                        override fun onReadyForSpeech(params: Bundle?) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })
                    recognizer.startListening(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true),
                    )
                }
            } ?: WakeHeard.NotHeard
        } finally {
            // The microphone goes back now: heard, timed out or cancelled.
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
    }
}
