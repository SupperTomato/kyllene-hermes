package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.PrivacyApp
import dev.hermeskotlin.core.magpie.PrivacyMore
import dev.hermeskotlin.core.magpie.PrivacyRange
import dev.hermeskotlin.core.magpie.PrivacyReply
import dev.hermeskotlin.core.magpie.PrivacySetup
import dev.hermeskotlin.core.magpie.PrivacyTrend
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.privacyDate
import dev.hermeskotlin.core.magpie.privacyKindSlices
import dev.hermeskotlin.core.magpie.privacyTrendOf
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.fill
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

// The Privacy tab: what Magpie masked (swapped for placeholders) before a request left for an AI vendor, by kind,
// app and provider, per day and per hour, what never came back, and how masking is set up. Counts and kinds only:
// the plugin never passes a masked value on, and nothing here shows one.

/** The Privacy tab. */
@OptIn(ExperimentalTime::class)
@Composable
internal fun MagpiePrivacyTab() {
    var range by rememberSaveable { mutableStateOf(PrivacyRange.Week) }
    val query = mapOf("days" to range.days.toString())
    val load = rememberMagpie("privacy", query) { it.decodeMagpie<PrivacyReply>() }
    val moreLoad = rememberMagpie("privacy-more", query) { it.decodeMagpie<PrivacyMore>() }
    // A new range keeps the last one's numbers on screen until its own arrive.
    var last by remember { mutableStateOf<PrivacyReply?>(null) }
    var lastMore by remember { mutableStateOf<PrivacyMore?>(null) }
    load.value?.let { last = it }
    moreLoad.value?.let { lastMore = it }
    val hourNow = localMoment(Clock.System.now().toEpochMilliseconds()).hour
    MagpieLoaded(load.copy(value = load.value ?: last)) { reply ->
        MagpiePrivacyView(
            reply = reply,
            more = (moreLoad.value ?: lastMore)?.takeIf { it.grid != null },
            range = range,
            onRange = { range = it },
            notes = load.notes,
            moreNotes = moreLoad.notes,
            moreError = moreLoad.error,
            hourNow = hourNow,
            updating = load.loading || load.value == null,
            onRetry = load.retry,
        )
    }
}

/**
 * The tab drawn from decoded replies: [reply] the summary, [more] the day-by-hour grid and trends (null while it's
 * read or when it couldn't be), [hourNow] the local hour, so today's later hours show as not yet known.
 */
