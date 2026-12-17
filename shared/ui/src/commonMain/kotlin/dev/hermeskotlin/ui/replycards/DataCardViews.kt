package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Circle
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CloudSun
import com.composables.icons.lucide.Contact
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.IdCard
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Milestone
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.Scale
import com.composables.icons.lucide.SquareStack
import com.composables.icons.lucide.TrendingDown
import com.composables.icons.lucide.TrendingUp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.ReplyDataCard
import dev.hermeskotlin.core.replycards.ReplyDataCard.ChartKind
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.ReplyFence
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.ui.chat.placeUri
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min

/** A data card from a ```chart / ```timeline / ```progress / ```swatch / ```card fence, in its frame. */
@Composable
internal fun DataCardFence(card: ReplyDataCard, fence: ReplyFence) {
    val (title, icon) = dataCardTitle(card)
    FenceCardFrame(title, icon, fence.code, fence.language, fence.style, fullScreen = if (card is ReplyDataCard.Chart) ({ ChartView(card, tall = true) }) else null) {
        DataCardBody(card)
    }
}

@Composable
internal fun dataCardTitle(card: ReplyDataCard): Pair<String, androidx.compose.ui.graphics.vector.ImageVector> = when (card) {
    is ReplyDataCard.Chart -> card.title.ifEmpty { stringResource(Res.string.rcards_chart) } to Lucide.ChartColumn
    is ReplyDataCard.Timeline -> card.title.ifEmpty { stringResource(Res.string.rcards_timeline) } to Lucide.Milestone
    is ReplyDataCard.Progress -> card.title.ifEmpty { stringResource(Res.string.rcards_progress) } to Lucide.ListOrdered
    is ReplyDataCard.Swatches -> stringResource(Res.string.rcards_swatches) to Lucide.Palette
    is ReplyDataCard.Card -> card.title.ifEmpty { stringResource(Res.string.rcards_card) } to Lucide.IdCard
    is ReplyDataCard.Stats -> card.title.ifEmpty { stringResource(Res.string.rcards_stats) } to Lucide.SquareStack
    is ReplyDataCard.Steps -> card.title.ifEmpty { stringResource(Res.string.rcards_steps) } to Lucide.ListOrdered
    is ReplyDataCard.Comparison -> card.title.ifEmpty { stringResource(Res.string.rcards_comparison) } to Lucide.Scale
    is ReplyDataCard.Weather -> card.place.ifEmpty { stringResource(Res.string.rcards_weather) } to Lucide.CloudSun
    is ReplyDataCard.Places -> card.title.ifEmpty { stringResource(Res.string.rcards_places) } to Lucide.MapPin
    is ReplyDataCard.Contacts -> stringResource(Res.string.rcards_contacts) to Lucide.Contact
}

/** The card's content alone, for a fence's frame or a tool result's card. */
@Composable
internal fun DataCardBody(card: ReplyDataCard) {
    when (card) {
        is ReplyDataCard.Chart -> ChartView(card)
        is ReplyDataCard.Timeline -> TimelineView(card)
        is ReplyDataCard.Progress -> ProgressView(card)
        is ReplyDataCard.Swatches -> SwatchesView(card)
        is ReplyDataCard.Card -> PlainCardView(card)
        is ReplyDataCard.Stats -> StatsView(card)
        is ReplyDataCard.Steps -> StepsView(card)
        is ReplyDataCard.Comparison -> ComparisonView(card)
        is ReplyDataCard.Weather -> WeatherView(card)
        is ReplyDataCard.Places -> PlacesView(card)
        is ReplyDataCard.Contacts -> ContactsView(card)
    }
}

