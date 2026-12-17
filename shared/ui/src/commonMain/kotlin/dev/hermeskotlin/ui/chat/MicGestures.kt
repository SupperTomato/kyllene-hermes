package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Square
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.DictationState
import org.jetbrains.compose.resources.stringResource

/**
 * The composer mic's touches with Settings › Voice › Mic gestures on: the recording starts as the finger lands. Held and
 * let go, it finishes (push to talk); a quick tap leaves it running, and the next tap finishes it; a second tap
 * straight after the first opens a hands-free voice chat instead. Time is the caller's, in milliseconds.
 */
internal class MicGesture(private val holdMs: Long = HOLD_MS, private val doubleTapMs: Long = DOUBLE_TAP_MS) {
    enum class Action { None, Start, Finish, VoiceChat }

    private var pressedAt = -1L
    private var startedByPress = false
    private var finishOnRelease = false
    /** When the tap that left the dictation running was let go; -1 when none is. */
    private var tappedAt = -1L

    /** A finger landed at [now]; [recording] is whether a dictation is running, [voiceChat] whether one can open. */
    fun down(now: Long, recording: Boolean, voiceChat: Boolean): Action {
        pressedAt = now
        startedByPress = false
        finishOnRelease = false
        val tapped = tappedAt
        tappedAt = -1
        if (tapped >= 0 && now - tapped <= doubleTapMs && voiceChat) return Action.VoiceChat
        if (recording) {
            finishOnRelease = true
            return Action.None
        }
        startedByPress = true
        return Action.Start
    }

    /** The finger let go at [now] (or slid off, or the touch was taken away). */
    fun up(now: Long): Action {
        if (pressedAt < 0) return Action.None
        val held = now - pressedAt
        pressedAt = -1
        if (finishOnRelease) {
            finishOnRelease = false
            return Action.Finish
        }
        if (!startedByPress) return Action.None
        startedByPress = false
        if (held >= holdMs) return Action.Finish
        tappedAt = now
        return Action.None
    }

    /** The dictation ended some other way (its pause, an error): a tap now starts a new one. */
    fun reset() {
        tappedAt = -1
    }

    /**
     * The held press slid up to lock (Dictation3Slide) or back to throw the recording away: letting go does nothing
     * more. Locked, it goes on as a tapped one does, and the next tap finishes it.
     */
    fun slid() {
        startedByPress = false
        finishOnRelease = false
        tappedAt = -1
    }

    companion object {
        const val HOLD_MS = 350L
        const val DOUBLE_TAP_MS = 350L
    }
}

/**
 * The composer's mic with gestures ([MicGesture]): [onToggle] starts a dictation, [onFinish] ends the one running,
 * [onVoiceChat] (null where none can open now) opens a voice chat, which lets the dictation just started go.
 */
