package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PageFoot
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

// The Magpie tabs' shared parts. A tab builds from these so the eighteen look like one page; what only one tab
// needs lives in its own file. They follow Luna's patterns: glass cards at the card radius, Sora numbers, round
// tinted icons, sentence-case labels, and charts in the Luna palette.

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

/** [color] for words: the accent's text colour, which reads on glass where the gold fill doesn't. */
@Composable
fun MagpieTone.textColor(): Color = when (this) {
    MagpieTone.Neutral -> Theme[colors][text]
    MagpieTone.Accent -> Theme[colors][accentText]
    else -> color()
}

@Composable
fun MagpieTone.soft(): Color = when (this) {
    MagpieTone.Neutral -> Theme[colors][surface2]
    MagpieTone.Accent -> Theme[colors][accentSoft]
    MagpieTone.Good -> Theme[colors][successSoft]
    MagpieTone.Warn -> Theme[colors][warningSoft]
    MagpieTone.Bad -> Theme[colors][dangerSoft]
}

/** The category tint a tone's icon circle takes: mint for fine, amber for a warning, rose for a problem. */
@Composable
fun MagpieTone.tint(): Color = when (this) {
    MagpieTone.Neutral -> Theme[colors][tintPeriwinkle]
    MagpieTone.Accent -> Theme[colors][accent]
    MagpieTone.Good -> Theme[colors][tintMint]
    MagpieTone.Warn -> Theme[colors][tintAmber]
    MagpieTone.Bad -> Theme[colors][tintRose]
}

/** A tone for a share used up: fine below [warn], a warning from it, a problem from [bad]. */
fun magpieUsedTone(fraction: Double?, warn: Double = 0.75, bad: Double = 0.9): MagpieTone = when {
    fraction == null -> MagpieTone.Neutral
    fraction >= bad -> MagpieTone.Bad
    fraction >= warn -> MagpieTone.Warn
    else -> MagpieTone.Good
}

/**
 * The chart palette, in Luna's order: gold (the accent), periwinkle, mint, rose, lilac, amber and sky, then silver.
 * At dawn the pastel tints are deepened a quarter toward the ink so lines and thin bars read on white glass.
 */
@Composable
fun magpieSeries(): List<Color> {
    val night = Theme[colors][dev.hermeskotlin.designsystem.background].magpieIsDark()
    val ink = Theme[colors][text]
    val tints = listOf(
        Theme[colors][tintPeriwinkle], Theme[colors][tintMint], Theme[colors][tintRose], Theme[colors][tintLilac],
        Theme[colors][tintAmber], Theme[colors][tintSky], Theme[colors][tintSilver],
    )
    return listOf(Theme[colors][accent]) + if (night) tints else tints.map { lerp(it, ink, 0.25f) }
}

/** The [index]th colour of a chart's series (models, providers, accounts), the same in every tab. */
@Composable
fun magpieSeriesColor(index: Int): Color = magpieSeries().let { it[((index % it.size) + it.size) % it.size] }

internal fun Color.magpieIsDark(): Boolean = (0.2126f * red + 0.7152f * green + 0.0722f * blue) < 0.5f

/**
 * A tab's scrolling body: cards 12dp in from the edges as Luna's pages have them, the bottom clear of the phone's
 * navigation, as wide as a desktop window allows but never wider than reads well.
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
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = PageFoot)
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
                if (load.error != null) MagpieNotice(load.error, MagpieTone.Bad, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp))
                content(value)
            }
        }
    }
}

/** Glass stand-ins in the shape of a tab's first cards while it's read: two rows of stat tiles, then cards. */
@Composable
fun MagpieSkeleton(cards: Int = 3) {
    val tile = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) { Skeleton(Modifier.weight(1f).height(96.dp), shape = tile) }
            }
        }
        repeat(cards) { Skeleton(Modifier.fillMaxWidth().height(148.dp), shape = tile) }
    }
}

/**
 * A glass card: an optional header (a small tinted [icon], the [title] in Sora and its [subtitle], then [trailing]
 * actions), then [content]. Its content starts [padding] in from the card's edge.
 */
@Composable
fun MagpieCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    padding: Dp = 14.dp,
    icon: ImageVector? = null,
    tint: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        modifier
            .fillMaxWidth()
            .glass(shape)
            .padding(horizontal = padding, vertical = if (padding > 0.dp) padding + 2.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null || trailing != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = if (padding > 0.dp) 0.dp else 14.dp).padding(top = if (padding > 0.dp) 0.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (icon != null) TintedIcon(icon, tint ?: Theme[colors][accent], size = TintedIconSize.Small, shape = TintedIconSquare)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (title != null) MagpieCardTitle(title)
                    if (subtitle != null) Text(subtitle, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                }
                trailing?.invoke(this)
            }
        }
        content()
    }
}

