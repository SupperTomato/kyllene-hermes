package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.PhrasedDeviceSpeech
import dev.hermeskotlin.core.voice.SpeechPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/*
 * Kokoro on this phone voices replies, offline (round 4, kokoro4). With Who voices replies › This phone
 * ([SpeechOutputSource.OnPhone]) on Android's full build, speech stays on the phone: Kokoro reads English and
 * Mandarin (Engines4PhoneVoice.kt), and the phone's own voice reads any other language, everything while Kokoro isn't
 * downloaded, and anything Kokoro fails on. The gateway's text-to-speech is never asked in this mode: a speak that
 * Kokoro can't make fails with [KOKORO4_ON_PHONE] (AudioApi.speak), which every caller already hands to the phone's
 * own voice, as it does for the speech server (voice4). Where there's no Kokoro at all (the desktop, the foss build),
 * This phone means Hermes's voice, as before.
 */

/** Why the gateway didn't voice something with This phone picked: the phone's own voice says it instead. */
const val KOKORO4_ON_PHONE = "This phone voices replies; Kokoro couldn’t read this."

/** This phone is picked and Kokoro can be had here (Android's full build): the gateway never voices a reply. */
fun kokoro4PhoneVoicePicked(prefs: AppSettings, kokoro: () -> KokoroVoice?): Boolean =
    prefs.speechOutputSource == SpeechOutputSource.OnPhone && runCatching(kokoro).getOrNull() != null

/**
 * The phone's guess at each of [texts]' language (Android's TextClassifier, through the phone's player), a code or null
 * where it isn't sure; all null where there's no guesser (tests, the desktop).
 */
suspend fun kokoro4DeviceLanguages(texts: List<String>): List<String?> {
    val device = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SpeechPlayer>() as? PhrasedDeviceSpeech }.getOrNull()
        ?: return texts.map { null }
    return try {
        device.detectLanguages(texts).let { if (it.size == texts.size) it else texts.map { null } }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        texts.map { null }
    }
}

/**
 * Whether Kokoro reads all of [text]: its letters are Latin or Chinese, and no sentence the phone recognises is in a
 * language other than English or Mandarin (a German or French reply is Latin script too, and goes to the phone's voice
 * for its language). A sentence the phone isn't sure of counts as English.
 */
suspend fun kokoro4KokoroReads(text: String, detect: suspend (List<String>) -> List<String?> = ::kokoro4DeviceLanguages): Boolean {
    val phrases = engines4KokoroPhrases(text) ?: return false
    if (phrases.isEmpty()) return true
    val latin = phrases.filter { it.second == "en" }.map { it.first }
    if (latin.isEmpty()) return true
    val sentences = latin.flatMap { dev.hermeskotlin.wearlink.spokenSentences(it).ifEmpty { listOf(it) } }
    return detect(sentences).none { it != null && it !in KokoroPack.languages }
}

/**
 * The one-time switch to This phone: an install still on Hermes's voice ([SpeechOutputSource.Hermes]) where Kokoro can
 * be had ([kokoroOffered]) moves to [SpeechOutputSource.OnPhone]; a Wyoming or speech server picked stays. Either way the
 * switch is recorded ([AppSettings.kokoro4PhoneVoiceSet]), so it runs once and choosing Hermes again later sticks.
 * Where Kokoro can't be had nothing changes, not even the marker.
 */
fun kokoro4SwitchToPhone(settings: AppSettings, kokoroOffered: Boolean): AppSettings = when {
    !kokoroOffered || settings.kokoro4PhoneVoiceSet -> settings
    settings.speechOutputSource == SpeechOutputSource.Hermes ->
        settings.copy(speechOutputSource = SpeechOutputSource.OnPhone, kokoro4PhoneVoiceSet = true)
    else -> settings.copy(kokoro4PhoneVoiceSet = true)
}

/** Runs [kokoro4SwitchToPhone] on [store] once its stored copy is read (HermesApplication, Android). */
fun kokoro4SwitchToPhoneOnce(store: SettingsStore, scope: CoroutineScope, kokoroOffered: Boolean) {
    if (!kokoroOffered) return
    scope.launch {
        val read = store.settings.filterNotNull().first()
        if (!read.kokoro4PhoneVoiceSet) store.update { kokoro4SwitchToPhone(it, kokoroOffered = true) }
    }
}
