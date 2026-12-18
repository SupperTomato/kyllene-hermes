package dev.hermeskotlin.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.dangerSoft
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.successSoft
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.warningSoft
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * True inside the Luna settings pages (and the pages of their own they open): the shared rows take the one look per
 * kind of row there (switches without an icon, captions of at most two lines with More, tags by the title), and keep
 * the look they always had on every other screen that uses them.
 */
internal val LocalLunaSettingsLook = staticCompositionLocalOf { false }

/** The tags each row title carries, in the app's language (from [LunaSettingsTags]). */
internal val LocalLunaSettingsTags = staticCompositionLocalOf<Map<String, Set<LunaSettingsTag>>> { emptyMap() }

/** The row a search result asked for, which scrolls into view and lights up for a moment. */
internal val LocalLunaSettingsTarget = compositionLocalOf<LunaSettingsTarget?> { null }

/** The colour of [tone]: the accent, or the theme's category tint token. */
@Composable
internal fun lunaToneColor(tone: LunaTone): Color = Theme[colors][
    when (tone) {
        LunaTone.Accent -> dev.hermeskotlin.designsystem.accent
        LunaTone.Amber -> dev.hermeskotlin.designsystem.tintAmber
        LunaTone.Lilac -> dev.hermeskotlin.designsystem.tintLilac
        LunaTone.Periwinkle -> dev.hermeskotlin.designsystem.tintPeriwinkle
        LunaTone.Mint -> dev.hermeskotlin.designsystem.tintMint
        LunaTone.Rose -> dev.hermeskotlin.designsystem.tintRose
        LunaTone.Sky -> dev.hermeskotlin.designsystem.tintSky
        LunaTone.Silver -> dev.hermeskotlin.designsystem.tintSilver
    },
]

/** A round tinted icon, as the link rows have it: the design system's [TintedIcon] in [tone]. */
@Composable
internal fun LunaRoundIcon(icon: ImageVector, tone: LunaTone = LunaTone.Accent, size: androidx.compose.ui.unit.Dp = 38.dp) {
    TintedIcon(icon, lunaToneColor(tone), size = if (size < 38.dp) TintedIconSize.Medium else TintedIconSize.Row)
}

/**
 * A row that opens a page: a round icon, a title, a one-line [subtitle] and a chevron. The root's categories and
 * the category pages' sub-pages are these.
 */
@Composable
internal fun LunaLinkRow(title: String, subtitle: String?, icon: ImageVector, tone: LunaTone, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LunaRoundIcon(icon, tone)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
    }
}

/** A row that shows its current [value] and a chevron, and opens a picker: no icon, as a setting's rows have none. */
@Composable
internal fun LunaValueRow(title: String, detail: String?, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(modifier)
            .heightIn(min = 56.dp)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            LunaRowTitle(title, Theme[colors][text])
            if (detail != null) LunaCaption(detail)
        }
        Text(
            value,
            style = Theme[typography][body],
            color = Theme[colors][textSecondary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
    }
}

/** The link row of [page], opening it with [onOpen]. */
@Composable
internal fun LunaPageLink(page: LunaSettingsPage, subtitle: String?, onOpen: (LunaSettingsPage) -> Unit, title: String = stringResource(page.titleRes)) {
    LunaLinkRow(title, subtitle, page.icon, page.tone, onClick = { onOpen(page) })
}

/**
 * A group of rows: a small label over one card. Dividers a row group starts or ends with, or two in a row, aren't
 * drawn, so a feature's rows look the same alone in a card as after others. A group with nothing showing takes no
 * room at all, label included.
 */
@Composable
internal fun LunaGroup(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Layout(
        content = {
            if (title != null) LunaGroupLabel(title)
            Surface(Modifier.fillMaxWidth()) { LunaGroupColumn(content) }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val card = measurables.last().measure(loose)
        if (card.height == 0) return@Layout layout(constraints.minWidth, 0) {}
        val label = if (measurables.size > 1) measurables.first().measure(loose) else null
        val gap = if (label != null) 8.dp.roundToPx() else 0
        val height = (label?.height ?: 0) + gap + card.height
        layout(constraints.maxWidth.takeIf { it != Constraints.Infinity } ?: card.width, height) {
            label?.place(0, 0)
            card.place(0, (label?.height ?: 0) + gap)
        }
    }
}

/**
 * A group's label: sentence case as written (never capitals), level with the page title, 12dp in from the card's
 * edge.
 */
@Composable
internal fun LunaGroupLabel(title: String) {
    Text(
        title,
        style = Theme[typography][label],
        color = Theme[colors][textTertiary],
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 12.dp).semantics { heading() },
    )
}

