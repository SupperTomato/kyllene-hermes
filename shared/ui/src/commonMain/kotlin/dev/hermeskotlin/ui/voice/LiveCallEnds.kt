package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.LiveCalls3Settings
import dev.hermeskotlin.core.voice.LiveCallSound
import dev.hermeskotlin.core.voice.LiveCallSpan
import dev.hermeskotlin.core.voice.LiveCallSpans
import dev.hermeskotlin.core.voice.LiveCallSummary
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.LiveTaskChats
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VOICE_CUE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.liveCallRecordText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/* How a live call starts and ends for round 3: its tasks, its sounds, and what's kept of it afterwards. */

private var spansLoaded = false

/** Reads this device's call spans once, from the app's store (none without one: tests, previews). */
internal suspend fun loadLiveCallSpans() {
    if (spansLoaded) return
    spansLoaded = true
    val store = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<dev.hermeskotlin.core.storage.KeyValueStore>() }.getOrNull() ?: return
    runCatching { LiveCallSpans.load(store) }
}

/** Now, in epoch seconds. */
internal fun liveCallNowSeconds(): Long = Clock.System.now().epochSeconds

/** The call's task desk when Settings › Voice has parallel tasks on and the app can open task chats; else null. */
internal fun liveTaskDeskFor(settings: LiveCalls3Settings?, gateway: GatewayUrl, profile: String?, now: () -> Long): LiveTaskDesk? {
    if (settings?.parallelTasks != true) return null
    val chats = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LiveTaskChats>() }.getOrNull() ?: return null
    return LiveTaskDesk(open = { chats.open(gateway, profile) }, now = now)
}

/** The notes of each of a live call's sounds: a fall for a lost link, a rise once it's back; a blip and a chime for tasks. */
internal fun liveCallNotes(sound: LiveCallSound): List<Double> = when (sound) {
    LiveCallSound.LinkDown -> listOf(659.0, 523.0, 392.0)
    LiveCallSound.LinkBack -> listOf(392.0, 523.0, 659.0)
    LiveCallSound.TaskStarted -> listOf(784.0)
    LiveCallSound.TaskResult -> listOf(659.0, 988.0)
}

/** [sound] as 16-bit mono PCM at [VOICE_CUE_SAMPLE_RATE], soft sines like the voice chat's own cues. */
internal fun liveCallTone(sound: LiveCallSound): ByteArray {
    val notes = liveCallNotes(sound)
    val noteSamples = VOICE_CUE_SAMPLE_RATE * TONE_NOTE_MS / 1000
    val fadeSamples = VOICE_CUE_SAMPLE_RATE * TONE_FADE_MS / 1000
    val pcm = ByteArray(notes.size * noteSamples * 2)
    var at = 0
    for (frequency in notes) {
        for (i in 0 until noteSamples) {
            val fade = minOf(1.0, minOf(i, noteSamples - 1 - i).toDouble() / fadeSamples)
            val sample = (kotlin.math.sin(2 * kotlin.math.PI * frequency * i / VOICE_CUE_SAMPLE_RATE) * fade * TONE_AMPLITUDE).toInt()
            pcm[at++] = sample.toByte()
            pcm[at++] = (sample shr 8).toByte()
        }
    }
    return pcm
}

/** Plays [sound] to its end on [player]; a sound that can't play isn't worth stopping the call for. */
internal suspend fun playLiveCallTone(player: SpeechPlayer, sound: LiveCallSound) {
    val pcm = Channel<ByteArray>(1).apply {
        trySend(liveCallTone(sound))
        close()
    }
    try {
        player.playPcm(VOICE_CUE_SAMPLE_RATE, 1, pcm)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
    }
}

private const val TONE_NOTE_MS = 90
private const val TONE_FADE_MS = 12
private const val TONE_AMPLITUDE = 7_000.0

/**
 * What's kept of a call that ended: its span, for the chat's markers, and, with Settings › Voice › Keep calls in the
 * chat on, its words as one marked message queued behind anything running, so it never stops a turn.
 */
internal fun keepLiveCall(
    scope: CoroutineScope,
    session: ChatSession,
    summary: LiveCallSummary?,
    startedAt: Long,
    spoken: List<LiveFragment>,
    settings: LiveCalls3Settings?,
) {
    summary ?: return
    val end = startedAt + summary.durationMs / 1000
    scope.launch {
        loadLiveCallSpans()
        LiveCallSpans.add(LiveCallSpan(startedAt, end))
        if (settings?.keepInChat == true) {
            val record = liveCallRecordText(summary.durationMs, startedAt, spoken) ?: return@launch
            runCatching { session.submit(record, queue = true) }
        }
    }
}
