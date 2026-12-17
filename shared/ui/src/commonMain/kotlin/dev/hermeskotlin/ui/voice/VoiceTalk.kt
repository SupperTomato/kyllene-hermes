package dev.hermeskotlin.ui.voice

import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.StringResource

/*
 * Push to talk and Talk: the chained voice chat listens only between a press on its button (the mic on the panel, the
 * earphones' or the car's button) and the press that sends, however long the pauses, so road noise or wind can't send
 * anything or cut in. Push to talk takes a press over Hermes too: the voice holds and what's said cuts in. Talk records
 * one request at a time, never listens over the reply, and waits at Ready, its audio let go, for the next press.
 */

/** A recording that ends only when it's sent: no pause ends it, nor silence; [TALK_MAX_MS] keeps it from running on for good. */
internal fun talkActivity(activity: VoiceActivity): VoiceActivity = activity.copy(silenceMs = Long.MAX_VALUE, idleMs = 0, maxMs = TALK_MAX_MS)

/** The longest one press-held recording runs when the second press doesn't come. */
internal const val TALK_MAX_MS = 10 * 60_000L

/**
 * The presses push to talk and Talk wait for. [awaitPress] waits for the next one; a press from before the wait began
 * isn't for it ([drop]). The press that started the chat records at once ([arm]).
 */
internal class VoiceTalkGate {
    private val presses = Channel<Unit>(Channel.CONFLATED)
    private var armed = false
    /** Send came before the recorder listened: it's passed on as soon as it does. */
    val sendPending = MutableStateFlow(false)

    fun arm() {
        drop()
        armed = true
        sendPending.value = false
    }

    fun press() {
        presses.trySend(Unit)
    }

    fun drop() {
        while (presses.tryReceive().isSuccess) Unit
    }

    /** True at once for the chat's first listen; otherwise waits for a press. [waiting] runs only when it does wait. */
    suspend fun awaitPress(waiting: () -> Unit = {}) {
        if (armed) {
            armed = false
            sendPending.value = false
            return
        }
        drop()
        waiting()
        presses.receive()
        // A Send from the last recording isn't for this one.
        sendPending.value = false
    }

    /** Waits for the next press, whatever came before, armed or not: a press over the voice. */
    suspend fun nextPress() {
        drop()
        presses.receive()
        sendPending.value = false
    }

    /** True once Send is asked for; it's taken, so it's told once. */
    fun takeSend(): Boolean = sendPending.value.also { if (it) sendPending.value = false }
}

/** The chained chat listens only between presses: push to talk or Talk, not a live call. */
internal val VoiceChatState.pressToTalk: Boolean get() = !live && inputMode != VoiceInputMode.Automatic

/** What the panel's talk button does now: talk (or talk over Hermes), or send what's been said. */
internal enum class TalkButton(val label: StringResource, val icon: ImageVector) {
    Talk(Res.string.port_voice_talk, Lucide.Mic),
    Send(Res.string.port_voice_send, Lucide.ArrowUp),
}

internal fun talkButton(state: VoiceChatState): TalkButton? = when {
    !state.pressToTalk -> null
    state.waitingToTalk -> TalkButton.Talk
    state.talking && state.phase == VoicePhase.Listening -> TalkButton.Send
    // Push to talk cuts in with a press; Talk lets the reply play (a press skips it).
    state.inputMode == VoiceInputMode.PushToTalk && (state.phase == VoicePhase.Speaking || state.phase == VoicePhase.Thinking) -> TalkButton.Talk
    else -> null
}

/** Mute in a call from the start, and in the hands-free chat once it listens; press to talk has no open microphone to mute. */
internal fun canMuteVoice(state: VoiceChatState): Boolean = state.phase != VoicePhase.Connecting && !state.pressToTalk

/** What the label says instead, between presses or while one is recorded; null to say what it always does. */
internal fun talkLabel(state: VoiceChatState): StringResource? = when {
    !state.pressToTalk -> null
    state.waitingToTalk -> Res.string.port_voice_ready
    else -> null
}

/** What the hint says instead in press-to-talk modes; null for the usual hint. */
internal fun talkHint(state: VoiceChatState): StringResource? = when {
    !state.pressToTalk || state.muted -> null
    state.waitingToTalk -> Res.string.port_voice_hint_ready
    talkButton(state) == TalkButton.Send -> Res.string.port_voice_hint_tap_send
    talkButton(state) == TalkButton.Talk -> Res.string.port_voice_hint_tap_to_talk_over
    else -> null
}