@Composable
internal fun MicGestureButton(
    state: DictationState,
    enabled: Boolean,
    onToggle: () -> Unit,
    onFinish: () -> Unit,
    onVoiceChat: (() -> Unit)?,
    /** Throws the dictation away: a hold slid back past the line, or let go on the ✕ (Dictation3Slide); null: no slides. */
    onCancel: (() -> Unit)? = null,
) {
    val disc: Dp = if (isDesktop) 30.dp else 36.dp
    if (state.transcribing) {
        Box(Modifier.size(MinTouchTarget), contentAlignment = Alignment.Center) {
            Box(Modifier.size(disc).background(Theme[colors][surface3], CircleShape), contentAlignment = Alignment.Center) {
                Spinner(Modifier.size(16.dp))
            }
        }
        return
    }
    val gesture = remember { MicGesture() }
    val recording = state.recording
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val recordingNow by rememberUpdatedState(recording)
    val toggle by rememberUpdatedState(onToggle)
    val finish by rememberUpdatedState(onFinish)
    val voiceChat by rememberUpdatedState(onVoiceChat)
    val cancel by rememberUpdatedState(onCancel)
    // A hold slid back cancels, slid up locks (Dictation3Slide); what the hints show meanwhile.
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slide = remember(density, rtl) {
        Dictation3Slide(with(density) { DICT3_CANCEL_DISTANCE.toPx() }, with(density) { DICT3_LOCK_DISTANCE.toPx() }, rtl)
    }
    var holding by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var cancelProgress by remember { mutableStateOf(0f) }
    var lockProgress by remember { mutableStateOf(0f) }
    LaunchedEffect(state.active) {
        if (!state.active && !pressed) gesture.reset()
        if (!state.active) locked = false
    }
    val tint = when {
        recording -> Theme[colors][danger]
        enabled -> Theme[colors][textSecondary]
        else -> Theme[colors][textTertiary].copy(alpha = 0.5f)
    }
    val label = stringResource(if (recording) Res.string.chat_finish_dictating else Res.string.chat_dictate)
    val hint = stringResource(Res.string.listen2_gestures_hint)
    val voiceChatLabel = stringResource(Res.string.listen2_gestures_voice_chat)
    fun act(action: MicGesture.Action) {
        when (action) {
            MicGesture.Action.None -> Unit
            MicGesture.Action.Start -> {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                toggle()
            }
            MicGesture.Action.Finish -> {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                finish()
            }
            MicGesture.Action.VoiceChat -> voiceChat?.invoke()
        }
    }
    Tooltip(hint) {
        Box(
            Modifier
                .size(MinTouchTarget)
                .handCursor(enabled)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                    // Talkback and keys: a plain toggle, and the voice chat as an action of its own.
                    onClick(label) {
                        if (recordingNow) finish() else toggle()
                        true
                    }
                    if (voiceChat != null) customActions = listOf(CustomAccessibilityAction(voiceChatLabel) { voiceChat?.invoke(); true })
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        pressed = true
                        val first = gesture.down(down.uptimeMillis, recordingNow, voiceChat != null)
                        act(first)
                        // A recording this press started can slide: back to throw it away, up to lock it (Dictation3Slide).
                        val sliding = first == MicGesture.Action.Start && cancel != null
                        if (!sliding) {
                            val up = waitForUpOrCancellation()
                            up?.consume()
                            pressed = false
                            act(gesture.up(up?.uptimeMillis ?: currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis))
                            return@awaitEachGesture
                        }
                        slide.reset()
                        holding = true
                        var lifted: PointerInputChange? = null
                        var at = down.position
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                // Something else took the touch (a scroll): as a finger slid off, before.
                                if (change.isConsumed) break
                                change.consume()
                                at = change.position
                                if (!change.pressed) {
                                    lifted = change
                                    break
                                }
                                val moved = change.position - down.position
                                when (slide.move(moved.x, moved.y)) {
                                    Dictation3Slide.Outcome.Cancel -> {
                                        gesture.slid()
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        cancel?.invoke()
                                    }
                                    Dictation3Slide.Outcome.Lock -> {
                                        gesture.slid()
                                        locked = true
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    Dictation3Slide.Outcome.None -> Unit
                                }
                                cancelProgress = slide.cancelProgress
                                lockProgress = slide.lockProgress
                            }
                        } finally {
                            holding = false
                            cancelProgress = 0f
                            lockProgress = 0f
                            pressed = false
                        }
                        val dropTarget = dictation3DropTarget(size.width.toFloat(), density.density, rtl)
                        if (slide.outcome == Dictation3Slide.Outcome.None && lifted != null && dictation3DroppedOn(at, dropTarget, DICT3_DROP_SLOP_PX)) {
                            // Let go on the ✕ (or within a finger's slop of it): thrown away, as a messenger's voice note.
                            gesture.slid()
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            cancel?.invoke()
                        }
                        act(gesture.up(lifted?.uptimeMillis ?: currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (holding) Dictation3SlideHints(MinTouchTarget, cancelProgress, lockProgress)
            if (locked && recording) Dictation3LockedBadge(Modifier.align(Alignment.TopEnd).zIndex(1f).padding(top = 4.dp, end = 4.dp))
            Box(
                Modifier
                    .size(disc)
                    .scale(if (pressed && recording) 1.12f else 1f)
                    .background(Theme[colors][surface3], CircleShape)
                    .then(if (recording) Modifier.border(2.dp, tint.copy(alpha = 0.25f + 0.75f * state.level), CircleShape) else Modifier)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                UnstyledIcon(
                    if (recording) Lucide.Square else Lucide.Mic,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(if (recording) 15.dp else 19.dp),
                )
            }
        }
    }
}
