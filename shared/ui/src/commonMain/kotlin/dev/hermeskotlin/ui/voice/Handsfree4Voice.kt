package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.connection.*
import dev.hermeskotlin.core.voice.Handsfree4Backchannel
import dev.hermeskotlin.core.voice.Handsfree4BackchannelLedger
import dev.hermeskotlin.core.voice.Handsfree4Hum
import dev.hermeskotlin.core.voice.Handsfree4MemoryReview
import dev.hermeskotlin.core.voice.Handsfree4ReviewLine
import dev.hermeskotlin.core.voice.Handsfree4ReviewOutcome
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VOICE_CUE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.handsfree.Handsfree4Addressing
import dev.hermeskotlin.core.voice.handsfree.Handsfree4Admission
import dev.hermeskotlin.core.voice.handsfree.Handsfree4AsideGate
import dev.hermeskotlin.core.voice.handsfree.Handsfree4AsideJudge
import dev.hermeskotlin.core.voice.handsfree.Handsfree4HeldWhy
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchGate
import dev.hermeskotlin.core.voice.handsfree.VoiceMatchUse
import dev.hermeskotlin.core.voice.handsfree.VoiceMatcher
import dev.hermeskotlin.core.voice.handsfree.handsfree4Names
import dev.hermeskotlin.core.voice.handsfree.voiceMatchSamples
import dev.hermeskotlin.core.voice.handsfree4StripBackchannels
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_handsfree4_held_quiet
import dev.hermeskotlin.ui.resources.port4_handsfree4_held_room
import dev.hermeskotlin.ui.resources.port4_handsfree4_other_voice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform

/**
 * Round 4's hands-free call extras (handsfree4), each behind its own switch in Settings › Voice › Voice chat
 * (Handsfree4Settings) and each a one-line hook in [VoiceController]: the own-voice gate on every line, room asides
 * held back, the "mm-hm" while you talk, and the memory review once the call ends. Nothing here runs while its switch
 * is off. (Quiet notifications during a call is the Android app's own: Handsfree4CallQuietAndroid.)
 */
