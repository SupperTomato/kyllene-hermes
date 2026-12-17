package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.Clock

/** What a voice memo's recording is doing, for the bar over the composer. */
data class VoiceMemoState(
    val recording: Boolean = false,
    /** Slid up to lock: it goes on with the finger lifted, until Stop, Send or ✕. */
    val locked: Boolean = false,
    /** The input levels so far, newest last, for the live waveform; at most [VoiceMemos.WAVE_POINTS]. */
    val levels: List<Float> = emptyList(),
    /** When the recording started (the memos' clock), for its timer. */
    val startedAt: Long = 0,
    /** The last memo was too short to keep, the microphone was busy, or it failed: said once over the composer. */
    val notice: VoiceMemoNotice? = null,
)

enum class VoiceMemoNotice { TooShort, Busy, Failed }

/** What happens to a memo when its recording ends. */
enum class VoiceMemoEnd {
    /** Into the composer's tray (and its words into the draft) to look over before Send. */
    Attach,

    /** Attached and sent as soon as its words are written down. */
    Send,
}

/** A finished voice memo: its audio (WAV) and how long it plays. */
class VoiceMemo(val id: String, val bytes: ByteArray, val mimeType: String, val millis: Long, val end: VoiceMemoEnd, val recordedAt: Long)

/**
 * Voice memos from the composer (Hermes HQ's one-gesture memo, Hermes App's hold-to-record Send): the recording itself
 * goes to the chat as an audio file, not only its words. Held Send starts one ([start]); let go it ends ([finish]),
 * slid back it's thrown away ([cancel]), slid up it's [lock]ed and goes on hands-free. One under [MIN_MS] is dropped as
 * a slip. [busy] says when dictation or a voice chat has the microphone. Each memo goes to [onMemo].
 */
class VoiceMemos(
    private val recorder: VoiceRecorder,
    private val scope: CoroutineScope,
    private val busy: () -> Boolean,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val onMemo: (VoiceMemo) -> Unit,
) {
    private val _state = MutableStateFlow(VoiceMemoState())
    val state: StateFlow<VoiceMemoState> = _state.asStateFlow()

    private var job: Job? = null
    private var ending: VoiceMemoEnd? = null

    /** Starts recording a memo; false when the microphone is taken (dictation, a voice chat, another memo). */
    fun start(): Boolean {
        if (job?.isActive == true) return false
        if (busy()) {
            _state.value = VoiceMemoState(notice = VoiceMemoNotice.Busy)
            return false
        }
        ending = null
        val started = now()
        _state.value = VoiceMemoState(recording = true, startedAt = started)
        job = scope.launch {
            try {
                // Pauses don't end a memo, and nothing heard yet doesn't either: only the finger, or the longest one.
                val recording = recorder.record(
                    VoiceActivity(silenceMs = MAX_MS, idleMs = 0, maxMs = MAX_MS),
                    onLevel = { level ->
                        // A recorder forgets a finish that came while it started: passed on once it listens.
                        if (ending != null) recorder.finish()
                        _state.update { it.copy(levels = (it.levels + level).takeLast(WAVE_POINTS)) }
                    },
                )
                val end = ending ?: VoiceMemoEnd.Attach
                val millis = dictation3WavMillis(recording.bytes).takeIf { it > 0 } ?: (now() - started)
                if (millis < MIN_MS) {
                    _state.value = VoiceMemoState(notice = VoiceMemoNotice.TooShort)
                    return@launch
                }
                _state.value = VoiceMemoState()
                onMemo(VoiceMemo(memoId(started), recording.bytes, recording.mimeType, millis, end, started))
            } catch (e: CancellationException) {
                _state.value = VoiceMemoState()
                throw e
            } catch (_: Exception) {
                _state.value = VoiceMemoState(notice = VoiceMemoNotice.Failed)
            }
        }
        return true
    }

    /** Slid up: it goes on once the finger lifts. */
    fun lock() {
        if (_state.value.recording) _state.update { it.copy(locked = true) }
    }

    /** Ends the recording and keeps it: [end] says whether it's then sent or waits in the tray. */
    fun finish(end: VoiceMemoEnd) {
        if (!_state.value.recording) return
        ending = end
        recorder.finish()
    }

    /** Throws the recording away. */
    fun cancel() {
        job?.cancel()
        job = null
        _state.value = VoiceMemoState()
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    private fun memoId(at: Long) = "memo-$at-${Random.nextInt(0, 1 shl 30).toString(16)}"

    companion object {
        /** Shorter than this, a held Send was a slip: Hermes HQ's 1.0 s rule. */
        const val MIN_MS = 1_000L

        /** The longest memo: five minutes, as Hermes App's. */
        const val MAX_MS = 300_000L
        const val WAVE_POINTS = 48
    }
}

/** How long a WAV plays, from its header; 0 when it isn't one. */
internal fun dictation3WavMillis(wav: ByteArray): Long {
    if (wav.size < 44 || wav.decodeToString(0, 4) != "RIFF" || wav.decodeToString(8, 12) != "WAVE") return 0
    fun int(at: Int) = (wav[at].toInt() and 0xff) or ((wav[at + 1].toInt() and 0xff) shl 8) or
        ((wav[at + 2].toInt() and 0xff) shl 16) or ((wav[at + 3].toInt() and 0xff) shl 24)
    val byteRate = int(28)
    if (byteRate <= 0) return 0
    // The chunks after "fmt ": the data one says how much audio there is.
    var at = 12
    while (at + 8 <= wav.size) {
        val id = wav.decodeToString(at, at + 4)
        val size = int(at + 4)
        if (id == "data") return minOf(size.toLong(), (wav.size - at - 8).toLong()) * 1000L / byteRate
        at += 8 + size + (size and 1)
        if (size < 0) return 0
    }
    return 0
}
