package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.ScrollbarBox
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.dangerSoft
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.successSoft
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.warningSoft
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.PageFoot
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

// The Magpie tabs' shared parts. A tab builds from these so the eighteen look like one page; what only one tab
// needs lives in its own file.

/** What a number means, which colours it: plain, the accent, fine, a warning, a problem. */
enum class MagpieTone { Neutral, Accent, Good, Warn, Bad }

@Composable
fun MagpieTone.color(): Color = when (this) {
    MagpieTone.Neutral -> Theme[colors][textSecondary]
    MagpieTone.Accent -> Theme[colors][accent]
    MagpieTone.Good -> Theme[colors][success]
    MagpieTone.Warn -> Theme[colors][warning]
    MagpieTone.Bad -> Theme[colors][danger]
}

@Composable
fun MagpieTone.soft(): Color = when (this) {
    MagpieTone.Neutral -> Theme[colors][well]
    MagpieTone.Accent -> Theme[colors][accentSoft]
    MagpieTone.Good -> Theme[colors][successSoft]
    MagpieTone.Warn -> Theme[colors][warningSoft]
    MagpieTone.Bad -> Theme[colors][dangerSoft]
}

/** A tone for a share used up: fine below [warn], a warning from it, a problem from [bad]. */
fun magpieUsedTone(fraction: Double?, warn: Double = 0.75, bad: Double = 0.9): MagpieTone = when {
    fraction == null -> MagpieTone.Neutral
    fraction >= bad -> MagpieTone.Bad
    fraction >= warn -> MagpieTone.Warn
    else -> MagpieTone.Good
}

private val SERIES = listOf(
    Color(0xFF6E8BFF), Color(0xFF34C3A4), Color(0xFFF2A541), Color(0xFFE5677A),
    Color(0xFF9C7CF4), Color(0xFF7BC86C), Color(0xFF4FB3D9), Color(0xFFD98C5F),
)

/** The [index]th colour of a chart's series (models, providers, accounts), the same in every tab. */
fun magpieSeriesColor(index: Int): Color = SERIES[((index % SERIES.size) + SERIES.size) % SERIES.size]

/**
 * A tab's scrolling body: padded like the app's other pages, the bottom clear of the phone's navigation, as wide as
 * a desktop window allows but never wider than reads well.
 */
@Composable
fun MagpieTabScroll(
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ScrollbarBox(scroll, modifier.fillMaxSize(), bottomInset = PageFoot) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = PageFoot)
                .widthIn(max = 1100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** Two columns side by side on a wide desktop page, one under the other elsewhere. */
@Composable
fun MagpieColumns(
    modifier: Modifier = Modifier,
    wideFrom: Dp = 760.dp,
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (isDesktop && maxWidth >= wideFrom) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), content = left)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), content = right)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                left()
                right()
            }
        }
    }
}

/**
 * Shows [load]: a skeleton until the first reply, the error with Try again when there's nothing to show, else
 * [content] under the reply's own notes and, when a read again failed, its error.
 */
@Composable
fun <T : Any> MagpieLoaded(
    load: MagpieLoad<T>,
    modifier: Modifier = Modifier,
    skeleton: @Composable () -> Unit = { MagpieSkeleton() },
    content: @Composable (T) -> Unit,
) {
    val value = load.value
    Box(modifier.fillMaxWidth()) {
        when {
            value == null && load.error != null -> EmptyState(Lucide.CloudOff, stringResource(Res.string.magpie_load_failed), load.error, error = true) {
                Button(stringResource(Res.string.magpie_retry), onClick = load.retry, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            }
            value == null -> skeleton()
            else -> Column(Modifier.fillMaxWidth()) {
                if (load.error != null) MagpieNotice(load.error, MagpieTone.Bad, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                content(value)
            }
        }
    }
}

/** A few grey blocks in the shape of a tab's first cards, while it's read. */
@Composable
fun MagpieSkeleton(cards: Int = 3) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { Skeleton(Modifier.weight(1f).height(64.dp)) }
        }
        repeat(cards) { Skeleton(Modifier.fillMaxWidth().height(132.dp)) }
    }
}