/** What marks a [Divider] to the group's column. */
internal object LunaDividerId

/**
 * The column inside a group's card: the rows one under another, leaving out dividers that would show at its top or
 * bottom, or next to another divider. Gives its rows a [ColumnScope], as the row groups written for a Column ask.
 */
@Composable
internal fun LunaGroupColumn(content: @Composable ColumnScope.() -> Unit) {
    Layout(content = { LunaGroupScope.content() }, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val width = constraints.maxWidth.takeIf { it != Constraints.Infinity } ?: constraints.minWidth
        val child = Constraints(minWidth = 0, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
        val placed = mutableListOf<Pair<androidx.compose.ui.layout.Placeable, Alignment.Horizontal?>>()
        var pending: androidx.compose.ui.layout.Placeable? = null
        var content = false
        for (measurable in measurables) {
            val placeable = measurable.measure(child)
            val align = (measurable.parentData as? LunaAlign)?.alignment
            when {
                measurable.layoutId == LunaDividerId -> if (content) pending = placeable
                placeable.height > 0 -> {
                    pending?.let { placed += it to null }
                    pending = null
                    placed += placeable to align
                    content = true
                }
                // Nothing to see (a highlight's marker): kept, so it still lays out, but takes no room.
                else -> placed += placeable to align
            }
        }
        val height = placed.sumOf { it.first.height }
        layout(width, height) {
            var y = 0
            for ((placeable, align) in placed) {
                val x = align?.align(placeable.width, width, layoutDirection) ?: 0
                placeable.place(x, y)
                y += placeable.height
            }
        }
    }
}

private class LunaAlign(val alignment: Alignment.Horizontal) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@LunaAlign
}

/** [ColumnScope] for [LunaGroupColumn]: align works as in a Column; weight has no room to share in a scrolling page. */
private object LunaGroupScope : ColumnScope {
    override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = this
    override fun Modifier.align(alignment: Alignment.Horizontal): Modifier = this.then(LunaAlign(alignment))
    override fun Modifier.alignBy(alignmentLine: VerticalAlignmentLine): Modifier = this
    override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier = this
}

/**
 * A page's groups one under another, [spacing] apart; a group with nothing showing (all its rows are another
 * platform's) leaves no gap.
 */
@Composable
internal fun LunaStack(modifier: Modifier = Modifier, spacing: androidx.compose.ui.unit.Dp = 22.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(loose) }
        val gap = spacing.roundToPx()
        val shown = placeables.filter { it.height > 0 }
        val height = shown.sumOf { it.height } + gap * (shown.size - 1).coerceAtLeast(0)
        val width = constraints.maxWidth.takeIf { it != Constraints.Infinity } ?: (placeables.maxOfOrNull { it.width } ?: 0)
        layout(width, height) {
            var y = 0
            for (placeable in placeables) {
                placeable.place(0, y)
                if (placeable.height > 0) y += placeable.height + gap
            }
        }
    }
}

/**
 * A row's caption: at most two lines, and a More link that opens the rest in place when there's more. The whole text
 * stays in what a screen reader reads.
 */
@Composable
internal fun LunaCaption(text: String, color: Color = Theme[colors][textTertiary], modifier: Modifier = Modifier) {
    var open by remember(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    Column(modifier) {
        Text(
            text,
            style = Theme[typography][bodySmall],
            color = color,
            maxLines = if (open) Int.MAX_VALUE else LUNA_CAPTION_LINES,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) cut = it.hasVisualOverflow },
        )
        if (cut || open) {
            Text(
                stringResource(if (open) Res.string.luna_settings_less else Res.string.luna_settings_more),
                style = Theme[typography][label],
                color = Theme[colors][accentText],
                modifier = Modifier
                    .handCursor()
                    .clickable(role = Role.Button) { open = !open }
                    .padding(top = 2.dp, bottom = 2.dp, end = 12.dp),
            )
        }
    }
}

