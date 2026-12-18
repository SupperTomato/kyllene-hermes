package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.ModelsMixMetric
import dev.hermeskotlin.core.magpie.ModelsModel
import dev.hermeskotlin.core.magpie.ModelsReply
import dev.hermeskotlin.core.magpie.ModelsSort
import dev.hermeskotlin.core.magpie.ascendingFirst
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.modelsHighlights
import dev.hermeskotlin.core.magpie.modelsMix
import dev.hermeskotlin.core.magpie.modelsSorted
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

private val PERIODS = listOf(7, 30)

/** The Models tab: which models answered, how fast, at what price, each one's details, the sortable list. */
@Composable
internal fun MagpieModelsTab() {
    var days by rememberSaveable { mutableStateOf(30) }
    val load = trafficKeep(rememberMagpie("usage-models", mapOf("days" to "$days")) { it.decodeMagpie<ModelsReply>() })
    MagpieLoaded(load) { reply ->
        MagpieModelsView(reply, days = days, onDays = { days = it }, notes = load.notes, fetchedAt = load.fetchedAt)
    }
}

/** The Models tab drawn from its reply; [picked] is the model whose details show (the busiest when null). */
@Composable
internal fun MagpieModelsView(
    reply: ModelsReply,
    days: Int = reply.days,
    onDays: (Int) -> Unit = {},
    notes: List<String> = emptyList(),
    fetchedAt: String? = null,
    picked: String? = null,
) {
    var pick by remember(reply) { mutableStateOf(picked) }
    // A model picked in the tiles, the speed list, the chart or the table: its details come into view.
    val detail = remember { BringIntoViewRequester() }
    var asked by remember { mutableStateOf(0) }
    LaunchedEffect(asked) { if (asked > 0) detail.bringIntoView() }
    val choose: (String) -> Unit = { pick = it; asked++ }
    val models = reply.models
    val series = magpieSeries()
    val colorOf = remember(models, series) { models.withIndex().associate { (i, m) -> m.model to series[i % series.size] } }
    val color: (ModelsModel) -> Color = { colorOf[it.model] ?: series[0] }
    val selected = models.firstOrNull { it.model == pick } ?: models.firstOrNull()
    MagpieTabScroll {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MagpieChoices(PERIODS, days, onDays, { stringResource(Res.string.magpie_models_days, it) }, Modifier.weight(1f))
                MagpieUpdated(fetchedAt)
            }
            Text(
                stringResource(Res.string.magpie_models_subtitle, models.size, days),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
            )
        }
        MagpieNotes(notes)
        if (models.isEmpty() || selected == null) {
            MagpieCard {
                MagpieEmpty(stringResource(Res.string.magpie_models_none, days))
            }
            return@MagpieTabScroll
        }
        Tiles(reply, choose)
        MagpieColumns(
            left = { Mix(models, color) },
            right = { Speed(models, color, selected.model, reply.sample.rows, reply.sample.of, choose) },
        )
        CostSpeed(models, color, selected.model, choose)
        Box(Modifier.bringIntoViewRequester(detail)) { Detail(selected, reply, color(selected)) }
        Table(models, color, selected.model, reply.more, choose)
        TrafficFootnote(stringResource(Res.string.magpie_models_estimates))
    }
}

// The headline tiles.

private class Pick(val name: StringResource, val value: String, val model: ModelsModel?, val foot: String, val tone: MagpieTone = MagpieTone.Neutral)

