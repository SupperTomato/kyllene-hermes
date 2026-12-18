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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.User
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.QUOTAS_WARN
import dev.hermeskotlin.core.magpie.QuotasAccount
import dev.hermeskotlin.core.magpie.QuotasHistoryAccount
import dev.hermeskotlin.core.magpie.QuotasHistoryCurrent
import dev.hermeskotlin.core.magpie.QuotasHistoryReply
import dev.hermeskotlin.core.magpie.QuotasUpcoming
import dev.hermeskotlin.core.magpie.quotasHistoryPick
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.clockTime
import dev.hermeskotlin.ui.components.fill
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// ── time ──

/** A time the plugin wrote, as epoch ms. */
internal fun quotasMs(text: String?): Long? = magpieInstant(text)?.toEpochMilliseconds()

@OptIn(ExperimentalTime::class)
internal fun quotasInstant(ms: Long): Instant = Instant.fromEpochMilliseconds(ms)

/** A moment on the local calendar: its clock today, else "Dec 18, 14:05". */
@Composable
internal fun quotasWhen(ms: Long, nowMs: Long): String {
    val words = TimeWords.current
    val at = localMoment(ms)
    val clock = clockTime(at, uses24HourClock(), words)
    if (at.epochDay == localMoment(nowMs).epochDay) return clock
    return fill(words.withClock, fill(words.monthDay, words.monthsShort[at.month - 1], at.day), clock)
}

/** A short moment for a timeline: "Today 14:05", "Fri 14:05". */
@Composable
private fun quotasShortWhen(ms: Long, nowMs: Long): String {
    val words = TimeWords.current
    val at = localMoment(ms)
    val clock = clockTime(at, uses24HourClock(), words)
    val day = if (at.epochDay == localMoment(nowMs).epochDay) words.today else words.weekdaysShort[at.dayOfWeek - 1]
    return fill(words.weekdayAt, day, clock)
}

// ── meters ──

