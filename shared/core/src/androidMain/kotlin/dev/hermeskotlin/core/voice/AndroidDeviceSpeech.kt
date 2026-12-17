package dev.hermeskotlin.core.voice

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * [DeviceSpeech] with Android's own [TextToSpeech]: started the first time it's needed, then kept. The voice is the
 * app's language where the engine has it, else English, chosen explicitly rather than left to the engine's default
 * (which on some phones is a language the reply isn't in). It plays as [attributes] says, so a spoken reply goes where
 * the gateway's voice would. [tuning] is read for each reply (Settings › Voice): the engine picked, started afresh
 * when it changed, and its rate and pitch.
 */
class AndroidDeviceSpeech(
    private val context: Context,
    private val tuning: () -> DeviceSpeechTuning = { DeviceSpeechTuning() },
    private val attributes: () -> AudioAttributes = { spokenReplyAttributes() },
) : DeviceSpeech, PhrasedDeviceSpeech, DeviceVoiceList {
    private val lock = Mutex()
    private var engine: TextToSpeech? = null
    /** The engine package [engine] was started with; null for the device's default. */
    private var engineId: String? = null
    private var broken = false
    private val ids = AtomicInteger()

    override suspend fun speakOnDevice(text: String): Boolean = speak(text, tuning())

    /** Says [text] as [speakOnDevice] does, with [with] rather than Settings' tuning (a sample of it). */
    suspend fun speak(text: String, with: DeviceSpeechTuning): Boolean {
        if (text.isBlank()) return true
        val tts = lock.withLock { current(with.engine) } ?: return false
        tts.setAudioAttributes(attributes())
        runCatching {
            tts.setSpeechRate(with.rate)
            tts.setPitch(with.pitch)
        }
        // The voice of the app's language, as before; a phrase read in another language set its own.
        runCatching { tts.language = deviceSpeechLocale(Locale.getDefault()) { tts.isLanguageAvailable(it) } }
        return say(tts, text)
    }

    /**
     * Reads [plan] phrase by phrase, each in the voice for its language (DeviceSpeechPhrases.kt): one at a time, so
     * the next language is set only once the one before has been heard, and [DeviceSpeechPlan.onPhrase] follows it.
     */
    override suspend fun speakPhrases(plan: DeviceSpeechPlan): Boolean {
        val with = tuning()
        val tts = lock.withLock { current(with.engine) } ?: return false
        tts.setAudioAttributes(attributes())
        runCatching {
            tts.setSpeechRate((with.rate * plan.speed).coerceIn(0.25f, 4f))
            tts.setPitch(with.pitch)
        }
        val voices = installedVoices(tts)
        val said = deviceSpokenPhrases(plan) { phrase ->
            devicePhraseVoice(phrase.language, plan, voices) { language -> hasLanguage(tts, language) }
        }
        for ((index, text, voice) in said) {
            if (!choose(tts, voice)) continue
            plan.onPhrase(index)
            if (!say(tts, text)) return false
        }
        return true
    }

    override fun spokenLanguages(): List<String> = androidSpokenLanguages()

    override suspend fun detectLanguages(texts: List<String>): List<String?> = androidDetectLanguages(context, texts)

    override suspend fun voices(engine: String?): List<DeviceVoiceInfo> {
        val tts = lock.withLock { current(engine) } ?: return emptyList()
        return installedVoices(tts)
    }

    override suspend fun preview(text: String, name: String, engine: String?): Boolean {
        val with = tuning().copy(engine = engine)
        val tts = lock.withLock { current(engine) } ?: return false
        tts.setAudioAttributes(attributes())
        runCatching {
            tts.setSpeechRate(with.rate)
            tts.setPitch(with.pitch)
        }
        val voice = runCatching { tts.voices?.firstOrNull { it.name == name } }.getOrNull() ?: return false
        if (runCatching { tts.setVoice(voice) }.getOrDefault(TextToSpeech.ERROR) != TextToSpeech.SUCCESS) return false
        return say(tts, text)
    }

    /** The engine's voices that are installed (not waiting for a download), offline ones and better ones first. */
    private fun installedVoices(tts: TextToSpeech): List<DeviceVoiceInfo> = runCatching {
        tts.voices.orEmpty()
            .filter { voice -> android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty() }
            .sortedWith(compareBy<android.speech.tts.Voice>({ it.locale.toLanguageTag() }, { it.isNetworkConnectionRequired }, { -it.quality }, { it.name }))
            .map { DeviceVoiceInfo(it.name, it.locale.toLanguageTag(), it.isNetworkConnectionRequired, it.quality) }
    }.getOrDefault(emptyList())

    /** Whether the engine has a voice for [language] (a code) that's ready to speak. */
    private fun hasLanguage(tts: TextToSpeech, language: String): Boolean =
        runCatching { tts.isLanguageAvailable(Locale.forLanguageTag(language)) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)

    /** Sets the engine up to read in [voice]; false when it can't (the phrase is passed over). */
    private fun choose(tts: TextToSpeech, voice: DevicePhraseVoice): Boolean = runCatching {
        val named = voice.voice?.let { name -> tts.voices?.firstOrNull { it.name == name } }
        when {
            named != null -> tts.setVoice(named) == TextToSpeech.SUCCESS
            voice.language != null -> tts.setLanguage(Locale.forLanguageTag(voice.language)) >= TextToSpeech.LANG_AVAILABLE
            else -> {
                tts.language = deviceSpeechLocale(Locale.getDefault()) { tts.isLanguageAvailable(it) }
                true
            }
        }
    }.getOrDefault(false)

    /** Says [text] with the engine as it's set, to the end; false when it failed or was stopped. */
    private suspend fun say(tts: TextToSpeech, text: String): Boolean {
        if (text.isBlank()) return true
        val pieces = text.chunked(TextToSpeech.getMaxSpeechInputLength().coerceAtMost(MAX_PIECE))
        val batch = "herald-${ids.incrementAndGet()}"
        val last = "$batch-${pieces.lastIndex}"
        return suspendCancellableCoroutine { continuation ->
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == last && continuation.isActive) continuation.resume(true)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId?.startsWith(batch) == true && continuation.isActive) continuation.resume(false)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId?.startsWith(batch) == true && continuation.isActive) continuation.resume(false)
                }
            })
            val queued = pieces.withIndex().all { (i, piece) ->
                tts.speak(piece, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$batch-$i") == TextToSpeech.SUCCESS
            }
            if (!queued && continuation.isActive) continuation.resume(false)
            continuation.invokeOnCancellation { runCatching { tts.stop() } }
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
        // Another engine gets its own chance; so does the default, picked again.
        if (engineId != wanted) broken = false
        engineId = wanted
        return start(wanted)
    }

    /** The engine, once it's ready, with its voice set; null on a phone without one. */
    private suspend fun start(wanted: String?): TextToSpeech? {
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
        tts.language = deviceSpeechLocale(Locale.getDefault()) { runCatching { tts.isLanguageAvailable(it) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED) }
        engine = tts
        return tts
    }

    private companion object {
        const val INIT_MS = 5_000L
        const val MAX_PIECE = 3_900
    }
}

/**
 * The voice the device's engine reads in: [preferred] (the app's language) when [available] says the engine has it,
 * else US English, which every engine ships.
 */
internal fun deviceSpeechLocale(preferred: Locale, available: (Locale) -> Int): Locale =
    if (available(preferred) >= TextToSpeech.LANG_AVAILABLE) preferred else Locale.US