@Composable
private fun Caption(words: String, color: Color = Theme[colors][textTertiary], modifier: Modifier = Modifier, lines: Int = 2) =
    Text(words, style = Theme[typography][caption], color = color, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun Body(words: String, modifier: Modifier = Modifier, weight: FontWeight? = null, lines: Int = Int.MAX_VALUE) =
    Text(words, style = Theme[typography][bodySmall].let { if (weight != null) it.copy(fontWeight = weight) else it }, color = Theme[colors][text], maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)

// ── Charts ───────────────────────────────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChartView(chart: ReplyDataCard.Chart, tall: Boolean = false) {
    val ink = rememberDiagramInk()
    val measurer = rememberTextMeasurer()
    val labelStyle = Theme[typography][caption].copy(color = ink.muted)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (chart.kind) {
            ChartKind.Pie, ChartKind.Donut -> {
                val values = chart.series.first().values.map { (it ?: 0.0).coerceAtLeast(0.0) }
                val total = values.sum()
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(if (tall) 220.dp else 132.dp)) {
                        var start = -90f
                        if (total > 0) values.forEachIndexed { i, v ->
                            val sweep = (v / total * 360).toFloat()
                            val color = ink.series[i % ink.series.size]
                            if (chart.kind == ChartKind.Donut) drawArc(color, start, sweep, false, style = Stroke(size.minDimension * 0.18f), topLeft = Offset(size.minDimension * 0.09f, size.minDimension * 0.09f), size = Size(size.minDimension * 0.82f, size.minDimension * 0.82f))
                            else {
                                drawArc(color, start, sweep, true)
                                drawArc(ink.ground, start, sweep, true, style = Stroke(1.5f))
                            }
                            start += sweep
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.weight(1f)) {
                        chart.labels.forEachIndexed { i, label ->
                            val v = values.getOrElse(i) { 0.0 }
                            val pct = if (total > 0) trimNumber(v / total * 100, 1) + " %" else ""
                            Legend(ink.series[i % ink.series.size], "$label  ${trimNumber(v)}${chart.unit.let { if (it.isEmpty()) "" else " $it" }} · $pct")
                        }
                    }
                }
            }
            else -> {
                val all = chart.series.flatMap { it.values }.filterNotNull()
                val top = max(all.maxOrNull() ?: 0.0, 0.0)
                val bottom = min(all.minOrNull() ?: 0.0, 0.0)
                val span = (top - bottom).takeIf { it > 0 } ?: 1.0
                val count = chart.labels.size
                val horizontal = chart.kind == ChartKind.HorizontalBar
                val height = if (horizontal) (count * chart.series.size * 14 + count * 8 + 8).coerceIn(80, 900) else if (tall) 320 else 180
                val minWidth = if (horizontal) 0 else count * (if (chart.kind == ChartKind.Bar) 18 * chart.series.size + 10 else 22)
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                  // As wide as the card, wider (and scrolled) when the bars need it.
                  val canvasWidth = if (maxWidth > minWidth.dp) maxWidth else minWidth.dp
                  Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    Canvas(Modifier.width(canvasWidth).height(height.dp)) {
                        val gutter = (if (horizontal) 96 else 30).dp.toPx()
                        val foot = if (horizontal) 0f else 18.dp.toPx()
                        val w = size.width - gutter
                        val h = size.height - foot
                        fun y(v: Double) = (h - (v - bottom) / span * h).toFloat()
                        fun x(v: Double) = (gutter + (v - bottom) / span * w).toFloat()
                        if (horizontal) {
                            val slot = h / count
                            val bar = (slot - 6.dp.toPx()) / chart.series.size
                            chart.labels.forEachIndexed { i, label ->
                                val t = measurer.measure(label, labelStyle, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (gutter - 4f).toInt().coerceAtLeast(1)))
                                drawText(t, topLeft = Offset(0f, i * slot + slot / 2 - t.size.height / 2f))
                                chart.series.forEachIndexed { s, series ->
                                    val v = series.values.getOrNull(i) ?: return@forEachIndexed
                                    val x0 = x(0.0)
                                    val x1 = x(v)
                                    drawRoundRect(ink.series[s % ink.series.size], Offset(min(x0, x1), i * slot + 3.dp.toPx() + s * bar), Size(kotlin.math.abs(x1 - x0), bar - 2f), CornerRadius(3f))
                                }
                            }
                        } else {
                            // Grid: zero and the top value.
                            listOf(bottom, top, 0.0).distinct().forEach { g ->
                                drawLine(ink.muted.copy(alpha = 0.35f), Offset(gutter, y(g)), Offset(size.width, y(g)), 1f)
                                val t = measurer.measure(trimNumber(g), labelStyle, maxLines = 1)
                                drawText(t, topLeft = Offset(0f, (y(g) - t.size.height / 2f).coerceIn(0f, h - t.size.height)))
                            }
                            val slot = w / count
                            var lastRight = Float.NEGATIVE_INFINITY
                            chart.labels.forEachIndexed { i, label ->
                                val t = measurer.measure(label, labelStyle, maxLines = 1)
                                val left = gutter + i * slot + slot / 2 - t.size.width / 2f
                                // A label that would run into the one before is left out.
                                if (left > lastRight + 4f) {
                                    drawText(t, topLeft = Offset(left, h + 2f))
                                    lastRight = left + t.size.width
                                }
                            }
                            chart.series.forEachIndexed { s, series ->
                                val color = ink.series[s % ink.series.size]
                                if (chart.kind == ChartKind.Bar) {
                                    val bar = (slot * 0.75f) / chart.series.size
                                    series.values.forEachIndexed { i, v ->
                                        v ?: return@forEachIndexed
                                        val left = gutter + i * slot + slot * 0.125f + s * bar
                                        drawRoundRect(color, Offset(left, min(y(v), y(0.0))), Size(bar - 2f, kotlin.math.abs(y(0.0) - y(v))), CornerRadius(3f))
                                    }
                                } else {
                                    val path = Path()
                                    var started = false
                                    val points = ArrayList<Offset>()
                                    series.values.forEachIndexed { i, v ->
                                        v ?: return@forEachIndexed
                                        val p = Offset(gutter + i * slot + slot / 2, y(v))
                                        points += p
                                        if (!started) { path.moveTo(p.x, p.y); started = true } else path.lineTo(p.x, p.y)
                                    }
                                    if (chart.kind == ChartKind.Area && points.size > 1) {
                                        val fill = Path().apply { addPath(path); lineTo(points.last().x, y(0.0)); lineTo(points.first().x, y(0.0)); close() }
                                        drawPath(fill, color.copy(alpha = 0.22f))
                                    }
                                    drawPath(path, color, style = Stroke(2.dp.toPx()))
                                    points.forEach { drawCircle(color, 2.5.dp.toPx(), it) }
                                }
                            }
                        }
                    }
                  }
                }
                if (chart.series.size > 1 || chart.unit.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (chart.series.size > 1) chart.series.forEachIndexed { s, series -> Legend(ink.series[s % ink.series.size], series.name.ifEmpty { "${s + 1}" }) }
                        if (chart.unit.isNotEmpty()) Caption(chart.unit)
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(color: Color, words: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
        Caption(words, Theme[colors][textSecondary], lines = 1)
    }
}

