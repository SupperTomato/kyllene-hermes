package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.LIVE_LONG_WAIT_MS
import dev.hermeskotlin.core.magpie.LIVE_PHASES
import dev.hermeskotlin.core.magpie.LIVE_ROLL_MS
import dev.hermeskotlin.core.magpie.LiveChat
import dev.hermeskotlin.core.magpie.LiveEventGroup
import dev.hermeskotlin.core.magpie.LiveHealthBlock
import dev.hermeskotlin.core.magpie.LiveHealthKind
import dev.hermeskotlin.core.magpie.LiveHealthReply
import dev.hermeskotlin.core.magpie.LiveLane
import dev.hermeskotlin.core.magpie.LiveLoopChat
import dev.hermeskotlin.core.magpie.LiveProblem
import dev.hermeskotlin.core.magpie.LiveProblemKind
import dev.hermeskotlin.core.magpie.LiveReply
import dev.hermeskotlin.core.magpie.LiveRequest
import dev.hermeskotlin.core.magpie.LiveSample
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.liveDrift
import dev.hermeskotlin.core.magpie.liveGroupEvents
import dev.hermeskotlin.core.magpie.liveMergeReadings
import dev.hermeskotlin.core.magpie.liveProblems
import dev.hermeskotlin.core.magpie.liveRollingSlots
import dev.hermeskotlin.core.magpie.liveSlowModel
import dev.hermeskotlin.core.magpie.liveTimelineScale
import dev.hermeskotlin.core.magpie.overviewEpochMs
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.heading
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.floor
import kotlin.time.Duration.Companion.seconds

/** How the Live tab reads and shows: every [poll] seconds, other apps' requests listed too, health over [days], whose. */
internal data class MagpieLiveControls(
    val poll: Int = 5,
    val others: Boolean = false,
    val days: Int = 7,
    val wholeGateway: Boolean = false,
)

private val POLLS = listOf(2, 5, 10, 30)
private val HEALTH_DAYS = listOf(1, 7, 30)
private const val TIMELINE_ROWS = 8

/** The Live tab: Hermes's requests in flight, read again every few seconds while shown, and its health. */
@Composable
internal fun MagpieLiveTab() {
    var poll by rememberSaveable { mutableIntStateOf(5) }
    var others by rememberSaveable { mutableStateOf(false) }
    var days by rememberSaveable { mutableIntStateOf(7) }
    var wholeGateway by rememberSaveable { mutableStateOf(false) }
    val magpie = LocalMagpie.current
    val live = rememberMagpie("live", every = poll.seconds) { it.decodeMagpie<LiveReply>() }
    val health = rememberMagpie("health", mapOf("days" to days.toString()), every = 120.seconds) { it.decodeMagpie<LiveHealthReply>() }
    val now = rememberLiveClock(1000)
    // Every reading while the tab is open, for the ten-minute chart (each reply brings the plugin's own too).
    var readings by remember { mutableStateOf(emptyList<LiveSample>()) }
    val latest = live.value
    LaunchedEffect(latest?.fetchedAt) {
        if (latest != null) readings = liveMergeReadings(readings, latest.rolling(overviewEpochMs(latest.fetchedAt)))
    }
    MagpieLoaded(live, Modifier.fillMaxSize()) { reply ->
        MagpieLiveView(
            reply,
            health.value,
            now,
            readings = readings.takeIf { it.isNotEmpty() },
            controls = MagpieLiveControls(poll, others, days, wholeGateway),
            onControls = {
                poll = it.poll
                others = it.others
                days = it.days
                wholeGateway = it.wholeGateway
            },
            notes = live.notes,
            healthNotes = health.notes,
            healthError = health.error,
            onRefresh = live.retry,
            onTab = { magpie?.select(it) },
        )
    }
}

