package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.DeviceSpeechPlan
import dev.hermeskotlin.core.voice.PhrasedDeviceSpeech
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.engines.KokoroPack
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.wearlink.SpokenPhrase
import dev.hermeskotlin.core.voice.phrasedDeviceSpeechPlan
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.core.voice.GatewayVoiceCatalog
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.wearlink.SpokenLanguageMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import org.jetbrains.compose.resources.getString

/**
 * Says [text] with the phone's own voice, each sentence (or the whole reply, Settings › Voice › Reply language) in a
 * voice for its language, and in the voice picked for the bot [profile] on [gateway]; a phrase no installed voice
 * speaks becomes "That part is on screen". A device that can't tell languages apart says it all as before.
 */
internal suspend fun voiceOutput3SayOnDevice(
    device: DeviceSpeech,
    text: String,
    prefs: AppSettings?,
    gateway: GatewayUrl?,
    profile: String?,
    speed: Float = 1f,
    onPhrase: (Int) -> Unit = {},
): Boolean {
    val phrased = device as? PhrasedDeviceSpeech ?: return device.speakOnDevice(text)
    val plan = phrasedDeviceSpeechPlan(phrased, text, prefs, gateway?.value, profile, voiceOutput3OnScreenLine(), speed, onPhrase)
    voiceOutput3KokoroSay(device, plan, prefs)?.let { return it }
    return phrased.speakPhrases(plan)
}

/**
 * [plan] read with Kokoro where Settings has it on (or picked This phone) and its pack is here: each run of English or Mandarin by Kokoro (a
 * phrase of unknown language counts as English), the rest by the phone's own voices. Null when Kokoro isn't used.
 */
internal suspend fun voiceOutput3KokoroSay(device: DeviceSpeech, plan: DeviceSpeechPlan, prefs: AppSettings?): Boolean? {
    val phone = prefs?.voiceOutput3Phone ?: return null
    // This phone (kokoro4) means Kokoro wherever it's here, whatever Read aloud's own switch says.
    if (!phone.kokoro && prefs.speechOutputSource != dev.hermeskotlin.core.settings.SpeechOutputSource.OnPhone) return null
    val kokoro = VoiceOutput3Services.kokoro() ?: return null
    if (kokoro.state.value != KokoroState.Installed || kokoro.unsupported() != null) return null
    val player = device as? SpeechPlayer ?: return null
    val phrased = device as? PhrasedDeviceSpeech ?: return null
    var all = true
    for ((onKokoro, run) in kokoroRuns(plan.phrases)) {
        val said = if (onKokoro) {
            kokoro.speak(run.map { it.text to (it.language ?: "en") }, player, plan.speed) { language ->
                KokoroPack.speaker(if (language == "zh") phone.kokoroChineseVoice else phone.kokoroEnglishVoice, language).id
            }
        } else {
            phrased.speakPhrases(plan.copy(phrases = run))
        }
        all = all && said
    }
    return all
}

/** [phrases] in runs: those Kokoro reads (English, Mandarin, or unknown) and the rest. */
internal fun kokoroRuns(phrases: List<SpokenPhrase>): List<Pair<Boolean, List<SpokenPhrase>>> {
    val runs = mutableListOf<Pair<Boolean, MutableList<SpokenPhrase>>>()
    for (phrase in phrases) {
        val onKokoro = phrase.language == null || phrase.language in KokoroPack.languages
        if (runs.isNotEmpty() && runs.last().first == onKokoro) runs.last().second += phrase else runs += onKokoro to mutableListOf(phrase)
    }
    return runs
}

/** What's said in place of a part no installed voice can read, in the app's language. */
internal suspend fun voiceOutput3OnScreenLine(): String = try {
    getString(Res.string.vo3_on_screen)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    // No resources (a host test): the plain English line.
    DeviceSpeechPlan.DEFAULT_ON_SCREEN
}

/** A short line to hear a voice for [language] in, in that language where one is known, else English. */
internal fun voiceOutput3SampleText(language: String): String = when (language) {
    "zh" -> "你好，这是我朗读回复的声音。"
    "ja" -> "こんにちは、これが返信を読み上げる声です。"
    "ko" -> "안녕하세요, 답장을 읽어 드리는 목소리입니다."
    "de" -> "Hallo, so klingt meine Stimme beim Vorlesen."
    "fr" -> "Bonjour, voici la voix qui lit vos réponses."
    "es" -> "Hola, así suena la voz que lee las respuestas."
    "pt" -> "Olá, esta é a voz que lê as respostas."
    "hu" -> "Szia, így hangzik a hang, amely felolvassa a válaszokat."
    "it" -> "Ciao, questa è la voce che legge le risposte."
    "nl" -> "Hallo, zo klinkt de stem die je antwoorden voorleest."
    "ru" -> "Здравствуйте, так звучит голос, который читает ответы."
    else -> "Hello, this is the voice that reads your replies."
}

/** [code]'s language in the app's language: "Chinese", "Deutsch". */
internal expect fun voiceOutput3LanguageName(code: String): String

/**
 * Read aloud's route for [profile] on [gateway]: when its voice speaks only some languages (an Edge or Piper voice names
 * its own, an ElevenLabs English model) and Settings lets the phone's voice step in, sentences in other languages go to
 * the phone's voice for them. Null when there's nothing to route: the voice speaks every language, the setup can't be
 * read in time, or there's no phone voice.
 */
internal suspend fun voiceOutput3ReadAloudRoute(prefs: AppSettings, device: DeviceSpeech?, gateway: GatewayUrl, profile: String?): ReadAloudRoute? {
    if (!prefs.voiceOutput3.gatewayLanguageFallback || prefs.voiceOutput3.languageMode == SpokenLanguageMode.Off) return null
    // This phone (kokoro4): the gateway's voice reads nothing, so there's nothing to route around it.
    if (prefs.speechOutputSource == dev.hermeskotlin.core.settings.SpeechOutputSource.OnPhone && VoiceOutput3Services.kokoro() != null) return null
    val phrased = device as? PhrasedDeviceSpeech ?: return null
    val voices = VoiceOutput3Services.gatewayVoices() ?: return null
    val setup = withTimeoutOrNull(ROUTE_WAIT_MS) { voices.cachedSetup(gateway, profile, Clock.System.now().toEpochMilliseconds()) } ?: return null
    if (GatewayVoiceCatalog.languagesOf(setup.provider, setup.voice, setup.model) == null) return null
    return readAloudRouteFor(phrased.spokenLanguages()) { setup.speaks(it) }
}

private const val ROUTE_WAIT_MS = 2_000L
