package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VOICE_CUE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.VoiceCue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * This phone's say on how its voice chat behaves, from Settings › Voice ([voiceOptionsOf]). Everything here starts
 * off, so a controller nobody configured (the assistant panel, tests) behaves as before.
 */
data class VoiceOptions(
    /** The chat's sounds: one as the microphone opens for you, another once what you said is taken ([VoiceCue]). */
    val cues: Boolean = false,
)

/** [settings] as the voice chat reads them. [phone]: a chat started from the phone's own chat screen. */
fun voiceOptionsOf(settings: AppSettings, phone: Boolean = true): VoiceOptions = VoiceOptions(
    cues = settings.voiceCues,
)

/** Keeps [VoiceController.options] in step with [settings] as they change, for as long as [scope] lives. */
fun VoiceController.followOptions(settings: Flow<AppSettings?>, scope: CoroutineScope, phone: Boolean = true): Job = scope.launch {
    settings.filterNotNull().map { voiceOptionsOf(it, phone) }.distinctUntilChanged().collect { options = it }
}

/**
 * Plays [cue] to its end on [player], the voice's own channel, so it goes where the voice goes. Never with the
 * microphone open: the room's floor would take it in, and it could pass for speech. A sound that can't play isn't
 * worth stopping the chat for.
 */
internal suspend fun playVoiceCue(player: SpeechPlayer, cue: VoiceCue) {
    val pcm = Channel<ByteArray>(1).apply {
        trySend(cue.pcm)
        close()
    }
    try {
        player.playPcm(VOICE_CUE_SAMPLE_RATE, 1, pcm)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }
}