/** The Live tab drawn from a [reply] (and [health]) at [nowMs]: the timers run on from the reply's reading. */
@Composable
internal fun MagpieLiveView(
    reply: LiveReply,
    health: LiveHealthReply?,
    nowMs: Long,
    /** The readings kept while the tab is open; null: the reply's own. */
    readings: List<LiveSample>? = null,
    controls: MagpieLiveControls = MagpieLiveControls(),
    onControls: (MagpieLiveControls) -> Unit = {},
    notes: List<String> = emptyList(),
    healthNotes: List<String> = emptyList(),
    healthError: String? = null,
    onRefresh: () -> Unit = {},
    onTab: (MagpieTab) -> Unit = {},
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 792.dp
        MagpieTabScroll {
            LiveHeader(controls, onControls, onRefresh)
            MagpieNotes(notes)
            if (reply.configured == false) {
                MagpieCard { MagpieEmpty(stringResource(Res.string.magpie_live_not_configured)) }
            } else {
                LiveBody(reply, readings, nowMs, controls, wide, onTab)
            }
            LiveHealthSection(health, controls, onControls, healthNotes, healthError, wide)
            MagpieUpdated(reply.fetchedAt)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveHeader(controls: MagpieLiveControls, onControls: (MagpieLiveControls) -> Unit, onRefresh: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MagpieSectionTitle(stringResource(Res.string.magpie_live_now)) {
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.magpie_live_refresh), onClick = onRefresh, iconSize = 18.dp)
        }
        Text(stringResource(Res.string.magpie_live_now_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.toggleable(controls.others, role = Role.Switch) { onControls(controls.copy(others = it)) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(controls.others)
                Text(stringResource(Res.string.magpie_live_show_others), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
            MagpieChoices(POLLS, controls.poll, { onControls(controls.copy(poll = it)) }, { stringResource(Res.string.magpie_live_every, it) })
        }
    }
}

@Composable
private fun LiveBody(reply: LiveReply, readings: List<LiveSample>?, nowMs: Long, controls: MagpieLiveControls, wide: Boolean, onTab: (MagpieTab) -> Unit) {
    val fetchedMs = overviewEpochMs(reply.fetchedAt)
    val drift = liveDrift(fetchedMs, nowMs)
    val problems = liveProblems(reply, drift)
    val mine = reply.hermes.inflight
    val others = reply.others.inflight
    val listed = if (controls.others) mine + others else mine
    val hidden = if (!controls.others && others.isNotEmpty()) pluralStringResource(Res.plurals.magpie_live_others_hidden, others.size, others.size) else null
    LiveHero(reply, problems, wide)
    if (problems.isNotEmpty()) LiveProblemsCard(reply, problems, drift, onTab)
    val side: @Composable () -> Unit = {
        LiveRollingCard(readings ?: reply.rolling(fetchedMs), nowMs)
        LiveChatsCard(reply.chats, reply.loops.chats, nowMs)
        LiveLanesCard(reply.lanes)
    }
    val flight: @Composable () -> Unit = {
        MagpieCard(title = stringResource(Res.string.magpie_live_in_flight), subtitle = stringResource(Res.string.magpie_live_in_flight_detail)) {
            if (listed.isEmpty()) {
                MagpieEmpty(stringResource(if (controls.others) Res.string.magpie_live_nothing_gateway else Res.string.magpie_live_nothing_hermes))
            } else {
                LiveTimeline(listed, drift, controls.others)
            }
            if (hidden != null) LiveFoot(hidden)
            reply.filter?.how?.takeIf { it.isNotBlank() }?.let { LiveFoot(it) }
        }
    }
    if (wide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1.6f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                flight()
                LiveHourCard(reply, nowMs, wide)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { side() }
        }
    } else {
        flight()
        side()
        LiveHourCard(reply, nowMs, wide)
    }
}

@Composable
private fun LiveFoot(words: String) {
    Text(words, style = Theme[typography][caption], color = Theme[colors][textTertiary])
}

// ── hero ────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun LiveHero(reply: LiveReply, problems: List<LiveProblem>, wide: Boolean) {
    val count = reply.hermes.count
    val looping = reply.loops.now
    val gw = reply.gateway
    val lim = reply.limit
    val tone = when {
        looping || lim.limited -> MagpieTone.Bad
        (gw.waiting ?: 0) > 0 -> MagpieTone.Warn
        count > 0 -> MagpieTone.Good
        else -> MagpieTone.Neutral
    }
    val worst = when {
        problems.any { it.bad } -> MagpieTone.Bad
        problems.any { it.warn } -> MagpieTone.Warn
        else -> MagpieTone.Good
    }
    MagpieCard(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // Hermes is the moon: its working arc while its requests are in flight, calm when idle; a loop or a
            // rate limit shows as a warning instead.
            when {
                looping || lim.limited -> TintedIcon(if (looping) Lucide.Repeat else Lucide.Timer, Theme[colors][tintRose], size = TintedIconSize.Large)
                else -> MoonOrb(44.dp, if (count > 0) MoonOrbState.Thinking else MoonOrbState.Idle)
            }
            Text(
                when {
                    looping -> stringResource(Res.string.magpie_live_looping)
                    count > 0 -> pluralStringResource(Res.plurals.magpie_live_requests_in_flight, count, count)
                    else -> stringResource(Res.string.magpie_live_idle)
                },
                style = Theme[typography][title],
                color = Theme[colors][text],
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            when {
                looping -> pluralStringResource(Res.plurals.magpie_live_looping_detail, reply.loops.chats.size, reply.loops.chats.size)
                count > 0 -> livePhaseSummary(reply.hermes.inflight).joinToString(" · ")
                else -> stringResource(Res.string.magpie_live_idle_detail)
            },
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            UnstyledIcon(
                if (worst == MagpieTone.Good) Lucide.CircleCheck else Lucide.TriangleAlert,
                contentDescription = null,
                tint = worst.color(),
                modifier = Modifier.size(13.dp),
            )
            Text(
                if (worst == MagpieTone.Good) {
                    stringResource(Res.string.magpie_live_no_problems)
                } else {
                    pluralStringResource(Res.plurals.magpie_live_things_to_look_at, problems.size, problems.size)
                },
                style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                color = worst.color(),
            )
        }
        MagpieDivider(Modifier.padding(vertical = 2.dp))
        val waiting = gw.waiting ?: 0
        val minis = listOf<@Composable (Modifier) -> Unit>(
            {
                MagpieLiveMini(
                    stringResource(Res.string.magpie_live_whole_gateway),
                    gw.inflight?.let(::magpieCount) ?: "—",
                    it,
                    sub = stringResource(Res.string.magpie_live_whole_gateway_sub),
                )
            },
            {
                MagpieLiveMini(
                    stringResource(Res.string.magpie_live_queue),
                    gw.waiting?.let(::magpieCount) ?: "—",
                    it,
                    sub = stringResource(if (waiting > 0) Res.string.magpie_live_queue_waiting else Res.string.magpie_live_queue_empty),
                    tone = if (waiting > 0) MagpieTone.Warn else MagpieTone.Neutral,
                )
            },
            {
                MagpieLiveMini(
                    stringResource(Res.string.magpie_live_rate_limit),
                    when {
                        !lim.known -> "—"
                        lim.limited -> stringResource(Res.string.magpie_live_limited)
                        else -> stringResource(Res.string.magpie_live_ok)
                    },
                    it,
                    sub = if (lim.keyName.isNotBlank()) stringResource(Res.string.magpie_live_key, lim.keyName) else stringResource(Res.string.magpie_live_hermes_key),
                    tone = if (lim.limited) MagpieTone.Bad else if (lim.known) MagpieTone.Good else MagpieTone.Neutral,
                )
            },
            {
                MagpieLiveMini(
                    stringResource(Res.string.magpie_live_tools),
                    gw.tools?.let(::magpieCount) ?: "—",
                    it,
                    sub = stringResource(Res.string.magpie_live_tools_sub),
                )
            },
        )
        MagpieLiveGrid(minis, if (wide) 4 else 2) { cell, modifier -> cell(modifier) }
    }
}

