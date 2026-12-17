package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.DictationBiasing
import dev.hermeskotlin.core.voice.DictationClips
import dev.hermeskotlin.core.voice.DictationHeardLog
import dev.hermeskotlin.core.voice.DictationVocabulary
import dev.hermeskotlin.core.voice.VoiceGatewaySettings
import dev.hermeskotlin.core.voice.VoiceStopPhrases
import dev.hermeskotlin.core.voice.applyDictationVocabulary
import dev.hermeskotlin.core.voice.cleanDictation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.koin.mp.KoinPlatform
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/**
 * How dictation and the voice chat listen, round 2: the dictation recordings kept until they're written down
 * ([clips]), the words a dictation is finished with ([finish]: the clean-up rules, learned and known words), and the
 * profile's own voice settings ([gatewaySettings]: stop phrases, submit mode, longest recording). The app's stores,
 * from Koin; none in tests and previews, where everything here does nothing.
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
        // In the script Settings › Voice › Chinese script picks (ChineseScript.kt), before anything else reads it.
        var text = dev.hermeskotlin.core.voice.chineseScriptOf(raw, prefs.dictation3.chineseScript)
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

    private class Read(val at: Long, val settings: VoiceGatewaySettings)

    private val read = MutableStateFlow<Map<String, Read>>(emptyMap())

    private fun keyOf(gateway: GatewayUrl, profile: String?) = "${gateway.value}\n${profile.orEmpty()}"

    /** The profile's voice settings as last read; null before they have been. */
    fun gatewaySettings(gateway: GatewayUrl, profile: String?): VoiceGatewaySettings? = read.value[keyOf(gateway, profile)]?.settings

    /**
     * Reads the profile's voice settings unless they were read in the last minute, and takes its stop phrases for the
     * voice chat ([VoiceStopPhrases]). Where they can't be read (offline, an old gateway), what was read before stays,
     * and with nothing read, Hermes's defaults hold.
     */
    suspend fun refreshGatewaySettings(gateway: GatewayUrl, profile: String?, api: ConfigApi? = configApi()): VoiceGatewaySettings? {
        val key = keyOf(gateway, profile)
        val now = Clock.System.now().toEpochMilliseconds()
        val known = read.value[key]
        val settings = if (known != null && now - known.at < FRESH_MS) {
            known.settings
        } else {
            val fetched = try {
                (api?.values(gateway, profile) as? ApiResult.Success)?.value?.let(VoiceGatewaySettings::fromConfig)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            fetched?.also { read.update { all -> all + (key to Read(now, it)) } } ?: known?.settings
        }
        VoiceStopPhrases.configure(settings?.stopPhrases)
        return settings
    }

    private fun configApi(): ConfigApi? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ConfigApi>() }.getOrNull()

    /** For tests: what was read is forgotten. */
    internal fun forgetGatewaySettings() {
        read.value = emptyMap()
        VoiceStopPhrases.configure(null)
    }

    private const val FRESH_MS = 60_000L
}
