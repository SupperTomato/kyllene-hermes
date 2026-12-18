package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.TRAFFIC_OTHER
import dev.hermeskotlin.core.magpie.TrafficDay
import dev.hermeskotlin.core.magpie.TrafficHeatReply
import dev.hermeskotlin.core.magpie.TrafficMetric
import dev.hermeskotlin.core.magpie.TrafficReply
import dev.hermeskotlin.core.magpie.TrafficShare
import dev.hermeskotlin.core.magpie.TrafficStacks
import dev.hermeskotlin.core.magpie.TrafficSummary
import dev.hermeskotlin.core.magpie.TrafficTotals
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.trafficHeatSummary
import dev.hermeskotlin.core.magpie.trafficRunning
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Skeleton
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.pow

private val PERIODS = listOf(7, 14, 30)
private val HEAT_PERIODS = listOf(7, 30)

/** How the daily chart splits a day: not at all, by model, by provider. */
private enum class Split { Total, Model, Provider }

/** The Traffic tab: this period against the one before, per day, who carried it, tokens and cache, weekday × hour. */
@Composable
internal fun MagpieTrafficTab() {
    var days by rememberSaveable { mutableStateOf(30) }
    var heatDays by rememberSaveable { mutableStateOf(30) }
    val load = trafficKeep(rememberMagpie("usage-traffic", mapOf("days" to "$days")) { it.decodeMagpie<TrafficReply>() })
    val heat = trafficKeep(rememberMagpie("usage-heatmap", mapOf("days" to "$heatDays")) { it.decodeMagpie<TrafficHeatReply>() })
    // The daily split by model or provider comes with the page's summary, as on the desktop.
    val summary = rememberMagpie("summary") { it.decodeMagpie<TrafficSummary>() }
    MagpieLoaded(load) { reply ->
        MagpieTrafficView(
            reply,
            days = days,
            onDays = { days = it },
            heat = heat.value,
            heatDays = heatDays,
            onHeatDays = { heatDays = it },
            heatError = heat.error,
            onHeatRetry = heat.retry,
            stacks = summary.value?.hermes?.stack,
            notes = load.notes,
            fetchedAt = load.fetchedAt,
        )
    }
}

/**
 * [load] with its last value kept while a new query is read (a period just picked), so the tab doesn't fall back
 * to a skeleton for every change.
 */
@Composable
internal fun <T : Any> trafficKeep(load: MagpieLoad<T>): MagpieLoad<T> {
    val kept = remember { arrayOfNulls<Any>(1) }
    if (load.value != null) kept[0] = load.value
    @Suppress("UNCHECKED_CAST")
    val last = kept[0] as T?
    return if (load.value == null && load.error == null && last != null) load.copy(value = last) else load
}

/** The Traffic tab drawn from its replies (the heatmap's and the summary's split may be missing). */
@Composable
internal fun MagpieTrafficView(
    reply: TrafficReply,
    days: Int = reply.days,
    onDays: (Int) -> Unit = {},
    heat: TrafficHeatReply? = null,
    heatDays: Int = 30,
    onHeatDays: (Int) -> Unit = {},
    heatError: String? = null,
    onHeatRetry: () -> Unit = {},
    stacks: TrafficStacks? = null,
    notes: List<String> = emptyList(),
    fetchedAt: String? = null,
) {
    MagpieTabScroll {
        Header(reply, days, onDays, fetchedAt)
        MagpieNotes(notes)
        Tiles(reply, days)
        Daily(reply, stacks)
        MagpieColumns(left = { Shares(reply, days) }, right = { TokensCard(reply, days) })
        Heat(heat, heatDays, onHeatDays, heatError, onHeatRetry)
        TrafficFootnote(stringResource(Res.string.magpie_traffic_estimates))
    }
}

@Composable
private fun Header(reply: TrafficReply, days: Int, onDays: (Int) -> Unit, fetchedAt: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MagpieChoices(PERIODS, days, onDays, { stringResource(Res.string.magpie_traffic_days, it) }, Modifier.weight(1f))
            MagpieUpdated(fetchedAt)
        }
        val now = reply.current.series
        val before = reply.previous.series
        val range = when {
            now.isEmpty() -> stringResource(Res.string.magpie_traffic_last_days, days)
            before.isEmpty() -> stringResource(Res.string.magpie_traffic_range, now.first().label, now.last().label)
            else -> stringResource(Res.string.magpie_traffic_range_against, now.first().label, now.last().label, before.first().label, before.last().label)
        }
        Text(range, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    }
}