// ── problems ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun LiveProblemsCard(reply: LiveReply, problems: List<LiveProblem>, drift: Long, onTab: (MagpieTab) -> Unit) {
    MagpieCard(title = stringResource(Res.string.magpie_live_needs_look), subtitle = stringResource(Res.string.magpie_live_needs_look_detail)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            problems.forEach { p ->
                val n = p.count.toInt()
                val tone = if (p.bad) MagpieTone.Bad else if (p.warn) MagpieTone.Warn else MagpieTone.Neutral
                val (icon, headline, detail) = when (p.kind) {
                    LiveProblemKind.Loop -> {
                        val first = reply.loops.chats.firstOrNull()
                        val lead = first?.let { stringResource(Res.string.magpie_live_quoted, liveChatName(it.title, it.chat)) + " · " }.orEmpty()
                        Triple(
                            Lucide.Repeat,
                            pluralStringResource(Res.plurals.magpie_live_problem_loop, n, n),
                            lead + stringResource(Res.string.magpie_live_problem_loop_text, reply.loops.windowMin),
                        )
                    }
                    LiveProblemKind.Limit -> Triple(Lucide.Timer, stringResource(Res.string.magpie_live_problem_limit), stringResource(Res.string.magpie_live_problem_limit_text))
                    LiveProblemKind.Queue -> Triple(
                        Lucide.ListOrdered,
                        pluralStringResource(Res.plurals.magpie_live_problem_queue, n, n),
                        stringResource(Res.string.magpie_live_problem_queue_text),
                    )
                    LiveProblemKind.Slow -> Triple(
                        Lucide.Clock,
                        pluralStringResource(Res.plurals.magpie_live_problem_slow, n, n),
                        listOf(liveSlowModel(reply, drift), stringResource(Res.string.magpie_live_problem_slow_text)).filter { it.isNotBlank() }.joinToString(" · "),
                    )
                    LiveProblemKind.Errors -> Triple(
                        Lucide.CircleX,
                        pluralStringResource(Res.plurals.magpie_live_problem_errors, n, n),
                        stringResource(Res.string.magpie_live_problem_errors_text),
                    )
                    LiveProblemKind.LoopsEarlier -> Triple(
                        Lucide.Repeat,
                        pluralStringResource(Res.plurals.magpie_live_problem_loops_earlier, n, n),
                        stringResource(Res.string.magpie_live_problem_loops_earlier_text),
                    )
                    LiveProblemKind.Retries -> Triple(
                        Lucide.RotateCcw,
                        pluralStringResource(Res.plurals.magpie_live_problem_retries, n, n),
                        stringResource(Res.string.magpie_live_problem_retries_text),
                    )
                    LiveProblemKind.Canceled -> Triple(
                        Lucide.Ban,
                        pluralStringResource(Res.plurals.magpie_live_problem_canceled, n, n),
                        stringResource(Res.string.magpie_live_problem_canceled_text),
                    )
                }
                val seeRequests = stringResource(Res.string.magpie_live_see_requests)
                MagpieLiveProblemRow(
                    icon,
                    tone,
                    headline,
                    detail,
                    extra = if (p.kind == LiveProblemKind.Errors) {
                        { MagpieLiveLink(seeRequests, { onTab(MagpieTab.Requests) }) }
                    } else null,
                )
            }
        }
    }
}

