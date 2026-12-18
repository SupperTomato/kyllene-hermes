package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.VoiceTurnNote
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.PlaybackVolume
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.SpokenLineEnd
import dev.hermeskotlin.core.voice.SpokenLineFacts
import dev.hermeskotlin.core.voice.SpokenLineLeveler
import dev.hermeskotlin.core.voice.StillWorkingSchedule
import dev.hermeskotlin.core.voice.VOICE_CUE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.VoiceMood
import dev.hermeskotlin.core.voice.levelSpokenClip
import dev.hermeskotlin.core.voice.missedLineNote
import dev.hermeskotlin.core.voice.replyMood
import dev.hermeskotlin.core.voice.spokenLineNote
import dev.hermeskotlin.core.voice.stillWorkingTonePcm
import kotlin.concurrent.Volatile
import kotlin.math.log10
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A spoken line kept for Repeat: the PCM it streamed as, or the clips it played as, and its words for the caption. */
internal class KeptVoiceLine(
    val text: String,
    val sampleRate: Int,
    val channels: Int,
    val pcm: List<ByteArray>,
    val clips: List<SpokenAudio>,
)

/**
 * What the voice does with each spoken line on its way to the speaker, beside playing it: levels a quiet one
 * ([SpokenLineLeveler], Settings › Voice), keeps it for Repeat, measures how much of it played and how it ended, and
 * warns once when it starts at a volume near zero ([SpokenVolumeWarning]). From what it measured, the next spoken turn
 * tells the agent what the person didn't hear ([noteForNextTurn]). One per [VoiceController].
 */