// The headline tiles.

private class Tile(
    val name: StringResource,
    val now: Double?,
    val before: Double?,
    val format: (Double) -> String,
    val invert: Boolean,
    val sub: String?,
    val trend: List<Double>?,
)

@Composable
private fun Tiles(reply: TrafficReply, days: Int) {
    val now = reply.current.totals
    val before = reply.previous.totals
    val compare = reply.comparable
    val series = reply.current.series
    val trends = series.count { it.calls > 0 } > 3
    val calls = now.calls.takeIf { it > 0 }
    val tiles = listOf(
        Tile(
            Res.string.magpie_traffic_requests, now.calls.toDouble(), before.calls.toDouble(), { magpieCount(it.toLong()) }, false,
            stringResource(Res.string.magpie_traffic_about_a_day, magpieCount((now.calls.toDouble() / days.coerceAtLeast(1)).toLong())),
            series.map { it.calls.toDouble() }.takeIf { trends },
        ),
        Tile(
            Res.string.magpie_traffic_tokens, now.allTokens.toDouble(), before.allTokens.toDouble(), { magpieCount(it.toLong()) }, false,
            calls?.let { stringResource(Res.string.magpie_traffic_per_request, magpieCount(now.allTokens / it)) },
            series.map { it.tokens.toDouble() }.takeIf { trends },
        ),
        Tile(
            Res.string.magpie_traffic_cost, now.cost, before.cost, ::magpieUsd, true,
            calls?.let { stringResource(Res.string.magpie_traffic_per_request, magpieUsd(now.cost / it)) },
            series.map { it.cost }.takeIf { trends },
        ),
        Tile(
            Res.string.magpie_traffic_error_rate, now.errorRate, before.errorRate, ::trafficRate, true,
            stringResource(Res.string.magpie_traffic_failed, magpieCount(now.errors)), null,
        ),
        Tile(
            Res.string.magpie_traffic_first_token, now.ttftMs, before.ttftMs, ::magpieDuration, true,
            stringResource(Res.string.magpie_traffic_average_wait), null,
        ),
        Tile(
            Res.string.magpie_traffic_cache_hits, now.cacheHit, before.cacheHit, { magpiePercent(it, 1) }, false,
            stringResource(Res.string.magpie_traffic_of_prompt), null,
        ),
    )
    TrafficGrid(tiles, minWidth = 150.dp, maxPerRow = 6, equalHeight = true) { tile, modifier -> TileView(tile, compare, modifier) }
}