/** A window's meter, with a mark where an even pace would be ([elapsed] percent of its time gone by). */
@Composable
internal fun QuotasMeter(used: Double?, elapsed: Double?, height: Dp = 6.dp) {
    val track = Theme[colors][well]
    val fill = quotasTone(used ?: 0.0).color()
    val mark = Theme[colors][text].copy(alpha = 0.6f)
    val ring = Theme[colors][surface]
    Canvas(Modifier.fillMaxWidth().height(height + 4.dp)) {
        val h = height.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        drawRoundRect(track, topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = r)
        val f = ((used ?: 0.0) / 100).coerceIn(0.0, 1.0).toFloat()
        if (f > 0) drawRoundRect(fill, topLeft = Offset(0f, top), size = Size(max(h, size.width * f), h), cornerRadius = r)
        if (elapsed != null) {
            val x = (elapsed / 100).coerceIn(0.0, 1.0).toFloat() * size.width
            drawLine(ring, Offset(x, 0f), Offset(x, size.height), strokeWidth = 4.dp.toPx())
            drawLine(mark, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** A window's use over the history range on a 0–100 scale, the warning level dashed. */
@Composable
internal fun QuotasSpark(values: List<Double>, modifier: Modifier = Modifier, color: Color = magpieSeriesColor(6), height: Dp = 22.dp) {
    val warnColor = Theme[colors][warning].copy(alpha = 0.5f)
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (values.size < 2) return@Canvas
        val step = size.width / (values.size - 1)
        fun y(v: Double) = size.height - (v.coerceIn(0.0, 100.0) / 100).toFloat() * (size.height - 2f) - 1f
        val wy = y(QUOTAS_WARN)
        drawLine(warnColor, Offset(0f, wy), Offset(size.width, wy), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 4f)))
        val line = Path()
        values.forEachIndexed { i, v -> if (i == 0) line.moveTo(0f, y(v)) else line.lineTo(i * step, y(v)) }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent)))
        drawPath(line, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ── next resets ──

/** Windows in use by when they reset, on a line of [horizonDays] days: a dot per window, coloured by how full. */
@Composable
internal fun QuotasResetTimeline(rows: List<QuotasUpcoming>, horizonDays: Int, nowMs: Long) {
    val measurer = rememberTextMeasurer()
    val tickColor = Theme[colors][textTertiary]
    val grid = Theme[colors][stroke]
    val labelBg = Theme[colors][surface]
    val labelColor = Theme[colors][textSecondary]
    val step = if (horizonDays > 14) 7 else if (horizonDays > 7) 2 else 1
    val ticks = (1 until ceil(horizonDays.toDouble() / step).toInt()).map { it * step }
    val horizon = horizonDays * QUOTAS_DAY_MS
    val tickStyle = TextStyle(fontSize = 12.sp, color = tickColor)
    val whenStyle = TextStyle(fontSize = 12.sp, color = labelColor)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(0.42f))
            Canvas(Modifier.weight(0.58f).height(16.dp)) {
                drawLine(grid, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), strokeWidth = 1f)
                ticks.forEach { d ->
                    val x = size.width * d / horizonDays
                    val label = measurer.measure("${d}d", tickStyle)
                    drawText(label, topLeft = Offset(x - label.size.width / 2f, 0f))
                }
            }
        }
        rows.forEach { r ->
            val used = r.window.used ?: 0.0
            val tone = quotasTone(used).color()
            val label = quotasShortWhen(r.at, nowMs)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(0.42f).padding(end = 8.dp)) {
                    Text(
                        listOfNotNull(r.account.name, r.account.plan.ifBlank { null }).joinToString(" ") +
                            (r.account.userTag.takeIf { it.isNotBlank() }?.let { " · $it…" } ?: ""),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${r.window.name} · " + stringResource(Res.string.magpie_quotas_used, "${used.roundToLong()}%"),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Canvas(Modifier.weight(0.58f).height(22.dp).semantics { contentDescription = label }) {
                    ticks.forEach { d ->
                        val x = size.width * d / horizonDays
                        drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    }
                    val f = ((r.at - nowMs).toFloat() / horizon).coerceIn(0f, 1f)
                    val inset = 7.dp.toPx()
                    val x = (size.width * f).coerceIn(inset, size.width - inset)
                    val cy = size.height / 2
                    if (x > 1f) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, tone.copy(alpha = 0.6f)), 0f, x), Offset(0f, cy - 1f), Size(x, 2f))
                    drawCircle(labelBg, 7.dp.toPx(), Offset(x, cy))
                    drawCircle(tone, 5.dp.toPx(), Offset(x, cy))
                    val text = measurer.measure(label, whenStyle)
                    val pad = 9.dp.toPx()
                    // The label goes on whichever side of the dot it fits whole, so it never sits on the dot.
                    val right = x + pad
                    val leftSide = x - pad - text.size.width
                    val lx = when {
                        right + text.size.width <= size.width && (f <= 0.6f || leftSide < 0f) -> right
                        leftSide >= 0f -> leftSide
                        else -> right.coerceAtMost(max(0f, size.width - text.size.width))
                    }
                    drawRoundRect(labelBg, Offset(lx - 3f, cy - text.size.height / 2f), Size(text.size.width + 6f, text.size.height.toFloat()), CornerRadius(4f))
                    drawText(text, topLeft = Offset(lx, cy - text.size.height / 2f))
                }
            }
        }
    }
}

// ── history ──

private val QUOTAS_DAYS = listOf(1, 3, 7)

