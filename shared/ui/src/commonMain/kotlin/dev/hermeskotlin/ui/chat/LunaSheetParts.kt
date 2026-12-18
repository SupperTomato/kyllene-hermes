package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as lunaInk
import dev.hermeskotlin.designsystem.heading as lunaHeading
import dev.hermeskotlin.designsystem.caption as lunaCaption
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/*
 * The parts the chat's sheets, panels and viewers are built from in Luna's look (the design's sheet pattern, its Menu
 * phone, and Settings' grouped rows): a Sora heading, glass group cards with sentence-case labels, rows with a tinted
 * icon and a divider inset to the text, big Sora figures, and designed empty, loading and error states.
 *
 * Edges inside a phone sheet (which floats 8dp in from the screen): cards and chip rows at 12, a card's content 14
 * further in, and the heading and labels on that same line (26).
 *
 * The heading's [badge] goes under the title, in the subtitle's place, so a long title keeps its one line.
 */

/**
 * True where a chat sheet should draw in place instead of as a modal (snapshot tests: an offscreen scene doesn't slide
 * a modal sheet in). Never set in the app.
 */
internal val LocalLunaSheetInline = staticCompositionLocalOf { false }

/**
 * The chat's sheets open through here: the design system's [BottomSheet], as before. Where [LocalLunaSheetInline] says
 * so, the same glass frame (8dp in from the edges, the sheet radius, the grabber) is drawn in place at the bottom over a
 * scrim, so a snapshot shows the sheet's insides.
 */
@Composable
internal fun LunaChatSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onEscape: (() -> Unit)? = null,
    anchor: androidx.compose.ui.geometry.Rect? = null,
    fromBottom: Boolean = false,
    popoverWidth: Dp? = null,
    popoverPage: Any? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalLunaSheetInline.current) {
        if (visible) LunaInlineSheet(content)
        return
    }
    if (popoverWidth != null) {
        BottomSheet(visible, onDismiss, onEscape, anchor, fromBottom, popoverWidth, popoverPage, content)
    } else {
        BottomSheet(visible, onDismiss, onEscape, anchor, fromBottom, popoverPage = popoverPage, content = content)
    }
}

@Composable
private fun LunaInlineSheet(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Theme[colors][scrim]), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                .fillMaxWidth()
                .heightIn(max = 820.dp)
                .glass(RoundedCornerShape(Theme[radii][radiusSheet]), Theme[colors][surfaceElevated], floating = true)
                .padding(bottom = 12.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(40.dp, 4.dp).background(Theme[colors][strokeStrong], CircleShape))
            }
            content()
        }
    }
}

/** Where a sheet's cards and chip rows start, inside the sheet. */
internal val LunaSheetCardEdge = 12.dp

/** Where a row's content starts inside its card. */
internal val LunaSheetRowEdge = 14.dp

/**
 * Where a sheet's heading, labels and loose text start, inside the sheet: in line with the icons of the rows in its
 * cards, so the sheet reads down one edge.
 */
internal val LunaSheetEdge = 26.dp

/**
 * A sheet's heading: the title in Sora's heading style, a quiet line under it, and [trailing] actions at its end
 * (a count, a tag, a button). [leading] goes before the title (a tinted icon or the moon).
 */
@Composable
internal fun LunaSheetTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = LunaSheetEdge, end = LunaSheetCardEdge, top = 2.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                style = Theme[typography][lunaHeading],
                color = Theme[colors][lunaInk],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle != null) {
                Text(subtitle, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            badge?.invoke()
        }
        trailing?.invoke(this)
    }
}

/** A group's label over its card: sentence case, quiet, 12dp in from the card's edge. */
@Composable
internal fun LunaSheetLabel(
    words: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    /** Where the label starts: on the sheet's text line ([LunaSheetEdge]), over a card or a row of chips alike. */
    start: Dp = LunaSheetEdge,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = start, end = LunaSheetCardEdge + 8.dp, top = 6.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            words,
            style = Theme[typography][label],
            color = Theme[colors][textTertiary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = trailing != null).semantics {
                heading()
                contentDescription = if (count != null) "$words, $count" else words
            },
        )
        if (count != null) {
            Text(
                "$count",
                style = Theme[typography][label],
                color = Theme[colors][accentText],
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        trailing?.invoke(this)
    }
}