@Composable
private fun Tiles(reply: ModelsReply, onPick: (String) -> Unit) {
    val models = reply.models
    val total = reply.totalCalls
    val failed = reply.totalErrors
    val h = modelsHighlights(models)
    val rate = if (total > 0) failed.toDouble() / total else 0.0
    val median = stringResource(Res.string.magpie_models_median)
    val average = stringResource(Res.string.magpie_models_average)
    val picks = buildList {
        add(Pick(Res.string.magpie_models_used, magpieCount(models.size), null, stringResource(Res.string.magpie_models_requests_in_all, magpieCount(total))))
        h.mostUsed?.let { add(Pick(Res.string.magpie_models_most_used, trafficRate(if (total > 0) it.calls.toDouble() / total else null), it, stringResource(Res.string.magpie_models_n_requests, magpieCount(it.calls)))) }
        h.fastestStart?.let { add(Pick(Res.string.magpie_models_fastest_start, magpieDuration(it.firstToken), it, if (it.firstTokenIsMedian) median else average)) }
        h.fastestOutput?.let { add(Pick(Res.string.magpie_models_fastest_output, trafficTps(it.speed), it, if (it.speedIsMedian) median else average)) }
        h.cheapest?.let { add(Pick(Res.string.magpie_models_cheapest, magpieUsd(it.costPer1k), it, stringResource(Res.string.magpie_models_magpie_prices))) }
        add(
            Pick(
                Res.string.magpie_models_failed,
                if (failed > 0) trafficRate(rate) else "0",
                h.mostFailed,
                h.mostFailed?.let { stringResource(Res.string.magpie_models_failures_of, magpieCount(it.errors), magpieCount(failed)) }
                    ?: stringResource(Res.string.magpie_models_no_failures),
                when {
                    rate > 0.05 -> MagpieTone.Bad
                    rate > 0.01 -> MagpieTone.Warn
                    failed > 0 -> MagpieTone.Neutral
                    else -> MagpieTone.Good
                },
            ),
        )
    }
    TrafficGrid(picks, minWidth = 150.dp, maxPerRow = 6, equalHeight = true) { p, modifier ->
        val shape = RoundedCornerShape(Theme[radii][radiusMedium])
        Column(
            modifier
                .glass(shape)
                .then(if (p.model != null) Modifier.clickable { onPick(p.model.model) } else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(stringResource(p.name), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                p.value,
                style = Theme[typography][title].copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                color = if (p.tone == MagpieTone.Neutral) Theme[colors][text] else p.tone.color(),
                maxLines = 1,
            )
            if (p.model != null) {
                Text(p.model.label, style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = Theme[colors][accent], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(p.foot, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// The model mix.

@Composable
private fun ModelsMixMetric.label(): String = stringResource(
    when (this) {
        ModelsMixMetric.Requests -> Res.string.magpie_models_requests
        ModelsMixMetric.Cost -> Res.string.magpie_models_cost
        ModelsMixMetric.Tokens -> Res.string.magpie_models_tokens
    },
)

private fun ModelsMixMetric.format(value: Double): String = if (this == ModelsMixMetric.Cost) magpieUsd(value) else magpieCount(value.toLong())

@Composable
private fun Mix(models: List<ModelsModel>, color: (ModelsModel) -> Color) {
    var metric by rememberSaveable { mutableStateOf(ModelsMixMetric.Requests) }
    val (top, restCount, restValue) = modelsMix(models, metric)
    val values = top.map { metric.of(it) } + listOfNotNull(restValue.takeIf { restCount > 0 })
    val other = trafficOtherColor()
    val sliceColors = top.map(color) + listOfNotNull(other.takeIf { restCount > 0 })
    val total = values.sum()
    MagpieCard(title = stringResource(Res.string.magpie_models_mix)) {
        MagpieChoices(ModelsMixMetric.entries, metric, { metric = it }, { it.label() })
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Donut(values, sliceColors, metric.format(total), metric.label().lowercase(), Modifier.size(132.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                top.forEach { m ->
                    MixRow(color(m), m.label, metric.format(metric.of(m)), trafficRate(if (total > 0) metric.of(m) / total else null))
                }
                if (restCount > 0) {
                    MixRow(other, stringResource(Res.string.magpie_models_n_more, restCount), metric.format(restValue), trafficRate(if (total > 0) restValue / total else null))
                }
            }
        }
    }
}

@Composable
private fun MixRow(swatch: Color, name: String, value: String, share: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TrafficSwatch(swatch, size = 8.dp)
        Text(name, style = Theme[typography][caption], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(value, style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1)
        Text(share, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
    }
}

@Composable
private fun Donut(values: List<Double>, sliceColors: List<Color>, center: String, unit: String, modifier: Modifier) {
    val track = Theme[colors][well]
    val total = values.sum()
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(132.dp)) {
            val strokeWidth = size.minDimension * 0.16f
            val inset = strokeWidth / 2
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            drawArc(track, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(strokeWidth))
            if (total <= 0) return@Canvas
            var start = -90f
            val gap = if (values.count { it > 0 } > 1) 1.2f else 0f
            values.forEachIndexed { i, v ->
                if (v <= 0) return@forEachIndexed
                val sweep = (v / total * 360).toFloat()
                drawArc(sliceColors[i], start + gap / 2, (sweep - gap).coerceAtLeast(0.6f), false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(strokeWidth, cap = StrokeCap.Butt))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(center, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp), color = Theme[colors][text], maxLines = 1)
            Text(unit, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
        }
    }
}

// Speed by model.

@Composable
private fun Speed(models: List<ModelsModel>, color: (ModelsModel) -> Color, selected: String, rows: Long, of: Long, onPick: (String) -> Unit) {
    val list = models.filter { it.firstToken != null || it.speed != null }.take(10)
    val maxT = max(1.0, list.maxOfOrNull { it.ttftP90 ?: it.firstToken ?: 0.0 } ?: 1.0)
    val maxS = max(1.0, list.maxOfOrNull { it.speed ?: 0.0 } ?: 1.0)
    MagpieCard(title = stringResource(Res.string.magpie_models_speed), subtitle = stringResource(Res.string.magpie_models_speed_hint, magpieCount(rows), magpieCount(of))) {
        if (list.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_models_no_timed))
            return@MagpieCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.magpie_models_first_token), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
            Text(stringResource(Res.string.magpie_models_output_speed), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
        }
        Column {
            list.forEachIndexed { i, m ->
                if (i > 0) MagpieDivider()
                val on = m.model == selected
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(if (on) Theme[colors][accentSoft] else Color.Transparent, RoundedCornerShape(6.dp))
                        .clickable { onPick(m.model) }
                        .padding(horizontal = 4.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TrafficSwatch(color(m), size = 8.dp)
                        Text(m.label, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (m.sample in 1..4) Text("n=${m.sample}", style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary])
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val t50 = m.firstToken
                            if (t50 != null) TrafficRangeBar(t50 / maxT, m.ttftP90?.let { it / maxT }, Theme[colors][accent])
                            Text(pair(t50, m.ttftP90, ::magpieDuration), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
                        }
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val s = m.speed
                            Box(Modifier.weight(1f)) { if (s != null) TrafficBar(max(0.02, s / maxS), color(m)) }
                            Text(trafficTps(s), style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 58.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun pair(a: Double?, b: Double?, format: (Double?) -> String): String = when {
    a == null -> "—"
    b == null -> format(a)
    else -> format(a) + " · " + format(b)
}

// Cost against speed.

@Composable
private fun CostSpeed(models: List<ModelsModel>, color: (ModelsModel) -> Color, selected: String, onPick: (String) -> Unit) {
    var byTps by rememberSaveable { mutableStateOf(true) }
    val points = models.filter { it.costPer1k != null && (if (byTps) it.speed else it.firstToken) != null }
    MagpieCard(
        title = stringResource(if (byTps) Res.string.magpie_models_cost_speed else Res.string.magpie_models_cost_first),
        subtitle = if (points.size < models.size) stringResource(Res.string.magpie_models_plotted, points.size, models.size) else stringResource(Res.string.magpie_models_scatter_hint),
    ) {
        MagpieChoices(listOf(true, false), byTps, { byTps = it }, {
            stringResource(if (it) Res.string.magpie_models_axis_speed else Res.string.magpie_models_axis_first)
        })
        if (points.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_models_no_scatter))
            return@MagpieCard
        }
        Scatter(points, color, selected, byTps, onPick)
    }
}

@Composable
private fun Scatter(points: List<ModelsModel>, color: (ModelsModel) -> Color, selected: String, byTps: Boolean, onPick: (String) -> Unit) {
    // Cost per 1,000 requests spans decades: log10(1 + cost) keeps cheap and dear models both readable.
    val xs = points.map { log10(1 + (it.costPer1k ?: 0.0)) }
    val ys = points.map { if (byTps) it.speed ?: 0.0 else (it.firstToken ?: 0.0) / 1000 }
    val xMax = (xs.maxOrNull() ?: 1.0).coerceAtLeast(0.1) * 1.08
    val yMax = (ys.maxOrNull() ?: 1.0).coerceAtLeast(0.1) * 1.12
    val maxCalls = points.maxOf { it.calls }.coerceAtLeast(1).toDouble()
    val measurer = rememberTextMeasurer()
    val labelStyle = Theme[typography][caption].copy(fontSize = 12.sp, color = Theme[colors][textSecondary])
    val gridColor = Theme[colors][stroke]
    val ring = Theme[colors][text]
    val axis = Theme[colors][textTertiary]
    val small = Theme[typography][caption].copy(fontSize = 12.sp)
    val labelled = (if (points.size <= 8) points else points.sortedByDescending { it.calls }.take(6)).map { it.model }.toSet() + selected
    val description = stringResource(if (byTps) Res.string.magpie_models_cost_speed else Res.string.magpie_models_cost_first)
    val height: Dp = if (points.size > 6) 240.dp else 200.dp
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            // Ticks level with the gridlines, which sit 20dp in.
            Column(Modifier.width(40.dp).height(height).padding(vertical = 13.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                val fmt: (Double) -> String = { if (byTps) magpieFixed(it, 0) else magpieFixed(it, if (it < 10) 1 else 0) + " s" }
                Text(fmt(yMax), style = small, color = axis, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
                Text(fmt(yMax / 2), style = small, color = axis, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
                Text("0", style = small, color = axis, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .height(height)
                    .semantics { contentDescription = description }
                    .pointerInput(points, byTps) {
                        detectTapGestures { tap ->
                            val pad = 20.dp.toPx()
                            val w = size.width - 2 * pad
                            val h = size.height - 2 * pad
                            val near = points.indices.minByOrNull { i ->
                                val x = pad + (xs[i] / xMax).toFloat() * w
                                val y = pad + h - (ys[i] / yMax).toFloat() * h
                                (x - tap.x).pow(2) + (y - tap.y).pow(2)
                            }
                            if (near != null) onPick(points[near].model)
                        }
                    },
            ) {
                // Room for the biggest bubble at either end.
                val pad = 20.dp.toPx()
                val w = size.width - 2 * pad
                val h = size.height - 2 * pad
                listOf(0f, 0.5f, 1f).forEach { f ->
                    val y = pad + h * f
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1f, pathEffect = if (f < 1f) PathEffect.dashPathEffect(floatArrayOf(3f, 4f)) else null)
                }
                // The biggest bubbles first, so small ones stay on top.
                points.indices.sortedByDescending { points[it].calls }.forEach { i ->
                    val m = points[i]
                    val x = pad + (xs[i] / xMax).toFloat() * w
                    val y = pad + h - (ys[i] / yMax).toFloat() * h
                    val r = (4.dp.toPx() + 14.dp.toPx() * sqrt(m.calls / maxCalls).toFloat())
                    val c = color(m)
                    drawCircle(c.copy(alpha = 0.55f), r, Offset(x, y))
                    drawCircle(c, r, Offset(x, y), style = Stroke(1.dp.toPx()))
                    if (m.model == selected) drawCircle(ring, r + 3.dp.toPx(), Offset(x, y), style = Stroke(1.5.dp.toPx()))
                }
                // The picked model's label first, then the busiest; one that would cover another label or another
                // model's bubble is left out.
                val placed = mutableListOf<Rect>()
                val bubbles = points.indices.map { i ->
                    val r = 4.dp.toPx() + 14.dp.toPx() * sqrt(points[i].calls / maxCalls).toFloat() + 2.dp.toPx()
                    val cx = pad + (xs[i] / xMax).toFloat() * w
                    val cy = pad + h - (ys[i] / yMax).toFloat() * h
                    Rect(cx - r, cy - r, cx + r, cy + r)
                }
                points.indices
                    .filter { points[it].model in labelled }
                    .sortedWith(compareByDescending<Int> { points[it].model == selected }.thenByDescending { points[it].calls })
                    .forEach { i ->
                        val m = points[i]
                        val x = pad + (xs[i] / xMax).toFloat() * w
                        val y = pad + h - (ys[i] / yMax).toFloat() * h
                        val r = (4.dp.toPx() + 14.dp.toPx() * sqrt(m.calls / maxCalls).toFloat()) + 4.dp.toPx()
                        val name = m.label.let { if (it.length > 28) it.take(27) + "…" else it }
                        val laid = measurer.measure(name, labelStyle)
                        val lw = laid.size.width.toFloat()
                        val lh = laid.size.height.toFloat()
                        val ly = (y - lh / 2).coerceIn(0f, size.height - lh)
                        val right = x + r
                        val left = x - r - lw
                        val spot = listOf(right, left)
                            .filter { it >= 0f && it + lw <= size.width }
                            .map { Rect(it, ly, it + lw, ly + lh) }
                            .firstOrNull { rect -> placed.none { it.overlaps(rect) } && bubbles.indices.none { b -> b != i && bubbles[b].overlaps(rect) } }
                        if (spot != null) {
                            placed += spot
                            drawText(laid, topLeft = spot.topLeft)
                        }
                    }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 52.dp, end = 12.dp)) {
            Text("$0", style = small, color = axis)
            Spacer(Modifier.weight(1f))
            Text(magpieUsd(10.0.pow(xMax / 2) - 1), style = small, color = axis)
            Spacer(Modifier.weight(1f))
            Text(magpieUsd(10.0.pow(xMax) - 1), style = small, color = axis)
        }
        Text(
            stringResource(if (byTps) Res.string.magpie_models_axes_speed else Res.string.magpie_models_axes_first),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

// One model's details.

@Composable
private fun Detail(m: ModelsModel, reply: ModelsReply, swatch: Color) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val total = reply.totalCalls
    val copyLabel = stringResource(Res.string.magpie_models_copy_id)
    MagpieCard(
        title = m.label,
        subtitle = m.model.takeIf { it != m.label },
        trailing = {
            IconButton(Lucide.Copy, copyLabel, onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(m.model)) } }, iconSize = 16.dp)
        },
    ) {
        val medianP90 = stringResource(Res.string.magpie_models_median_p90)
        val facts = buildList {
            add(Triple(stringResource(Res.string.magpie_models_requests), magpieCount(m.calls), buildString {
                append(stringResource(Res.string.magpie_models_of_view, trafficRate(if (total > 0) m.calls.toDouble() / total else null)))
                if (m.canceled > 0) append(" · ").append(stringResource(Res.string.magpie_models_cancelled, magpieCount(m.canceled)))
            }))
            add(Triple(stringResource(Res.string.magpie_models_cost), magpieUsd(m.cost), m.costPer1k?.let { stringResource(Res.string.magpie_models_per_thousand, magpieUsd(it)) }.orEmpty()))
            add(Triple(stringResource(Res.string.magpie_models_errors), if (m.errors > 0) trafficRate(m.failRate) else "0", stringResource(Res.string.magpie_models_n_failed, magpieCount(m.errors))))
            add(Triple(stringResource(Res.string.magpie_models_first_token), pair(m.firstToken, m.ttftP90, ::magpieDuration), if (m.firstTokenIsMedian) medianP90 else stringResource(Res.string.magpie_models_average)))
            add(Triple(stringResource(Res.string.magpie_models_output_speed), pair(m.speed, m.tpsP90) { v -> v?.let { magpieFixed(it, 0) } ?: "—" }, stringResource(if (m.speedIsMedian) Res.string.magpie_models_tps_median else Res.string.magpie_models_tps_average)))
            add(Triple(stringResource(Res.string.magpie_models_whole), pair(m.msP50, m.msP90, ::magpieDuration), medianP90))
        }
        TrafficGrid(facts, minWidth = 130.dp, maxPerRow = 6, rowSpacing = 12.dp) { (name, value, sub), modifier ->
            TrafficFact(name, value, modifier, sub = sub, tone = if (name == facts[2].first && m.errors > 0) MagpieTone.Bad else MagpieTone.Neutral)
        }
        MagpieDivider()
        TrafficGrid(listOf(0, 1, 2), minWidth = 240.dp, maxPerRow = 3, spacing = 20.dp, rowSpacing = 16.dp) { part, modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (part) {
                    0 -> Trend(m, reply.labels, swatch)
                    1 -> Served(m, swatch)
                    else -> Failures(m, reply.sample.rows)
                }
            }
        }
    }
}

@Composable
private fun Label(words: String) {
    Text(words, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
}

@Composable
private fun Trend(m: ModelsModel, labels: List<String>, swatch: Color) {
    Label(stringResource(Res.string.magpie_models_per_day))
    val active = m.activeDays
    val dayName: (Int) -> String = { i -> labels.getOrNull(i) ?: "#${i + 1}" }
    if (active >= 3) {
        var picked by remember(m) { mutableStateOf<Int?>(null) }
        MagpieBars(m.trend, height = 56.dp, color = swatch, selected = picked, onSelect = { picked = it }, description = stringResource(Res.string.magpie_models_per_day))
        if (labels.size >= 2) {
            Row(Modifier.fillMaxWidth()) {
                val small = Theme[typography][caption].copy(fontSize = 12.sp)
                Text(dayName(0), style = small, color = Theme[colors][textTertiary])
                Spacer(Modifier.weight(1f))
                Text(dayName(m.trend.lastIndex), style = small, color = Theme[colors][textTertiary])
            }
        }
        val shown = picked
        val peak = m.trend.indices.maxByOrNull { m.trend[it] } ?: 0
        Text(
            if (shown != null) stringResource(Res.string.magpie_models_day_requests, dayName(shown), magpieCount(m.trend[shown].toLong()))
            else stringResource(Res.string.magpie_models_peak, magpieCount(m.trend[peak].toLong()), dayName(peak), active),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    } else if (active > 0) {
        val days = m.trend.indices.filter { m.trend[it] > 0 }.map { stringResource(Res.string.magpie_models_day_requests, dayName(it), magpieCount(m.trend[it].toLong())) }.joinToString(", ")
        Text(stringResource(Res.string.magpie_models_only_days, days), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    } else {
        Text(stringResource(Res.string.magpie_models_no_requests), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    }
}

@Composable
private fun Served(m: ModelsModel, swatch: Color) {
    Label(stringResource(Res.string.magpie_models_served_by))
    if (m.providers.isEmpty()) {
        Text(stringResource(Res.string.magpie_models_no_providers), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
    val most = m.providers.maxOfOrNull { it.calls }?.coerceAtLeast(1) ?: 1
    m.providers.forEach { p ->
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.label, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val bits = listOfNotNull(magpieCount(p.calls), magpieDuration(p.ttftMs).takeIf { p.ttftMs != null }, p.tps?.let(::trafficTps))
                Text(bits.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
            }
            TrafficBar(max(0.02, p.calls.toDouble() / most), swatch, height = 4.dp)
        }
    }
    if (m.gateway.isNotEmpty()) {
        Spacer(Modifier.height(2.dp))
        Label(stringResource(Res.string.magpie_models_across_magpie))
        TrafficLegendRow {
            m.gateway.forEach { g ->
                InfoChip(g.provider + (if (g.variant.isNotBlank()) " (${g.variant})" else ""), trafficTps(g.tps))
            }
        }
    }
}

@Composable
private fun Failures(m: ModelsModel, sampleRows: Long) {
    Label(stringResource(Res.string.magpie_models_latest_failures))
    if (m.recentErrors.isEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            MagpiePill(stringResource(Res.string.magpie_models_none_failed), MagpieTone.Good)
            Text(
                stringResource(Res.string.magpie_models_in_newest, magpieCount(minOf(sampleRows, m.calls))),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
    }
    m.recentErrors.forEach { e ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            MagpiePill(e.status.ifBlank { "?" }, MagpieTone.Bad)
            Column(Modifier.weight(1f)) {
                Text(magpieAgo(e.t), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                Text(
                    listOf(e.type, e.provider, e.text).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { stringResource(Res.string.magpie_models_no_detail) },
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][text],
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (m.efforts.isNotEmpty()) {
        Spacer(Modifier.height(2.dp))
        Label(stringResource(Res.string.magpie_models_effort))
        TrafficLegendRow {
            m.efforts.forEach { InfoChip(it.id, magpieCount(it.n)) }
        }
    }
}

@Composable
private fun InfoChip(name: String, value: String) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.border(1.dp, Theme[colors][stroke], shape).padding(horizontal = 9.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
        Text(value, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
    }
}

// Every model, sortable.

private fun ModelsSort.label(): StringResource = when (this) {
    ModelsSort.Name -> Res.string.magpie_models_col_model
    ModelsSort.Requests -> Res.string.magpie_models_requests
    ModelsSort.Tokens -> Res.string.magpie_models_tokens
    ModelsSort.Cost -> Res.string.magpie_models_cost
    ModelsSort.PerThousand -> Res.string.magpie_models_col_per_thousand
    ModelsSort.Cache -> Res.string.magpie_models_col_cache
    ModelsSort.FirstToken -> Res.string.magpie_models_first_token
    ModelsSort.Speed -> Res.string.magpie_models_col_speed
    ModelsSort.Errors -> Res.string.magpie_models_errors
}

/** A model's value in [sort]'s column. */
private fun ModelsSort.cell(m: ModelsModel, total: Long): String = when (this) {
    ModelsSort.Name -> m.label
    ModelsSort.Requests -> magpieCount(m.calls)
    ModelsSort.Tokens -> magpieCount(m.tokens)
    ModelsSort.Cost -> magpieUsd(m.cost)
    ModelsSort.PerThousand -> magpieUsd(m.costPer1k)
    ModelsSort.Cache -> magpiePercent(m.cacheHit, 1)
    ModelsSort.FirstToken -> magpieDuration(m.firstToken)
    ModelsSort.Speed -> trafficTps(m.speed)
    ModelsSort.Errors -> if (m.errors > 0) trafficRate(m.failRate) else "0"
}

@Composable
private fun Table(models: List<ModelsModel>, color: (ModelsModel) -> Color, selected: String, more: Int, onPick: (String) -> Unit) {
    var sort by rememberSaveable { mutableStateOf(ModelsSort.Requests) }
    var ascending by rememberSaveable { mutableStateOf(false) }
    val rows = modelsSorted(models, sort, ascending)
    val total = models.sumOf { it.calls }
    val choose: (ModelsSort) -> Unit = { s ->
        if (s == sort) ascending = !ascending else {
            sort = s
            ascending = s.ascendingFirst
        }
    }
    MagpieCard(
        title = stringResource(Res.string.magpie_models_all),
        subtitle = if (more > 0) stringResource(Res.string.magpie_models_more_not_listed, more) else stringResource(Res.string.magpie_models_all_hint),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 720.dp) WideTable(rows, color, selected, sort, ascending, total, choose, onPick)
            else NarrowTable(rows, color, selected, sort, ascending, total, choose, onPick)
        }
    }
}

private val WIDE_COLUMNS = ModelsSort.entries.filter { it != ModelsSort.Name }

@Composable
private fun WideTable(
    rows: List<ModelsModel>,
    color: (ModelsModel) -> Color,
    selected: String,
    sort: ModelsSort,
    ascending: Boolean,
    total: Long,
    choose: (ModelsSort) -> Unit,
    onPick: (String) -> Unit,
) {
    val arrow = if (ascending) " ↑" else " ↓"
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(ModelsSort.Name.label()) + (if (sort == ModelsSort.Name) arrow else ""),
                style = Theme[typography][dev.hermeskotlin.designsystem.label],
                color = if (sort == ModelsSort.Name) Theme[colors][text] else Theme[colors][textTertiary],
                modifier = Modifier.weight(3f).clickable { choose(ModelsSort.Name) },
            )
            WIDE_COLUMNS.forEach { c ->
                Text(
                    stringResource(c.label()) + (if (sort == c) arrow else ""),
                    style = Theme[typography][dev.hermeskotlin.designsystem.label],
                    color = if (sort == c) Theme[colors][text] else Theme[colors][textTertiary],
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable { choose(c) },
                )
            }
        }
        MagpieDivider()
        rows.forEach { m ->
            val on = m.model == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (on) Theme[colors][accentSoft] else Color.Transparent)
                    .clickable { onPick(m.model) }
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(3f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    TrafficSwatch(color(m), size = 8.dp)
                    Text(m.label, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                WIDE_COLUMNS.forEach { c ->
                    Text(
                        c.cell(m, total),
                        style = Theme[typography][bodySmall].copy(fontWeight = if (c == sort) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (c == ModelsSort.Errors && m.errors > 0) Theme[colors][danger] else Theme[colors][text],
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun NarrowTable(
    rows: List<ModelsModel>,
    color: (ModelsModel) -> Color,
    selected: String,
    sort: ModelsSort,
    ascending: Boolean,
    total: Long,
    choose: (ModelsSort) -> Unit,
    onPick: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TrafficLegendRow(Modifier.padding(bottom = 4.dp)) {
            Text(stringResource(Res.string.magpie_models_sort), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            ModelsSort.entries.forEach { option ->
                MagpieChoices(listOf(option), sort, choose, { s -> stringResource(s.label()) + (if (s == sort) (if (ascending) " ↑" else " ↓") else "") })
            }
        }
        rows.forEachIndexed { i, m ->
            if (i > 0) MagpieDivider()
            val on = m.model == selected
            val share = trafficRate(if (total > 0) m.calls.toDouble() / total else null)
            val detail = listOfNotNull(
                if (sort == ModelsSort.Requests) share else stringResource(Res.string.magpie_models_n_requests, magpieCount(m.calls)),
                magpieUsd(m.cost).takeIf { sort != ModelsSort.Cost },
                m.firstToken?.let(::magpieDuration)?.takeIf { sort != ModelsSort.FirstToken },
                m.speed?.let(::trafficTps)?.takeIf { sort != ModelsSort.Speed },
            ).joinToString(" · ")
            MagpieRow(
                title = m.label,
                detail = detail,
                value = if (sort == ModelsSort.Name) null else sort.cell(m, total),
                valueDetail = if (sort == ModelsSort.Name) null else stringResource(sort.label()),
                tone = if (sort == ModelsSort.Errors && m.errors > 0) MagpieTone.Bad else MagpieTone.Neutral,
                onClick = { onPick(m.model) },
                leading = { TrafficSwatch(color(m), size = 8.dp) },
                modifier = Modifier.background(if (on) Theme[colors][accentSoft] else Color.Transparent, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp),
            )
        }
    }
}
