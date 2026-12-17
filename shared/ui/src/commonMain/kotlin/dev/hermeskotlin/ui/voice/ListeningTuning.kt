package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.math.sqrt

/** Whether the voice chat's listening sliders apply to [state]: a chained chat that's listening, not a live call. */
internal fun listeningTunable(state: VoiceChatState): Boolean = !state.live && state.phase != VoicePhase.Off && state.phase != VoicePhase.Connecting

/**
 * How the voice chat takes being talked over on this phone, tuned while it runs, for a car or a noisy room: cutting in
 * on or off, and a meter of what the microphone hears with the bar and the noise line on it. Talking has to reach the
 * line to cut in; drag it, tap it, or have it set just over the noise heard lately. Written straight to the settings,
 * which the chat reads frame by frame.
 */
@Composable
internal fun ListeningTuning(
    state: VoiceChatState,
    modifier: Modifier = Modifier,
    settings: StateFlow<AppSettings?> = remember { appSettingsStore()?.settings ?: MutableStateFlow(AppSettings()) },
    onUpdate: ((AppSettings) -> AppSettings) -> Unit = remember { { change -> appSettingsStore()?.update(change) } },
    meter: StateFlow<ListeningMeter> = ListeningMeters.meter,
    lineFromRoom: () -> Float? = ListeningMeters::lineFromRoom,
) {
    val prefs = settings.collectAsState().value ?: AppSettings()
    val cutIn = prefs.listenCutIn
    val line = prefs.listenNoiseLine
    Surface(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().toggleable(value = cutIn, role = Role.Switch) { on -> onUpdate { it.copy(listenCutIn = on) } },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.listen_cut_in), style = Theme[typography][body], fontWeight = FontWeight.SemiBold, color = Theme[colors][textColor])
                    Text(
                        stringResource(if (line > 0f) Res.string.listen_cut_in_detail_line else Res.string.listen_cut_in_detail),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                    )
                }
                Switch(cutIn)
            }
            if (!cutIn) return@Column
            Text(stringResource(Res.string.listen_meter_title), style = Theme[typography][caption], fontWeight = FontWeight.SemiBold, color = Theme[colors][textSecondary])
            NoiseMeter(meter, line) { level -> onUpdate { it.copy(listenNoiseLine = level) } }
            Text(stringResource(Res.string.listen_meter_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            val roomHeard = meter.collectAsState().value.roomHeard
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    stringResource(if (roomHeard) Res.string.listen_noise_line_from_room else Res.string.listen_noise_line_waiting),
                    onClick = { lineFromRoom()?.let { level -> onUpdate { it.copy(listenNoiseLine = level) } } },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    enabled = roomHeard && !state.muted && !state.hearing && state.phase != VoicePhase.Speaking,
                )
                if (line > 0f) {
                    Button(stringResource(Res.string.listen_noise_line_clear), onClick = { onUpdate { it.copy(listenNoiseLine = 0f) } }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                }
            }
        }
    }
}

/**
 * The level as it comes, the bar cutting in has to clear now (a tick), and the noise line (the accent line, which a
 * drag or a tap moves). On a square-root scale, as loudness is heard: the room's noise and a voice both have room.
 */
@Composable
private fun NoiseMeter(meter: StateFlow<ListeningMeter>, line: Float, onLine: (Float) -> Unit) {
    val now = meter.collectAsState()
    // A drag moves the line here, and sets it once it ends: not a settings write for every frame of it.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val setLine by rememberUpdatedState(onLine)
    val shown = dragged ?: line
    val track = Theme[colors][surface3]
    val fill = Theme[colors][textTertiary]
    val tick = Theme[colors][textSecondary]
    val lineColor = Theme[colors][accent]
    val name = stringResource(Res.string.listen_noise_line)
    val none = stringResource(Res.string.listen_noise_line_clear)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .semantics {
                contentDescription = name
                stateDescription = if (shown > 0f) "${(meterPosition(shown) * 100).toInt()}%" else none
            }
            .pointerInput(Unit) { detectTapGestures { setLine(levelAt(it.x / size.width)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        dragged?.let(setLine)
                        dragged = null
                    },
                    onDragCancel = { dragged = null },
                ) { change, _ -> dragged = levelAt(change.position.x / size.width) }
            },
    ) {
        // Read here, so a new level only draws the meter again.
        val frame = now.value
        val barHeight = 14.dp.toPx()
        val top = (size.height - barHeight) / 2
        val radius = CornerRadius(barHeight / 2)
        drawRoundRect(track, Offset(0f, top), Size(size.width, barHeight), radius)
        drawRoundRect(fill, Offset(0f, top), Size(size.width * meterPosition(frame.level), barHeight), radius)
        frame.bar?.let {
            val x = size.width * meterPosition(it)
            drawLine(tick, Offset(x, top - 3.dp.toPx()), Offset(x, top + barHeight + 3.dp.toPx()), strokeWidth = 2.dp.toPx())
        }
        if (shown > 0f) {
            val x = size.width * meterPosition(shown)
            drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3.dp.toPx())
        }
    }
}

/** Where [level] sits along the meter, 0..1: the square root, as loudness is heard. */
internal fun meterPosition(level: Float): Float = sqrt(level.coerceIn(0f, 1f))

/** The level at [position] along the meter, 0..1, so a drag there sets the line to it. */
internal fun levelAt(position: Float): Float = position.coerceIn(0f, 1f).let { it * it }

/** The app's settings, where Koin has them; none in previews and snapshots. */
private fun appSettingsStore(): SettingsStore? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull()