@Composable
internal fun MagpiePrivacyView(
    reply: PrivacyReply,
    more: PrivacyMore? = null,
    range: PrivacyRange = PrivacyRange.Week,
    onRange: (PrivacyRange) -> Unit = {},
    notes: List<String> = emptyList(),
    moreNotes: List<String> = emptyList(),
    moreError: String? = null,
    hourNow: Int? = null,
    updating: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    val days = range.days
    MagpieTabScroll {
        PrivacyHeader(reply, range, onRange, updating)
        PrivacyIntro()
        val t = reply.totals
        if (t == null) {
            MagpieNotice(
                stringResource(Res.string.magpie_privacy_unreadable) + "\n" +
                    notes.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_privacy_no_answer) },
                MagpieTone.Warn,
            )
            if (onRetry != null) {
                Button(stringResource(Res.string.magpie_retry), onClick = onRetry, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw)
            }
            return@MagpieTabScroll
        }
        MagpieNotes(notes)
        val trend = privacyTrendOf(more, days)
        PrivacyStats(reply, more, trend)
        MagpieColumns(
            left = { PrivacyDailyCard(reply) },
            right = { PrivacyKindsCard(reply) },
        )
        if (more != null) PrivacyHeatmapCard(more, hourNow)
        PrivacyAppsCard(reply, more, trend, days)
        MagpieColumns(
            left = { PrivacyProvidersCard(reply) },
            right = {
                PrivacyFoundCard(reply)
                if (more == null && reply.hours.size == 24) PrivacyHoursCard(reply.hours)
            },
        )
        reply.setup?.let { PrivacySetupCard(it, reply.dashboardUrl) }
        if (moreError != null && more == null) {
            MagpieNotice(stringResource(Res.string.magpie_privacy_more_failed, moreError), MagpieTone.Neutral, icon = Lucide.Info)
        }
        if (more != null && moreNotes.isNotEmpty()) {
            MagpieNotice(stringResource(Res.string.magpie_privacy_partly_read, moreNotes.joinToString(" · ")), MagpieTone.Neutral, icon = Lucide.Info)
        }
        val since = privacyDayLabel(reply.since)
        Text(
            stringResource(Res.string.magpie_privacy_counts_only) +
                if (since.isNotBlank()) " " + stringResource(Res.string.magpie_privacy_records_since, since) else "",
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

/** A day the plugin wrote as "Dec 14"; the text itself when it isn't a date. */
private fun privacyDayLabel(day: String): String {
    val d = privacyDate(day) ?: return day
    val words = TimeWords.current
    return fill(words.monthDay, words.monthsShort[d.month - 1], d.day)
}

/** A day as its short weekday and date: "Mon 14". */
private fun privacyDayName(day: String): String {
    val d = privacyDate(day) ?: return day
    return TimeWords.current.weekdaysShort[d.weekday - 1] + " " + d.day
}

private fun privacyHour(h: Int): String = h.toString().padStart(2, '0') + ":00"

@Composable
private fun PrivacyHeader(reply: PrivacyReply, range: PrivacyRange, onRange: (PrivacyRange) -> Unit, updating: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MagpieChoices(
            PrivacyRange.entries,
            range,
            onRange,
            label = { stringResource(if (it == PrivacyRange.Week) Res.string.magpie_privacy_range_7 else Res.string.magpie_privacy_range_30) },
        )
        val detail = buildList {
            add(stringResource(Res.string.magpie_privacy_detail, range.days))
            reply.fetchedAt?.let { add(stringResource(Res.string.magpie_updated, magpieAgo(it))) }
            if (updating) add(stringResource(Res.string.magpie_privacy_updating))
        }.joinToString(" · ")
        Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun PrivacyIntro() {
    val intro = stringResource(Res.string.magpie_privacy_intro)
    val example = "{{PERSON_…}}"
    val codeStyle = Theme[typography][code]
    val wellColor = Theme[colors][well]
    val shown = buildAnnotatedString {
        val at = intro.indexOf("%1\$s")
        if (at < 0) {
            append(intro)
        } else {
            append(intro.substring(0, at))
            withStyle(SpanStyle(fontFamily = codeStyle.fontFamily, fontSize = 12.sp, background = wellColor)) { append(example) }
            append(intro.substring(at + 4))
        }
    }
    Text(shown, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

/** A trend against the period before, in words, and its tone; null without one. */
private class PrivacyTrendWords(val words: String, val tone: MagpieTone)

@Composable
private fun privacyTrendWords(trend: PrivacyTrend?, now: Long, before: Long?, invert: Boolean = false): PrivacyTrendWords? {
    if (trend == null || before == null) return null
    if (trend.small(now, before)) {
        val was = if (trend.full) stringResource(Res.string.magpie_privacy_was, magpieCount(before))
        else stringResource(Res.string.magpie_privacy_was_in_days, magpieCount(before), trend.beforeDays)
        return PrivacyTrendWords(was, MagpieTone.Neutral)
    }
    val change = trend.change(now, before) ?: return null
    val sign = if (change >= 0) "+" else "−"
    val tone = when {
        !invert || abs(change) < 0.005 -> MagpieTone.Neutral
        change > 0 -> MagpieTone.Bad
        else -> MagpieTone.Good
    }
    return PrivacyTrendWords(stringResource(Res.string.magpie_privacy_per_day_change, sign + magpiePercent(abs(change))), tone)
}

@Composable
private fun PrivacyStats(reply: PrivacyReply, more: PrivacyMore?, trend: PrivacyTrend?) {
    val t = reply.totals ?: return
    val prev = more?.previous
    val hermes = reply.hermes
    val share = t.putBackShare
    val back = buildList {
        add(stringResource(Res.string.magpie_privacy_put_back, magpieCount(t.putBack)) + (share?.let { " (${magpiePercent(it)})" } ?: ""))
        privacyTrendWords(trend, t.notPutBack, prev?.notPutBack, invert = true)?.let { add(it.words) }
    }.joinToString(" · ")
    val stats = buildList {
        add(
            MagpieStat(
                magpieCount(t.n),
                stringResource(Res.string.magpie_privacy_values_masked),
                listOfNotNull(
                    stringResource(Res.string.magpie_privacy_in_requests, magpieCount(t.requests)),
                    privacyTrendWords(trend, t.n, prev?.n)?.words,
                ).joinToString(" · "),
            ),
        )
        add(MagpieStat(magpieCount(t.distinct), stringResource(Res.string.magpie_privacy_different), stringResource(Res.string.magpie_privacy_counted_once)))
        add(MagpieStat(magpieCount(t.notPutBack), stringResource(Res.string.magpie_privacy_never_put_back), back, if (t.notPutBack > 0) MagpieTone.Warn else MagpieTone.Good))
        add(
            MagpieStat(
                magpieCount(hermes?.n ?: 0),
                stringResource(Res.string.magpie_privacy_hermes),
                if (hermes != null) {
                    listOfNotNull(
                        stringResource(Res.string.magpie_privacy_hermes_share, magpiePercent(if (t.n > 0) hermes.n.toDouble() / t.n else 0.0), reply.hermesName),
                        privacyTrendWords(trend, hermes.n, prev?.agents?.get(reply.hermesName))?.words,
                    ).joinToString(" · ")
                } else {
                    stringResource(Res.string.magpie_privacy_hermes_none, reply.hermesName)
                },
                MagpieTone.Accent,
            ),
        )
        if (t.blocked > 0) add(MagpieStat(magpieCount(t.blocked), stringResource(Res.string.magpie_privacy_held_back), stringResource(Res.string.magpie_privacy_held_back_detail), MagpieTone.Warn))
    }
    MagpieStatGrid(stats)
}

@Composable
private fun PrivacyAxis(first: String, last: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(first, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        Spacer(Modifier.weight(1f))
        Text(last, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun PrivacyDailyCard(reply: PrivacyReply) {
    MagpieCard(title = stringResource(Res.string.magpie_privacy_daily_title), subtitle = stringResource(Res.string.magpie_privacy_daily_hint)) {
        val series = reply.series
        if (series.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_privacy_no_daily))
            return@MagpieCard
        }
        var selected by remember(series) { mutableStateOf<Int?>(null) }
        MagpieBars(
            series.map { it.n.toDouble() },
            height = 132.dp,
            selected = selected,
            onSelect = { selected = it },
            description = stringResource(Res.string.magpie_privacy_daily_title),
        )
        PrivacyAxis(privacyDayLabel(series.first().day), privacyDayLabel(series.last().day))
        val d = selected?.let { series.getOrNull(it) } ?: series.last()
        Text(
            stringResource(Res.string.magpie_privacy_day_readout, privacyDayLabel(d.day), magpieCount(d.n), magpieCount(d.distinct), magpieCount(d.requests)),
            style = Theme[typography][bodySmall],
            color = if (selected != null) Theme[colors][text] else Theme[colors][textTertiary],
        )
    }
}

/** A ring of [parts] in [partColors], for shares at a glance. */
@Composable
private fun PrivacyDonut(parts: List<Long>, partColors: List<Color>, size: Dp, description: String) {
    val total = parts.sum().toFloat()
    val track = Theme[colors][well]
    Canvas(Modifier.size(size).semantics { contentDescription = description }) {
        val stroke = this.size.minDimension * 0.17f
        val inset = stroke / 2
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
        if (total <= 0f) return@Canvas
        var start = -90f
        parts.forEachIndexed { i, p ->
            if (p <= 0) return@forEachIndexed
            val sweep = 360f * p / total
            val gap = if (sweep > 4f) 1.2f else 0f
            drawArc(partColors[i], start + gap / 2, sweep - gap, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
            start += sweep
        }
    }
}

@Composable
private fun PrivacyKindsCard(reply: PrivacyReply) {
    MagpieCard(title = stringResource(Res.string.magpie_privacy_kinds_title), subtitle = stringResource(Res.string.magpie_privacy_kinds_hint)) {
        val slices = privacyKindSlices(reply.kinds)
        if (slices.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_privacy_nothing_masked))
            return@MagpieCard
        }
        val other = Theme[colors][textTertiary].copy(alpha = 0.45f)
        var plain = 0
        var secret = 0
        val sliceColors = slices.map { s ->
            when {
                s.rest -> other
                s.secret -> PRIVACY_SECRET_COLORS[secret++ % PRIVACY_SECRET_COLORS.size]
                else -> PRIVACY_PLAIN_COLORS[plain++ % PRIVACY_PLAIN_COLORS.size]
            }
        }
        val total = slices.sumOf { it.n }
        val restName = stringResource(Res.string.magpie_privacy_everything_else)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(contentAlignment = Alignment.Center) {
                PrivacyDonut(slices.map { it.n }, sliceColors, 112.dp, stringResource(Res.string.magpie_privacy_kinds_title))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(magpieCount(total), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp), color = Theme[colors][text])
                    Text(stringResource(Res.string.magpie_privacy_values), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary])
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                slices.forEachIndexed { i, s ->
                    Row(Modifier.heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).background(sliceColors[i], RoundedCornerShape(2.dp)))
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                if (s.rest) restName else s.label,
                                style = Theme[typography][caption],
                                color = Theme[colors][textSecondary],
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (s.secret) MagpiePill(stringResource(Res.string.magpie_privacy_secret), MagpieTone.Bad)
                        }
                        Text(
                            magpieCount(s.n),
                            style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                            color = Theme[colors][text],
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier.widthIn(min = 34.dp),
                        )
                        Text(
                            magpiePercent(if (total > 0) s.n.toDouble() / total else 0.0),
                            style = Theme[typography][caption],
                            color = Theme[colors][textTertiary],
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier.width(32.dp),
                        )
                    }
                }
            }
        }
        val different = slices.filter { !it.rest }.joinToString(" · ") { "${it.label} ${magpieCount(it.distinct)}" }
        Text(stringResource(Res.string.magpie_privacy_kinds_distinct, different), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun PrivacyHeatmapCard(more: PrivacyMore, hourNow: Int?) {
    val grid = more.grid.orEmpty()
    val cells = remember(more, hourNow) { more.cells(hourNow) }
    var picked by remember(more) { mutableStateOf<Pair<Int, Int>?>(null) }
    MagpieCard(title = stringResource(Res.string.magpie_privacy_heatmap_title), subtitle = stringResource(Res.string.magpie_privacy_heatmap_hint)) {
        if (grid.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_privacy_no_daily))
            return@MagpieCard
        }
        val dense = grid.size > 10
        val heatmapName = stringResource(Res.string.magpie_privacy_heatmap_title)
        val accentColor = Theme[colors][accent]
        val zero = Theme[colors][well]
        val peak = cells.flatten().filterNotNull().maxOrNull()?.coerceAtLeast(1) ?: 1
        val rowHeight = if (dense) 12.dp else 18.dp
        val gap = 2.dp
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.width(44.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
                grid.forEachIndexed { i, r ->
                    Box(Modifier.height(rowHeight), contentAlignment = Alignment.CenterStart) {
                        val show = !dense || i % 2 == 0 || i == grid.lastIndex
                        if (show) Text(privacyDayName(r.day), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                val height = rowHeight * grid.size + gap * (grid.size - 1)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(height)
                        .semantics { contentDescription = heatmapName }
                        .pointerInput(cells) {
                            detectTapGestures { o ->
                                val col = (o.x / (size.width / 24f)).toInt().coerceIn(0, 23)
                                val row = (o.y / (size.height.toFloat() / cells.size)).toInt().coerceIn(0, cells.lastIndex)
                                val hit = row to col
                                picked = if (picked == hit || cells[row][col] == null) null else hit
                            }
                        },
                ) {
                    val g = gap.toPx()
                    val w = (size.width - g * 23) / 24
                    val h = rowHeight.toPx()
                    cells.forEachIndexed { r, row ->
                        row.forEachIndexed { c, v ->
                            if (v == null) return@forEachIndexed
                            val color = if (v <= 0) zero else accentColor.copy(alpha = 0.28f + 0.72f * (v.toFloat() / peak))
                            val chosen = picked == (r to c)
                            drawRoundRect(color, topLeft = Offset(c * (w + g), r * (h + g)), size = Size(w, h), cornerRadius = CornerRadius(2.5f))
                            if (chosen) {
                                drawRoundRect(
                                    Color.Black.copy(alpha = 0.55f),
                                    topLeft = Offset(c * (w + g), r * (h + g)),
                                    size = Size(w, h),
                                    cornerRadius = CornerRadius(2.5f),
                                    style = Stroke(1.5f),
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    repeat(8) { k ->
                        Text(
                            (k * 3).toString(),
                            style = Theme[typography][caption].copy(fontSize = 12.sp),
                            color = Theme[colors][textTertiary],
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        val pick = picked
        val readout = when {
            pick != null -> {
                val (r, c) = pick
                stringResource(Res.string.magpie_privacy_cell, privacyDayName(grid[r].day), privacyHour(c), magpieCount(cells[r][c] ?: 0))
            }
            more.peak != null && more.peak!!.n > 0 -> more.peak!!.let {
                stringResource(Res.string.magpie_privacy_busiest, privacyDayName(it.day), privacyHour(it.hour), magpieCount(it.n))
            }
            else -> null
        }
        if (readout != null) Text(readout, style = Theme[typography][bodySmall], color = if (pick != null) Theme[colors][text] else Theme[colors][textTertiary])
    }
}

/** A row of a bar list: the [name] (and a Hermes mark), a bar of [n] against [max], the count and its share of [total]. */
@Composable
private fun PrivacyBarRow(name: String, n: Long, max: Long, total: Long, hermes: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    name,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hermes) MagpiePill(stringResource(Res.string.magpie_privacy_hermes), MagpieTone.Accent)
            }
            Text(
                magpieCount(n),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 44.dp),
            )
            if (total > 0) {
                Text(
                    magpiePercent(n.toDouble() / total),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(36.dp),
                )
            }
        }
        MagpieMeter(if (max > 0) n.toDouble() / max else 0.0, tone = if (hermes) MagpieTone.Accent else MagpieTone.Neutral, height = 5.dp)
    }
}

@Composable
private fun PrivacyAppsCard(reply: PrivacyReply, more: PrivacyMore?, trend: PrivacyTrend?, days: Int) {
    val total = reply.totals?.n ?: 0
    MagpieCard(
        title = stringResource(Res.string.magpie_privacy_apps_title),
        subtitle = stringResource(Res.string.magpie_privacy_apps_hint, reply.hermesName),
    ) {
        val apps = more?.apps.orEmpty()
        when {
            apps.isNotEmpty() -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 700.dp
                val max = apps.maxOf { it.n }.coerceAtLeast(1)
                Column {
                    if (wide) PrivacyAppsHead(days)
                    apps.forEachIndexed { i, a ->
                        if (i > 0 || wide) MagpieDivider()
                        if (wide) PrivacyAppWide(a, max, total, trend) else PrivacyAppPhone(a, max, total, trend)
                    }
                }
            }
            reply.clients.isNotEmpty() -> {
                val max = reply.clients.maxOf { it.n }
                reply.clients.forEach { PrivacyBarRow(it.name, it.n, max, total, it.hermes) }
            }
            else -> MagpieEmpty(stringResource(Res.string.magpie_privacy_no_apps))
        }
    }
}

@Composable
private fun privacyAppTrend(a: PrivacyApp, trend: PrivacyTrend?): String? = when {
    a.before == null -> null
    a.before == 0L -> if (a.n > 0) stringResource(Res.string.magpie_privacy_new) else null
    else -> privacyTrendWords(trend, a.n, a.before)?.words
}

@Composable
private fun PrivacyAppPhone(a: PrivacyApp, max: Long, total: Long, trend: PrivacyTrend?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PrivacyBarRow(a.name, a.n, max, total, a.hermes)
        val line = listOfNotNull(
            privacyAppTrend(a, trend),
            if (a.looked > 0) stringResource(Res.string.magpie_privacy_checked_with, magpieCount(a.looked), magpiePercent(a.maskedShare)) else null,
            if (a.rules > 0) stringResource(Res.string.magpie_privacy_rules_alone_n, magpieCount(a.rules)) else null,
        ).joinToString(" · ")
        if (line.isNotBlank()) Text(line, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

private val PRIVACY_COLUMNS = listOf(1.5f, 1.7f, 0.8f, 1.0f, 0.7f, 1.2f, 0.7f)

@Composable
private fun PrivacyAppsHead(days: Int) {
    val heads = listOf(
        stringResource(Res.string.magpie_privacy_col_app),
        stringResource(Res.string.magpie_privacy_values_masked),
        stringResource(Res.string.magpie_privacy_col_before),
        stringResource(Res.string.magpie_privacy_col_days, days),
        stringResource(Res.string.magpie_privacy_col_checked),
        stringResource(Res.string.magpie_privacy_col_with_values),
        stringResource(Res.string.magpie_privacy_col_rules),
    )
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        heads.forEachIndexed { i, h ->
            Text(
                h,
                style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.sp),
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (i in listOf(2, 4, 6)) TextAlign.End else TextAlign.Start,
                modifier = Modifier.weight(PRIVACY_COLUMNS[i]),
            )
        }
    }
}

@Composable
private fun PrivacyAppWide(a: PrivacyApp, max: Long, total: Long, trend: PrivacyTrend?) {
    val tone = if (a.hermes) MagpieTone.Accent else MagpieTone.Neutral
    val small = Theme[typography][bodySmall]
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(PRIVACY_COLUMNS[0]), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(a.name, style = small.copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (a.hermes) MagpiePill(stringResource(Res.string.magpie_privacy_hermes), MagpieTone.Accent)
        }
        Row(Modifier.weight(PRIVACY_COLUMNS[1]), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MagpieMeter(a.n.toDouble() / max, Modifier.weight(1f), tone = tone, height = 5.dp)
            Text(magpieCount(a.n), style = small.copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
            Text(magpiePercent(if (total > 0) a.n.toDouble() / total else 0.0), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
        }
        Text(privacyAppTrend(a, trend) ?: "—", style = Theme[typography][caption], color = Theme[colors][textTertiary], textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(PRIVACY_COLUMNS[2]))
        Box(Modifier.weight(PRIVACY_COLUMNS[3])) {
            MagpieSparkline(a.series.map { it.toDouble() }, color = if (a.hermes) Theme[colors][accent] else Theme[colors][textTertiary], height = 20.dp)
        }
        Text(if (a.looked > 0) magpieCount(a.looked) else "—", style = small, color = Theme[colors][text], textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(PRIVACY_COLUMNS[4]))
        Row(Modifier.weight(PRIVACY_COLUMNS[5]), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val f = a.maskedShare
            if (f == null) {
                Text("—", style = small, color = Theme[colors][textTertiary])
            } else {
                MagpieMeter(f, Modifier.weight(1f), tone = tone, height = 5.dp)
                Text(magpiePercent(f), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
        }
        Text(if (a.rules > 0) magpieCount(a.rules) else "—", style = small, color = Theme[colors][textTertiary], textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(PRIVACY_COLUMNS[6]))
    }
}

@Composable
private fun PrivacyProvidersCard(reply: PrivacyReply) {
    MagpieCard(title = stringResource(Res.string.magpie_privacy_providers_title), subtitle = stringResource(Res.string.magpie_privacy_providers_hint)) {
        val providers = reply.providers.sortedByDescending { it.n }
        if (providers.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_privacy_no_providers))
            return@MagpieCard
        }
        val shown = providers.take(7)
        val max = shown.maxOf { it.n }
        val total = reply.totals?.n ?: providers.sumOf { it.n }
        shown.forEach { PrivacyBarRow(it.name, it.n, max, total) }
        if (providers.size > shown.size) {
            Text(
                pluralStringResource(Res.plurals.magpie_privacy_more_providers, providers.size - shown.size, providers.size - shown.size),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
    }
}

@Composable
private fun PrivacyFoundCard(reply: PrivacyReply) {
    MagpieCard(title = stringResource(Res.string.magpie_privacy_found_title), subtitle = stringResource(Res.string.magpie_privacy_found_hint)) {
        val by = reply.by
        if (by.total <= 0) {
            MagpieEmpty(stringResource(Res.string.magpie_privacy_no_detections))
            return@MagpieCard
        }
        val ways = listOf(
            Triple(Res.string.magpie_privacy_found_known, Res.string.magpie_privacy_found_known_hint, by.known),
            Triple(Res.string.magpie_privacy_found_model, Res.string.magpie_privacy_found_model_hint, by.model),
            Triple(Res.string.magpie_privacy_found_rule, Res.string.magpie_privacy_found_rule_hint, by.rule),
        )
        val wayColors = listOf(1, 2, 4).map { magpieSeriesColor(it) }
        MagpieShareBar(ways.map { it.third.toDouble() }, wayColors, height = 12.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ways.forEachIndexed { i, (name, hint, n) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.padding(top = 4.dp).size(8.dp).background(wayColors[i], RoundedCornerShape(2.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(name), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], modifier = Modifier.weight(1f))
                            Text(magpieCount(n), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                            Text(magpiePercent(n.toDouble() / by.total), style = Theme[typography][caption], color = Theme[colors][textTertiary], textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 32.dp))
                        }
                        Text(stringResource(hint), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyHoursCard(hours: List<Long>) {
    MagpieCard(title = stringResource(Res.string.magpie_privacy_hours_title), subtitle = stringResource(Res.string.magpie_privacy_hours_hint)) {
        var selected by remember(hours) { mutableStateOf<Int?>(null) }
        MagpieBars(hours.map { it.toDouble() }, height = 96.dp, selected = selected, onSelect = { selected = it }, description = stringResource(Res.string.magpie_privacy_hours_title))
        PrivacyAxis(privacyHour(0), privacyHour(23))
        selected?.let {
            Text(stringResource(Res.string.magpie_privacy_hour_readout, privacyHour(it), magpieCount(hours[it])), style = Theme[typography][bodySmall], color = Theme[colors][text])
        }
    }
}

/** One fact of the setup: a status dot ([on] green, off amber, null none), its name, value and a line under it. */
@Composable
private fun PrivacyFact(on: Boolean?, name: String, value: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.size(7.dp).background(
                    when (on) {
                        true -> Theme[colors][success]
                        false -> Theme[colors][warning]
                        null -> Theme[colors][textTertiary].copy(alpha = 0.5f)
                    },
                    RoundedCornerShape(50),
                ),
            )
            Text(name, style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun PrivacySetupCard(s: PrivacySetup, url: String) {
    val uri = LocalUriHandler.current
    val open: @Composable () -> Unit = {
        Button(
            stringResource(Res.string.magpie_privacy_open_in_magpie),
            onClick = { runCatching { uri.openUri(url.trimEnd('/') + "/?view=masking") } },
            variant = ButtonVariant.Outline,
            size = ButtonSize.Small,
            leadingIcon = Lucide.ExternalLink,
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wideCard = maxWidth >= 560.dp
    MagpieCard(
        title = stringResource(Res.string.magpie_privacy_setup_title),
        subtitle = stringResource(Res.string.magpie_privacy_setup_hint),
        trailing = if (wideCard && url.isNotBlank()) ({ open() }) else null,
    ) {
        if (s.off) MagpieNotice(stringResource(Res.string.magpie_privacy_nothing_is_masked), MagpieTone.Warn)
        val masked = stringResource(Res.string.magpie_privacy_masked)
        val off = stringResource(Res.string.magpie_privacy_off)
        val lists = listOfNotNull(
            if (s.words > 0) pluralStringResource(Res.plurals.magpie_privacy_masked_words, s.words.toInt(), s.words.toInt()) else null,
            if (s.allow > 0) pluralStringResource(Res.plurals.magpie_privacy_exceptions, s.allow.toInt(), s.allow.toInt()) else null,
            if (s.rules > 0) pluralStringResource(Res.plurals.magpie_privacy_custom_rules, s.rules.toInt(), s.rules.toInt()) else null,
        )
        val warns = stringResource(Res.string.magpie_privacy_action_warn)
        val blocks = stringResource(Res.string.magpie_privacy_action_block)
        val facts = listOf<@Composable (Modifier) -> Unit>(
            { m -> PrivacyFact(s.secrets, stringResource(Res.string.magpie_privacy_secrets), if (s.secrets) masked else off, stringResource(Res.string.magpie_privacy_secrets_sub), m) },
            { m -> PrivacyFact(s.personal, stringResource(Res.string.magpie_privacy_personal), if (s.personal) masked else off, stringResource(Res.string.magpie_privacy_personal_sub), m) },
            { m ->
                PrivacyFact(
                    s.model.on,
                    stringResource(Res.string.magpie_privacy_model),
                    if (s.model.on) s.model.name.ifBlank { stringResource(Res.string.magpie_privacy_on) } else off,
                    if (s.model.on) {
                        listOfNotNull(
                            if (s.model.device.isNotBlank()) stringResource(Res.string.magpie_privacy_runs_on, s.model.device) else null,
                            if (s.model.auto) stringResource(Res.string.magpie_privacy_started_when_needed) else null,
                        ).joinToString(" · ")
                    } else {
                        stringResource(Res.string.magpie_privacy_model_off_sub)
                    },
                    m,
                )
            },
            { m ->
                PrivacyFact(
                    s.images.on && s.images.reader.isNotBlank(),
                    stringResource(Res.string.magpie_privacy_images),
                    when {
                        !s.images.on -> off
                        s.images.reader.isNotBlank() -> stringResource(Res.string.magpie_privacy_images_read)
                        else -> stringResource(Res.string.magpie_privacy_images_no_reader)
                    },
                    if (s.images.on) {
                        listOfNotNull(
                            s.images.reader.takeIf { it.isNotBlank() },
                            if (s.images.strict) stringResource(Res.string.magpie_privacy_images_strict) else null,
                        ).joinToString(" · ")
                    } else {
                        stringResource(Res.string.magpie_privacy_images_off_sub)
                    },
                    m,
                )
            },
            { m -> PrivacyFact(null, stringResource(Res.string.magpie_privacy_lists), lists.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_privacy_none) }, stringResource(Res.string.magpie_privacy_lists_sub), m) },
            { m ->
                PrivacyFact(
                    null,
                    stringResource(Res.string.magpie_privacy_when_found),
                    if (s.actions.isEmpty()) stringResource(Res.string.magpie_privacy_every_kind_masked)
                    else s.actions.joinToString(" · ") { a -> "${a.kind} " + if (a.action == "block") blocks else if (a.action == "warn") warns else a.action },
                    stringResource(Res.string.magpie_privacy_when_found_sub),
                    m,
                )
            },
            { m ->
                PrivacyFact(
                    null,
                    stringResource(Res.string.magpie_privacy_instead),
                    s.routeTo.ifBlank { off },
                    stringResource(if (s.routeTo.isNotBlank()) Res.string.magpie_privacy_instead_on_sub else Res.string.magpie_privacy_instead_off_sub),
                    m,
                )
            },
            { m ->
                PrivacyFact(
                    s.unmasked.isEmpty(),
                    stringResource(Res.string.magpie_privacy_unmasked),
                    if (s.unmasked.isEmpty()) stringResource(Res.string.magpie_privacy_no_provider) else s.unmasked.joinToString(", "),
                    stringResource(Res.string.magpie_privacy_unmasked_sub),
                    m,
                )
            },
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= 760.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                facts.chunked(perRow).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { it(Modifier.weight(1f)) }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (!wideCard && url.isNotBlank()) open()
    }
    }
}

/** Kinds that aren't secrets, in the series' colours less its red, so red stays for secrets. */
private val PRIVACY_PLAIN_COLORS: List<Color>
    @Composable get() = magpieSeries().let { s -> listOf(0, 1, 2, 4, 5, 6, 7).map { s[it] } }

/** Secrets, in a family of reds. */
private val PRIVACY_SECRET_COLORS: List<Color>
    @Composable get() = listOf(Theme[colors][danger], magpieSeriesColor(3), Theme[colors][warning], magpieSeriesColor(5))
