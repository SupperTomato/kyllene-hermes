package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.trafficChange
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import kotlin.math.abs

// Small parts the Traffic, Models and Context tabs share: a responsive grid, a fact (label, number, line), a change
// against before, a swatch, a range bar, chip rows. Named `traffic…` / `Traffic…` as the first of the three tabs.

/** [items] in rows, as many to a row as fit at [minWidth] (at most [maxPerRow]), the last row as wide as the others. */
@Composable
internal fun <T> TrafficGrid(
    items: List<T>,
    modifier: Modifier = Modifier,
    minWidth: Dp = 140.dp,
    maxPerRow: Int = 6,
    spacing: Dp = 8.dp,
    rowSpacing: Dp = spacing,
    /** Each row's items as tall as its tallest (not for items that measure their own width, which can't be asked). */
    equalHeight: Boolean = false,
    item: @Composable (T, Modifier) -> Unit,
) {
    if (items.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val perRow = ((maxWidth + spacing) / (minWidth + spacing)).toInt().coerceIn(1, maxPerRow).coerceAtMost(items.size)
        Column(verticalArrangement = Arrangement.spacedBy(rowSpacing)) {
            items.chunked(perRow).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().then(if (equalHeight) Modifier.height(IntrinsicSize.Min) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    row.forEach { item(it, Modifier.weight(1f).then(if (equalHeight) Modifier.fillMaxHeight() else Modifier)) }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A small fact: its [name] over its [value] and an optional line under it. */
@Composable
internal fun TrafficFact(
    name: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    tone: MagpieTone = MagpieTone.Neutral,
    valueSize: Int = 15,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value,
            style = Theme[typography][caption].copy(fontSize = valueSize.sp, lineHeight = (valueSize + 5).sp, fontWeight = FontWeight.SemiBold),
            color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!sub.isNullOrEmpty()) {
            Text(sub, style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 16.sp), color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The change from [before] to [now] as "▲ 12%", green when it's for the better ([invert] when less is better), red
 * when for the worse; nothing without a base.
 */
@Composable
internal fun TrafficDelta(now: Double?, before: Double?, modifier: Modifier = Modifier, invert: Boolean = false) {
    val change = trafficChange(now, before) ?: return
    val flat = abs(change) < 0.005
    val better = (change > 0) != invert
    val tone = when {
        flat -> MagpieTone.Neutral
        better -> MagpieTone.Good
        else -> MagpieTone.Bad
    }
    val arrow = when {
        flat -> "="
        change > 0 -> "▲"
        else -> "▼"
    }
    val amount = if (abs(change) >= 10) "×" + magpieFixed(1 + change, 0) else trafficRate(abs(change))
    Text(
        if (flat) arrow else "$arrow $amount",
        style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        color = tone.color(),
        maxLines = 1,
        modifier = modifier,
    )
}

/** A share with one decimal below 10% ("4.2%"), whole above ("42%"). */
internal fun trafficRate(fraction: Double?): String =
    magpiePercent(fraction, if (fraction != null && abs(fraction) < 0.1 && fraction != 0.0) 1 else 0)

/** Tokens per second, "84 tok/s". */
internal fun trafficTps(value: Double?): String = if (value == null || value.isNaN()) "—" else magpieFixed(value, 0) + " tok/s"

/** A small square in [color], for a row's series. */
@Composable
internal fun TrafficSwatch(color: Color, modifier: Modifier = Modifier, size: Dp = 9.dp) {
    Box(modifier.size(size).background(color, RoundedCornerShape(2.dp)))
}

/** The quiet colour of "every other one together". */
@Composable
internal fun trafficOtherColor(): Color = Theme[colors][textMuted].copy(alpha = 0.55f)

/** Rows of chip choices that wrap on a narrow screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrafficControls(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Legend entries that wrap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrafficLegendRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** A track filled to [fraction] in [color] (a plain bar, not a quota meter). */
@Composable
internal fun TrafficBar(fraction: Double, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val track = Theme[colors][well]
    val filled = fraction.coerceIn(0.0, 1.0).toFloat()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        if (filled > 0f) drawRoundRect(color, size = Size((size.width * filled).coerceAtLeast(size.height), size.height), cornerRadius = radius)
    }
}

/** A range on a track: a soft band from [from] to [to] (fractions of the track) and a marker at [from]. */
@Composable
internal fun TrafficRangeBar(from: Double, to: Double?, color: Color, modifier: Modifier = Modifier) {
    val track = Theme[colors][well]
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val y = size.height / 2
        val h = 8.dp.toPx()
        drawRoundRect(track, topLeft = Offset(0f, y - h / 2), size = Size(size.width, h), cornerRadius = CornerRadius(h / 2))
        val x0 = (size.width * from.coerceIn(0.0, 1.0)).toFloat()
        if (to != null && to > from) {
            val x1 = (size.width * to.coerceIn(0.0, 1.0)).toFloat()
            drawRoundRect(color.copy(alpha = 0.32f), topLeft = Offset(x0, y - h / 2), size = Size((x1 - x0).coerceAtLeast(h), h), cornerRadius = CornerRadius(h / 2))
        }
        val w = 3.dp.toPx()
        drawRoundRect(color, topLeft = Offset((x0 - w / 2).coerceIn(0f, size.width - w), 0f), size = Size(w, size.height), cornerRadius = CornerRadius(w / 2))
    }
}

/** A quiet footnote. */
@Composable
internal fun TrafficFootnote(note: String, modifier: Modifier = Modifier) {
    Text(note, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = modifier.padding(top = 2.dp))
}