@Composable
private fun TileView(tile: Tile, compare: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier
            .glass(shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            stringResource(tile.name),
            style = Theme[typography][caption].copy(fontSize = 12.sp),
            color = Theme[colors][textTertiary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val value = tile.now?.takeIf { !it.isNaN() }
        Text(
            value?.let(tile.format) ?: "—",
            style = Theme[typography][title].copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
            color = Theme[colors][text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (compare) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                TrafficDelta(value, tile.before, invert = tile.invert)
                Text(
                    stringResource(Res.string.magpie_traffic_was, tile.before?.let(tile.format) ?: "—"),
                    style = Theme[typography][caption].copy(fontSize = 12.sp),
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else if (tile.sub != null) {
            Text(tile.sub, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (tile.trend != null) MagpieSparkline(tile.trend, Modifier.padding(top = 4.dp), height = 20.dp)
    }
}

// The daily chart.

@Composable
private fun TrafficMetric.color(): Color = when (this) {
    TrafficMetric.Requests -> magpieSeriesColor(0)
    TrafficMetric.Tokens -> magpieSeriesColor(1)
    TrafficMetric.Cost -> magpieSeriesColor(3)
}

private fun TrafficMetric.format(value: Double): String = when (this) {
    TrafficMetric.Cost -> magpieUsd(value)
    else -> magpieCount(value.toLong())
}

@Composable
private fun TrafficMetric.label(): String = stringResource(
    when (this) {
        TrafficMetric.Requests -> Res.string.magpie_traffic_requests
        TrafficMetric.Tokens -> Res.string.magpie_traffic_tokens
        TrafficMetric.Cost -> Res.string.magpie_traffic_cost
    },
)

@Composable
private fun Daily(reply: TrafficReply, stacks: TrafficStacks?) {
    var metric by rememberSaveable { mutableStateOf(TrafficMetric.Requests) }
    var split by rememberSaveable { mutableStateOf(Split.Model) }
    var average by rememberSaveable { mutableStateOf(true) }
    var running by rememberSaveable { mutableStateOf(false) }
    var picked by remember(reply) { mutableStateOf<Int?>(null) }
    val series = reply.current.series
    val activeIdx = series.indices.filter { series[it].calls > 0 }
    val sparse = activeIdx.size in 1..3
    val shownIdx = if (sparse) activeIdx else series.indices.toList()
    val canSplit = stacks?.model?.keys?.isNotEmpty() == true || stacks?.provider?.keys?.isNotEmpty() == true
    val stack = when (split) {
        Split.Model -> stacks?.model
        Split.Provider -> stacks?.provider
        Split.Total -> null
    }?.takeIf { it.keys.isNotEmpty() }
    val cumulative = running && !sparse
    val titleRes = when (metric) {
        TrafficMetric.Requests -> Res.string.magpie_traffic_requests_per_day
        TrafficMetric.Tokens -> Res.string.magpie_traffic_tokens_per_day
        TrafficMetric.Cost -> Res.string.magpie_traffic_cost_per_day
    }
    val subtitle = if (sparse) {
        stringResource(Res.string.magpie_traffic_only_days, activeIdx.joinToString(", ") { series[it].label }, series.size)
    } else {
        stringResource(Res.string.magpie_traffic_active_days, activeIdx.size, series.size)
    }
    MagpieCard(title = stringResource(titleRes), subtitle = subtitle) {
        TrafficControls {
            MagpieChoices(TrafficMetric.entries, metric, { metric = it }, { it.label() })
            if (canSplit) {
                MagpieChoices(Split.entries, split, { split = it }, {
                    stringResource(
                        when (it) {
                            Split.Total -> Res.string.magpie_traffic_split_total
                            Split.Model -> Res.string.magpie_traffic_split_model
                            Split.Provider -> Res.string.magpie_traffic_split_provider
                        },
                    )
                })
            }
            if (!sparse) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrafficToggle(stringResource(Res.string.magpie_traffic_average), average && !cumulative) { average = !average }
                    TrafficToggle(stringResource(Res.string.magpie_traffic_running), cumulative) { running = !running }
                }
            }
        }
        if (activeIdx.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_traffic_no_traffic))
            return@MagpieCard
        }
        val totals = shownIdx.map { metric.of(series[it]) }
        val otherColor = trafficOtherColor()
        val keyColors = stack?.keys?.mapIndexed { i, k -> if (k.id == TRAFFIC_OTHER) otherColor else magpieSeriesColor(i) }.orEmpty()
        val rawParts = stack?.parts(metric, series.size)?.let { all -> shownIdx.map { all[it] } }
        val parts = if (cumulative && rawParts != null) {
            val keys = rawParts.firstOrNull()?.size ?: 0
            val runs = List(keys) { k -> trafficRunning(rawParts.map { it.getOrElse(k) { 0.0 } }) }
            rawParts.indices.map { d -> List(keys) { k -> runs[k][d] } }
        } else rawParts
        val values = if (cumulative) trafficRunning(totals) else totals
        val mean = if (average && !cumulative && !sparse) totals.average() else null
        val selected = picked?.takeIf { it in shownIdx.indices }
        DailyChart(
            values = values,
            parts = parts,
            partColors = keyColors,
            color = metric.color(),
            labels = shownIdx.map { series[it].label },
            mean = mean,
            selected = selected,
            onSelect = { picked = it },
            format = { metric.format(it) },
            sparse = sparse,
            description = stringResource(titleRes),
        )
        if (stack != null && rawParts != null) {
            TrafficLegendRow {
                stack.keys.forEachIndexed { i, key ->
                    val v = if (selected != null) rawParts[selected].getOrElse(i) { 0.0 } else rawParts.sumOf { it.getOrElse(i) { 0.0 } }
                    if (v > 0) MagpieLegend(keyColors[i], if (key.id == TRAFFIC_OTHER) stringResource(Res.string.magpie_traffic_other) else key.label, value = metric.format(v))
                }
            }
        }
        if (mean != null) {
            val dash = Theme[colors][text].copy(alpha = 0.55f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(Modifier.width(14.dp).height(2.dp)) {
                    drawLine(dash, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = size.height, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 3f)))
                }
                Text(stringResource(Res.string.magpie_traffic_average_a_day, metric.format(mean)), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
        }
        val day = selected?.let { series[shownIdx[it]] }
        if (day != null) {
            DayDetail(day)
        } else {
            Text(stringResource(Res.string.magpie_traffic_tap_day), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
private fun DayDetail(day: TrafficDay) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][well], shape).padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(day.label, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        val bits = buildList {
            add(stringResource(Res.string.magpie_traffic_n_requests, magpieCount(day.calls)))
            add(stringResource(Res.string.magpie_traffic_n_tokens, magpieCount(day.tokens)))
            add(magpieUsd(day.cost))
            if (day.errors > 0) add(stringResource(Res.string.magpie_traffic_failed, magpieCount(day.errors)))
        }
        Text(bits.joinToString(" · "), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
    }
}

/** A chip that's on or off, in the look of [MagpieChoices]. */
@Composable
internal fun TrafficToggle(name: String, on: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        (if (on) "✓ " else "") + name,
        style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
        color = if (on) Theme[colors][text] else Theme[colors][textSecondary],
        maxLines = 1,
        modifier = Modifier
            .background(if (on) Theme[colors][accentSoft] else Color.Transparent, shape)
            .border(1.dp, if (on) Color.Transparent else Theme[colors][stroke], shape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun DailyChart(
    values: List<Double>,
    parts: List<List<Double>>?,
    partColors: List<Color>,
    color: Color,
    labels: List<String>,
    mean: Double?,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    format: (Double) -> String,
    sparse: Boolean,
    description: String,
) {
    val peak = (parts?.maxOfOrNull { it.sum() } ?: values.maxOrNull() ?: 0.0).coerceAtLeast(0.0)
    val height = if (sparse) 150.dp else 170.dp
    val axis = Theme[colors][textTertiary]
    val gridColor = Theme[colors][stroke]
    val small = Theme[typography][caption].copy(fontSize = 12.sp)
    // A few days alone: bars of a readable width, not slabs across the card.
    val width = if (sparse) Modifier.widthIn(max = 44.dp + 88.dp * labels.size) else Modifier
    Column(width, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f).height(height)) {
                Canvas(Modifier.matchParentSize()) {
                    // Gridlines at the top, half and base.
                    listOf(0f, 0.5f, 1f).forEach { f ->
                        val y = (size.height * f).coerceIn(0.5f, size.height - 0.5f)
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, pathEffect = if (f < 1f) PathEffect.dashPathEffect(floatArrayOf(3f, 4f)) else null)
                    }
                }
                if (parts != null) {
                    MagpieStackedBars(parts, partColors, height = height, selected = selected, onSelect = onSelect, description = description)
                } else {
                    MagpieBars(values, height = height, color = color, selected = selected, onSelect = onSelect, description = description)
                }
                if (mean != null && peak > 0) {
                    val line = Theme[colors][text].copy(alpha = 0.55f)
                    Canvas(Modifier.matchParentSize()) {
                        val y = size.height - size.height * (mean / peak).toFloat().coerceIn(0f, 1f)
                        drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                    }
                }
            }
            Column(Modifier.width(44.dp).height(height).padding(start = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(format(peak), style = small, color = axis, maxLines = 1)
                Text(format(peak / 2), style = small, color = axis, maxLines = 1)
                Text("0", style = small, color = axis, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 44.dp)) {
            if (sparse) {
                labels.forEach { Text(it, style = small, color = axis, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
            } else if (labels.isNotEmpty()) {
                Text(labels.first(), style = small, color = axis, maxLines = 1)
                Spacer(Modifier.weight(1f))
                if (labels.size > 4) Text(labels[labels.size / 2], style = small, color = axis, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text(labels.last(), style = small, color = axis, maxLines = 1)
            }
        }
    }
}

// Who carried the traffic.

@Composable
private fun Shares(reply: TrafficReply, days: Int) {
    var byProvider by rememberSaveable { mutableStateOf(false) }
    var metric by rememberSaveable { mutableStateOf(TrafficMetric.Requests) }
    val rows = if (byProvider) reply.providers else reply.models
    val total = rows.sumOf { metric.now(it) }
    val hasBefore = rows.any { metric.before(it) > 0 }
    val other = trafficOtherColor()
    val rowColors = rows.mapIndexed { i, r -> if (r.isOther) other else magpieSeriesColor(i) }
    MagpieCard(
        title = stringResource(Res.string.magpie_traffic_who),
        subtitle = stringResource(if (byProvider) Res.string.magpie_traffic_who_hint_providers else Res.string.magpie_traffic_who_hint_models, days),
    ) {
        TrafficControls {
            MagpieChoices(listOf(false, true), byProvider, { byProvider = it }, {
                stringResource(if (it) Res.string.magpie_traffic_providers else Res.string.magpie_traffic_models)
            })
            MagpieChoices(TrafficMetric.entries, metric, { metric = it }, { it.label() })
        }
        if (rows.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_traffic_no_traffic))
            return@MagpieCard
        }
        StackRow(stringResource(Res.string.magpie_traffic_this_period), rows.map { metric.now(it) }, rowColors, metric, dim = false)
        if (hasBefore) {
            StackRow(stringResource(Res.string.magpie_traffic_before), rows.map { metric.before(it) }, rowColors, metric, dim = true)
        } else {
            Text(stringResource(Res.string.magpie_traffic_nothing_before, days), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        Column(Modifier.padding(top = 2.dp)) {
            rows.forEachIndexed { i, row -> ShareRow(row, rowColors[i], metric, total, hasBefore) }
        }
    }
}

@Composable
private fun StackRow(name: String, values: List<Double>, partColors: List<Color>, metric: TrafficMetric, dim: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(78.dp))
        Box(Modifier.weight(1f)) {
            MagpieShareBar(values, if (dim) partColors.map { it.copy(alpha = it.alpha * 0.6f) } else partColors, height = 10.dp)
        }
        Text(
            metric.format(values.sum()),
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
            color = if (dim) Theme[colors][textSecondary] else Theme[colors][text],
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 52.dp),
        )
    }
}

@Composable
private fun ShareRow(row: TrafficShare, swatch: Color, metric: TrafficMetric, total: Double, hasBefore: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TrafficSwatch(swatch)
        Text(
            if (row.isOther) stringResource(Res.string.magpie_traffic_other) else row.label,
            style = Theme[typography][bodySmall],
            color = if (row.isOther) Theme[colors][textSecondary] else Theme[colors][text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val now = metric.now(row)
        Text(metric.format(now), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1)
        Text(
            if (total > 0) trafficRate(now / total) else "—",
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.width(40.dp),
        )
        Box(Modifier.width(56.dp), contentAlignment = Alignment.CenterEnd) {
            val before = metric.before(row)
            when {
                before > 0 -> TrafficDelta(now, before, invert = metric == TrafficMetric.Cost)
                hasBefore && now > 0 -> Text(stringResource(Res.string.magpie_traffic_new), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary])
            }
        }
    }
}

// Tokens and the cache.

@Composable
private fun TokensCard(reply: TrafficReply, days: Int) {
    val t: TrafficTotals = reply.current.totals
    val names = listOf(
        Res.string.magpie_traffic_cache_reads, Res.string.magpie_traffic_cache_writes,
        Res.string.magpie_traffic_fresh_input, Res.string.magpie_traffic_output,
    )
    val values = listOf(t.cacheRead, t.cacheWrite, t.input, t.output).map { it.toDouble() }
    // Kept apart from the first series colours, which mean models elsewhere on the tab.
    val partColors = listOf(magpieSeriesColor(6), magpieSeriesColor(7), magpieSeriesColor(5), magpieSeriesColor(4))
    val total = values.sum()
    val savings = reply.savings?.takeIf { it.cacheRead > 0 }
    MagpieCard(title = stringResource(Res.string.magpie_traffic_tokens_title, days), subtitle = stringResource(Res.string.magpie_traffic_tokens_hint)) {
        if (total <= 0) {
            MagpieEmpty(stringResource(Res.string.magpie_traffic_no_tokens))
            return@MagpieCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            TrafficFact(
                stringResource(Res.string.magpie_traffic_tokens),
                magpieCount(total.toLong()),
                Modifier.weight(1f),
                sub = t.cacheHit?.let { stringResource(Res.string.magpie_traffic_from_cache, magpiePercent(it, 1)) },
                valueSize = 20,
            )
            if (savings != null) {
                TrafficFact(
                    stringResource(Res.string.magpie_traffic_saved),
                    magpieUsd(savings.net.coerceAtLeast(0.0)),
                    Modifier.weight(1f),
                    sub = stringResource(Res.string.magpie_traffic_instead_of, magpieUsd(savings.cost), magpieUsd(savings.withoutCache)),
                    tone = if (savings.net > 0) MagpieTone.Good else MagpieTone.Neutral,
                    valueSize = 20,
                )
            }
        }
        MagpieShareBar(values, partColors, height = 12.dp)
        TrafficLegendRow {
            names.forEachIndexed { i, name ->
                MagpieLegend(partColors[i], stringResource(name), value = magpieCount(values[i].toLong()))
            }
        }
        if (t.reasoning > 0) {
            Text(stringResource(Res.string.magpie_traffic_thinking, magpieCount(t.reasoning)), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (savings != null) {
            val (big, rest) = savings.split()
            val top = big.maxOfOrNull { it.saved }?.coerceAtLeast(1e-9) ?: 1.0
            MagpieDivider()
            Text(stringResource(Res.string.magpie_traffic_saved_per_model), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
            val green = Theme[colors][success]
            big.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(m.label, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.3f))
                    TrafficBar(m.saved.coerceAtLeast(0.0) / top, green, Modifier.weight(1f))
                    Text(
                        magpieUsd(m.saved.coerceAtLeast(0.0)),
                        style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                        color = Theme[colors][text],
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(min = 56.dp),
                    )
                }
            }
            val foot = buildList {
                if (rest.isNotEmpty()) add(stringResource(Res.string.magpie_traffic_more_saved, rest.size, magpieUsd(rest.sumOf { it.saved.coerceAtLeast(0.0) })))
                add(stringResource(Res.string.magpie_traffic_write_extra, magpieUsd(savings.writeExtra)))
                val priced = savings.pricedShare
                if (priced != null && priced < 0.98) add(stringResource(Res.string.magpie_traffic_priced_share, magpiePercent(priced)))
            }
            Text(foot.joinToString(" "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

// When the traffic comes.

private val WEEKDAYS = listOf(
    Res.string.magpie_traffic_mon, Res.string.magpie_traffic_tue, Res.string.magpie_traffic_wed, Res.string.magpie_traffic_thu,
    Res.string.magpie_traffic_fri, Res.string.magpie_traffic_sat, Res.string.magpie_traffic_sun,
)

private fun hour(h: Int): String = h.toString().padStart(2, '0') + ":00"

@Composable
private fun Heat(heat: TrafficHeatReply?, days: Int, onDays: (Int) -> Unit, error: String?, onRetry: () -> Unit) {
    var metric by rememberSaveable { mutableStateOf(TrafficMetric.Requests) }
    var picked by remember(heat, metric) { mutableStateOf<Pair<Int, Int>?>(null) }
    MagpieCard(title = stringResource(Res.string.magpie_traffic_heat_title, days), subtitle = stringResource(Res.string.magpie_traffic_heat_hint)) {
        TrafficControls {
            MagpieChoices(TrafficMetric.entries, metric, { metric = it }, { it.label() })
            MagpieChoices(HEAT_PERIODS, days, onDays, { stringResource(Res.string.magpie_traffic_days_short, it) })
        }
        if (error != null && heat == null) {
            MagpieNotice(error, MagpieTone.Bad)
            Button(stringResource(Res.string.magpie_retry), onClick = onRetry, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
        }
        when {
            heat == null && error == null -> Skeleton(Modifier.fillMaxWidth().height(150.dp))
            heat == null -> Unit
            !heat.complete -> MagpieEmpty(stringResource(Res.string.magpie_traffic_no_traffic))
            else -> HeatBody(heat, metric, picked) { picked = it }
        }
    }
}

@Composable
private fun HeatBody(heat: TrafficHeatReply, metric: TrafficMetric, picked: Pair<Int, Int>?, onPick: (Pair<Int, Int>?) -> Unit) {
    val grid = heat.grid(metric)
    val summary = trafficHeatSummary(grid)
    val names = WEEKDAYS.map { stringResource(it) }
    if (summary.shownDays.isNotEmpty() && summary.peak > 0) {
        HeatGrid(grid, summary.shownDays, names, summary.peak, picked, onPick)
    }
    if (picked != null) {
        Text(
            stringResource(Res.string.magpie_traffic_heat_cell, names[picked.first], hour(picked.second), metric.format(grid[picked.first][picked.second])),
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
            color = Theme[colors][text],
        )
    }
    val peakDay = summary.peakDay
    val peakHour = summary.peakHour
    val words = if (peakDay != null && peakHour != null) {
        val busiest = names[summary.busiestDay ?: peakDay]
        listOf(
            stringResource(Res.string.magpie_traffic_busiest_hour, names[peakDay], hour(peakHour), metric.format(summary.peak)),
            when {
                summary.shownDays.size < 7 -> stringResource(Res.string.magpie_traffic_only_active_weekdays, summary.quietHours)
                summary.quietHours > 0 -> stringResource(Res.string.magpie_traffic_busiest_day, busiest, summary.quietHours)
                else -> stringResource(Res.string.magpie_traffic_busiest_day_every_hour, busiest)
            },
            if (heat.fromRows) stringResource(Res.string.magpie_traffic_from_rows, magpieCount(heat.covered)) else stringResource(Res.string.magpie_traffic_from_hourly),
        ).joinToString(" ")
    } else {
        stringResource(Res.string.magpie_traffic_no_traffic)
    }
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

@Composable
private fun HeatGrid(
    grid: List<List<Double>>,
    rows: List<Int>,
    names: List<String>,
    peak: Double,
    picked: Pair<Int, Int>?,
    onPick: (Pair<Int, Int>?) -> Unit,
) {
    val hot = Theme[colors][accent]
    val empty = Theme[colors][well]
    val ring = Theme[colors][text]
    val axis = Theme[colors][textTertiary]
    val small = Theme[typography][caption].copy(fontSize = 12.sp)
    val labelWidth = 34.dp
    val description = stringResource(Res.string.magpie_traffic_heat_hint)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // As wide as the card allows; no taller than reads well.
        val cell = ((maxWidth - labelWidth) / 24).coerceAtLeast(10.dp)
        val cellHeight = cell.coerceAtMost(26.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Column(Modifier.width(labelWidth)) {
                    rows.forEach { d ->
                        Box(Modifier.height(cellHeight), contentAlignment = Alignment.CenterStart) {
                            Text(names[d], style = small, color = axis, maxLines = 1)
                        }
                    }
                }
                Canvas(
                    Modifier
                        .width(cell * 24)
                        .height(cellHeight * rows.size)
                        .semantics { contentDescription = description }
                        .pointerInput(rows, picked) {
                            detectTapGestures { offset ->
                                val h = (offset.x / (size.width / 24f)).toInt().coerceIn(0, 23)
                                val r = (offset.y / (size.height.toFloat() / rows.size)).toInt().coerceIn(0, rows.lastIndex)
                                val pick = rows[r] to h
                                onPick(if (pick == picked) null else pick)
                            }
                        },
                ) {
                    val c = size.width / 24
                    val ch = size.height / rows.size
                    val gap = (minOf(c, ch) * 0.12f).coerceIn(1f, 3f)
                    rows.forEachIndexed { r, d ->
                        for (h in 0 until 24) {
                            val v = grid[d][h]
                            val fill = if (v <= 0) empty else hot.copy(alpha = (0.22f + 0.78f * (v / peak).pow(0.5).toFloat()).coerceIn(0.22f, 1f))
                            val tl = Offset(h * c + gap / 2, r * ch + gap / 2)
                            val sz = Size(c - gap, ch - gap)
                            drawRoundRect(fill, topLeft = tl, size = sz, cornerRadius = CornerRadius(2.5f))
                            if (picked == d to h) drawRoundRect(ring, topLeft = tl, size = sz, cornerRadius = CornerRadius(2.5f), style = Stroke(1.5.dp.toPx()))
                        }
                    }
                }
            }
            Box(Modifier.padding(start = labelWidth).width(cell * 24).height(14.dp)) {
                listOf(0, 6, 12, 18).forEach { h ->
                    Text(h.toString(), style = small, color = axis, modifier = Modifier.offset(x = cell * h))
                }
            }
        }
    }
}