// ── timeline ────────────────────────────────────────────────────────────────────────────────

private fun tick(ms: Long): String = when {
    ms == 0L -> "0"
    ms < 60_000 -> "${ms / 1000}s"
    ms < 3_600_000 -> trimmed(ms / 60_000.0) + "m"
    else -> trimmed(ms / 3_600_000.0) + "h"
}

private fun trimmed(v: Double): String = if (v == floor(v)) v.toLong().toString() else magpieFixed(v, 1)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveTimeline(items: List<LiveRequest>, drift: Long, othersShown: Boolean) {
    var all by remember { mutableStateOf(false) }
    val longest = items.maxOf { it.elapsedMs + drift }
    val scale = liveTimelineScale(longest)
    val shown = if (all) items else items.take(TIMELINE_ROWS)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiveTicks(listOf(0.0, 0.25, 0.5, 0.75, 1.0).map { tick((it * scale).toLong()) })
        shown.forEachIndexed { n, item ->
            val same = item.chat.isNotBlank() && item.speed != null && shown.take(n).any { it.chat == item.chat }
            LiveTimelineRow(item, drift, scale, other = othersShown && item.match.isBlank(), same = same)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            LIVE_PHASES.filter { phase -> items.any { it.phase == phase } }.forEach { MagpieLegend(livePhaseColor(it), livePhaseName(it)) }
            if (items.size > TIMELINE_ROWS) {
                MagpieLiveLink(
                    if (all) stringResource(Res.string.magpie_live_show_longest, TIMELINE_ROWS) else stringResource(Res.string.magpie_live_show_all, items.size),
                    { all = !all },
                )
            }
        }
    }
}

@Composable
private fun LiveTimelineRow(item: LiveRequest, drift: Long, scale: Long, other: Boolean, same: Boolean) {
    val color = livePhaseColor(item.phase)
    val ms = item.elapsedMs + drift
    val pre = Theme[colors][accent]
    val track = Theme[colors][well]
    val grid = Theme[colors][stroke]
    val ttft = item.ttftMs
    val ttftShare = if (item.phase == "answering" && ttft != null) (ttft.toFloat() / ms.coerceAtLeast(1)).coerceIn(0.04f, 1f) else 0f
    val where = listOf(if (other) item.agent else "", item.providerName).filter { it.isNotBlank() }.joinToString(" · ")
    Column(Modifier.fillMaxWidth().then(if (other) Modifier.alpha(0.6f) else Modifier), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(color, RoundedCornerShape(50)))
            Text(
                item.model.ifBlank { stringResource(Res.string.magpie_live_no_model) },
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(liveElapsed(ms), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][textSecondary], maxLines = 1)
        }
        val slow = item.phase == "thinking" && ms > LIVE_LONG_WAIT_MS
        if (item.attempt > 1 || item.fallback || slow) {
            Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.attempt > 1) MagpiePill(stringResource(Res.string.magpie_live_try, item.attempt), MagpieTone.Warn)
                if (item.fallback) MagpiePill(stringResource(Res.string.magpie_live_fallback), MagpieTone.Warn)
                if (slow) MagpiePill(stringResource(Res.string.magpie_live_slow_start), MagpieTone.Warn)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            for (q in 1..3) drawRect(grid, topLeft = Offset(size.width * q / 4f, 0f), size = Size(1f, size.height))
            val w = (size.width * (ms.toFloat() / scale).coerceIn(0.008f, 1f)).coerceAtLeast(size.height)
            drawRoundRect(Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color), startX = 0f, endX = w), size = Size(w, size.height), cornerRadius = r)
            if (ttftShare > 0f) drawRoundRect(pre, size = Size((w * ttftShare).coerceAtLeast(size.height), size.height), cornerRadius = r)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    where.ifBlank { livePhaseName(item.phase) },
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                MagpieLiveTag(item.account)
                if (ttft != null) {
                    Text(stringResource(Res.string.magpie_live_first_word, liveSeconds(ttft.toDouble())), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                }
            }
            LiveSpeedCell(item, same)
        }
    }
}