/** One glass card of rows, the sheet's width less its edges. */
@Composable
internal fun LunaSheetCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    gold: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = LunaSheetCardEdge)
            .glass(shape)
            .then(if (gold) Modifier.background(Theme[colors][accentSoft]) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** A label and its card, as Settings groups its rows. */
@Composable
internal fun LunaSheetGroup(
    words: String?,
    modifier: Modifier = Modifier,
    count: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (words != null) LunaSheetLabel(words, count = count)
        LunaSheetCard(content = content)
    }
}

/**
 * A row in a card: a [TintedIcon] in [tint] (or [leading]), a title and a [subtitle], then [trailing]. [selected]
 * marks it in gold (the current model, the chosen chat). [danger] colours the title for a risky action.
 */
@Composable
internal fun LunaSheetRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tint: Color = Theme[colors][tintSilver],
    letter: String? = null,
    selected: Boolean = false,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 1,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val titleColor = when {
        danger -> Theme[colors][dev.hermeskotlin.designsystem.danger]
        selected -> Theme[colors][accentText]
        else -> Theme[colors][lunaInk]
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (selected) Modifier.background(Theme[colors][accentSoft]) else Modifier)
            .then(if (onClick != null) Modifier.handCursor().clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = LunaSheetRowEdge, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leading != null -> leading()
            icon != null || letter != null -> TintedIcon(icon, if (danger) Theme[colors][dev.hermeskotlin.designsystem.danger] else tint, letter = letter)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = Theme[typography][body].copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = titleColor,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = subtitleMaxLines, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
    }
}

/** The hairline between two rows of a card, starting where the rows' text does ([start] from the card's edge). */
@Composable
internal fun LunaSheetDivider(start: Dp = LunaSheetRowEdge + 38.dp + 12.dp) {
    Box(Modifier.fillMaxWidth().padding(start = start).height(1.dp).background(Theme[colors][stroke]))
}

/**
 * A figure in big Sora type with its [words] under it (the usage sheet's tokens and cost). [spoken] is what a screen
 * reader says for both.
 */
