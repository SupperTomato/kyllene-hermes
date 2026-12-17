package dev.hermeskotlin.core.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.hermeskotlin.core.voice.engines.ON_DEVICE_RECOGNIZER
import dev.hermeskotlin.core.voice.engines.SpeechRecognizerChoice
import dev.hermeskotlin.core.voice.handsfree.PreBufferedMic
import dev.hermeskotlin.core.voice.handsfree.preBufferedRetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Dictation with the phone's own [SpeechRecognizer]. Recognizers are tried in turn — the on-device one
 * where Android has it, then the installed recognition services, Google's app first — and the next one
 * takes over when one can't start (its language pack is missing, say). Never Herald's own: as the
 * digital assistant it becomes the system's default recognizer, and that one only turns requests away.
 *
 * [choice] is what Settings › Voice picked: a recognizer to try first, and whether to ask for offline recognition.
 */
class AndroidDeviceDictation(
    private val context: Context,
    private val choice: () -> SpeechRecognizerChoice = { SpeechRecognizerChoice() },
    /** Settings › Voice › Catch the first words: listen through [PreBufferedMic] where the phone can (Android 13+). */
    private val preBuffer: () -> Boolean = { false },
    /** Sees every frame the pre-buffered microphone hears (Voice Match); only while [preBuffer] has it open. */
    private val tap: ((ShortArray, Int) -> Unit)? = null,
) : DeviceDictation {

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var active: SpeechRecognizer? = null

    /** [finish] came while no recognizer was listening (between two of them): the next one doesn't start. */
    @Volatile private var finishRequested = false

    override fun available(): Boolean = onDevice() || services().isNotEmpty()

    override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String = withContext(Dispatchers.Main) {
        finishRequested = false
        // The music or video that was playing pauses here, and picks itself back up once the recognizer is done.
        val focus = MicAudioFocus.take(context)
        // Opened before any recognizer binds, so the first words are kept ([PreBufferedMic]); null listens as before.
        var mic = if (runCatching(preBuffer).getOrDefault(false)) PreBufferedMic.open(context, onLevel = { level -> main.post { onLevel(level) } }, tap = tap) else null
        try {
            val picked = choice()
            for (id in recognizerOrder(picked.service, onDevice(), services().map { it.flattenToString() })) {
                val create = {
                    if (id == ON_DEVICE_RECOGNIZER) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    else SpeechRecognizer.createSpeechRecognizer(context, ComponentName.unflattenFromString(id))
                }
                // With the pre-buffered microphone first, unless this recognizer turned it down before; then its own.
                var withMic = mic?.takeIf { id !in pipeRefused }
                // A recognizer still busy with the last listen (the assistant called up again at once) is asked again
                // after a moment, a couple of times, before the next one takes over (after hermes-mobile-build, Apache-2.0).
                var busyTries = 0
                while (true) {
                    // Stopped before anything was heard.
                    if (finishRequested) return@withContext ""
                    val recognizer = try {
                        create()
                    } catch (_: RuntimeException) {
                        break
                    }
                    try {
                        return@withContext listenWith(recognizer, language, picked.offline, onPartial, onLevel, withMic)
                    } catch (_: Busy) {
                        if (!dictationRetriesBusy(++busyTries)) break
                        kotlinx.coroutines.delay(BUSY_RETRY_MS)
                    } catch (_: CantStart) {
                        // Nothing was heard yet: the next recognizer may manage.
                        break
                    } catch (_: PipeRefused) {
                        // It wouldn't take the microphone's audio: again with its own, and with its own from now on.
                        pipeRefused += id
                        mic?.close()
                        mic = null
                        withMic = null
                    }
                }
            }
            if (finishRequested) "" else throw DeviceDictationUnavailable()
        } finally {
            mic?.close()
            focus()
        }
    }

    override fun finish() {
        finishRequested = true
        // The recognizer lives on the main thread; this may be called from anywhere.
        val recognizer = active ?: return
        main.post { if (active === recognizer) recognizer.stopListening() }
    }

    private suspend fun listenWith(
        recognizer: SpeechRecognizer,
        language: String?,
        offline: Boolean,
        onPartial: (String) -> Unit,
        onLevel: (Float) -> Unit,
        mic: PreBufferedMic? = null,
    ): String =
        try {
            active = recognizer
            suspendCancellableCoroutine { continuation ->
                var heard = ""
                var started = false
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() {
                        started = true
                    }
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() {
                        if (continuation.isActive) onLevel(0f)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onRmsChanged(rmsdB: Float) {
                        // Recognizers report roughly -2..10 dB. The pre-buffered microphone's own level drives it instead.
                        if (continuation.isActive && mic == null) onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        // A cancelled dictation is over, even when the recognizer still had words queued.
                        if (!continuation.isActive) return
                        val text = partialResults.bestText() ?: return
                        if (text.isNotBlank()) {
                            heard = text
                            onPartial(text)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        if (!continuation.isActive) return
                        val text = results.bestText()?.takeIf { it.isNotBlank() } ?: heard
                        // Nothing written down while the microphone heard someone talk: it took the pipe and ignored it.
                        if (mic != null && text.isBlank() && preBufferedRetry(null, started, mic.speechMs)) continuation.resumeWithException(PipeRefused())
                        else continuation.resume(text)
                    }

                    override fun onError(error: Int) {
                        if (!continuation.isActive) return
                        when {
                            // The pre-buffered microphone's audio failed it: tried again with its own microphone.
                            mic != null && preBufferedRetry(error, heard.isNotEmpty() || started, mic.speechMs) &&
                                error in PIPE_ERRORS -> continuation.resumeWithException(PipeRefused())
                            // Nothing said, or nothing it could make out: what was heard so far, if anything.
                            error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> continuation.resume(heard)
                            // Busy before anything was heard: the same recognizer, again in a moment.
                            heard.isEmpty() && !started && error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> continuation.resumeWithException(Busy())
                            // Failed before the speaker got going: another recognizer can take over.
                            heard.isEmpty() && !started && error in CANT_START -> continuation.resumeWithException(CantStart())
                            else -> continuation.resumeWithException(IllegalStateException(describe(error)))
                        }
                    }
                })
                try {
                    recognizer.startListening(recognizerIntent(context.packageName, language, offline).let { mic?.inject(it) ?: it })
                } catch (_: RuntimeException) {
                    continuation.resumeWithException(CantStart())
                }
            }
        } finally {
            // Also on cancellation: destroying the recognizer cancels what it was listening to.
            if (active === recognizer) active = null
            onLevel(0f)
            recognizer.destroy()
        }

    private fun onDevice(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** The installed recognition services other than Herald's, in the order to try them. */
    private fun services(): List<ComponentName> =
        context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .mapNotNull { it.serviceInfo }
            .filter { it.packageName != context.packageName }
            .sortedBy { PREFERRED.indexOf(it.packageName).let { rank -> if (rank < 0) PREFERRED.size else rank } }
            .map { ComponentName(it.packageName, it.name) }

    private fun describe(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "The microphone isn't available."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "The speech recognizer isn't allowed to use the microphone."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "The speech recognizer needs a connection."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The speech recognizer is busy. Try again."
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_CLIENT -> "The speech recognizer stopped. Try again."
        else -> "The speech recognizer failed ($error)."
    }

    private class CantStart : Exception()

    /** The recognizer was still busy: worth asking again in a moment. */
    private class Busy : Exception()

    /** The recognizer didn't take the pre-buffered microphone's audio. */
    private class PipeRefused : Exception()

    private companion object {
        /** Recognizers (by id) that turned the pre-buffered microphone down in this run of the app: they use their own. */
        val pipeRefused: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        /** Errors after which a listen on the pre-buffered microphone is tried again on the recognizer's own. */
        val PIPE_ERRORS = setOf(
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        )

        /**
         * The Google app first; then Google's speech services. Android System Intelligence comes last: it is
         * the same engine as the on-device recognizer, so it fails the same way when that one did.
         */
        val PREFERRED = listOf("com.google.android.googlequicksearchbox", "com.google.android.tts", "com.google.android.as")

        /**
         * A missing language pack or an unsupported language (ERROR_LANGUAGE_NOT_SUPPORTED, _UNAVAILABLE, Android 12),
         * a support check that failed (ERROR_CANNOT_CHECK_SUPPORT, _LISTEN_TO_DOWNLOAD_EVENTS, Android 13), a
         * recognizer that's busy or may not use the microphone, or a service that dropped the connection.
         */
        val CANT_START = setOf(
            12, 13, 14, 15,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_CLIENT,
        )

        fun Bundle?.bestText(): String? = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
    }
}

/**
 * What a recognizer is asked to do: free-form dictation with the words so far as they come, for [callingPackage].
 * With a [language] it listens for that one; without, a recognizer takes the phone's own language. A recognizer
 * that doesn't have [language] (an on-device pack not downloaded, say) can't start, and the next one is tried.
 */
/** Whether a recognizer busy on its [tries]th start is asked again (twice), rather than passing to the next one. */
internal fun dictationRetriesBusy(tries: Int): Boolean = tries <= BUSY_RETRIES

private const val BUSY_RETRIES = 2
private const val BUSY_RETRY_MS = 350L

internal fun recognizerIntent(callingPackage: String, language: String?, offline: Boolean = false): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, callingPackage)
        .apply { if (!language.isNullOrBlank()) putExtra(RecognizerIntent.EXTRA_LANGUAGE, language) }
        // The names it should expect (DictationVocabulary).
        .withDictationBiasing()
        // Asked, not promised: a recognizer may still use the network; only the on-device one is sure to stay here.
        .apply { if (offline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) }

/**
 * The recognizers to try, by id ([ON_DEVICE_RECOGNIZER] or a service's flattened component), in order: the device's own
 * order (the on-device one where [onDevice], then [services]), with the one [picked] in Settings first. A pick that
 * isn't on the phone any more leaves the device's order as it is.
 */
internal fun recognizerOrder(picked: String, onDevice: Boolean, services: List<String>): List<String> {
    val order = buildList {
        if (onDevice) add(ON_DEVICE_RECOGNIZER)
        addAll(services)
    }
    if (picked.isBlank() || picked !in order) return order
    return listOf(picked) + (order - picked)
}