/** A card's title: Sora, a step below a page heading. */
@Composable
fun MagpieCardTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        style = Theme[typography][dev.hermeskotlin.designsystem.heading].copy(fontSize = 16.sp, lineHeight = 21.sp),
        color = Theme[colors][text],
        modifier = modifier.semantics { heading() },
    )
}

/** A small label over a group of cards: sentence case, as written, level with the page's title. */
@Composable
fun MagpieSectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp).heightIn(min = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = Theme[typography][label],
            color = Theme[colors][textTertiary],
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke(this)
    }
}

/** A small label inside a card, over a few rows or a chart: sentence case, quiet. */
@Composable
fun MagpieLabel(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Text(
        text,
        style = Theme[typography][label].copy(fontSize = 12.5.sp),
        color = Theme[colors][textTertiary],
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * One headline number: its [value], what it is ([caption]), an optional [detail] line, coloured by [tone]; with a
 * [trend], a small sparkline under it in [trendColor] (the tone's or the gold).
 */
data class MagpieStat(
    val value: String,
    val caption: String,
    val detail: String? = null,
    val tone: MagpieTone = MagpieTone.Neutral,
    val trend: List<Double>? = null,
    val trendColor: Color? = null,
)

/**
 * Headline numbers as glass tiles, as many to a row as fit at [minTileWidth] (two at least, four at most), the last
 * row as wide as the others.
 */
@Composable
fun MagpieStatGrid(stats: List<MagpieStat>, modifier: Modifier = Modifier, minTileWidth: Dp = 150.dp) {
    if (stats.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val perRow = (maxWidth / minTileWidth).toInt().coerceIn(2, 4).coerceAtMost(stats.size.coerceAtLeast(2))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            stats.chunked(perRow).forEach { row ->
                // Tiles in a row end level, however their captions wrap.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { MagpieStatTile(it, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** One stat as a glass tile: the caption, the number large in Sora, its detail, and its trend. */
@Composable
fun MagpieStatTile(stat: MagpieStat, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        modifier
            .glass(shape)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            stat.caption,
            style = Theme[typography][label].copy(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
            color = Theme[colors][textTertiary],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            stat.value,
            style = Theme[typography][title].copy(
                color = stat.tone.textColor(),
                fontSize = 26.sp,
                lineHeight = 31.sp,
            ),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = 26.sp),
        )
        if (stat.detail != null) {
            Text(
                stat.detail,
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val trend = stat.trend
        if (trend != null && trend.size >= 2) {
            Spacer(Modifier.weight(1f))
            MagpieSparkline(
                trend,
                Modifier.padding(top = 6.dp),
                color = stat.trendColor ?: if (stat.tone == MagpieTone.Neutral) Theme[colors][accent] else stat.tone.color(),
                height = 26.dp,
                fill = true,
            )
        }
    }
}

/** A small rounded tag: a status, a kind, a count, tinted by [tone]. */
@Composable
fun MagpiePill(text: String, tone: MagpieTone = MagpieTone.Neutral, modifier: Modifier = Modifier) {
    Text(
        text,
        style = Theme[typography][label].copy(fontSize = 12.sp, lineHeight = 14.sp),
        color = if (tone == MagpieTone.Neutral) Theme[colors][textSecondary] else tone.textColor(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(tone.soft(), CircleShape)
            .heightIn(min = 22.dp)
            .padding(horizontal = 9.dp, vertical = 4.dp),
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
    val track = Theme[colors][surface3]
    val fill = tone.color()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        if (filled > 0f) drawRoundRect(fill, size = Size((size.width * filled).coerceAtLeast(size.height), size.height), cornerRadius = radius)
    }
}

/**
 * A row of a list: an optional [icon] in a round circle of [tone]'s tint, the [title] and its [detail] under it, a
 * [value] (and [valueDetail]) on the right, then [trailing]; with [onClick], a chevron and the whole row tappable.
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
            .heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) TintedIcon(icon, tone.tint(), size = TintedIconSize.Small)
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
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                        color = tone.textColor(),
                        maxLines = 1,
                    )
                }
                if (valueDetail != null) Text(valueDetail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
        }
        trailing?.invoke()
        if (onClick != null) UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
    }
}

/** A label and its value on one line, for details. */
@Composable
fun MagpieKeyValue(label: String, value: String, modifier: Modifier = Modifier, tone: MagpieTone = MagpieTone.Neutral) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
        Text(
            value,
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
            color = tone.textColor(),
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
        modifier.fillMaxWidth().background(tone.soft(), shape).padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = tone.color(), modifier = Modifier.size(17.dp).padding(top = 2.dp))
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

/** Quiet text where a list or chart has nothing to show, beside a faint moon-sky icon. */
@Composable
fun MagpieEmpty(text: String = stringResource(Res.string.magpie_empty), modifier: Modifier = Modifier) {
    Row(
        modifier.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Inbox, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        Text(text, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    }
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
    val stub = Theme[colors][surface3]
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
        val gap = (slot * 0.28f).coerceIn(1f, 6.dp.toPx())
        val barWidth = (slot - gap).coerceAtLeast(1f)
        val round = minOf(barWidth / 2, 4.dp.toPx())
        values.forEachIndexed { index, value ->
            val x = index * slot + gap / 2
            val fraction = (value / peak).toFloat().coerceIn(0f, 1f)
            val barHeight = if (value > 0) (size.height * fraction).coerceAtLeast(3f) else 3f
            val base = barColors?.getOrNull(index) ?: color
            val fill = when {
                value <= 0 -> stub
                selected != null && index != selected -> base.copy(alpha = 0.32f)
                else -> base
            }
            drawRoundRect(
                fill,
                topLeft = Offset(x, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(round),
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
    val stub = Theme[colors][surface3]
    val series = magpieSeries()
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
        val gap = (slot * 0.28f).coerceIn(1f, 6.dp.toPx())
        val barWidth = (slot - gap).coerceAtLeast(1f)
        val round = minOf(barWidth / 2, 4.dp.toPx())
        stacks.forEachIndexed { index, parts ->
            val x = index * slot + gap / 2
            val total = parts.sum()
            if (total <= 0) {
                drawRoundRect(stub, topLeft = Offset(x, size.height - 3f), size = Size(barWidth, 3f), cornerRadius = CornerRadius(1.5f))
                return@forEachIndexed
            }
            val dim = selected != null && index != selected
            val barHeight = (size.height * (total / peak).toFloat()).coerceAtLeast(3f)
            // The whole stack is clipped to one bar with rounded top corners, its parts drawn inside it.
            val clip = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = x, top = size.height - barHeight, right = x + barWidth, bottom = size.height,
                        topLeftCornerRadius = CornerRadius(round), topRightCornerRadius = CornerRadius(round),
                        bottomLeftCornerRadius = CornerRadius(round / 2), bottomRightCornerRadius = CornerRadius(round / 2),
                    ),
                )
            }
            clipPath(clip) {
                var top = size.height
                parts.forEachIndexed { part, value ->
                    if (value <= 0) return@forEachIndexed
                    val h = (barHeight * (value / total).toFloat()).coerceAtLeast(1f)
                    val c = partColors.getOrElse(part) { series[part % series.size] }
                    drawRect(if (dim) c.copy(alpha = 0.32f) else c, topLeft = Offset(x, top - h), size = Size(barWidth, h))
                    top -= h
                }
            }
        }
    }
}

/**
 * A line through [values], scaled to their range, for a trend beside a number; with [fill], a soft wash of its colour
 * under it.
 */
@Composable
fun MagpieSparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    color: Color = Theme[colors][accent],
    height: Dp = 28.dp,
    fill: Boolean = false,
) {
    if (values.size < 2) {
        Spacer(modifier.height(height))
        return
    }
    val low = values.min()
    val span = (values.max() - low).takeIf { it > 0 } ?: 1.0
    Canvas(modifier.fillMaxWidth().height(height)) {
        val stroke = 1.75.dp.toPx()
        val step = size.width / (values.size - 1)
        val path = Path()
        var lastX = 0f
        var lastY = 0f
        values.forEachIndexed { index, value ->
            val x = index * step
            val y = size.height - ((value - low) / span).toFloat() * (size.height - stroke * 2) - stroke
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            lastX = x
            lastY = y
        }
        if (fill) {
            val area = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.26f), color.copy(alpha = 0f))))
        }
        drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (fill) drawCircle(color, radius = stroke * 1.4f, center = Offset(lastX, lastY))
    }
}

/** A legend entry: a round swatch in [color], the [label] and an optional [value]. */
@Composable
fun MagpieLegend(color: Color, label: String, modifier: Modifier = Modifier, value: String? = null) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) Text(value, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
    }
}

/** Shares of a whole as one rounded bar split in [partColors], for "where it went" at a glance. */
@Composable
fun MagpieShareBar(parts: List<Double>, partColors: List<Color>, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val total = parts.sum()
    val track = Theme[colors][surface3]
    val series = magpieSeries()
    Canvas(modifier.fillMaxWidth().height(height).clip(CircleShape)) {
        drawRect(track)
        if (total <= 0) return@Canvas
        val gap = 1.5.dp.toPx()
        var x = 0f
        parts.forEachIndexed { index, part ->
            if (part <= 0) return@forEachIndexed
            val w = size.width * (part / total).toFloat()
            drawRect(partColors.getOrElse(index) { series[index % series.size] }, topLeft = Offset(x, 0f), size = Size((w - gap).coerceAtLeast(1f), size.height))
            x += w
        }
    }
}

/** A row of choices (a period, a filter) as Luna's filter chips, the [selected] one gold; it wraps when it can't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MagpieChoices(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            Chip(text = label(option), selected = option == selected, onClick = { onSelect(option) })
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
