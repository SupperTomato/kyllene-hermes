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
 * The presses push to talk and Talk wait for. A press from before a wait began isn't for it. The press that started
 * a pressed-mode chat records at once, and a switch to Hands-free wakes the wait without counting as a press.
 */
internal class VoiceTalkGate {
    private enum class Signal { Press, HandsFree }
    private val signals = Channel<Signal>(Channel.CONFLATED)
    private var armed = false
    /** Send came before the recorder listened: it's passed on as soon as it does. */
    val sendPending = MutableStateFlow(false)

    fun reset(arm: Boolean) {
        drop()
        armed = arm
        sendPending.value = false
    }

    fun resumeHandsFree() {
        armed = false
        signals.trySend(Signal.HandsFree)
    }

    fun press() {
        signals.trySend(Signal.Press)
    }

    private fun drop() {
        while (signals.tryReceive().isSuccess) Unit
    }

    /** True for the press that starts a pressed-mode chat or a new press, false if it switches to Hands-free. */
    suspend fun awaitPress(handsFree: () -> Boolean, waiting: () -> Unit): Boolean {
        if (armed) {
            armed = false
            sendPending.value = false
            return !handsFree()
        }
        drop()
        if (handsFree()) return false
        waiting()
        while (!handsFree()) {
            if (signals.receive() == Signal.Press) {
                // A Send from the last recording isn't for this one.
                sendPending.value = false
                return true
            }
        }
        return false
    }

    /** Waits for the next press, whatever came before, armed or not: a press over the voice. */
    suspend fun nextPress() {
        drop()
        while (signals.receive() != Signal.Press) Unit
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
    !state.pressToTalk || state.muted -> null
    state.waitingToTalk -> TalkButton.Talk
    state.talking && state.phase == VoicePhase.Listening -> TalkButton.Send
    // Push to talk cuts in with a press; Talk lets the reply play (a press skips it).
    state.inputMode == VoiceInputMode.PushToTalk && (state.phase == VoicePhase.Speaking || state.phase == VoicePhase.Thinking) -> TalkButton.Talk
    else -> null
}

/** Pressed modes still offer Unmute when the microphone was already muted. */
internal fun canMuteVoice(state: VoiceChatState): Boolean = state.phase != VoicePhase.Connecting && (!state.pressToTalk || state.muted)

/** What the label says instead, between presses or while one is recorded; null to say what it always does. */
internal fun talkLabel(state: VoiceChatState): StringResource? = when {
    !state.pressToTalk || state.muted -> null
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
