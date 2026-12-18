package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AdaptiveReplyVolume
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.DeviceLock
import dev.hermeskotlin.core.voice.MicFallbackReport
import dev.hermeskotlin.core.voice.NarrationInput
import dev.hermeskotlin.core.voice.NarrationKind
import dev.hermeskotlin.core.voice.OutputPriming
import dev.hermeskotlin.core.voice.RoomNoiseTracker
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenNarrator
import dev.hermeskotlin.core.voice.VoiceNarrationLine
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.digestWorthy
import dev.hermeskotlin.core.voice.voice4MinuteOfDay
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
    private val narrator: () -> SpokenNarrator? = ::appNarrator,
    now: () -> Long = monotonicMillis(),
    private val minuteOfDay: () -> Int = ::voice4MinuteOfDay,
) {
    /** The room's noise, from the levels the chat's listening already measures (only with adaptive volume on). */
    val roomNoise = RoomNoiseTracker(now)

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

    // --- Adaptive reply volume (item 6) ---

    /** One listening frame's level, for the room's noise; nothing while adaptive volume is off. */
    fun observeLevel(options: VoiceOptions, level: Float, speech: Boolean, appSound: Boolean) {
        if (options.voice4.adaptiveReplyVolume) roomNoise.observe(level, speech, appSound)
    }

    /** The gain the next spoken line plays at: 1 while adaptive volume is off. */
    fun replyGain(prefs: AppSettings): Float =
        if (!prefs.voice4.adaptiveReplyVolume) 1f else AdaptiveReplyVolume.linear(AdaptiveReplyVolume.gainDb(minuteOfDay(), roomNoise.floor))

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

    // --- Spoken digests and progress (item 5) ---

    /** A digest replaces reading the reply as it's written: the reply's voice then waits for the whole of it. */
    fun digests(options: VoiceOptions): Boolean = options.voice4.spokenDigest

    /** The spoken digest of the turn's reply (sent at [from]), or null to read it as before. */
    suspend fun digest(chat: ChatState, from: Int, profile: String?, options: VoiceOptions): String? {
        if (!options.voice4.spokenDigest) return null
        val reply = (chat.messages.drop(from).lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant)?.text ?: return null
        if (!runCatching { digestWorthy(reply) }.getOrDefault(false)) return null
        return narrator()?.narrate(NarrationInput(NarrationKind.Final, request = requestOf(chat, from), text = reply), profile)
    }

    /**
     * The model-written words for a progress line of the turn sent at [from], or null for the usual line; null as a
     * whole while it's off. A few calls a turn at most, each told what was said already.
     */
    fun progressWords(state: StateFlow<ChatState>, from: Int, profile: String?, options: VoiceOptions): (suspend (VoiceNarrationLine) -> String?)? {
        if (!options.voice4.spokenProgressFromModel) return null
        val said = ArrayList<String>()
        var calls = 0
        return words@{ line ->
            if (line !is VoiceNarrationLine.Progress || calls >= SpokenNarrator.MAX_PROGRESS_CALLS) return@words null
            calls++
            val chat = state.value
            val turn = chat.messages.drop(from).filterIsInstance<ChatMessage.Assistant>()
            val thinking = turn.lastOrNull()?.let { (it.reasoning.takeLast(2_500) + " " + it.commentary.takeLast(3).joinToString(" ")).trim() }
            val tools = turn.flatMap { it.tools }.map { tool -> listOfNotNull(tool.name, tool.detail ?: tool.summary).joinToString(": ") }
            narrator()?.narrate(NarrationInput(NarrationKind.Progress, requestOf(chat, from), thinking, tools, said.toList()), profile)?.also { said += it }
        }
    }

    /** A short alert naming the approval the agent waits on, or null for the usual line alone. */
    suspend fun approvalAlert(chat: ChatState, request: InputRequest.Approval, from: Int, profile: String?, options: VoiceOptions): String? {
        if (!options.voice4.spokenProgressFromModel) return null
        val text = listOf(request.description, request.command).filter { it.isNotBlank() }.joinToString(": ")
        return narrator()?.narrate(NarrationInput(NarrationKind.Prompt, requestOf(chat, from), text), profile)
    }

    private fun requestOf(chat: ChatState, from: Int): String? =
        (chat.messages.take(from).lastOrNull { it is ChatMessage.User } as? ChatMessage.User)?.text
}

/** The app's narrator, over its gateway connection; null in previews and tests without the app. */
private fun appNarrator(): SpokenNarrator? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull()?.let { SpokenNarrator.over(it) }

/** The hint a voice chat shows when Whisper heard only noise. English where the catalogue can't be read. */
internal suspend fun heardOnlyNoiseLine(): String = runCatching { getString(Res.string.port4_voice4_heard_only_noise) }.getOrNull()
    ?: "Only noise was heard, so nothing was sent. Say it again."

/** The note a voice chat shows when the earphones' microphone sent only silence. English where the catalogue can't be read. */
internal suspend fun phoneMicLine(): String = runCatching { getString(Res.string.port4_voice4_phone_mic) }.getOrNull()
    ?: "Your earphones’ microphone sent only silence, so Luna switched to the phone’s microphone."
