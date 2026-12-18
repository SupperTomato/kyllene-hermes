package dev.hermeskotlin.core.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * [PhoneVoiceClips] with Android's own [TextToSpeech], the engine [AndroidDeviceSpeech] reads with: each clip is
 * written to a file in [folder] ([TextToSpeech.synthesizeToFile]), read back and deleted (voicefix4). Its own engine,
 * started the first time it's needed and then kept, so a clip never cuts into the phone's voice reading aloud. The
 * voice is the clip's language where the phone recognises it and the engine has it, else the app's language, else
 * English; rate, pitch and engine as Settings › Voice says ([tuning]). One clip at a time.
 */
class AndroidPhoneVoiceClips(
    private val context: Context,
    private val tuning: () -> DeviceSpeechTuning = { DeviceSpeechTuning() },
    private val folder: File = File(context.cacheDir, "phone-voice-clips"),
) : PhoneVoiceClips {
    private val lock = Mutex()
    private var engine: TextToSpeech? = null
    /** The engine package [engine] was started with; null for the device's default. */
    private var engineId: String? = null
    private var broken = false
    private var swept = false
    private val ids = AtomicInteger()

    override suspend fun clip(text: String): SpokenAudio? {
        if (!hasWordsToSay(text)) return null
        val with = tuning()
        val language = runCatching { androidDetectLanguages(context, listOf(text)).firstOrNull() }.getOrNull()
        return try {
            lock.withLock {
                val tts = current(with.engine) ?: return@withLock null
                runCatching {
                    tts.setSpeechRate(with.rate)
                    tts.setPitch(with.pitch)
                }
                runCatching {
                    tts.language = phoneClipLocale(language, Locale.getDefault()) {
                        runCatching { tts.isLanguageAvailable(it) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                    }
                }
                write(tts, text.take(TextToSpeech.getMaxSpeechInputLength()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** [text] written to a file by [tts] and read back; null when the engine failed, took too long or wrote no sound. */
    private suspend fun write(tts: TextToSpeech, text: String): SpokenAudio? {
        val id = "luna-clip-${ids.incrementAndGet()}"
        val file = withContext(Dispatchers.IO) {
            folder.mkdirs()
            // A clip left behind by a process that ended mid-write.
            if (!swept) folder.listFiles()?.forEach { it.delete() }
            swept = true
            File(folder, "$id.wav")
        }
        try {
            val written = withTimeoutOrNull(WRITE_MS) {
                suspendCancellableCoroutine { continuation ->
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == id && continuation.isActive) continuation.resume(true)
                        }

                        override fun onStop(utteranceId: String?, interrupted: Boolean) {
                            if (utteranceId == id && continuation.isActive) continuation.resume(false)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId == id && continuation.isActive) continuation.resume(false)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId == id && continuation.isActive) continuation.resume(false)
                        }
                    })
                    val queued = runCatching { tts.synthesizeToFile(text, Bundle(), file, id) }.getOrDefault(TextToSpeech.ERROR)
                    if (queued != TextToSpeech.SUCCESS && continuation.isActive) continuation.resume(false)
                    continuation.invokeOnCancellation { runCatching { tts.stop() } }
                }
            }
            if (written != true) {
                if (written == null) runCatching { tts.stop() }
                return null
            }
            val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() } ?: return null
            val type = phoneVoiceClipType(bytes) ?: return null
            return SpokenAudio(bytes, type)
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { file.delete() }
        }
    }

    /** The engine for [wanted] (null: the device's default), started afresh when another one runs. Under [lock]. */
    private suspend fun current(wanted: String?): TextToSpeech? {
        val running = engine
        if (running != null && engineId == wanted) return running
        if (running != null) {
            runCatching { running.shutdown() }
            engine = null
        }
        if (engineId != wanted) broken = false
        engineId = wanted
        if (broken) return null
        val ready = CompletableDeferred<Boolean>()
        val tts = withContext(Dispatchers.Main) {
            val listener = TextToSpeech.OnInitListener { status -> ready.complete(status == TextToSpeech.SUCCESS) }
            if (wanted != null) TextToSpeech(context.applicationContext, listener, wanted) else TextToSpeech(context.applicationContext, listener)
        }
        if (withTimeoutOrNull(INIT_MS) { ready.await() } != true) {
            runCatching { tts.shutdown() }
            broken = true
            return null
        }
        engine = tts
        return tts
    }

    private companion object {
        const val INIT_MS = 5_000L
        /** A watch's or the car's clip is a few sentences: well within this, even on a slow engine. */
        const val WRITE_MS = 30_000L
    }
}

/**
 * The voice a clip is written in: [detected]'s language (a code, the phone's guess at the clip's) where [available]
 * says the engine has it, else as [deviceSpeechLocale] picks ([preferred], the app's language, else US English).
 */
internal fun phoneClipLocale(detected: String?, preferred: Locale, available: (Locale) -> Int): Locale {
    val guessed = detected?.takeIf { it.isNotBlank() }?.let(Locale::forLanguageTag)
    if (guessed != null && guessed.language.isNotEmpty() && available(guessed) >= TextToSpeech.LANG_AVAILABLE) return guessed
    return deviceSpeechLocale(preferred, available)
}
