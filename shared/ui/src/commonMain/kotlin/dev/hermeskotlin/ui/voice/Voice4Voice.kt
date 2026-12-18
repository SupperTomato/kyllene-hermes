package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceLock
import dev.hermeskotlin.core.voice.MicFallbackReport
import dev.hermeskotlin.core.voice.OutputPriming
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceNarrationLine
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_voice4_heard_only_noise
import dev.hermeskotlin.ui.resources.port4_voice4_phone_mic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform

/**
 * A voice chat's round-4 speech extras, each switched in Settings › Voice (Voice4Settings) and each a one-line hook in
 * [VoiceController]: the "heard only noise" hint for Whisper's phantoms, the note that a silent headset microphone was
 * left for the phone's own, priming the output while locked, model-written digests and progress, and the reply's
 * adaptive gain. Nothing here runs while its switch is off.
 */
internal class Voice4Hooks(
    private val player: SpeechPlayer,
    private val deviceLock: DeviceLock,
) {
    private var primeWatch: Job? = null

    // --- Whisper's phantoms (item 1) and the silent headset microphone (item 3) ---

    /** How many transcripts the engines have dropped so far, to compare after a listen. */
    fun noiseMark(audio: AudioApi): Int = audio.droppedNoise()

    /** The hint for a listen whose transcript was dropped as Whisper's phantom since [mark]; null for any other. */
    suspend fun heardOnlyNoise(audio: AudioApi, mark: Int, transcript: String): String? =
        if (transcript.isBlank() && audio.droppedNoise() != mark) heardOnlyNoiseLine() else null

    /** The note for a recorder that just left a silent headset microphone for the phone's own; null otherwise. */
    suspend fun phoneMicNote(recorder: VoiceRecorder): String? =
        if ((recorder as? MicFallbackReport)?.takeSwitchedToPhoneMic() == true) phoneMicLine() else null

    // --- Priming the output while locked (item 2) ---

    /**
     * Once the reply of the turn sent at [from] lands (its first words), and the phone is locked, silence plays on the
     * reply's stream until its first audio ([OutputPriming]); it stops with the next turn or the chat, whichever first.
     */
    fun primeWhenReplyLands(scope: CoroutineScope, state: StateFlow<ChatState>, from: Int, options: VoiceOptions) {
        primeWatch?.cancel()
        primeWatch = null
        val primer = player as? OutputPriming ?: return
        if (!options.voice4.primeLockedOutput) return
        primeWatch = scope.launch {
            try {
                state.first { replyText(it.messages, from).isNotBlank() }
                if (deviceLock.locked()) primer.primeReply()
                awaitCancellation()
            } finally {
                primer.stopPriming()
            }
        }
    }

    /** The turn is over, or the next listen begins: no silence plays on. */
    fun stopPriming() {
        primeWatch?.cancel()
        primeWatch = null
        (player as? OutputPriming)?.stopPriming()
    }

}

/** The hint a voice chat shows when Whisper heard only noise. English where the catalogue can't be read. */
internal suspend fun heardOnlyNoiseLine(): String = runCatching { getString(Res.string.port4_voice4_heard_only_noise) }.getOrNull()
    ?: "Only noise was heard, so nothing was sent. Say it again."

/** The note a voice chat shows when the earphones' microphone sent only silence. English where the catalogue can't be read. */
internal suspend fun phoneMicLine(): String = runCatching { getString(Res.string.port4_voice4_phone_mic) }.getOrNull()
    ?: "Your earphones’ microphone sent only silence, so Luna switched to the phone’s microphone."
