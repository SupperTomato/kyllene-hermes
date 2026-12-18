package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.compactCount
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.insights.Ops4DayReplay
import dev.hermeskotlin.core.insights.Ops4DayReplayApi
import dev.hermeskotlin.core.insights.Ops4ReplayItem
import dev.hermeskotlin.core.insights.Ops4ReplayKind
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlin.time.Clock
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The gateway and profile the Insights page shows, for its "Last 24 hours" entry. */
internal data class Ops4ReplayTarget(val gateway: GatewayUrl, val profile: String?)

internal val LocalOps4ReplayTarget = staticCompositionLocalOf<Ops4ReplayTarget?> { null }

/** Gives [content] (the Insights page) the gateway its "Last 24 hours" entry reads; one line in InsightsPage. */
@Composable
internal fun Ops4ReplayScope(gateway: GatewayUrl, profile: String?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOps4ReplayTarget provides Ops4ReplayTarget(gateway, profile), content = content)
}

/** "Last 24 hours": a row under Insights' period that opens the day's replay and digest; nothing is read until then. */
@Composable
internal fun Ops4DayReplayEntry() {
    val target = LocalOps4ReplayTarget.current ?: return
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .glass(shape)
            .clip(shape)
            .handCursor()
            .clickable(role = Role.Button, onClick = { open = true })
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.History, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.ops4_replay_title), style = Theme[typography][body], color = Theme[colors][text])
            Text(stringResource(Res.string.ops4_replay_entry_detail), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
    if (open) Ops4DayReplaySheet(target, onDismiss = { open = false })
}

@Composable
private fun Ops4DayReplaySheet(target: Ops4ReplayTarget, onDismiss: () -> Unit) {
    val api = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Ops4DayReplayApi>() }.getOrNull() }
    var replay by remember { mutableStateOf<Ops4DayReplay?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(target, reload) {
        api ?: return@LaunchedEffect
        error = null
        when (val read = api.load(target.gateway, target.profile, Clock.System.now().toEpochMilliseconds() / 1000.0)) {
            is ApiResult.Success -> replay = read.value
            else -> error = read.errorMessage ?: ""
        }
    }
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.ops4_replay_title), stringResource(Res.string.ops4_replay_subtitle))
        val shown = replay
        when {
            shown != null -> Ops4DayReplayView(shown, onRefresh = { reload++ })
            error != null -> Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.ops4_replay_failed, error.orEmpty()), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                Button(stringResource(Res.string.sessions_try_again), onClick = { reload++ }, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            }
            else -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner(Modifier.size(20.dp)) }
        }
    }
}

