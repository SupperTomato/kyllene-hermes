package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.DeviceSpeechPlan
import dev.hermeskotlin.core.voice.PhrasedDeviceSpeech
import dev.hermeskotlin.core.voice.phrasedDeviceSpeechPlan
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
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
    return phrased.speakPhrases(plan)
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