@Composable
internal fun LunaBigNumber(value: String, words: String, modifier: Modifier = Modifier, spoken: String? = null, gold: Boolean = false, small: Boolean = false) {
    Column(
        modifier.semantics(mergeDescendants = true) { if (spoken != null) contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            value,
            style = Theme[typography][if (small) lunaHeading else title].let { if (small) it.copy(fontSize = 22.sp, lineHeight = 26.sp) else it.copy(fontSize = 30.sp, lineHeight = 34.sp) },
            color = Theme[colors][if (gold) accentText else lunaInk],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(words, style = Theme[typography][lunaCaption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Nothing to show yet, or a load that failed: a tinted icon, a short title, a line of what to know, and an optional
 * [action] (Try again). Sized for a sheet, not a page.
 */
@Composable
internal fun LunaSheetEmpty(
    icon: ImageVector,
    title: String,
    body: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = Theme[colors][tintPeriwinkle],
    error: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TintedIcon(icon, if (error) Theme[colors][dev.hermeskotlin.designsystem.danger] else tint, size = TintedIconSize.Tile)
        Text(
            title,
            style = Theme[typography][lunaHeading].copy(fontSize = 16.sp, lineHeight = 21.sp),
            color = Theme[colors][lunaInk],
            modifier = Modifier.semantics { heading() },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (body != null) {
            Text(body, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (action != null) Box(Modifier.padding(top = 4.dp)) { action() }
    }
}

/** Rows on their way: [rows] stand-ins in a glass card, each a round mark and two lines, with a slow shimmer. */
@Composable
internal fun LunaSheetSkeleton(rows: Int = 4, modifier: Modifier = Modifier) {
    val loading = stringResource(Res.string.app_loading)
    LunaSheetCard(modifier.semantics(mergeDescendants = true) { contentDescription = loading }) {
        repeat(rows) { i ->
            if (i > 0) LunaSheetDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = LunaSheetRowEdge, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Skeleton(Modifier.size(38.dp), CircleShape)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(Modifier.fillMaxWidth(LUNA_SKELETON_WIDTHS[i % LUNA_SKELETON_WIDTHS.size]).height(12.dp), CircleShape)
                    Skeleton(Modifier.fillMaxWidth(LUNA_SKELETON_WIDTHS[(i + 2) % LUNA_SKELETON_WIDTHS.size] * 0.7f).height(10.dp), CircleShape)
                }
            }
        }
    }
}

private val LUNA_SKELETON_WIDTHS = listOf(0.62f, 0.48f, 0.8f, 0.56f, 0.4f, 0.72f)

/** A small round count or status pill in a tint: [gold] for what is live or needs the user. */
@Composable
internal fun LunaStatusPill(words: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier.heightIn(min = 24.dp).background(color.copy(alpha = color.alpha * 0.16f), CircleShape).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) com.composeunstyled.UnstyledIcon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
        else Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(words, style = Theme[typography][label].copy(fontSize = 12.sp, lineHeight = 14.sp), color = color, maxLines = 1)
    }
}

/** The seven category tints, in the chart order after gold, for things that only need telling apart (providers). */
@Composable
internal fun lunaTints(): List<Color> = listOf(
    Theme[colors][tintPeriwinkle], Theme[colors][tintMint], Theme[colors][tintRose], Theme[colors][tintLilac],
    Theme[colors][tintAmber], Theme[colors][tintSky], Theme[colors][tintSilver],
)

/** One tint per [key], the same every time (a provider keeps its colour across sheets and runs). */
@Composable
internal fun lunaTintFor(key: String?): Color {
    val tints = lunaTints()
    if (key.isNullOrEmpty()) return tints.last()
    val known = LUNA_KNOWN_TINTS[key.lowercase()]
    if (known != null) return tints[known]
    var h = 7
    for (c in key.lowercase()) h = h * 31 + c.code
    val n = tints.size - 1
    return tints[((h % n) + n) % n]
}

/** Well-known providers, so the big ones never share a colour. Indexes into [lunaTints]. */
private val LUNA_KNOWN_TINTS = mapOf(
    "anthropic" to 4, "openai" to 1, "openai-codex" to 1, "openrouter" to 0, "google" to 5, "gemini" to 5,
    "deepseek" to 0, "xai" to 6, "mistral" to 2, "nous" to 3, "local" to 6, "ollama" to 6, "groq" to 2, "z-ai" to 3,
)

/**
 * One row of a card that a lazy list draws row by row: the card's glass fill, round at the [first] row's top and the
 * [last] row's bottom, with the top highlight on the first and a hairline inset to the text ([divider] from the card's
 * edge, null for none) above every other.
 */
@Composable
internal fun Modifier.lunaSegment(first: Boolean, last: Boolean, divider: Dp? = LunaSheetTextStart): Modifier {
    val r = Theme[radii][radiusLarge]
    val shape = RoundedCornerShape(
        topStart = if (first) r else 0.dp, topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp, bottomEnd = if (last) r else 0.dp,
    )
    val line = Theme[colors][stroke]
    val lit = Theme[colors][highlight]
    return this
        .padding(horizontal = LunaSheetCardEdge)
        .clip(shape)
        .background(Theme[colors][surface])
        .drawBehind {
            if (!first && divider != null) {
                val x = divider.toPx().coerceAtMost(size.width)
                drawLine(line, Offset(x, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx())
            }
            if (first && lit.alpha > 0f) {
                val inset = 16.dp.toPx().coerceAtMost(size.width / 4)
                drawLine(lit, Offset(inset, 1.5f), Offset(size.width - inset, 1.5f), 1.dp.toPx())
            }
        }
}

/** The width of a sheet's leading icon column, for text that lines up under a row's title. */
internal val LunaSheetTextStart: Dp = LunaSheetRowEdge + 38.dp + 12.dp

/** A spacer as wide as [LunaSheetTextStart], for a line under a row that starts where its text does. */
@Composable
internal fun LunaSheetIndent() = Box(Modifier.width(LunaSheetTextStart))
