package dev.hermeskotlin.ui.sensitivecontrol

import dev.hermeskotlin.core.settings.SensitiveTalkKeyButton
import dev.hermeskotlin.core.settings.SensitiveTalkKeyGestureKind

/*
 * The talk key (R3-20-2, after hrideshmg/iris' KeySnifferService; reimplemented, it has no licence): a volume key held,
 * or pressed twice, in any app talks to Hermes through the phone's voice chat, as the watch's push-to-talk remote does.
 * An accessibility service can only take a key event or leave it, never hand it on later: so the key's press is taken,
 * and once it turns out to be a short press, the volume is changed as the press would have ([SensitiveKeyStep.Volume]).
 * Pure, driven by the service's key events and one timer.
 */

/** Android's key codes for the two volume keys. */
fun sensitiveTalkKeyCode(button: SensitiveTalkKeyButton): Int = when (button) {
    SensitiveTalkKeyButton.VolumeUp -> 24
    SensitiveTalkKeyButton.VolumeDown -> 25
}

/** What a key event (or the timer) asks the service to do. */
enum class SensitiveKeyStep {
    /** Start talking: the remote went down. */
    TalkDown,

    /** Stop and send: the remote came up. */
    TalkUp,

    /** It was an ordinary short press: change the volume as it would have. */
    Volume,
}

/** [consume]: the key event is taken (not passed on). [steps]: what to do now. [timerAtMs]: when to call [SensitiveTalkKeyGesture.onTimer] (null: none needed; any earlier one is void). */
data class SensitiveKeyDecision(val consume: Boolean, val steps: List<SensitiveKeyStep> = emptyList(), val timerAtMs: Long? = null)

/**
 * The gesture on the one key: [kind] Hold (hold [holdMs] to talk, let go to send) or DoublePress (two presses within
 * [gapMs] to talk, one more to send). Talking stops by itself after [maxTalkMs], in case the key's release never
 * arrives (the screen went off mid-press). Main thread only.
 */
class SensitiveTalkKeyGesture(
    private val kind: SensitiveTalkKeyGestureKind,
    private val holdMs: Long = 450,
    private val gapMs: Long = 350,
    private val maxTalkMs: Long = 120_000,
) {
    private enum class State { Idle, Pressed, Talking, FirstUp, SecondDown, Latched, Stopping }

    private var state = State.Idle
    private var deadline = Long.MAX_VALUE

    /** Talking now (the remote is down). */
    val talking: Boolean get() = state == State.Talking || state == State.SecondDown || state == State.Latched

    /** The key went [down] (with [repeat] repeats so far) at [timeMs]. */
    fun onKey(down: Boolean, repeat: Int, timeMs: Long): SensitiveKeyDecision = when (kind) {
        SensitiveTalkKeyGestureKind.Hold -> hold(down, repeat, timeMs)
        SensitiveTalkKeyGestureKind.DoublePress -> double(down, repeat, timeMs)
    }

    private fun hold(down: Boolean, repeat: Int, timeMs: Long): SensitiveKeyDecision {
        if (down) {
            if (repeat > 0 || state != State.Idle) return SensitiveKeyDecision(consume = true, timerAtMs = deadlineOrNull())
            state = State.Pressed
            return at(timeMs + holdMs)
        }
        return when (state) {
            State.Pressed -> idle(SensitiveKeyStep.Volume)
            State.Talking -> idle(SensitiveKeyStep.TalkUp)
            // A release after talking timed out: its press was taken, so is its release.
            else -> idle()
        }
    }

    private fun double(down: Boolean, repeat: Int, timeMs: Long): SensitiveKeyDecision {
        if (down) {
            if (repeat > 0) return SensitiveKeyDecision(consume = true, timerAtMs = deadlineOrNull())
            return when (state) {
                State.Idle -> {
                    state = State.Pressed
                    SensitiveKeyDecision(consume = true)
                }
                State.FirstUp -> {
                    state = State.SecondDown
                    at(timeMs + maxTalkMs, SensitiveKeyStep.TalkDown)
                }
                State.Latched -> {
                    state = State.Stopping
                    SensitiveKeyDecision(consume = true, steps = listOf(SensitiveKeyStep.TalkUp))
                }
                else -> SensitiveKeyDecision(consume = true, timerAtMs = deadlineOrNull())
            }
        }
        return when (state) {
            State.Pressed -> {
                state = State.FirstUp
                at(timeMs + gapMs)
            }
            State.SecondDown -> {
                state = State.Latched
                SensitiveKeyDecision(consume = true, timerAtMs = deadlineOrNull())
            }
            State.Stopping -> idle()
            else -> idle()
        }
    }

    /** The timer asked for came due at [timeMs]. */
    fun onTimer(timeMs: Long): SensitiveKeyDecision {
        if (timeMs < deadline) return SensitiveKeyDecision(consume = false, timerAtMs = deadlineOrNull())
        return when (state) {
            State.Pressed -> if (kind == SensitiveTalkKeyGestureKind.Hold) {
                state = State.Talking
                at(timeMs + maxTalkMs, SensitiveKeyStep.TalkDown)
            } else {
                idle()
            }
            // No second press in time: it was one press, which changes the volume.
            State.FirstUp -> idle(SensitiveKeyStep.Volume)
            State.Talking, State.SecondDown, State.Latched -> idle(SensitiveKeyStep.TalkUp)
            else -> idle()
        }
    }

    /** The service stopped or the setting changed: talking stops (and sends what was said), nothing waits. */
    fun reset(): List<SensitiveKeyStep> {
        val wasTalking = talking
        state = State.Idle
        deadline = Long.MAX_VALUE
        return if (wasTalking) listOf(SensitiveKeyStep.TalkUp) else emptyList()
    }

    private fun at(time: Long, vararg steps: SensitiveKeyStep): SensitiveKeyDecision {
        deadline = time
        return SensitiveKeyDecision(consume = true, steps = steps.toList(), timerAtMs = time)
    }

    private fun idle(vararg steps: SensitiveKeyStep): SensitiveKeyDecision {
        state = State.Idle
        deadline = Long.MAX_VALUE
        return SensitiveKeyDecision(consume = true, steps = steps.toList())
    }

    private fun deadlineOrNull(): Long? = deadline.takeIf { it != Long.MAX_VALUE }
}
