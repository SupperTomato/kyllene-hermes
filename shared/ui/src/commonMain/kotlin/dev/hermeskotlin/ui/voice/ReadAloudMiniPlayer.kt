package dev.hermeskotlin.ui.voice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledButton
import com.composeunstyled.theme.Theme
import com.composeunstyled.theme.rememberColoredIndication
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** The speeds the player's speed button goes through. */
internal val READ_ALOUD_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** The speed after [speed] on the button: the next one up, back to the slowest after the fastest. */
internal fun nextReadAloudSpeed(speed: Float): Float {
    val at = READ_ALOUD_SPEEDS.indexOfFirst { kotlin.math.abs(it - speed) < 0.01f }
    return READ_ALOUD_SPEEDS[if (at < 0) READ_ALOUD_SPEEDS.indexOf(1f) + 1 else (at + 1) % READ_ALOUD_SPEEDS.size]
}

/** "1.25×". */
internal fun readAloudSpeedLabel(speed: Float): String {
    val hundredths = kotlin.math.round(speed * 100).toInt()
    val whole = hundredths / 100
    val rest = hundredths % 100
    return when {
        rest == 0 -> "$whole×"
        rest % 10 == 0 -> "$whole.${rest / 10}×"
        else -> "$whole.${rest.toString().padStart(2, '0')}×"
    }
}

/** "1:05". */
internal fun readAloudTime(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) / 1000)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/**
 * Read aloud's player above the composer while a reply is read: pause and go on, 5 seconds back and forward, the
 * reading speed and Stop, a seek bar, and the line being read with the one before and after it (Settings › Voice ›
 * Follow along). It slides in when a reading starts and out when it ends. Where the platform's player can't seek or
 * change speed ([ReadAloudProgress.canSeek], [ReadAloudProgress.canSpeed]), the back and forward buttons move a line at
 * a time and the speed button is left out.
 */
@Composable
internal fun ReadAloudMiniPlayer(
    progress: ReadAloudProgress,
    paused: Boolean,
    followAlong: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onSkip: (Long) -> Unit,
    onLines: (Int) -> Unit,
    onSeek: (Float) -> Unit,
    onSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = progress.key != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        var expanded by remember { mutableStateOf(followAlong) }
        val shape = RoundedCornerShape(Theme[radii][radiusLarge])
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .clip(shape)
                .border(1.dp, Theme[colors][stroke], shape)
                .background(Theme[colors][surface])
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                val back = stringResource(Res.string.vo3_player_back)
                val forward = stringResource(Res.string.vo3_player_forward)
                IconButton(Lucide.RotateCcw, contentDescription = back, onClick = { if (progress.canSeek) onSkip(-SKIP_MS) else onLines(-1) })
                if (paused) {
                    IconButton(Lucide.Play, contentDescription = stringResource(Res.string.vo3_player_resume), onClick = onResume)
                } else {
                    IconButton(Lucide.Pause, contentDescription = stringResource(Res.string.vo3_player_pause), onClick = onPause)
                }
                IconButton(Lucide.RotateCw, contentDescription = forward, onClick = { if (progress.canSeek) onSkip(SKIP_MS) else onLines(1) })
                val current = progress.lines.getOrNull(progress.line).orEmpty()
                Text(
                    current,
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable { expanded = !expanded }.padding(horizontal = 6.dp, vertical = 8.dp),
                )
                if (progress.canSpeed) SpeedChip(progress.speed) { onSpeed(nextReadAloudSpeed(progress.speed)) }
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.vo3_player_stop), onClick = onStop)
            }
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadAloudSeekBar(progress, onSeek, Modifier.weight(1f))
                Text(
                    "${readAloudTime(progress.positionMs)} / ${readAloudTime(progress.durationMs)}",
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                )
            }
            AnimatedVisibility(visible = expanded && progress.lines.size > 1) {
                FollowAlong(progress)
            }
        }
    }
}

/** The line before, the line being read (bold), the line after, and which line of how many. */
@Composable
private fun FollowAlong(progress: ReadAloudProgress) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        progress.lines.getOrNull(progress.line - 1)?.let {
            Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        progress.lines.getOrNull(progress.line)?.let {
            Text(it, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        progress.lines.getOrNull(progress.line + 1)?.let {
            Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(
            stringResource(Res.string.vo3_player_line, progress.line + 1, progress.lines.size),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

@Composable
private fun SpeedChip(speed: Float, onClick: () -> Unit) {
    val label = readAloudSpeedLabel(speed)
    val described = stringResource(Res.string.vo3_player_speed, label)
    UnstyledButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp).padding(4.dp).clip(RoundedCornerShape(Theme[radii][radiusMedium])).background(Theme[colors][accentSoft]),
        indication = rememberColoredIndication(Theme[colors][accentText]),
    ) {
        Box(Modifier.semantics { contentDescription = described }, contentAlignment = Alignment.Center) {
            Text(label, style = Theme[typography][caption], color = Theme[colors][accentText])
        }
    }
}

/** How far through the reply, tapped or dragged to move; a slider to a screen reader. */
@Composable
private fun ReadAloudSeekBar(progress: ReadAloudProgress, onSeek: (Float) -> Unit, modifier: Modifier) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: progress.fraction
    val track = Theme[colors][surface3]
    val fill = Theme[colors][accent]
    val described = stringResource(Res.string.vo3_player_seek)
    Canvas(
        modifier
            .height(20.dp)
            .semantics {
                contentDescription = described
                stateDescription = "${readAloudTime(progress.positionMs)} / ${readAloudTime(progress.durationMs)}"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { target ->
                    onSeek(target.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) { detectTapGestures { offset -> onSeek((offset.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragging?.let(onSeek)
                        dragging = null
                    },
                    onDragCancel = { dragging = null },
                    onHorizontalDrag = { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) },
                )
            },
    ) {
        val height = 4.dp.toPx()
        val top = (size.height - height) / 2
        drawRoundRect(track, Offset(0f, top), Size(size.width, height), CornerRadius(height / 2))
        drawRoundRect(fill, Offset(0f, top), Size(size.width * fraction, height), CornerRadius(height / 2))
        drawCircle(fill, radius = 6.dp.toPx(), center = Offset(size.width * fraction, size.height / 2))
    }
}

private const val SKIP_MS = 5_000L