@Composable
private fun LiveSpeedCell(item: LiveRequest, same: Boolean) {
    val sp = item.speed
    val style = Theme[typography][caption]
    when {
        same -> Text(stringResource(Res.string.magpie_live_same_chat), style = style, color = Theme[colors][textTertiary], maxLines = 1)
        sp != null && sp.rated -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val curve = sp.curve.map { it ?: 0.0 }
            if (curve.size > 1) {
                MagpieSparkline(curve, Modifier.width(52.dp), color = if (sp.live) MagpieTone.Good.color() else Theme[colors][textTertiary], height = 16.dp)
            }
            Text(
                liveTps(if (sp.live) sp.now else sp.avg),
                style = style.copy(fontWeight = FontWeight.Medium),
                color = if (sp.live) Theme[colors][text] else Theme[colors][textTertiary],
                maxLines = 1,
            )
        }
        else -> Text(
            if (item.phase == "answering") stringResource(Res.string.magpie_live_measuring) else "—",
            style = style,
            color = Theme[colors][textTertiary],
            maxLines = 1,
        )
    }
}

// ── side cards ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun LiveRollingCard(points: List<LiveSample>, nowMs: Long) {
    val lastT = points.lastOrNull()?.at
    // An old reading shows its own ten minutes.
    val end = if (lastT != null && nowMs - lastT > 90_000) lastT else nowMs
    val inSpan = points.filter { it.at >= end - LIVE_ROLL_MS && it.at <= end }
    val values = inSpan.map { it.hermes }
    MagpieCard(
        title = stringResource(Res.string.magpie_live_rolling),
        subtitle = if (values.size > 1) stringResource(Res.string.magpie_live_rolling_peak, values.max(), magpieFixed(values.average(), 1)) else null,
    ) {
        if (values.size > 1) {
            val slots = liveRollingSlots(inSpan, end)
            val accentColor = Theme[colors][accent]
            val gatewayColor = Theme[colors][textTertiary]
            val grid = Theme[colors][stroke]
            val peak = slots.filterNotNull().maxOfOrNull { maxOf(it.first, it.second) }?.coerceAtLeast(1) ?: 1
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.height(110.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                    LiveAxis(peak.toString())
                    LiveAxis("0")
                }
                Canvas(Modifier.weight(1f).height(110.dp)) {
                    val step = size.width / (slots.size - 1).coerceAtLeast(1)
                    val pad = 6f
                    fun y(v: Int) = size.height - pad - (v.toFloat() / peak) * (size.height - 2 * pad)
                    drawLine(grid, Offset(0f, y(0)), Offset(size.width, y(0)), strokeWidth = 1f)
                    drawLine(grid, Offset(0f, y(peak)), Offset(size.width, y(peak)), strokeWidth = 1f)
                    listOf(false, true).forEach { hermes ->
                        val path = Path()
                        var open = false
                        slots.forEachIndexed { i, s ->
                            if (s == null) {
                                open = false
                            } else {
                                val v = if (hermes) s.first else s.second
                                if (open) path.lineTo(i * step, y(v)) else path.moveTo(i * step, y(v))
                                open = true
                            }
                        }
                        drawPath(path, if (hermes) accentColor else gatewayColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        // A lone reading between gaps shows as a dot.
                        slots.forEachIndexed { i, s ->
                            if (s != null && slots.getOrNull(i - 1) == null && slots.getOrNull(i + 1) == null) {
                                drawCircle(if (hermes) accentColor else gatewayColor, 2.dp.toPx(), Offset(i * step, y(if (hermes) s.first else s.second)))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                LiveAxis(stringResource(Res.string.magpie_live_ten_min_ago))
                LiveAxis(stringResource(Res.string.magpie_now))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MagpieLegend(accentColor, stringResource(Res.string.magpie_live_hermes))
                MagpieLegend(gatewayColor, stringResource(Res.string.magpie_live_whole_gateway))
            }
        } else {
            MagpieEmpty(stringResource(Res.string.magpie_live_collecting))
        }
    }
}

/** Axis labels at equal steps across the width, each centred on its step (the ends kept inside). */
@Composable
private fun LiveTicks(labels: List<String>) {
    Layout(content = { labels.forEach { LiveAxis(it) } }, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        layout(width, placeables.maxOfOrNull { it.height } ?: 0) {
            placeables.forEachIndexed { i, p ->
                val f = if (placeables.size > 1) i.toFloat() / (placeables.size - 1) else 0f
                p.place((f * width - p.width / 2f).toInt().coerceIn(0, (width - p.width).coerceAtLeast(0)), 0)
            }
        }
    }
}

@Composable
private fun LiveAxis(words: String) {
    Text(words, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
}

@Composable
private fun LiveChatsCard(chats: List<LiveChat>, looping: List<LiveLoopChat>, nowMs: Long) {
    MagpieCard(title = stringResource(Res.string.magpie_live_chats), subtitle = stringResource(Res.string.magpie_live_chats_detail)) {
        looping.forEach { c ->
            val facts = listOfNotNull(
                c.loops.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_live_replies_stopped, it, it) },
                c.caught.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_live_caught, it) },
                c.model.takeIf { it.isNotBlank() },
                c.last?.let { magpieAgo(it, liveInstant(nowMs)) },
            )
            val said = c.text
            MagpieLiveProblemRow(
                Lucide.Repeat,
                MagpieTone.Bad,
                stringResource(Res.string.magpie_live_looping_chat, liveChatName(c.title, c.chat)),
                facts.joinToString(" · "),
                extra = if (said.isNotBlank()) {
                    { Text(said, style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
                } else null,
            )
        }
        if (chats.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_live_chats_empty))
        } else {
            Column {
                chats.forEach { c ->
                    val state = if (c.inFlight > 0) {
                        stringResource(Res.string.magpie_live_chat_in_flight, c.inFlight)
                    } else {
                        stringResource(
                            when (c.state) {
                                "working" -> Res.string.magpie_live_chat_working
                                "tool" -> Res.string.magpie_live_chat_tool
                                "between" -> Res.string.magpie_live_chat_between
                                else -> Res.string.magpie_live_chat_idle
                            },
                        )
                    }
                    val detail = listOfNotNull(
                        state,
                        pluralStringResource(Res.plurals.magpie_live_chat_requests, c.requests, c.requests),
                        c.last?.let { magpieAgo(it, liveInstant(nowMs)) },
                    )
                    val dot = when {
                        c.looping -> MagpieTone.Bad
                        c.inFlight > 0 -> MagpieTone.Good
                        else -> MagpieTone.Neutral
                    }
                    MagpieRow(
                        liveChatName(c.title, c.chat),
                        detail = detail.joinToString(" · "),
                        value = c.avgTps?.takeIf { it > 0 }?.let(::liveTps),
                        leading = {
                            if (dot == MagpieTone.Neutral) {
                                Box(Modifier.size(8.dp).background(Theme[colors][textTertiary].copy(alpha = 0.5f), RoundedCornerShape(50)))
                            } else {
                                MagpieDot(dot)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveLanesCard(lanes: List<LiveLane>) {
    MagpieCard(title = stringResource(Res.string.magpie_live_lanes), subtitle = stringResource(Res.string.magpie_live_lanes_detail)) {
        if (lanes.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_live_lanes_empty))
        } else {
            val max = lanes.maxOf { maxOf(it.limit ?: 0, it.busy) }.coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                lanes.forEach { lane ->
                    val limit = lane.limit
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    lane.providerName.ifBlank { stringResource(Res.string.magpie_live_account) },
                                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                                    color = Theme[colors][text],
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                MagpieLiveTag(lane.account)
                            }
                            if (lane.waiting > 0) MagpiePill(stringResource(Res.string.magpie_live_lane_waiting, lane.waiting), MagpieTone.Warn)
                            Text(
                                if (limit != null) stringResource(Res.string.magpie_live_lane_busy_of, lane.busy, limit) else stringResource(Res.string.magpie_live_lane_busy, lane.busy),
                                style = Theme[typography][caption],
                                color = Theme[colors][textSecondary],
                                maxLines = 1,
                            )
                        }
                        MagpieMeter((lane.busy.toDouble() / max).coerceAtLeast(0.03), tone = if (lane.waiting > 0) MagpieTone.Warn else MagpieTone.Accent)
                    }
                }
            }
        }
    }
}

// ── last hour ───────────────────────────────────────────────────────────────────────────────

private class HourNumber(val name: String, val mine: Long, val theirs: Long?, val bad: Boolean)

@Composable
private fun LiveHourCard(reply: LiveReply, nowMs: Long, wide: Boolean) {
    val hour = reply.hour
    val me = hour.hermes
    val gw = hour.gateway
    val since = overviewEpochMs(hour.since)
    MagpieCard(
        title = stringResource(Res.string.magpie_live_hour),
        subtitle = since?.let { stringResource(Res.string.magpie_live_since, liveClockTime(it)) },
    ) {
        val nums = listOf(
            HourNumber(stringResource(Res.string.magpie_live_hour_requests), me.calls, gw.calls, false),
            HourNumber(stringResource(Res.string.magpie_live_hour_retried), me.retried, gw.retried, false),
            HourNumber(stringResource(Res.string.magpie_live_hour_handed_on), me.handedOn, null, false),
            HourNumber(stringResource(Res.string.magpie_live_hour_failed), me.errors, gw.errors, true),
            HourNumber(stringResource(Res.string.magpie_live_hour_canceled), me.canceled, gw.canceled, false),
            HourNumber(stringResource(Res.string.magpie_live_hour_loops), me.loops, gw.loops, true),
        )
        val hermesOnly = stringResource(Res.string.magpie_live_hermes_only)
        val subs = nums.map { n -> n.theirs?.let { stringResource(Res.string.magpie_live_gateway_count, magpieCount(it)) } ?: hermesOnly }
        MagpieLiveGrid(nums.indices.toList(), if (wide) 6 else 3) { i, modifier ->
            val n = nums[i]
            MagpieLiveMini(
                n.name,
                magpieCount(n.mine),
                modifier,
                sub = subs[i],
                tone = if (n.mine > 0 && n.bad) MagpieTone.Bad else MagpieTone.Neutral,
                faint = n.mine == 0L,
            )
        }
        if (!hour.complete) LiveFoot(stringResource(Res.string.magpie_live_hour_partial, hour.rowsRead))
        MagpieDivider()
        Text(stringResource(Res.string.magpie_live_went_wrong), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
        val groups = liveGroupEvents(reply.recent)
        if (groups.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_live_went_wrong_none))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { groups.forEach { LiveEventRow(it, nowMs) } }
        }
    }
}

@Composable
private fun LiveEventRow(group: LiveEventGroup, nowMs: Long) {
    val e = group.event
    val (kindWord, tone) = when (e.kind) {
        "loop" -> stringResource(Res.string.magpie_live_kind_loop) to MagpieTone.Bad
        "canceled" -> stringResource(Res.string.magpie_live_kind_canceled) to MagpieTone.Neutral
        "handed_on" -> stringResource(Res.string.magpie_live_kind_handed_on) to MagpieTone.Warn
        "retried" -> stringResource(Res.string.magpie_live_kind_retried) to MagpieTone.Warn
        else -> stringResource(Res.string.magpie_live_kind_error) to MagpieTone.Bad
    }
    val name = listOf(e.model, e.providerName).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_live_a_request) }
    val facts = listOfNotNull(
        e.text.takeIf { it.isNotBlank() },
        e.tries.takeIf { it > 1 }?.let { stringResource(Res.string.magpie_live_tries, it) },
        e.status?.takeIf { it != 200 }?.let { stringResource(Res.string.magpie_live_status, it) },
        e.ms.takeIf { it > 0 }?.let { liveSeconds(it.toDouble()) },
    )
    val ago = e.t?.let { magpieAgo(it, liveInstant(nowMs)) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.widthIn(min = 76.dp)) { MagpiePill(kindWord, tone) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (group.times > 1) Text("×${group.times}", style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][textSecondary])
            }
            if (facts.isNotEmpty()) {
                Text(facts.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (ago != null) {
            Text(
                if (group.times > 1) stringResource(Res.string.magpie_live_latest, ago) else ago,
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
            )
        }
    }
}