internal class Handsfree4Hooks(
    private val player: SpeechPlayer,
    private val gate: () -> VoiceMatchGate? = ::appVoiceMatchGate,
    private val matcher: () -> VoiceMatcher? = ::appVoiceMatcher,
    private val judge: () -> Handsfree4AsideJudge? = ::appAsideJudge,
    private val review: suspend (profile: String?, lines: List<Handsfree4ReviewLine>) -> Handsfree4ReviewOutcome = ::appMemoryReview,
    private val now: () -> Long = monotonicMillis(),
) {
    private var asides = Handsfree4AsideGate(30_000)
    private var session: ChatSession? = null
    private var profile: String? = null
    private var firstMessage = 0
    private var ledger = Handsfree4BackchannelLedger()
    private var hums = 0
    /** Watches the chat for turns and replies, for the aside gate's quiet; cancelled as the chat ends. */
    private var watch: Job? = null

    /** A chained voice chat in [session] began: the call's aside gate opens, and its lines are counted from here. */
    fun chatStarted(scope: CoroutineScope, chat: StateFlow<VoiceChatState>, session: ChatSession, profile: String?, options: VoiceOptions) {
        this.session = session
        this.profile = profile
        firstMessage = session.state.value.messages.size
        ledger = Handsfree4BackchannelLedger()
        asides = Handsfree4AsideGate(options.handsfree4.asideQuietSeconds.coerceAtLeast(5) * 1_000L).also { it.started(now()) }
        watch?.cancel()
        watch = null
        if (!options.handsfree4.roomAsides) return
        // A turn running or a reply spoken is the conversation going on: the quiet counts from when it ends.
        val gateNow = asides
        watch = scope.launch {
            var busy = false
            chat.collect { state ->
                val nowBusy = state.phase == VoicePhase.Thinking || state.phase == VoicePhase.Speaking
                if (nowBusy || busy) gateNow.activity(now())
                busy = nowBusy
            }
        }
    }

    // --- The own-voice gate ---

    /** Whether this listen's line is recorded whole and checked before it's written down: on, and a voice print stored. */
    fun checksLine(options: VoiceOptions, held: Boolean): Boolean =
        !held && options.handsfree4.ownVoiceGate && runCatching { matcher()?.enrolled?.value }.getOrNull() == true

    /**
     * Whether [recording] is in the owner's voice; true whenever it isn't checked (off, nothing enrolled, no model, a
     * check that failed). False drops the line on the phone: [onNote] says so.
     */
    suspend fun ownVoice(options: VoiceOptions, recording: Recording, held: Boolean, onNote: (String) -> Unit): Boolean {
        if (!checksLine(options, held)) return true
        val check = gate() ?: return true
        val samples = handsfree4Samples(recording.bytes) ?: return true
        val accepted = withContext(Dispatchers.Default) { runCatching { check.accepts(VoiceMatchUse.Line, samples) }.getOrDefault(true) }
        if (!accepted) onNote(otherVoiceLine())
        return accepted
    }

    // --- Room asides ---

    /**
     * What of [line] goes to Hermes: the line, a held line it claims by Hermes's name, or null when it's held back (an
     * aside), which [onNote] says. Push to talk and Talk ([pressed]) are always for Hermes.
     */
    suspend fun admit(line: String, options: VoiceOptions, pressed: Boolean, onNote: (String) -> Unit): String? {
        val o = options.handsfree4
        if (!o.roomAsides || pressed) return line
        val names = handsfree4Names(profile)
        val named = Handsfree4Addressing.addressed(line, names) || Handsfree4Addressing.bareName(line, names)
        val verdict = if (o.asideJudge && !named) runCatching { judge()?.judge(line, lastReply(), profile) }.getOrNull() else null
        return when (val admission = asides.decide(line, names, verdict, now())) {
            is Handsfree4Admission.Send -> admission.text
            is Handsfree4Admission.Held -> {
                onNote(heldLine(admission.why))
                null
            }
        }
    }

    private fun lastReply(): String? =
        (session?.state?.value?.messages?.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant)?.text

    // --- The "mm-hm" ---

    /** This listen's "mm-hm", or null while it's off (or for push to talk and Talk, which aren't a long hands-free turn). */
    fun mmHm(scope: CoroutineScope, options: VoiceOptions, activity: VoiceActivity, held: Boolean): Handsfree4MmHm? {
        if (!options.handsfree4.backchannel || held) return null
        return Handsfree4MmHm(scope, player, Handsfree4Backchannel(activity.silenceMs, ledger, now)) { hums++ }
    }

    // --- The memory review ---

    /** The chained chat ended: with the review on, what was said in it since [chatStarted] goes to Hermes. */
    fun chatEnded(scope: CoroutineScope, options: VoiceOptions) {
        watch?.cancel()
        watch = null
        val ended = session ?: return
        session = null
        if (!options.handsfree4.memoryReview) return
        val lines = ended.state.value.messages.drop(firstMessage).mapNotNull { message ->
            when (message) {
                is ChatMessage.User -> Handsfree4ReviewLine(true, message.text)
                is ChatMessage.Assistant -> Handsfree4ReviewLine(false, message.text)
                else -> null
            }
        }
        startReview(scope, profile, lines)
    }

    /** A live call ended: with the review on, both sides of what was said go to Hermes. */
    fun liveCallEnded(scope: CoroutineScope, profile: String?, spoken: List<LiveFragment>, options: VoiceOptions) {
        if (!options.handsfree4.memoryReview) return
        startReview(scope, profile, Handsfree4MemoryReview.linesOf(spoken))
    }

    private fun startReview(scope: CoroutineScope, profile: String?, lines: List<Handsfree4ReviewLine>) {
        if (lines.none { it.user }) return
        scope.launch {
            try {
                review(profile, lines)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A review that can't run is simply not run: the call is over either way.
            }
        }
    }
}

