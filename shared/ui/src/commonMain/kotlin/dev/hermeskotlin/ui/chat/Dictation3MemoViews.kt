package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.Canvas
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.composables.icons.lucide.FileAudio
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.MemoWords
import dev.hermeskotlin.ui.voice.StagedVoiceMemo
import dev.hermeskotlin.ui.voice.VoiceMemoEnd
import dev.hermeskotlin.ui.voice.VoiceMemoNotice
import dev.hermeskotlin.ui.voice.VoiceMemoState
import dev.hermeskotlin.ui.voice.VoiceMemos
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.hasVoice
import kotlinx.coroutines.delay
import kotlin.time.Clock
import org.jetbrains.compose.resources.stringResource

/**
 * Over the composer: the voice memo being recorded (its time, a live waveform, and once locked ✕, Stop and Send), what
 * went wrong with the last one, and the memos waiting in the tray to play back before Send (VoiceMemoTray).
 */
@Composable
internal fun Dictation3MemoPanel(actions: ChatActions) {
    val d3 = actions.dictation3 ?: return
    val memos = d3.memos ?: return
    val tray = d3.memoTray ?: return
    val state by memos.state.collectAsState()
    val staged by tray.staged.collectAsState()
    // Out of sight the microphone can't go on: a memo recording is kept in the tray, never sent.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { memos.finish(VoiceMemoEnd.Attach) }
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_500)
            memos.dismissNotice()
        }
    }
    if (!state.recording && state.notice == null && staged.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.recording) {
            VoiceMemoRecordingBar(
                state,
                onCancel = memos::cancel,
                onStop = { memos.finish(VoiceMemoEnd.Attach) },
                onSend = { memos.finish(VoiceMemoEnd.Send) },
            )
        }
        state.notice?.let { notice ->
            Text(
                stringResource(
                    when (notice) {
                        VoiceMemoNotice.TooShort -> Res.string.dict3_memo_too_short
                        VoiceMemoNotice.Busy -> Res.string.dict3_memo_busy
                        VoiceMemoNotice.Failed -> Res.string.dict3_memo_failed
                    },
                ),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
        for (memo in staged) {
            StagedMemoRow(
                memo,
                onPlay = { tray.play(memo.id) },
                onRetry = { tray.transcribe(memo.id) },
                onRemove = { actions.removeAttachment(memo.id) },
            )
        }
    }
}

/** The memo being recorded: red dot, time, waveform; locked, its own ✕, Stop (into the tray) and Send. */
@Composable
internal fun VoiceMemoRecordingBar(state: VoiceMemoState, onCancel: () -> Unit, onStop: () -> Unit, onSend: () -> Unit, nowMs: (() -> Long)? = null) {
    var now by remember { mutableLongStateOf(nowMs?.invoke() ?: Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(state.startedAt, nowMs) {
        while (true) {
            now = nowMs?.invoke() ?: Clock.System.now().toEpochMilliseconds()
            delay(250)
        }
    }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val danger = Theme[colors][danger]
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface2], shape).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(10.dp).background(danger, CircleShape))
        Text(dictation3Clock((now - state.startedAt).coerceAtLeast(0)), style = Theme[typography][bodySmall], color = Theme[colors][text])
        Canvas(Modifier.weight(1f).height(28.dp)) {
            val bars = VoiceMemos.WAVE_POINTS
            val gap = 2.dp.toPx()
            val barWidth = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(1f)
            val levels = state.levels
            for (i in 0 until bars) {
                val level = levels.getOrNull(levels.size - bars + i) ?: 0f
                val h = (size.height * (0.12f + 0.88f * level.coerceIn(0f, 1f)))
                drawRoundRect(
                    color = danger.copy(alpha = if (level > 0f) 0.85f else 0.25f),
                    topLeft = Offset(i * (barWidth + gap), (size.height - h) / 2),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2),
                )
            }
        }
        if (state.locked) {
            IconButton(Lucide.X, stringResource(Res.string.dict3_memo_discard), onCancel, iconSize = 18.dp)
            IconButton(Lucide.Square, stringResource(Res.string.dict3_memo_stop), onStop, tint = danger, iconSize = 16.dp)
            IconButton(Lucide.Send, stringResource(Res.string.dict3_memo_send), onSend, tint = Theme[colors][accent], iconSize = 18.dp)
        } else {
            Text(
                stringResource(Res.string.dict3_memo_release),
                Modifier.padding(end = 8.dp, top = 12.dp, bottom = 12.dp),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
            )
        }
    }
}

