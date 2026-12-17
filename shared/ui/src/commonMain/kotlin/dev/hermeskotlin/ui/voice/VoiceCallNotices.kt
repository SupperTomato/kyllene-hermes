package dev.hermeskotlin.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.voice.VoiceCallNotice
import dev.hermeskotlin.core.voice.VoiceKeepAlive
import dev.hermeskotlin.core.voice.tokensPerSecond
import dev.hermeskotlin.core.voice.voiceCallContextPercent
import dev.hermeskotlin.core.voice.voiceCallDetail
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.getString
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** How often the call's notification is rewritten at most, so it doesn't flicker as a reply streams. */
private const val NOTICE_EVERY_MS = 2_000L

/**
 * Keeps the voice chat's ongoing notification in step with the chat ([VoiceKeepAlive.show]) until cancelled: its
 * state line (or the tool at work), the turn's tokens in and out with their pace, how full the context is, Mute, and
 * a clock from [startedAt]. A live call's tokens are the vendor's to count, so it shows none.
 */
internal suspend fun showVoiceCallNotices(
    chat: StateFlow<VoiceChatState>,
    session: StateFlow<ChatState>,
    keepAlive: VoiceKeepAlive,
    startedAt: Long,
    /** Settings › Voice › Captions in the call notification, read as each notice is made. */
    captions: () -> Boolean = { false },
) {
    var turnStarted: TimeMark? = null
    combine(chat, session) { voice, state -> voice to state }
        .map { (voice, state) ->
            // The pace counts from when the turn got going.
            if (state.running && turnStarted == null) turnStarted = TimeSource.Monotonic.markNow()
            if (!state.running) turnStarted = null
            val turn = if (voice.live) null else state.usage?.let { now -> state.turnStartUsage?.let { now - it } }
            val seconds = turnStarted?.elapsedNow()?.inWholeMilliseconds?.div(1000.0) ?: 0.0
            voiceCallNotice(voice, turn?.takeIf { state.running || it.any }, turn?.let { tokensPerSecond(it.output, seconds) }, voiceCallContextPercent(state.usage), startedAt)
                .copy(caption = if (captions()) voiceCallCaption(voice) else null)
        }
        .distinctUntilChanged()
        .conflate()
        .collect { notice ->
            keepAlive.show(notice)
            delay(NOTICE_EVERY_MS)
        }
}

/** The notice for [voice] as it is now, in the app's words. */
private suspend fun voiceCallNotice(
    voice: VoiceChatState,
    turn: dev.hermeskotlin.core.chat.TurnUsage?,
    perSecond: Int?,
    contextPercent: Int?,
    startedAt: Long,
): VoiceCallNotice {
    val inOut = getString(Res.string.port_voice_call_tokens)
    val speed = getString(Res.string.port_voice_call_speed)
    return VoiceCallNotice(
        line = voiceCallLine(voice),
        detail = voiceCallDetail(turn, perSecond, inOut = { i, o -> inOut.replace("%1\$s", i).replace("%2\$s", o) }, speed = { speed.replace("%1\$d", it.toString()) }),
        context = contextPercent?.let { getString(Res.string.port_voice_call_context, "$it%") },
        muted = voice.muted,
        canMute = canMuteVoice(voice),
        muteAction = getString(if (voice.muted) Res.string.voice_unmute else Res.string.voice_mute),
        startedAt = startedAt,
    )
}

/** The call's line: muted, the tool at work, waiting for a press, or what the chat is doing. */
private suspend fun voiceCallLine(voice: VoiceChatState): String = when {
    voice.muted -> getString(Res.string.voice_muted)
    voice.working != null -> voice.working
    voice.waitingToTalk -> getString(Res.string.port_voice_ready)
    else -> when (voice.phase) {
        VoicePhase.Connecting -> getString(Res.string.voice_connecting)
        VoicePhase.Listening -> getString(Res.string.voice_listening)
        VoicePhase.Transcribing -> getString(Res.string.voice_transcribing)
        VoicePhase.Thinking -> getString(Res.string.voice_thinking)
        VoicePhase.Speaking -> getString(Res.string.voice_speaking)
        VoicePhase.Off -> getString(Res.string.voice_chat)
    }
}

/** The call's notification was tapped: the voice screen comes back over the chat. Main thread. */
object VoiceCallTaps {
    internal val taps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun tap() {
        taps.tryEmit(Unit)
    }
}

/** Unfolds the voice screen ([unfold]) when the call's notification is tapped while [voiceOn]. */
@Composable
internal fun UnfoldVoiceOnCallTap(voiceOn: Boolean, unfold: () -> Unit) {
    val on by rememberUpdatedState(voiceOn)
    val unfolding by rememberUpdatedState(unfold)
    LaunchedEffect(Unit) { VoiceCallTaps.taps.collect { if (on) unfolding() } }
}