/** How many lines a caption shows before its More. */
internal const val LUNA_CAPTION_LINES = 2

/** A row title with its tags after it ([LocalLunaSettingsTags]); the plain title anywhere else. */
@Composable
internal fun LunaRowTitle(title: String, color: Color, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val tags = if (LocalLunaSettingsLook.current) LocalLunaSettingsTags.current[title].orEmpty() else emptySet()
    if (tags.isEmpty()) {
        Text(title, style = Theme[typography][body], color = color, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        return
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Theme[typography][body], color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        for (tag in LunaSettingsTag.entries.filter { it in tags }) LunaTagChip(tag)
    }
}

/** One small tag: Gateway, Paid or Android. */
@Composable
internal fun LunaTagChip(tag: LunaSettingsTag) {
    val words = stringResource(
        when (tag) {
            LunaSettingsTag.Gateway -> Res.string.luna_settings_tag_gateway
            LunaSettingsTag.Paid -> Res.string.luna_settings_tag_paid
            LunaSettingsTag.Android -> Res.string.luna_settings_tag_android
        },
    )
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Text(
        words,
        style = Theme[typography][caption],
        color = Theme[colors][accentText],
        maxLines = 1,
        modifier = Modifier.background(Theme[colors][accentSoft], shape).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * On the row titled [title] when a search result asked for it: scrolls it into view and lights it up for a moment.
 * Nothing on any other row.
 */
@Composable
internal fun Modifier.lunaSettingTarget(title: String?): Modifier {
    val target = LocalLunaSettingsTarget.current
    if (target == null || title == null || target.title != title) return this
    val requester = remember { BringIntoViewRequester() }
    val glow = remember(target.id) { Animatable(0f) }
    LaunchedEffect(target.id) {
        // Once laid out on the page it was opened on.
        withFrameNanos {}
        runCatching { requester.bringIntoView() }
        glow.animateTo(1f, tween(220))
        delay(LUNA_HIGHLIGHT_MS)
        glow.animateTo(0f, tween(600))
    }
    val color = Theme[colors][accentSoft]
    return this
        .bringIntoViewRequester(requester)
        .drawBehind { drawRect(color.copy(alpha = color.alpha * glow.value)) }
}

/**
 * The same for a row drawn its own way, which only says its title to the search ([settingShown]): a mark with no
 * size just above it scrolls there and lights a band the height of a row.
 */
@Composable
internal fun LunaSettingTargetMark(title: String?) {
    val target = LocalLunaSettingsTarget.current ?: return
    if (title == null || target.title != title) return
    val requester = remember { BringIntoViewRequester() }
    val glow = remember(target.id) { Animatable(0f) }
    val band = with(LocalDensity.current) { LUNA_BAND_HEIGHT.toPx() }
    val width = remember { IntArray(1) }
    LaunchedEffect(target.id) {
        withFrameNanos {}
        runCatching { requester.bringIntoView(Rect(0f, 0f, 1f, band)) }
        glow.animateTo(1f, tween(220))
        delay(LUNA_HIGHLIGHT_MS)
        glow.animateTo(0f, tween(600))
    }
    val color = Theme[colors][accentSoft]
    Box(
        Modifier
            .layout { measurable, constraints ->
                width[0] = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
                val placeable = measurable.measure(Constraints.fixed(0, 0))
                layout(0, 0) { placeable.place(0, 0) }
            }
            .bringIntoViewRequester(requester)
            .drawBehind { drawRect(color.copy(alpha = color.alpha * glow.value), size = Size(width[0].toFloat(), band)) },
    )
}

/** How long a found row stays lit before it fades. */
private const val LUNA_HIGHLIGHT_MS = 1100L

/** The lit band of a row drawn its own way. */
private val LUNA_BAND_HEIGHT = 60.dp

/** Marks the shared [Divider] for [LunaGroupColumn]. */
internal fun Modifier.lunaDivider(): Modifier = layoutId(LunaDividerId)
