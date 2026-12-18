package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.voice.VOICE_NARRATION_POLL_MS
import dev.hermeskotlin.core.voice.VoiceAckGate
import dev.hermeskotlin.core.voice.VoiceAckKind
import dev.hermeskotlin.core.voice.VoiceNarrationLine
import dev.hermeskotlin.core.voice.VoiceProgressKind
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.time.TimeSource

/** The tool the turn whose reply starts at message [from] is running now, if any. */
internal fun runningTool(chat: ChatState, from: Int): String? =
    chat.messages.drop(from).filterIsInstance<ChatMessage.Assistant>().flatMap { it.tools }.lastOrNull { it.running }?.name

/**
 * Says what the agent is at while a chained turn runs ([VoiceAckGate]): a short acknowledgement once it goes quiet, then
 * a progress line now and then for a long tool, until the reply is written. Each line goes to [say], which voices it
 * (from cached audio after the first time) and returns once it's said; a line never starts over another.
 */
internal suspend fun narrateTurn(
    state: StateFlow<ChatState>,
    from: Int,
    say: suspend (String) -> Unit,
    clock: () -> Long = monotonicClock(),
    /** voice4: the model's words for a line, or null for the usual ones (Voice4Hooks.progressWords). */
    progressWords: (suspend (VoiceNarrationLine) -> String?)? = null,
) =
    coroutineScope {
        val gate = VoiceAckGate(clock)
        gate.arm()
        var busy = false
        while (isActive && gate.watching) {
            delay(VOICE_NARRATION_POLL_MS)
            val chat = state.value
            val line = gate.tick(runningTool(chat, from), replyText(chat.messages, from).isNotBlank(), busy) ?: continue
            val canned = runCatching { getString(narrationWords(line)) }.getOrNull() ?: narrationEnglish(line)
            busy = true
            launch {
                try {
                    // In Hermes's own words where Settings › Voice has it on; the usual line when the model has none.
                    val words = progressWords?.let { model -> runCatching { model(line) }.getOrNull() } ?: canned
                    say(words)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A line that can't be voiced isn't worth the turn.
                } finally {
                    busy = false
                }
            }
        }
    }

private fun monotonicClock(): () -> Long {
    val origin = TimeSource.Monotonic.markNow()
    return { origin.elapsedNow().inWholeMilliseconds }
}

private fun narrationWords(line: VoiceNarrationLine): StringResource = when (line) {
    is VoiceNarrationLine.Ack -> when (line.kind) {
        VoiceAckKind.Code -> Res.string.port_voice_ack_code
        VoiceAckKind.Default -> Res.string.port_voice_ack_default
        VoiceAckKind.Web -> Res.string.port_voice_ack_web
    }
    is VoiceNarrationLine.Progress -> when (line.kind) {
        VoiceProgressKind.Code -> if (line.later) Res.string.port_voice_progress_code_later else Res.string.port_voice_progress_code
        VoiceProgressKind.Default -> if (line.later) Res.string.port_voice_progress_default_later else Res.string.port_voice_progress_default
        VoiceProgressKind.Read -> if (line.later) Res.string.port_voice_progress_read_later else Res.string.port_voice_progress_read
        VoiceProgressKind.Search -> if (line.later) Res.string.port_voice_progress_search_later else Res.string.port_voice_progress_search
    }
}

/** The line in English, where the catalogue can't be read (host tests). */
internal fun narrationEnglish(line: VoiceNarrationLine): String = when (line) {
    is VoiceNarrationLine.Ack -> when (line.kind) {
        VoiceAckKind.Code -> "Working on it."
        VoiceAckKind.Default -> "One moment."
        VoiceAckKind.Web -> "Checking that now."
    }
    is VoiceNarrationLine.Progress -> when (line.kind) {
        VoiceProgressKind.Code -> if (line.later) "Still working, putting it all together." else "Still on it, working through the details now."
        VoiceProgressKind.Default -> if (line.later) "Still on it, this one takes a little while." else "Still working on it."
        VoiceProgressKind.Read -> if (line.later) "Still reading, pulling out what matters." else "Still researching, reading through the details now."
        VoiceProgressKind.Search -> if (line.later) "Still researching, comparing what I found." else "Still researching, looking through sources now."
    }
}