// ── Timeline, progress, swatches ─────────────────────────────────────────────────────────────────────────────────

@Composable
private fun TimelineView(timeline: ReplyDataCard.Timeline) {
    val line = Theme[colors][stroke]
    Column {
        timeline.events.forEachIndexed { i, e ->
            Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(14.dp), contentAlignment = Alignment.TopCenter) {
                    if (i < timeline.events.lastIndex) Box(Modifier.padding(top = 12.dp).width(1.5.dp).height(40.dp).background(line))
                    val dot = when (e.done) {
                        true -> Theme[colors][success]
                        false -> Theme[colors][textTertiary]
                        null -> Theme[colors][accent]
                    }
                    Box(Modifier.padding(top = 4.dp).size(10.dp).background(dot, CircleShape))
                }
                Column(Modifier.weight(1f).padding(bottom = 6.dp)) {
                    if (e.date.isNotEmpty()) Caption(e.date, lines = 1)
                    Body(e.text, weight = if (e.done == false) null else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun ProgressView(progress: ReplyDataCard.Progress) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        progress.bars.forEach { bar ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Body(bar.label, Modifier.weight(1f), lines = 2)
                    Caption(bar.shown, Theme[colors][textSecondary], lines = 1)
                }
                val tint = if (bar.fraction >= 1.0) Theme[colors][success] else Theme[colors][accent]
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Theme[colors][surface3])) {
                    Box(Modifier.fillMaxWidth(bar.fraction.toFloat()).height(6.dp).background(tint, CircleShape))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchesView(swatches: ReplyDataCard.Swatches) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        swatches.swatches.forEach { s ->
            Column(
                Modifier.width(84.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])).handCursor()
                    .clickable(role = Role.Button) { scope.launch { clipboard.setClipEntry(plainTextClipEntry(s.hex)) } },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                // The swatch is the reply's own colour, which is the point of it; its frame is the theme's.
                Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])).background(Color(s.argb)).border(1.dp, Theme[colors][stroke], RoundedCornerShape(Theme[radii][radiusSmall])))
                if (s.name.isNotEmpty()) Caption(s.name, Theme[colors][text], lines = 1)
                Caption(s.hex, lines = 1)
            }
        }
    }
}

