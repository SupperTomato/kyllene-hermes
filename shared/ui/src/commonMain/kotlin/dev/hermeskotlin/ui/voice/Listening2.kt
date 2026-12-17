package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.DictationBiasing
import dev.hermeskotlin.core.voice.DictationClips
import dev.hermeskotlin.core.voice.DictationHeardLog
import dev.hermeskotlin.core.voice.DictationVocabulary
import dev.hermeskotlin.core.voice.applyDictationVocabulary
import dev.hermeskotlin.core.voice.cleanDictation
import org.koin.mp.KoinPlatform
import kotlin.concurrent.Volatile

/**
 * How dictation and the voice chat listen, round 2: the dictation recordings kept until they're written down
 * ([clips]) and the words a dictation is finished with ([finish]: the clean-up rules, learned and known words). The
 * app's stores, from Koin; none in tests and previews, where everything here does nothing.
 */
object Listening2 {
    @Volatile
    private var stores: Stores? = null

    private class Stores(val kv: KeyValueStore?, val vocabulary: DictationVocabulary?, val heard: DictationHeardLog?)

    /** One of each per key/value store: the app's, made once; a new graph (a test's) gets its own. */
    private fun stores(): Stores {
        val kv = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<KeyValueStore>() }.getOrNull()
        stores?.takeIf { it.kv === kv }?.let { return it }
        return Stores(kv, kv?.let(::DictationVocabulary), kv?.let(::DictationHeardLog)).also { stores = it }
    }

    /** The app's kept dictation recordings; null without a device to keep them on. */
    fun clips(): DictationClips? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DictationClips>() }.getOrNull()

    /** The learned words, for Settings; null without a store. */
    fun vocabulary(): DictationVocabulary? = stores().vocabulary

    /** The dictations as heard before they were changed, for Settings; null without a store. */
    fun heardLog(): DictationHeardLog? = stores().heard

    /** Settings' names and terms, from the comma-separated [typed]. */
    fun knownWords(typed: String): List<String> = typed.split(',', '\n', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }

    /** Before a listen: the phone's recognizer is told the words to expect ([DictationBiasing]) per [prefs]. */
    suspend fun prepare(gateway: GatewayUrl, profile: String?, prefs: AppSettings) {
        val known = knownWords(prefs.listen2KnownWords)
        val vocabulary = vocabulary()
        if (vocabulary != null && prefs.listen2LearnWords) {
            runCatching { vocabulary.load() }
            DictationBiasing.terms = vocabulary.terms(known)
        } else {
            DictationBiasing.terms = known.take(DictationBiasing.MAX_TERMS)
        }
    }

    /**
     * What dictation heard ([raw]) as it's written into the draft: through the clean-up rules where Settings has them
     * on, then the learned words and the known ones spelled as typed. What was heard is kept apart when it changed.
     */
    suspend fun finish(raw: String, prefs: AppSettings): String {
        var text = raw
        if (prefs.listen2CleanUp) text = cleanDictation(text)
        val known = knownWords(prefs.listen2KnownWords)
        val vocabulary = vocabulary()
        if (prefs.listen2LearnWords || known.isNotEmpty()) {
            if (prefs.listen2LearnWords) runCatching { vocabulary?.load() }
            val learned = if (prefs.listen2LearnWords) vocabulary?.learned?.value.orEmpty() else emptyList()
            text = applyDictationVocabulary(text, learned, known)
        }
        if (text.isBlank()) return raw
        if (text != raw) runCatching { heardLog()?.add(raw, text) }
        return text
    }

    /** A dictated draft ([dictated]) was sent as [sent]: the names put right are learned, where Settings has it on. */
    suspend fun learn(dictated: String?, sent: String, prefs: AppSettings) {
        if (dictated == null || dictated == sent || !prefs.listen2LearnWords) return
        val vocabulary = vocabulary() ?: return
        runCatching { vocabulary.learn(dictated, sent) }
        DictationBiasing.terms = vocabulary.terms(knownWords(prefs.listen2KnownWords))
    }
}