// ── health ──────────────────────────────────────────────────────────────────────────────────

@Composable
private fun healthKindColor(kind: LiveHealthKind): Color = when (kind) {
    LiveHealthKind.Errors -> Theme[colors][danger]
    LiveHealthKind.Retried -> Theme[colors][warning]
    LiveHealthKind.Canceled -> magpieSeriesColor(7)
    LiveHealthKind.Loops -> LIVE_VIOLET
}

@Composable
private fun healthKindName(kind: LiveHealthKind): String = stringResource(
    when (kind) {
        LiveHealthKind.Errors -> Res.string.magpie_live_health_failed
        LiveHealthKind.Retried -> Res.string.magpie_live_health_retried
        LiveHealthKind.Canceled -> Res.string.magpie_live_health_canceled
        LiveHealthKind.Loops -> Res.string.magpie_live_health_loops
    },
)

@Composable
private fun healthKindText(kind: LiveHealthKind): String = stringResource(
    when (kind) {
        LiveHealthKind.Errors -> Res.string.magpie_live_health_failed_text
        LiveHealthKind.Retried -> Res.string.magpie_live_health_retried_text
        LiveHealthKind.Canceled -> Res.string.magpie_live_health_canceled_text
        LiveHealthKind.Loops -> Res.string.magpie_live_health_loops_text
    },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveHealthSection(
    health: LiveHealthReply?,
    controls: MagpieLiveControls,
    onControls: (MagpieLiveControls) -> Unit,
    notes: List<String>,
    error: String?,
    wide: Boolean,
) {
    val days = controls.days
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MagpieSectionTitle(stringResource(Res.string.magpie_live_health))
        Text(
            if (days == 1) stringResource(Res.string.magpie_live_health_detail_hours) else stringResource(Res.string.magpie_live_health_detail_days, days),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MagpieChoices(listOf(false, true), controls.wholeGateway, { onControls(controls.copy(wholeGateway = it)) }, {
                stringResource(if (it) Res.string.magpie_live_whole_gateway else Res.string.magpie_live_hermes)
            })
            MagpieChoices(HEALTH_DAYS, days, { onControls(controls.copy(days = it)) }, {
                if (it == 1) stringResource(Res.string.magpie_live_range_day) else stringResource(Res.string.magpie_live_range_days, it)
            })
        }
    }
    val block = health?.let { if (controls.wholeGateway) it.gateway else it.hermes }
    when {
        health == null && error != null -> MagpieNotice(error, MagpieTone.Bad)
        health == null -> Skeleton(Modifier.fillMaxWidth().height(140.dp))
        block == null -> MagpieCard { MagpieEmpty(notes.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_live_health_none_data) }) }
        else -> {
            MagpieNotes(notes)
            LiveHealthBody(health, block, controls.wholeGateway, days, wide)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveHealthBody(health: LiveHealthReply, block: LiveHealthBlock, wholeGateway: Boolean, days: Int, wide: Boolean) {
    val other = if (wholeGateway) health.hermes else health.gateway
    val otherName = stringResource(if (wholeGateway) Res.string.magpie_live_hermes else Res.string.magpie_live_whole_gateway)
    MagpieLiveGrid(LiveHealthKind.entries, if (wide) 4 else 2, gap = 10.dp, equalHeight = true) { kind, modifier ->
        LiveHealthTile(kind, block, other, otherName, modifier)
    }
    val daily = block.series.map { it.problems }
    val active = daily.count { it > 0 }
    val firstDay = block.series.getOrNull(daily.indexOfFirst { it > 0 })?.label.orEmpty()
    val chart: @Composable () -> Unit = {
        MagpieCard(title = stringResource(if (days == 1) Res.string.magpie_live_by_hour else Res.string.magpie_live_by_day)) {
            MagpieStackedBars(
                block.series.map { p -> listOf(p.errors, p.retried, p.canceled, p.loops).map { it.toDouble() } },
                LiveHealthKind.entries.map { healthKindColor(it) },
                height = 140.dp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                LiveAxis(block.series.firstOrNull()?.label.orEmpty())
                LiveAxis(block.series.lastOrNull()?.label.orEmpty())
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LiveHealthKind.entries.forEach { MagpieLegend(healthKindColor(it), healthKindName(it)) }
            }
        }
    }
    val apps: @Composable () -> Unit = {
        MagpieCard(
            title = stringResource(Res.string.magpie_live_apps),
            subtitle = when {
                active > 1 -> stringResource(Res.string.magpie_live_apps_detail)
                active == 1 -> stringResource(Res.string.magpie_live_health_one_day, firstDay)
                else -> stringResource(Res.string.magpie_live_health_clean)
            },
        ) {
            if (health.apps.isEmpty()) {
                MagpieEmpty(stringResource(Res.string.magpie_live_apps_empty))
            } else {
                Column {
                    health.apps.forEach { a ->
                        val facts = listOfNotNull(
                            a.loops.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_live_loops, it.toInt(), it.toInt()) },
                            a.errors.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_live_n_failed, magpieCount(it)) },
                            a.retried.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_live_n_retried, magpieCount(it)) },
                            a.canceled.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_live_n_canceled, magpieCount(it)) },
                        )
                        val failShare = if (a.calls > 0) a.errors.toDouble() / a.calls else 0.0
                        MagpieRow(
                            a.name.ifBlank { a.id },
                            modifier = if (a.hermes) Modifier.background(MagpieTone.Accent.soft(), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp) else Modifier,
                            detail = facts.joinToString(" · ").ifBlank { null },
                            value = if (failShare >= 0.05) stringResource(Res.string.magpie_live_pct_failed, livePercent(failShare)) else null,
                            valueDetail = stringResource(Res.string.magpie_live_of, magpieCount(a.calls)),
                            tone = if (failShare >= 0.05) MagpieTone.Bad else MagpieTone.Neutral,
                        )
                    }
                }
            }
        }
    }
    if (active > 1 && wide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1.6f)) { chart() }
            Column(Modifier.weight(1f)) { apps() }
        }
    } else {
        if (active > 1) chart()
        apps()
    }
}