/** One listen's "mm-hm": fed the levels and words as they come, it plays a hum where [timer] says. */
internal class Handsfree4MmHm(
    private val scope: CoroutineScope,
    private val player: SpeechPlayer,
    private val timer: Handsfree4Backchannel,
    private val next: () -> Int,
) {
    fun level(level: Float) {
        if (timer.level(level)) {
            val clip = Handsfree4Hum.clip(next())
            scope.launch { playHandsfree4Hum(player, clip) }
        }
    }

    fun words(text: String) = timer.words(text)

    /** [transcript] without the hums the microphone heard back. */
    fun clean(transcript: String): String = handsfree4StripBackchannels(transcript, timer.played)
}

/** Plays [pcm] once; a hum that can't play is no loss. */
private suspend fun playHandsfree4Hum(player: SpeechPlayer, pcm: ByteArray) {
    val chunks = Channel<ByteArray>(1).apply {
        trySend(pcm)
        close()
    }
    try {
        player.playPcm(VOICE_CUE_SAMPLE_RATE, 1, chunks)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }
}

/** A recording's 16 kHz samples for Voice Match: WAV's data chunk, at most the first [maxSeconds]; null for any other form. */
internal fun handsfree4Samples(bytes: ByteArray, maxSeconds: Int = 10): FloatArray? {
    if (bytes.size < 44 || bytes.decodeToString(0, 4) != "RIFF" || bytes.decodeToString(8, 12) != "WAVE") return null
    var at = 12
    while (at + 8 <= bytes.size) {
        val id = bytes.decodeToString(at, at + 4)
        val size = (bytes[at + 4].toInt() and 0xFF) or ((bytes[at + 5].toInt() and 0xFF) shl 8) or
            ((bytes[at + 6].toInt() and 0xFF) shl 16) or ((bytes[at + 7].toInt() and 0xFF) shl 24)
        val start = at + 8
        if (id == "data") {
            val length = minOf(if (size < 0) bytes.size - start else size, bytes.size - start, maxSeconds * 16_000 * 2)
            return voiceMatchSamples(bytes.copyOfRange(start, start + length))
        }
        if (size < 0) return null
        at = start + size + (size and 1)
    }
    return null
}

private fun appVoiceMatchGate(): VoiceMatchGate? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceMatchGate>() }.getOrNull()

private fun appVoiceMatcher(): VoiceMatcher? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceMatcher>() }.getOrNull()

private fun appConnection(): GatewayConnection? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull()

private fun appAsideJudge(): Handsfree4AsideJudge? = appConnection()?.let { Handsfree4AsideJudge.over(it) }

private suspend fun appMemoryReview(profile: String?, lines: List<Handsfree4ReviewLine>): Handsfree4ReviewOutcome {
    val connection = appConnection() ?: return Handsfree4ReviewOutcome.NotConnected
    return Handsfree4MemoryReview.run(connection, profile, lines)
}

/** Why a line was held back, and how to send it. English where the catalogue can't be read. */
internal suspend fun heldLine(why: Handsfree4HeldWhy): String = when (why) {
    Handsfree4HeldWhy.Room -> runCatching { getString(Res.string.port4_handsfree4_held_room) }.getOrNull()
        ?: "That sounded meant for someone else, so it wasn’t sent. Say “Hermes” within 10 seconds to send it."
    Handsfree4HeldWhy.Quiet -> runCatching { getString(Res.string.port4_handsfree4_held_quiet) }.getOrNull()
        ?: "After a quiet spell, start with “Hermes”. Say “Hermes” within 10 seconds to send that."
}

/** A line in another voice was dropped. English where the catalogue can't be read. */
internal suspend fun otherVoiceLine(): String = runCatching { getString(Res.string.port4_handsfree4_other_voice) }.getOrNull()
    ?: "That didn’t sound like your voice, so it stayed on the phone."
