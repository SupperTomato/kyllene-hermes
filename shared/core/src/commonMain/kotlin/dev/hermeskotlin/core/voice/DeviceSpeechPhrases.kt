package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.voiceOutput3BotKey
import dev.hermeskotlin.wearlink.SpokenLanguageMode
import dev.hermeskotlin.wearlink.SpokenPhrase
import dev.hermeskotlin.wearlink.planSpokenPhrases

/**
 * What the phone's own voice reads, phrase by phrase, each in a voice for its language (Settings › Voice › Reply
 * language): [phrases] with their languages, the voice picked for each language ([languageVoices], by code) and for the
 * bot whose reply it is ([botVoice]), all names of the device's voices. A phrase in a language no installed voice
 * speaks is never read in another language's voice: [onScreen] is said in its place, once for a run of them. [speed]
 * scales the voice's rate (the read-aloud player's speed). [onPhrase] hears which phrase starts.
 */
data class DeviceSpeechPlan(
    val phrases: List<SpokenPhrase>,
    val languageVoices: Map<String, String> = emptyMap(),
    val botVoice: String? = null,
    val onScreen: String = DEFAULT_ON_SCREEN,
    val speed: Float = 1f,
    val onPhrase: (Int) -> Unit = {},
) {
    val text: String get() = phrases.joinToString(" ") { it.text }

    companion object {
        const val DEFAULT_ON_SCREEN = "The rest of this reply is on screen."
    }
}

/** A [DeviceSpeech] that reads a [DeviceSpeechPlan]: each phrase in its own language's voice (Android). */
interface PhrasedDeviceSpeech {
    /** Reads [plan] to its end; false when there's no engine or it failed. Cancelling stops it. */
    suspend fun speakPhrases(plan: DeviceSpeechPlan): Boolean

    /** The device's languages, most likely first, as codes (`zh`, `en`). */
    fun spokenLanguages(): List<String> = emptyList()

    /**
     * The device's own guess at each of [texts]' language (Android's TextClassifier), a code or null where it isn't
     * sure; off the main thread. Empty or all null where the device has none.
     */
    suspend fun detectLanguages(texts: List<String>): List<String?> = texts.map { null }
}

/**
 * [deviceSpeechPlan] with what [device] knows: its languages for ties and its detector for each sentence. [detected]
 * says where its own detector answered.
 */
suspend fun phrasedDeviceSpeechPlan(
    device: PhrasedDeviceSpeech,
    text: String,
    settings: AppSettings?,
    gateway: String?,
    profile: String?,
    onScreen: String = DeviceSpeechPlan.DEFAULT_ON_SCREEN,
    speed: Float = 1f,
    onPhrase: (Int) -> Unit = {},
): DeviceSpeechPlan {
    val pieces = dev.hermeskotlin.wearlink.spokenSentences(text) + text.trim()
    val detected = runCatching { device.detectLanguages(pieces) }.getOrNull().orEmpty()
    val known = pieces.zip(detected).mapNotNull { (piece, language) -> language?.let { piece to it } }.toMap()
    return deviceSpeechPlan(text, settings, gateway, profile, device.spokenLanguages(), onScreen, speed, detect = { known[it] }, onPhrase = onPhrase)
}

/** One installed voice of the device's speech engine: its [name], the language tag it speaks, and whether it needs the network. */
data class DeviceVoiceInfo(val name: String, val languageTag: String, val network: Boolean = false, val quality: Int = 0) {
    val language: String get() = dev.hermeskotlin.wearlink.spokenLanguageCode(languageTag)
}

/** Lists the device engine's voices, for the per-language and per-bot pickers (Android). */
interface DeviceVoiceList {
    /** The installed voices of [engine] (its package; null, the device's default), best first within a language. */
    suspend fun voices(engine: String?): List<DeviceVoiceInfo>

    /** Says [text] with voice [name] (a preview); false when it couldn't. */
    suspend fun preview(text: String, name: String, engine: String?): Boolean
}

/**
 * The plan for reading [text] with the phone's voice under [settings], for the bot [profile] on [gateway] (null when
 * it's no bot's reply). [preferred] are the phone's languages, most likely first; [detect] is the device's own language
 * detector, if any.
 */
fun deviceSpeechPlan(
    text: String,
    settings: AppSettings?,
    gateway: String?,
    profile: String?,
    preferred: List<String>,
    onScreen: String = DeviceSpeechPlan.DEFAULT_ON_SCREEN,
    speed: Float = 1f,
    detect: ((String) -> String?)? = null,
    onPhrase: (Int) -> Unit = {},
): DeviceSpeechPlan {
    val mode = settings?.voiceOutput3?.languageMode ?: SpokenLanguageMode.Sentence
    val phone = settings?.voiceOutput3Phone
    return DeviceSpeechPlan(
        phrases = planSpokenPhrases(text, preferred, mode, detect),
        languageVoices = phone?.languageVoices.orEmpty(),
        botVoice = gateway?.let { phone?.botVoices?.get(voiceOutput3BotKey(it, profile)) }?.takeIf { it.isNotBlank() },
        onScreen = onScreen,
        speed = speed,
        onPhrase = onPhrase,
    )
}

/** How one phrase of a [DeviceSpeechPlan] is read: by a voice named [voice], in [language], or not at all ([unavailable]). */
data class DevicePhraseVoice(val voice: String?, val language: String?, val unavailable: Boolean = false)

/**
 * Which voice reads a phrase in [language] (null: unknown, the engine's default): the bot's voice when it speaks that
 * language, then the one picked for the language, then any voice for the language ([hasLanguage]); none means it's
 * [DevicePhraseVoice.unavailable]. [voices] are the engine's installed ones.
 */
fun devicePhraseVoice(
    language: String?,
    plan: DeviceSpeechPlan,
    voices: List<DeviceVoiceInfo>,
    hasLanguage: (String) -> Boolean,
): DevicePhraseVoice {
    fun named(name: String?) = name?.let { n -> voices.firstOrNull { it.name == n } }
    val bot = named(plan.botVoice)
    if (language == null) return DevicePhraseVoice(bot?.name, null)
    if (bot != null && bot.language == language) return DevicePhraseVoice(bot.name, language)
    named(plan.languageVoices[language])?.takeIf { it.language == language }?.let { return DevicePhraseVoice(it.name, language) }
    return if (hasLanguage(language)) DevicePhraseVoice(null, language) else DevicePhraseVoice(null, language, unavailable = true)
}

/**
 * [plan]'s phrases as they're said: a run of phrases no voice speaks becomes one [DeviceSpeechPlan.onScreen] in the
 * default voice (language null), and the index of the first phrase each stands for, for [DeviceSpeechPlan.onPhrase].
 */
fun deviceSpokenPhrases(plan: DeviceSpeechPlan, voiceOf: (SpokenPhrase) -> DevicePhraseVoice): List<Triple<Int, String, DevicePhraseVoice>> {
    val out = mutableListOf<Triple<Int, String, DevicePhraseVoice>>()
    var noticed = false
    plan.phrases.forEachIndexed { index, phrase ->
        val voice = voiceOf(phrase)
        if (voice.unavailable) {
            if (!noticed) out += Triple(index, plan.onScreen, DevicePhraseVoice(null, null))
            noticed = true
        } else {
            noticed = false
            out += Triple(index, phrase.text, voice)
        }
    }
    return out
}