internal class VoiceOutputLine(
    private val prefs: () -> AppSettings,
    private val volume: () -> PlaybackVolume?,
    /** A line was kept that Repeat can play. */
    private val onKept: () -> Unit = {},
    private val now: () -> Long = monotonicMillis(),
    /** voice4: the gain a line plays at, read as it begins (adaptive volume; 1 while it's off). */
    private val adaptiveGain: () -> Float = { 1f },
) {
    private var leveler: SpokenLineLeveler? = null
    /** The adaptive gain of the line now ([adaptiveGain]); null at 1, which leaves its bytes as they came. */
    private var gainer: dev.hermeskotlin.core.voice.AdaptiveGain? = null
    private var rate = 0
    private var channels = 1
    private val pcm = ArrayList<ByteArray>()
    private var pcmBytes = 0L
    private val clips = ArrayList<SpokenAudio>()
    /** Audio the line had, in ms; null once a clip of unknown length is in it. */
    private var audioMs: Long? = 0
    @Volatile private var soundSince = -1L
    @Volatile private var playedMs = 0L
    @Volatile private var lineVolume: Float? = null
    private var volumeChecked = false
    private var warned = false
    private var lastEndedAt = -1L
    /** What the gateways said about taking the fuller note, by gateway. */
    private val takesNotes = mutableMapOf<GatewayUrl, Boolean>()

    /** The last line heard whole enough to play again; null before one has. */
    @Volatile var kept: KeptVoiceLine? = null
        private set

    /** How the last line played, until the next spoken turn tells the agent. */
    var last: SpokenLineFacts? = null
        private set

    /** The person played the last line again since the last spoken turn. */
    var replayed = false

    /** The agent heard in this chat that the volume is very low. */
    private var volumeTold = false

    /** A new chat, or a reading: nothing kept from the last, and its volume is looked at again. */
    fun reset() {
        begin()
        kept = null
        last = null
        replayed = false
        volumeTold = false
        warned = false
        lastEndedAt = -1
        SpokenVolumeWarning.dismiss()
    }

    private fun begin() {
        leveler = null
        gainer = runCatching { adaptiveGain() }.getOrDefault(1f).takeIf { it != 1f && it > 0f }?.let { dev.hermeskotlin.core.voice.AdaptiveGain(it) }
        rate = 0
        channels = 1
        pcm.clear()
        pcmBytes = 0
        clips.clear()
        audioMs = 0
        soundSince = -1
        playedMs = 0
        lineVolume = null
        volumeChecked = false
    }

    /** A line streamed as [sampleRate] PCM begins. */
    fun startStream(sampleRate: Int, channels: Int) {
        begin()
        rate = sampleRate
        this.channels = channels.coerceAtLeast(1)
        leveler = if (prefs().voiceLevelQuiet) SpokenLineLeveler(sampleRate, this.channels) else null
    }

    /** [chunk] of the streamed line as it goes to the player: levelled, and kept. */
    fun pcm(chunk: ByteArray): ByteArray {
        val levelled = leveler?.process(chunk) ?: chunk
        val out = gainer?.process(levelled) ?: levelled
        if (pcmBytes + out.size <= MAX_KEPT_BYTES) pcm += out
        pcmBytes += out.size
        return out
    }

    /** A line played as clips begins. */
    fun startClips() = begin()

    /** [audio], a clip of the line, as it goes to the player: levelled where it can be, and kept. */
    fun clip(audio: SpokenAudio): SpokenAudio {
        val levelled = if (prefs().voiceLevelQuiet) runCatching { levelSpokenClip(audio) }.getOrDefault(audio) else audio
        val out = gainer?.let { g -> runCatching { dev.hermeskotlin.core.voice.adaptiveGainClip(levelled, g.gain) }.getOrDefault(levelled) } ?: levelled
        if (clips.sumOf { it.bytes.size.toLong() } + out.bytes.size <= MAX_KEPT_BYTES) clips += out
        audioMs = audioMs?.let { known -> wavMs(out)?.let { known + it } }
        return out
    }

    /** Sound starts coming out, or stops for a moment. */
    fun sound(on: Boolean) {
        val at = now()
        if (on) {
            if (soundSince < 0) soundSince = at
            if (!volumeChecked) {
                volumeChecked = true
                val source = volume()
                val level = source?.spokenVolume()
                lineVolume = level
                // Said once a chat or a reading, the first time a line starts too quietly to hear.
                if (source != null && level != null && level <= LOW && !warned) {
                    warned = true
                    SpokenVolumeWarning.show(source)
                }
            }
        } else if (soundSince >= 0) {
            playedMs += at - soundSince
            soundSince = -1
        }
    }

    /**
     * The line ended, played to the end or not ([played]); [text] is what it said. What's kept of it can be played
     * again; how it played waits for the next spoken turn.
     */
    fun end(played: Boolean, text: String): SpokenLineFacts? {
        sound(false)
        val total = when {
            rate > 0 -> pcmBytes * 1000 / (rate.toLong() * channels * 2)
            else -> audioMs
        }
        val nothing = pcmBytes == 0L && clips.isEmpty()
        if (nothing) return null
        if (pcmBytes in 1..MAX_KEPT_BYTES || clips.isNotEmpty() && pcmBytes == 0L) {
            kept = KeptVoiceLine(text, rate, channels, pcm.toList(), clips.toList())
            onKept()
        }
        val facts = SpokenLineFacts(
            text = text,
            ended = if (played) SpokenLineEnd.Played else SpokenLineEnd.Cut,
            audioMs = total,
            playedMs = if (played) total ?: playedMs else total?.let { minOf(it, playedMs) } ?: playedMs,
            volume = lineVolume,
            levelDb = leveler?.levelDb,
            gainDb = leveler?.gain?.let { 20 * log10(it.toDouble().coerceAtLeast(1e-6)) },
        )
        last = facts
        lastEndedAt = now()
        begin()
        return facts
    }

    /**
     * The chat ended. A line it cut off as it ended was hung up on: remembered for the next chat in [sessionId], whose
     * first spoken turn tells the agent what wasn't heard.
     */
    fun chatEnded(sessionId: String?) {
        val facts = last ?: return
        if (sessionId == null || !prefs().voicePlaybackFeedback) return
        if (facts.ended != SpokenLineEnd.Played && lastEndedAt >= 0 && now() - lastEndedAt <= HANG_UP_MS) {
            MissedSpokenLines.note(sessionId, facts.copy(ended = SpokenLineEnd.HungUp), now())
        }
    }

    /**
     * What the next spoken turn in [sessionId] tells the agent about how its last line played, or null for nothing:
     * `interrupted` for a line not heard to its end (every gateway takes it), and the fuller note where [gateway] takes
     * one ([AudioApi.playbackFeedback], asked once).
     */
    suspend fun noteForNextTurn(audio: AudioApi, gateway: GatewayUrl, profile: String?, sessionId: String?): VoiceTurnNote? {
        val facts = last
        val replayedNow = replayed
        last = null
        replayed = false
        if (!prefs().voicePlaybackFeedback) return null
        val missed = sessionId?.let { MissedSpokenLines.take(it, now()) }
        val parts = listOfNotNull(
            missed?.let(::missedLineNote),
            spokenLineNote(facts, volumeTold, replayedNow).takeIf { it.isNotEmpty() },
        )
        if (facts?.lowVolume == true) volumeTold = true
        val interrupted = facts?.ended == SpokenLineEnd.Cut || missed != null
        if (!interrupted && parts.isEmpty()) return null
        val full = parts.isNotEmpty() && takesNotes.getOrPut(gateway) { runCatching { audio.playbackFeedback(gateway, profile) }.getOrDefault(false) }
        return VoiceTurnNote(interrupted, parts.joinToString(" ").takeIf { full }).takeUnless { it.isEmpty }
    }

    /** The mood [reply] gives the orb, while Settings › Voice › Mood tags is on. */
    fun mood(reply: String): VoiceMood? = if (prefs().voiceMoodTags) replyMood(reply) else null

    companion object {
        /** About two minutes of 24 kHz mono: longer lines aren't kept for Repeat. */
        const val MAX_KEPT_BYTES = 6L * 1024 * 1024
        /** A line cut this close to the chat's end was cut by it. */
        const val HANG_UP_MS = 3_000L
        private const val LOW = dev.hermeskotlin.core.voice.LOW_SPOKEN_VOLUME
    }
}