/** A memo in the tray: play it back, how its words are coming on, take it out. */
@Composable
internal fun StagedMemoRow(memo: StagedVoiceMemo, onPlay: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface2], shape).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            if (memo.playing) Lucide.Square else Lucide.Play,
            stringResource(if (memo.playing) Res.string.dict3_memo_stop_playing else Res.string.dict3_memo_play),
            onPlay,
            iconSize = 16.dp,
        )
        UnstyledIcon(Lucide.FileAudio, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(15.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(stringResource(Res.string.dict3_memo_title, dictation3Clock(memo.millis)), style = Theme[typography][bodySmall], color = Theme[colors][text])
            val words = when (memo.words) {
                MemoWords.None -> null
                MemoWords.Writing -> stringResource(Res.string.dict3_memo_words_writing)
                MemoWords.Written -> stringResource(Res.string.dict3_memo_words_written)
                MemoWords.Failed -> stringResource(Res.string.dict3_memo_words_failed)
            }
            if (words != null) Text(words, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (memo.words == MemoWords.Failed) IconButton(Lucide.RotateCcw, stringResource(Res.string.dict3_pill_retry), onRetry, iconSize = 16.dp)
        IconButton(Lucide.X, stringResource(Res.string.dict3_memo_remove), onRemove, iconSize = 16.dp)
    }
}

/** m:ss for [millis]. */
internal fun dictation3Clock(millis: Long): String {
    val seconds = millis / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/**
 * The composer's Send, which a held touch turns into a voice memo (Settings › Voice › Hold Send for a voice memo): a
 * tap still sends, as [content] does. Held, the memo records until the finger lifts (into the tray, or sent with
 * Settings' Send voice memos when you let go), slides back to the ✕ to throw it away, or slides up to lock it
 * hands-free. A touch the system takes away keeps the memo in the tray, never sends it.
 */
@Composable
internal fun Dictation3SendButton(actions: ChatActions, connected: Boolean, content: @Composable () -> Unit) {
    val d3 = actions.dictation3
    val memos = d3?.memos
    val app = LocalAppSettings.current
    val prefs = app.dictation3
    if (memos == null || !hasVoice || !app.dictation || !prefs.holdSendMemo || !connected) return content()
    val microphone = rememberMicrophonePermission()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slide = remember(rtl, density) {
        Dictation3Slide(with(density) { DICT3_CANCEL_DISTANCE.toPx() }, with(density) { DICT3_LOCK_DISTANCE.toPx() }, rtl)
    }
    var holding by remember { mutableStateOf(false) }
    var cancelProgress by remember { mutableStateOf(0f) }
    var lockProgress by remember { mutableStateOf(0f) }
    val sendOnRelease by rememberUpdatedState(prefs.memoSendOnRelease)
    Box(
        Modifier.pointerInput(memos) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // A tap is the button's own: only a touch held still past the hold time becomes a memo.
                val ended = withTimeoutOrNull(MicGesture.HOLD_MS) {
                    var done = false
                    while (!done) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        done = change == null || !change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    }
                    true
                }
                if (ended != null) return@awaitEachGesture
                var started = false
                microphone.withMicrophone(onDenied = {}) { started = memos.start() }
                if (!started) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                slide.reset()
                holding = true
                var lifted = false
                var at = down.position
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        // From here the touch is the memo's: the button under it never sees a click.
                        change.consume()
                        at = change.position
                        if (!change.pressed) {
                            lifted = true
                            break
                        }
                        val moved = change.position - down.position
                        when (slide.move(moved.x, moved.y)) {
                            Dictation3Slide.Outcome.Cancel -> {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                memos.cancel()
                            }
                            Dictation3Slide.Outcome.Lock -> {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                memos.lock()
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
                }
                val dropTarget = dictation3DropTarget(size.width.toFloat(), density.density, rtl)
                when {
                    slide.outcome != Dictation3Slide.Outcome.None -> Unit
                    // Let go on the ✕ (within a finger's slop): thrown away.
                    lifted && dictation3DroppedOn(at, dropTarget, DICT3_DROP_SLOP_PX) -> memos.cancel()
                    lifted -> memos.finish(if (sendOnRelease) VoiceMemoEnd.Send else VoiceMemoEnd.Attach)
                    else -> memos.finish(VoiceMemoEnd.Attach)
                }
            }
        },
    ) {
        content()
        if (holding) Dictation3SlideHints(MinTouchTarget, cancelProgress, lockProgress)
    }
}