@Composable
private fun LiveHealthTile(kind: LiveHealthKind, block: LiveHealthBlock, other: LiveHealthBlock?, otherName: String, modifier: Modifier) {
    val count = block.count(kind)
    val rate = block.rate(kind)
    val tone = when {
        kind == LiveHealthKind.Loops && count > 0 -> MagpieTone.Bad
        kind == LiveHealthKind.Errors && (rate ?: 0.0) >= 0.05 -> MagpieTone.Bad
        kind == LiveHealthKind.Errors && (rate ?: 0.0) >= 0.01 -> MagpieTone.Warn
        else -> MagpieTone.Neutral
    }
    val stripe = healthKindColor(kind)
    MagpieCard(modifier, padding = 12.dp) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Brush.horizontalGradient(listOf(stripe, Color.Transparent)), RoundedCornerShape(2.dp)))
        MagpieLiveMini(
            healthKindName(kind),
            magpieCount(count),
            sub = stringResource(Res.string.magpie_live_rate_of, livePercent(rate), magpieCount(block.calls)),
            tone = tone,
        )
        Text(
            healthKindText(kind),
            style = Theme[typography][caption].copy(fontSize = 12.sp),
            color = Theme[colors][textTertiary],
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (other != null) {
            Text(
                stringResource(Res.string.magpie_live_other_side, otherName, magpieCount(other.count(kind)), livePercent(other.rate(kind))),
                style = Theme[typography][caption].copy(fontSize = 12.sp),
                color = Theme[colors][textSecondary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