/** A WAV clip's length in ms; null for any other. */
private fun wavMs(audio: SpokenAudio): Long? {
    val b = audio.bytes
    if (b.size < 44 || b.decodeToString(0, 4) != "RIFF") return null
    fun int(at: Int) = (b[at].toInt() and 0xFF) or (b[at + 1].toInt() and 0xFF shl 8) or (b[at + 2].toInt() and 0xFF shl 16) or (b[at + 3].toInt() and 0xFF shl 24)
    val byteRate = int(28)
    return if (byteRate > 0) (b.size - 44).toLong() * 1000 / byteRate else null
}

/**
 * Lines a voice chat was hung up in the middle of, by stored session, for the next chat in that conversation to offer.
 * Kept in memory only, for a day, for the latest few conversations.
 */
internal object MissedSpokenLines {
    private val missed = LinkedHashMap<String, Pair<SpokenLineFacts, Long>>()

    fun note(sessionId: String, facts: SpokenLineFacts, at: Long) {
        missed.remove(sessionId)
        missed[sessionId] = facts to at
        while (missed.size > LIMIT) missed.remove(missed.keys.first())
    }

    fun take(sessionId: String, at: Long): SpokenLineFacts? {
        val (facts, noted) = missed.remove(sessionId) ?: return null
        return facts.takeIf { at - noted <= KEEP_MS }
    }

    private const val LIMIT = 32
    private const val KEEP_MS = 24 * 3_600_000L
}

/**
 * The warning that a spoken line started at a volume near zero, with what turns it up; one for the whole app, as the
 * speaker is. Shown by [SpokenVolumeNotice].
 */
object SpokenVolumeWarning {
    private val _shown = MutableStateFlow<PlaybackVolume?>(null)
    val shown: StateFlow<PlaybackVolume?> = _shown.asStateFlow()