/** How each window of an account filled over the range, and where its pace leads by its reset. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuotasHistoryCard(
    history: QuotasHistoryReply?,
    error: String?,
    days: Int,
    onDays: (Int) -> Unit,
    accounts: List<QuotasAccount>,
    nowMs: Long,
) {
    var wanted by rememberSaveable { mutableStateOf<String?>(null) }
    MagpieCard(
        title = if (days == 1) stringResource(Res.string.magpie_quotas_history_day) else stringResource(Res.string.magpie_quotas_history_days, days),
        subtitle = stringResource(Res.string.magpie_quotas_history_hint),
    ) {
        MagpieChoices(QUOTAS_DAYS, days, onDays, label = { "${it}d" })
        val list = history?.accounts.orEmpty()
        val pick = quotasHistoryPick(list, wanted, accounts)
        when {
            history == null && error != null -> MagpieNotice(error, MagpieTone.Bad)
            history == null -> Skeleton(Modifier.fillMaxWidth().height(200.dp))
            pick == null -> MagpieEmpty(stringResource(Res.string.magpie_quotas_history_none, days))
            else -> {
                QuotasHistoryPicker(list, pick) { wanted = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    pick.windows.forEachIndexed { i, w ->
                        val f = quotasHistoryForecast(w.current, nowMs)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(8.dp).background(magpieSeriesColor(i), RoundedCornerShape(2.dp)))
                            Text(w.name, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
                            Text(
                                w.current?.let { stringResource(Res.string.magpie_quotas_now_used, "${it.used.roundToLong()}%") }
                                    ?: stringResource(Res.string.magpie_quotas_peak, "${w.peak.roundToLong()}%"),
                                style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                                color = Theme[colors][text],
                                maxLines = 1,
                            )
                            if (f != null) Text(f.second, style = Theme[typography][caption], color = f.first.color(), maxLines = 2)
                        }
                    }
                }
                QuotasHistoryChart(pick, history.start * 1000, history.now * 1000)
                Text(stringResource(Res.string.magpie_quotas_history_legend), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                val others = list.filter { it.id != pick.id }
                if (others.isNotEmpty()) {
                    Text(stringResource(Res.string.magpie_quotas_other_accounts), style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][textTertiary])
                    others.take(4).chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { QuotasHistoryMini(it, nowMs, Modifier.weight(1f)) { wanted = it.id } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (others.size > 4) Text(stringResource(Res.string.magpie_quotas_more_in_picker, others.size - 4), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
            }
        }
        if (history != null && history.idleAccounts > 0) {
            Text(
                pluralStringResource(Res.plurals.magpie_quotas_idle, history.idleAccounts, history.idleAccounts),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
    }
}

private fun quotasHistoryLabel(a: QuotasHistoryAccount): String =
    listOf(a.name, a.plan, a.user.removeSuffix("…")).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun QuotasHistoryPicker(list: List<QuotasHistoryAccount>, pick: QuotasHistoryAccount, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        alignment = com.composeunstyled.AnchorAlignment.Start,
        maxHeight = 360.dp,
        items = {
            list.forEach { a ->
                MenuChoice(quotasHistoryLabel(a), Lucide.User, selected = a.id == pick.id, onClick = { onPick(a.id); open = false }, count = a.peak.roundToInt())
            }
        },
        anchor = {
            Row(
                Modifier
                    .widthIn(max = 360.dp)
                    .border(1.dp, Theme[colors][stroke], shape)
                    .clickable { open = true }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                UnstyledIcon(Lucide.User, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                Text(
                    quotasHistoryLabel(pick),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                UnstyledIcon(Lucide.ChevronDown, contentDescription = stringResource(Res.string.magpie_quotas_pick_account), tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            }
        },
    )
}

@Composable
private fun QuotasHistoryMini(a: QuotasHistoryAccount, nowMs: Long, modifier: Modifier, onClick: () -> Unit) {
    val w = a.windows.firstOrNull() ?: return
    val f = quotasHistoryForecast(w.current, nowMs)
    val bad = f?.first == MagpieTone.Bad
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val used = w.current?.used
    Column(
        modifier
            .background(Theme[colors][surface2], shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                a.name + (a.user.takeIf { it.isNotBlank() }?.let { " · " + it.removeSuffix("…") } ?: ""),
                style = Theme[typography][caption],
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                used?.let { "${it.roundToLong()}%" } ?: stringResource(Res.string.magpie_quotas_peak, "${w.peak.roundToLong()}%"),
                style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    bad -> Theme[colors][danger]
                    used != null && used >= QUOTAS_WARN -> quotasTone(used).color()
                    else -> Theme[colors][textSecondary]
                },
                maxLines = 1,
            )
        }
        QuotasSpark(w.readings.map { it.second }, color = if (bad) Theme[colors][danger] else magpieSeriesColor(0), height = 20.dp)
        if (bad && f != null) Text(f.second, style = Theme[typography][caption], color = Theme[colors][danger], maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Where a window's pace leads by its reset: running out first (a problem), or the share used by then. */
@OptIn(ExperimentalTime::class)
@Composable
private fun quotasHistoryForecast(c: QuotasHistoryCurrent?, nowMs: Long): Pair<MagpieTone, String>? {
    if (c == null) return null
    val out = c.runsOutAt
    if (out != null) {
        val early = magpieDuration(max(60_000L, (c.reset - out) * 1000).toDouble())
        return MagpieTone.Bad to stringResource(Res.string.magpie_quotas_history_runs_out, magpieUntil(out.toString(), quotasInstant(nowMs)), early)
    }
    val p = c.projected ?: return null
    return (if (p >= 80) MagpieTone.Warn else MagpieTone.Good) to stringResource(Res.string.magpie_quotas_history_projected, "${p.roundToLong()}%")
}

private class QuotasSeries(val name: String, val color: Color, val points: List<Pair<Long, Double>>, val segments: List<List<Pair<Long, Double>>>, val current: QuotasHistoryCurrent?)