// ── Cards ────────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun Facts(facts: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        facts.forEach { (k, v) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Caption(k, modifier = Modifier.widthIn(max = 140.dp), lines = 2)
                Body(v, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PlainCardView(card: ReplyDataCard.Card) {
    val uris = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (card.subtitle.isNotEmpty()) Caption(card.subtitle, Theme[colors][textSecondary])
        if (card.body.isNotEmpty()) Body(card.body)
        if (card.fields.isNotEmpty()) Facts(card.fields)
        card.url?.let { url ->
            Row(Modifier.handCursor().clickable(role = Role.Button) { runCatching { uris.openUri(url) } }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                UnstyledIcon(Lucide.ExternalLink, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(12.dp))
                Caption(dev.hermeskotlin.ui.chat.hostOf(url), Theme[colors][accentText], lines = 1)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsView(stats: ReplyDataCard.Stats) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.stats.forEach { s ->
            Column(
                Modifier.widthIn(min = 96.dp, max = 180.dp).background(Theme[colors][surface2], RoundedCornerShape(Theme[radii][radiusSmall])).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Caption(s.label)
                Text(s.value, style = Theme[typography][heading], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.delta.isNotEmpty() || s.trend != null) {
                    val (icon, tint) = when (s.trend) {
                        ReplyDataCard.Trend.Up -> Lucide.TrendingUp to Theme[colors][success]
                        ReplyDataCard.Trend.Down -> Lucide.TrendingDown to Theme[colors][danger]
                        else -> Lucide.Minus to Theme[colors][textTertiary]
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
                        Caption(s.delta, tint, lines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepsView(steps: ReplyDataCard.Steps) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.steps.forEachIndexed { i, s ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (s.done) {
                    true -> UnstyledIcon(Lucide.CircleCheck, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.padding(top = 2.dp).size(15.dp))
                    else -> Box(Modifier.padding(top = 1.dp).size(17.dp).background(Theme[colors][surface3], CircleShape), contentAlignment = Alignment.Center) {
                        Caption("${i + 1}", Theme[colors][textSecondary], lines = 1)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Body(s.title, weight = FontWeight.Medium)
                    if (s.detail.isNotEmpty()) Caption(s.detail, lines = 6)
                }
            }
        }
    }
}

@Composable
private fun ComparisonView(cmp: ReplyDataCard.Comparison) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cmp.options.forEach { o ->
            val shape = RoundedCornerShape(Theme[radii][radiusSmall])
            Column(
                Modifier.width(200.dp).clip(shape).border(if (o.picked) 1.5.dp else 1.dp, if (o.picked) Theme[colors][accent] else Theme[colors][stroke], shape).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (o.picked) UnstyledIcon(Lucide.Check, contentDescription = stringResource(Res.string.rcards_recommended), tint = Theme[colors][accentText], modifier = Modifier.size(13.dp))
                    Body(o.name, weight = FontWeight.SemiBold, lines = 2)
                }
                if (o.summary.isNotEmpty()) Caption(o.summary, lines = 4)
                o.pros.forEach { Caption("+ $it", Theme[colors][success], lines = 3) }
                o.cons.forEach { Caption("− $it", Theme[colors][danger], lines = 3) }
                if (o.facts.isNotEmpty()) Facts(o.facts)
            }
        }
    }
}

@Composable
private fun WeatherView(w: ReplyDataCard.Weather) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (w.now.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(w.now, style = Theme[typography][title], color = Theme[colors][text])
            Body(w.condition)
        }
        if (w.days.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            w.days.forEach { d ->
                Column(Modifier.widthIn(min = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Caption(d.day, Theme[colors][textSecondary], lines = 1)
                    Body(d.high, weight = FontWeight.Medium, lines = 1)
                    Caption(d.low, lines = 1)
                    if (d.condition.isNotEmpty()) Caption(d.condition, lines = 2)
                }
            }
        }
    }
}

@Composable
private fun PlacesView(places: ReplyDataCard.Places) {
    val uris = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        places.places.forEach { p ->
            // A tap opens the place in the maps app (Android) or a maps search (desktop): nothing is fetched to draw it.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Theme[radii][radiusSmall])).handCursor()
                    .clickable(role = Role.Button) { runCatching { uris.openUri(placeUri(listOf(p.name, p.address).filter { it.isNotEmpty() }.joinToString(", "), geo = !isDesktop)) } }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UnstyledIcon(Lucide.MapPin, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.padding(top = 2.dp).size(14.dp))
                Column(Modifier.weight(1f)) {
                    Body(p.name + if (p.rating.isNotEmpty()) "  ★ ${p.rating}" else "", weight = FontWeight.Medium)
                    if (p.address.isNotEmpty()) Caption(p.address)
                    if (p.note.isNotEmpty()) Caption(p.note, Theme[colors][textSecondary], lines = 3)
                }
                UnstyledIcon(Lucide.ArrowRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.padding(top = 2.dp).size(13.dp))
            }
        }
    }
}

@Composable
private fun ContactsView(contacts: ReplyDataCard.Contacts) {
    val uris = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        contacts.people.forEach { p ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Body(p.name, weight = FontWeight.Medium)
                if (p.role.isNotEmpty()) Caption(p.role)
                // Each opens the phone's own app filled in; the user still presses Call or Send there.
                p.phone?.let { ContactLine(Lucide.Phone, it) { runCatching { uris.openUri("tel:" + it.filter { c -> c.isDigit() || c == '+' }) } } }
                p.email?.let { ContactLine(Lucide.Mail, it) { runCatching { uris.openUri("mailto:$it") } } }
                p.url?.let { ContactLine(Lucide.ExternalLink, dev.hermeskotlin.ui.chat.hostOf(it)) { runCatching { uris.openUri(it) } } }
            }
        }
    }
}

@Composable
private fun ContactLine(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String, onClick: () -> Unit) {
    Row(Modifier.handCursor().clickable(role = Role.Button, onClick = onClick).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(13.dp))
        Caption(words, Theme[colors][accentText], lines = 1)
    }
}