    fun show(volume: PlaybackVolume) {
        _shown.value = volume
    }

    fun dismiss() {
        _shown.value = null
    }

    /** Turns the volume up, and the warning goes. */
    fun raise() {
        _shown.value?.raiseSpokenVolume()
        dismiss()
    }
}

/** Plays [line] again on [player], as it played the first time. */
internal suspend fun playKeptLine(line: KeptVoiceLine, player: SpeechPlayer, onSound: (Boolean) -> Unit) {
    if (line.pcm.isNotEmpty() && line.sampleRate > 0) {
        val chunks = Channel<ByteArray>(Channel.UNLIMITED)
        line.pcm.forEach { chunks.trySend(it) }
        chunks.close()
        player.playPcm(line.sampleRate, line.channels, chunks, onSound)
    } else {
        for (clip in line.clips) {
            onSound(true)
            try {
                player.play(clip)
            } finally {
                onSound(false)
            }
        }
    }
}

/**
 * Repeat: plays [line] again while the chained chat waits for the person. The microphone is held shut meanwhile
 * (Mute's way, so a listen in flight is dropped and the next waits), and given back after; unmuting by hand stops it.
 */
internal suspend fun repeatSpokenLine(
    line: KeptVoiceLine,
    chat: MutableStateFlow<VoiceChatState>,
    playing: MutableStateFlow<Boolean>,
    player: SpeechPlayer,
) = coroutineScope {
    val wasMuted = chat.value.muted
    chat.update { it.copy(muted = true) }
    // The listen in flight lets go and the chat settles at Listening, muted, before it says it's speaking.
    delay(SETTLE_MS)
    chat.update { it.copy(phase = VoicePhase.Speaking, caption = line.text, captionIsVoice = true, level = 0f, hearing = false) }
    val play = launch {
        playing.value = true
        try {
            playKeptLine(line, player) {}
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A line that won't play again is no reason to stop the chat.
        } finally {
            playing.value = false
        }
    }
    val watch = launch {
        chat.first { !it.muted }
        play.cancel()
    }
    try {
        play.join()
    } finally {
        watch.cancel()
        chat.update { state ->
            val back = if (state.phase == VoicePhase.Speaking) state.copy(phase = VoicePhase.Listening) else state
            if (back.muted && !wasMuted) back.copy(muted = false) else back
        }
    }
}

/** Repeat is offered while the chained chat waits for you, with a line kept to play again. */
internal fun canRepeatNow(state: VoiceChatState): Boolean =
    state.canRepeat && !state.live && state.phase == VoicePhase.Listening && !state.hearing && !state.talking && !state.muted

/**
 * The still-working tone (Settings › Voice): while the agent works and nothing sounds, one soft low tone after a few
 * seconds, then now and then, on the voice's own channel. Marked as the voice playing while it sounds, so the
 * microphone listening over the work doesn't take it for someone talking. Runs until cancelled with the chat.
 */
internal suspend fun stillWorkingTone(
    prefs: () -> AppSettings,
    chat: StateFlow<VoiceChatState>,
    playing: MutableStateFlow<Boolean>,
    player: SpeechPlayer,
    now: () -> Long = monotonicMillis(),
) {
    val schedule = StillWorkingSchedule()
    while (true) {
        delay(TONE_POLL_MS)
        val state = chat.value
        val quiet = prefs().voiceWaitingTone && state.phase == VoicePhase.Thinking && !state.muted && !playing.value
        if (!schedule.due(quiet, now())) continue
        playing.value = true
        try {
            val pcm = Channel<ByteArray>(1).apply {
                trySend(stillWorkingTonePcm)
                close()
            }
            player.playPcm(VOICE_CUE_SAMPLE_RATE, 1, pcm)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            // Not over a reply that started meanwhile, whose voice is playing.
            if (chat.value.phase == VoicePhase.Thinking) playing.value = false
        }
    }
}

private const val SETTLE_MS = 120L
private const val TONE_POLL_MS = 250L