/**
 * One account's windows over time (used %): resets as breaks and dotted lines, the future shaded, a dashed forecast
 * to the current window's reset (red when it runs out first). A tap shows the readings at that time.
 */
@Composable
private fun QuotasHistoryChart(account: QuotasHistoryAccount, startMs: Long, nowMs: Long) {
    val measurer = rememberTextMeasurer()
    val textTint = Theme[colors][textTertiary]
    val nowTint = Theme[colors][textSecondary]
    val grid = Theme[colors][stroke]
    val warnTint = Theme[colors][warning].copy(alpha = 0.55f)
    val bad = Theme[colors][danger]
    val future = Theme[colors][text].copy(alpha = 0.04f)
    val nowWord = stringResource(Res.string.magpie_quotas_now)
    var tapX by remember(account.id) { mutableStateOf<Float?>(null) }
    val palette = magpieSeries()
    val series = remember(account, palette) {
        account.windows.mapIndexed { i, w ->
            val pts = w.readings
            val segs = mutableListOf(mutableListOf<Pair<Long, Double>>())
            pts.forEachIndexed { k, p -> if (k > 0 && pts[k - 1].second - p.second > 25) segs += mutableListOf(p) else segs.last() += p }
            QuotasSeries(w.name, palette[i % palette.size], pts, segs.filter { it.isNotEmpty() }, w.current)
        }
    }
    val resets = account.windows.firstOrNull()?.resets.orEmpty().map { it * 1000 }
    val latestReset = account.windows.mapNotNull { it.current?.reset?.times(1000) }.maxOrNull() ?: 0L
    val end = min(max(nowMs, latestReset), nowMs + ((nowMs - startMs) * 0.45).toLong()).coerceAtLeast(startMs + 1)
    val stepMs = if (end - startMs <= 2 * QUOTAS_DAY_MS) 6 * 3_600_000L else QUOTAS_DAY_MS
    val words = TimeWords.current
    val use24 = uses24HourClock()
    val axis = TextStyle(fontSize = 12.sp, color = textTint)
    val padL = 34.dp
    val padR = 10.dp
    val padT = 16.dp
    val padB = 20.dp
    val height = 200.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth.toFloat()
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(account.id) { detectTapGestures { o -> tapX = if (tapX != null && kotlin.math.abs((tapX ?: 0f) - o.x) < 4f) null else o.x } }
                .semantics { contentDescription = account.name },
        ) {
            val l = padL.toPx()
            val r = padR.toPx()
            val t = padT.toPx()
            val b = padB.toPx()
            val iw = max(10f, size.width - l - r)
            val ih = size.height - t - b
            fun x(ms: Long) = l + ((ms - startMs).toFloat() / (end - startMs)).coerceIn(0f, 1f) * iw
            fun y(v: Double) = t + ih - (v.coerceIn(0.0, 110.0) / 110).toFloat() * ih
            if (nowMs < end) drawRect(future, Offset(x(nowMs), t), Size(x(end) - x(nowMs), ih))
            listOf(0, 50, 100).forEach { v ->
                drawLine(grid, Offset(l, y(v.toDouble())), Offset(size.width - r, y(v.toDouble())), 1f, pathEffect = if (v == 0) null else PathEffect.dashPathEffect(floatArrayOf(3f, 5f)))
                val label = measurer.measure("$v%", axis)
                drawText(label, topLeft = Offset(l - 6f - label.size.width, y(v.toDouble()) - label.size.height / 2f))
            }
            drawLine(warnTint, Offset(l, y(QUOTAS_WARN)), Offset(size.width - r, y(QUOTAS_WARN)), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 4f)))
            // Time ticks, as many labelled as fit.
            val ticks = mutableListOf<Long>()
            var tick = ((startMs + stepMs - 1) / stepMs) * stepMs
            while (tick <= end) { ticks += tick; tick += stepMs }
            val every = max(1, ceil(ticks.size / max(2f, iw / 64.dp.toPx())).toInt())
            ticks.forEachIndexed { i, tm ->
                if (i % every != 0) return@forEachIndexed
                val at = localMoment(tm)
                val text = if (stepMs < QUOTAS_DAY_MS) fill(words.weekdayAt, words.weekdaysShort[at.dayOfWeek - 1], clockTime(at, use24, words))
                else fill(words.monthDay, words.monthsShort[at.month - 1], at.day)
                val label = measurer.measure(text, axis)
                val lx = (x(tm) - label.size.width / 2f).coerceIn(0f, size.width - label.size.width)
                drawText(label, topLeft = Offset(lx, size.height - label.size.height))
            }
            resets.forEach { rs ->
                drawLine(textTint.copy(alpha = 0.5f), Offset(x(rs), t), Offset(x(rs), t + ih), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 3f)))
            }
            series.withIndex().reversed().forEach { (i, s) ->
                s.segments.forEach { seg ->
                    val line = Path()
                    seg.forEachIndexed { k, p -> if (k == 0) line.moveTo(x(p.first), y(p.second)) else line.lineTo(x(p.first), y(p.second)) }
                    if (seg.size > 1) {
                        val area = Path().apply {
                            addPath(line)
                            lineTo(x(seg.last().first), y(0.0))
                            lineTo(x(seg.first().first), y(0.0))
                            close()
                        }
                        drawPath(area, Brush.verticalGradient(listOf(s.color.copy(alpha = if (i == 0) 0.28f else 0.12f), Color.Transparent), t, t + ih))
                    }
                    drawPath(line, s.color, style = Stroke(if (i == 0) 2.dp.toPx() else 1.4.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round))
                }
                val c = s.current
                if (c != null && c.projected != null && c.reset * 1000 > nowMs) {
                    val t0 = c.at * 1000
                    val t1 = minOf(c.reset * 1000, end, c.runsOutAt?.times(1000) ?: Long.MAX_VALUE)
                    val slope = (c.projected!! - c.used) / max(1L, c.reset * 1000 - t0)
                    drawLine(
                        if (c.runsOutAt != null) bad else s.color,
                        Offset(x(t0), y(c.used)),
                        Offset(x(t1), y(c.used + slope * (t1 - t0))),
                        1.6.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    )
                    val out = c.runsOutAt
                    if (out != null && out * 1000 <= end) drawCircle(bad, 3.5.dp.toPx(), Offset(x(out * 1000), y(100.0)))
                }
                s.points.lastOrNull()?.let { last -> drawCircle(s.color, (if (i == 0) 3.4 else 2.6).dp.toPx(), Offset(x(last.first), y(last.second))) }
            }
            drawLine(nowTint.copy(alpha = 0.6f), Offset(x(nowMs), t - 4f), Offset(x(nowMs), t + ih), 1f)
            val nowLabel = measurer.measure(nowWord, axis.copy(color = nowTint))
            drawText(nowLabel, topLeft = Offset((x(nowMs) - nowLabel.size.width / 2f).coerceIn(0f, size.width - nowLabel.size.width), 0f))
            tapX?.let { tx -> if (tx in l..(size.width - r)) drawLine(textTint, Offset(tx, t), Offset(tx, t + ih), 1f) }
        }
        val tx = tapX
        if (tx != null && widthPx > 0) {
            val l = with(androidx.compose.ui.platform.LocalDensity.current) { padL.toPx() }
            val r = with(androidx.compose.ui.platform.LocalDensity.current) { padR.toPx() }
            val iw = max(10f, widthPx - l - r)
            if (tx in l..(widthPx - r)) {
                val at = startMs + (((tx - l) / iw) * (end - startMs)).toLong()
                QuotasChartTip(at, nowMs, series, tx, widthPx)
            }
        }
    }
}

@Composable
private fun QuotasChartTip(at: Long, nowMs: Long, series: List<QuotasSeries>, x: Float, width: Float) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val tipWidth = 190.dp
    val left = with(density) { (x - (tipWidth / 2).toPx()).coerceIn(0f, max(0f, width - tipWidth.toPx())) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier
            .offset { IntOffset(left.roundToInt(), with(density) { 18.dp.roundToPx() }) }
            .width(tipWidth)
            .glass(shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            quotasWhen(at, nowMs) + if (at > nowMs) " · " + stringResource(Res.string.magpie_quotas_forecast) else "",
            style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
            color = Theme[colors][text],
        )
        series.forEach { s ->
            val v = if (at <= nowMs) s.points.lastOrNull { it.first <= at + 1 }?.second
            else s.current?.takeIf { it.projected != null && at <= it.reset * 1000 }?.let { c ->
                c.used + (c.projected!! - c.used) / max(1L, c.reset * 1000 - c.at * 1000) * (at - c.at * 1000)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).background(s.color, RoundedCornerShape(2.dp)))
                Text(s.name, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(v?.let { "${min(it, 999.0).roundToLong()}%" } ?: "—", style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            }
        }
    }
}