/** A card: a surface with a hairline ring, an optional [title] row with [trailing] actions, then [content]. */
@Composable
fun MagpieCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        modifier
            .fillMaxWidth()
            .background(Theme[colors][surface], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null || trailing != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    if (title != null) {
                        Text(
                            title,
                            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                            color = Theme[colors][text],
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    if (subtitle != null) Text(subtitle, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                }
                trailing?.invoke(this)
            }
        }
        content()
    }
}

/** A small capitalised label over a group of cards. */
@Composable
fun MagpieSectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(),
            style = Theme[typography][eyebrow],
            color = Theme[colors][textTertiary],
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke(this)
    }
}

/** One headline number: its [value], what it is ([caption]), an optional [detail] line, coloured by [tone]. */
data class MagpieStat(
    val value: String,
    val caption: String,
    val detail: String? = null,
    val tone: MagpieTone = MagpieTone.Neutral,
)

/**
 * Headline numbers as tiles, as many to a row as fit at [minTileWidth] (two at least, four at most), the last row
 * as wide as the others.
 */
@Composable
fun MagpieStatGrid(stats: List<MagpieStat>, modifier: Modifier = Modifier, minTileWidth: Dp = 140.dp) {
    if (stats.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val perRow = (maxWidth / minTileWidth).toInt().coerceIn(2, 4).coerceAtMost(stats.size.coerceAtLeast(2))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.chunked(perRow).forEach { row ->
                // Tiles in a row end level, however their captions wrap.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { MagpieStatTile(it, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun MagpieStatTile(stat: MagpieStat, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier
            .background(Theme[colors][surface], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(
            stat.value,
            style = Theme[typography][title].copy(
                color = if (stat.tone == MagpieTone.Neutral) Theme[colors][text] else stat.tone.color(),
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.02).em,
            ),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 19.sp),
        )
        Text(
            stat.caption,
            style = Theme[typography][caption].copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = Theme[colors][textTertiary],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (stat.detail != null) {
            Text(
                stat.detail,
                style = Theme[typography][caption].copy(fontSize = 11.sp, lineHeight = 14.sp),
                color = Theme[colors][textSecondary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A small rounded label: a status, a kind, a count. */
@Composable
fun MagpiePill(text: String, tone: MagpieTone = MagpieTone.Neutral, modifier: Modifier = Modifier) {
    Text(
        text,
        style = Theme[typography][caption].copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
        color = if (tone == MagpieTone.Neutral) Theme[colors][textSecondary] else tone.color(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(tone.soft(), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** A dot in [tone]'s colour, for a status beside a name. */
@Composable
fun MagpieDot(tone: MagpieTone, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).background(tone.color(), CircleShape))
}

/** How much of something is used: a rounded track filled to [fraction] (0..1) in [tone]'s colour. */
@Composable
fun MagpieMeter(fraction: Double?, modifier: Modifier = Modifier, tone: MagpieTone = magpieUsedTone(fraction), height: Dp = 6.dp) {
    val filled = (fraction ?: 0.0).coerceIn(0.0, 1.0).toFloat()
    // The hairline colour, which stays visible on a dark surface.
    val track = Theme[colors][stroke]
    val fill = tone.color()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        if (filled > 0f) drawRoundRect(fill, size = Size((size.width * filled).coerceAtLeast(size.height), size.height), cornerRadius = radius)
    }
}

/**
 * A row of a list: an optional [icon], the [title] and its [detail] under it, a [value] (and [valueDetail]) on the
 * right, then [trailing]; with [onClick], a chevron and the whole row tappable.
 */
@Composable
fun MagpieRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    value: String? = null,
    valueDetail: String? = null,
    icon: ImageVector? = null,
    tone: MagpieTone = MagpieTone.Neutral,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) UnstyledIcon(icon, contentDescription = null, tint = tone.color(), modifier = Modifier.size(18.dp))
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (value != null || valueDetail != null) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                if (value != null) {
                    Text(
                        value,
                        style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
                        color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
                        maxLines = 1,
                    )
                }
                if (valueDetail != null) Text(valueDetail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 1)
            }
        }
        trailing?.invoke()
        if (onClick != null) UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
}

/** A label and its value on one line, for details. */
@Composable
fun MagpieKeyValue(label: String, value: String, modifier: Modifier = Modifier, tone: MagpieTone = MagpieTone.Neutral) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
        Text(
            value,
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
            color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A hairline between rows of a card. */
@Composable
fun MagpieDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
}

/** A short message in a tinted box: what a reply couldn't read, a warning, a result. */
@Composable
fun MagpieNotice(message: String, tone: MagpieTone = MagpieTone.Warn, modifier: Modifier = Modifier, icon: ImageVector = Lucide.TriangleAlert) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        modifier.fillMaxWidth().background(tone.soft(), shape).padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = tone.color(), modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Text(message, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
    }
}

/** The reply's own notes (parts Magpie couldn't read), at most [max] shown, the rest counted. */
@Composable
fun MagpieNotes(notes: List<String>, modifier: Modifier = Modifier, max: Int = 3) {
    if (notes.isEmpty()) return
    val shown = notes.take(max).joinToString("\n")
    val more = notes.size - max
    MagpieNotice(if (more > 0) "$shown\n+$more" else shown, MagpieTone.Warn, modifier)
}

/** Quiet text where a list or chart has nothing to show. */
@Composable
fun MagpieEmpty(text: String = stringResource(Res.string.magpie_empty), modifier: Modifier = Modifier) {
    Text(text, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = modifier.padding(vertical = 8.dp))
}

/**
 * [values] as bars on a shared baseline, [color] each (or [barColors] per bar), the [selected] one bright and the rest
 * quieter while one is; a tap picks a bar ([onSelect] with its index) or, on the one picked, drops it. Draws nothing
 * for no values; all zero, quiet stubs.
 */
@Composable
fun MagpieBars(
    values: List<Double>,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
    color: Color = Theme[colors][accent],
    barColors: List<Color>? = null,
    selected: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
    description: String? = null,
) {
    if (values.isEmpty()) return
    val peak = values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    val stub = Theme[colors][stroke]
    val tapModifier = if (onSelect != null) {
        Modifier.pointerInput(values.size, selected) {
            detectTapGestures { offset ->
                val index = (offset.x / (size.width.toFloat() / values.size)).toInt().coerceIn(0, values.lastIndex)
                onSelect(if (index == selected) null else index)
            }
        }
    } else Modifier
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .then(tapModifier)
            .semantics { if (description != null) contentDescription = description },
    ) {
        val slot = size.width / values.size
        val gap = (slot * 0.25f).coerceIn(1f, 6f)
        val barWidth = (slot - gap).coerceAtLeast(1f)
        values.forEachIndexed { index, value ->
            val x = index * slot + gap / 2
            val fraction = (value / peak).toFloat().coerceIn(0f, 1f)
            val barHeight = if (value > 0) (size.height * fraction).coerceAtLeast(2f) else 2f
            val base = barColors?.getOrNull(index) ?: color
            val fill = when {
                value <= 0 -> stub
                selected != null && index != selected -> base.copy(alpha = 0.35f)
                else -> base
            }
            drawRoundRect(
                fill,
                topLeft = Offset(x, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(minOf(barWidth / 2, 3f)),
            )
        }
    }
}

/**
 * Stacked bars: for each bar, [stacks] its parts bottom up, part `i` in [partColors]`[i]`. A tap picks a bar as in
 * [MagpieBars].
 */
@Composable
fun MagpieStackedBars(
    stacks: List<List<Double>>,
    partColors: List<Color>,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
    selected: Int? = null,
    onSelect: ((Int?) -> Unit)? = null,
    description: String? = null,
) {
    if (stacks.isEmpty()) return
    val peak = stacks.maxOfOrNull { it.sum() }?.takeIf { it > 0 } ?: 1.0
    val stub = Theme[colors][stroke]
    val tapModifier = if (onSelect != null) {
        Modifier.pointerInput(stacks.size, selected) {
            detectTapGestures { offset ->
                val index = (offset.x / (size.width.toFloat() / stacks.size)).toInt().coerceIn(0, stacks.lastIndex)
                onSelect(if (index == selected) null else index)
            }
        }
    } else Modifier
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .then(tapModifier)
            .semantics { if (description != null) contentDescription = description },
    ) {
        val slot = size.width / stacks.size
        val gap = (slot * 0.25f).coerceIn(1f, 6f)
        val barWidth = (slot - gap).coerceAtLeast(1f)
        stacks.forEachIndexed { index, parts ->
            val x = index * slot + gap / 2
            val total = parts.sum()
            if (total <= 0) {
                drawRect(stub, topLeft = Offset(x, size.height - 2f), size = Size(barWidth, 2f))
                return@forEachIndexed
            }
            var top = size.height
            val dim = selected != null && index != selected
            parts.forEachIndexed { part, value ->
                if (value <= 0) return@forEachIndexed
                val h = (size.height * (value / peak).toFloat()).coerceAtLeast(1f)
                val c = partColors.getOrElse(part) { magpieSeriesColor(part) }
                drawRect(if (dim) c.copy(alpha = 0.35f) else c, topLeft = Offset(x, top - h), size = Size(barWidth, h))
                top -= h
            }
        }
    }
}

/** A thin line through [values], scaled to their range, for a trend beside a number. */
@Composable
fun MagpieSparkline(values: List<Double>, modifier: Modifier = Modifier, color: Color = Theme[colors][accent], height: Dp = 28.dp) {
    if (values.size < 2) {
        Spacer(modifier.height(height))
        return
    }
    val low = values.min()
    val span = (values.max() - low).takeIf { it > 0 } ?: 1.0
    Canvas(modifier.fillMaxWidth().height(height)) {
        val step = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { index, value ->
            val x = index * step
            val y = size.height - ((value - low) / span).toFloat() * (size.height - 2f) - 1f
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A legend entry: a swatch in [color], the [label] and an optional [value]. */
@Composable
fun MagpieLegend(color: Color, label: String, modifier: Modifier = Modifier, value: String? = null) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) Text(value, style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1)
    }
}

/** Shares of a whole as one rounded bar split in [partColors], for "where it went" at a glance. */
@Composable
fun MagpieShareBar(parts: List<Double>, partColors: List<Color>, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val total = parts.sum()
    val track = Theme[colors][well]
    Canvas(modifier.fillMaxWidth().height(height)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        if (total <= 0) return@Canvas
        var x = 0f
        parts.forEachIndexed { index, part ->
            if (part <= 0) return@forEachIndexed
            val w = size.width * (part / total).toFloat()
            drawRect(partColors.getOrElse(index) { magpieSeriesColor(index) }, topLeft = Offset(x, 0f), size = Size(w, size.height))
            x += w
        }
    }
}

/** A row of choices (a period, a filter) as small chips; the [selected] one filled. */
@Composable
fun <T> MagpieChoices(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        options.forEach { option ->
            val on = option == selected
            val shape = RoundedCornerShape(50)
            Text(
                label(option),
                style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                color = if (on) Theme[colors][text] else Theme[colors][textSecondary],
                maxLines = 1,
                modifier = Modifier
                    .background(if (on) Theme[colors][accentSoft] else Color.Transparent, shape)
                    .border(1.dp, if (on) Color.Transparent else Theme[colors][stroke], shape)
                    .clickable { onSelect(option) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

/** "Updated 2 min ago" for a reply's [fetchedAt], quiet, for a tab's foot or a card's corner. */
@Composable
fun MagpieUpdated(fetchedAt: String?, modifier: Modifier = Modifier) {
    if (fetchedAt == null) return
    Text(
        stringResource(Res.string.magpie_updated, magpieAgo(fetchedAt)),
        style = Theme[typography][caption],
        color = Theme[colors][textTertiary],
        modifier = modifier,
    )
}

/** A tab not built yet: its name, icon and hint, quietly. */
@Composable
internal fun MagpieComingSoon(tab: MagpieTab) {
    EmptyState(tab.icon, stringResource(tab.label), stringResource(tab.hint) + "\n" + stringResource(Res.string.magpie_coming))
}