/** The replay drawn from data: the digest, the 24 hours as bars to tap or play through, and what the chosen hour held. */
@Composable
internal fun Ops4DayReplayView(replay: Ops4DayReplay, onRefresh: (() -> Unit)? = null, startHour: Int? = null) {
    val lastBusy = replay.hours.indexOfLast { it.active + it.cronRuns + it.failures > 0 }.takeIf { it >= 0 } ?: (replay.hours.size - 1)
    var hour by remember(replay) { mutableIntStateOf(startHour ?: lastBusy) }
    var playing by remember(replay) { mutableStateOf(false) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        if (hour >= replay.hours.size - 1) hour = 0
        while (hour < replay.hours.size - 1) {
            delay(PLAY_STEP_MS)
            hour++
        }
        playing = false
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Ops4Digest(replay)
        Ops4HourBars(replay, hour, onSelect = { playing = false; hour = it })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val slot = replay.hours[hour].startEpochSeconds
            Text(
                stringResource(Res.string.ops4_replay_hour, ops4HourLabel(slot), ops4HourLabel(slot + 3_600)),
                style = Theme[typography][label],
                color = Theme[colors][text],
                modifier = Modifier.weight(1f),
            )
            Button(
                stringResource(if (playing) Res.string.ops4_replay_pause else Res.string.ops4_replay_play),
                onClick = { playing = !playing },
                variant = ButtonVariant.Secondary, size = ButtonSize.Small,
                leadingIcon = if (playing) Lucide.Pause else Lucide.Play,
            )
            onRefresh?.let { Button(stringResource(Res.string.ops4_replay_refresh), onClick = it, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw) }
        }
        val items = replay.itemsIn(hour)
        if (items.isEmpty()) {
            Text(stringResource(Res.string.ops4_replay_quiet_hour), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in items.take(MAX_ITEMS)) Ops4ReplayItemRow(item)
                if (items.size > MAX_ITEMS) Text(stringResource(Res.string.ops4_replay_more, items.size - MAX_ITEMS), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
    }
}

@Composable
private fun Ops4Digest(replay: Ops4DayReplay) {
    val d = replay.digest
    val tiles = listOfNotNull(
        Triple(d.chats.toString(), stringResource(Res.string.ops4_replay_chats, d.chatsStarted), false),
        d.tokensToday?.let { Triple(compactCount(it), stringResource(Res.string.ops4_replay_tokens), false) },
        Triple(d.cronRuns.toString(), stringResource(Res.string.ops4_replay_runs), false),
        Triple(d.failures.toString(), stringResource(Res.string.ops4_replay_failures), d.failures > 0),
        d.kanbanDone?.let { Triple(it.toString(), stringResource(Res.string.ops4_replay_kanban, d.kanbanRunning ?: 0), false) },
    )
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (pair in tiles.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((value, name, alarm) in pair) {
                    Column(Modifier.weight(1f).glass(shape).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(value, style = Theme[typography][title], color = if (alarm) Theme[colors][danger] else Theme[colors][text], maxLines = 1)
                        Text(name, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2)
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
        d.busiestHour?.let { Text(stringResource(Res.string.ops4_replay_busiest, ops4HourLabel(it)), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
    }
}

@Composable
private fun Ops4HourBars(replay: Ops4DayReplay, selected: Int, onSelect: (Int) -> Unit) {
    val most = replay.hours.maxOf { it.active + it.cronRuns }.coerceAtLeast(1)
    val count = replay.hours.size
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                // Drag along the bars to scrub through the day.
                .pointerInput(count) {
                    detectHorizontalDragGestures { change, _ ->
                        onSelect(((change.position.x / size.width) * count).toInt().coerceIn(0, count - 1))
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            replay.hours.forEachIndexed { i, h ->
                val chosen = i == selected
                val spoken = stringResource(Res.string.ops4_replay_bar, ops4HourLabel(h.startEpochSeconds), h.active, h.cronRuns, h.failures)
                val bar = RoundedCornerShape(3.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(bar)
                        .background(Theme[colors][surface3])
                        .border(if (chosen) 1.5.dp else 1.dp, if (chosen) Theme[colors][accent] else Theme[colors][stroke], bar)
                        .clickable(role = Role.Tab, onClick = { onSelect(i) })
                        .semantics { this.selected = chosen; contentDescription = spoken },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val fraction = (h.active + h.cronRuns).toFloat() / most
                    if (fraction > 0f) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight(fraction.coerceIn(0.08f, 1f)).background(if (h.failures > 0) Theme[colors][danger] else Theme[colors][accent]))
                    } else if (h.failures > 0) {
                        Box(Modifier.fillMaxWidth().height(4.dp).background(Theme[colors][danger]))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val axis = Theme[typography][caption]
            Text(ops4HourLabel(replay.hours.first().startEpochSeconds), style = axis, color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
            Text(ops4HourLabel(replay.hours[count / 2].startEpochSeconds), style = axis, color = Theme[colors][textTertiary], modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text(stringResource(Res.string.ops4_replay_now), style = axis, color = Theme[colors][textTertiary], modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun Ops4ReplayItemRow(item: Ops4ReplayItem) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val (icon, tint) = when (item.kind) {
            Ops4ReplayKind.ChatStarted, Ops4ReplayKind.ChatActive -> Lucide.MessageCircle to Theme[colors][accentText]
            Ops4ReplayKind.CronRun -> Lucide.CalendarClock to Theme[colors][textSecondary]
            Ops4ReplayKind.Failure -> Lucide.TriangleAlert to Theme[colors][danger]
        }
        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(ops4HourLabel(item.atEpochSeconds, minutes = true), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        val what = stringResource(
            when (item.kind) {
                Ops4ReplayKind.ChatStarted -> Res.string.ops4_replay_started
                Ops4ReplayKind.ChatActive -> Res.string.ops4_replay_active
                Ops4ReplayKind.CronRun -> Res.string.ops4_replay_ran
                Ops4ReplayKind.Failure -> Res.string.ops4_replay_failed_run
            },
            item.title,
        )
        Text(what, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** "14:00" (or "14:05" with [minutes]) in this device's time zone. */
internal expect fun ops4HourLabel(epochSeconds: Double, minutes: Boolean = false): String

private const val PLAY_STEP_MS = 650L
private const val MAX_ITEMS = 12
private val BAR_HEIGHT = 72.dp
