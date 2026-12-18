package dev.hermeskotlin.ui.inbox

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sunrise
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Newspaper
import com.composables.icons.lucide.Wallet
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.BellRing
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.components.LunaTopBar
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.app_loading
import dev.hermeskotlin.ui.sessions.onSecondaryPress
import org.jetbrains.compose.resources.stringResource

/*
 * The parts Luna's feeds are made of (the Inbox, Today, Scheduled, Bots & rooms), following the mockup's Inbox and Today
 * phones: section labels at the page's 24dp edge, glass cards at 12dp holding rows of a round tinted icon, a title, a
 * line or two and a time, with dividers inset to the text; a moon over an empty list; a skeleton of the same cards while
 * one loads. Generic enough to move into the design system later.
 */

/** How far a feed list is padded from the screen's sides: cards at 12dp, so their content sits at 24dp. */
internal val LunaFeedEdge: Dp = 12.dp

@Composable
internal fun LunaFeedHeader(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    LunaTopBar(title, onBack = onBack, actions = actions)
    if (subtitle != null) {
        Text(
            subtitle,
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
        )
    }
}

/**
 * A section's label over its card, in sentence case: level with the page title (24dp from the screen inside a list
 * padded [LunaFeedEdge]), with an optional [trailing] (a count, a link) at the end.
 */
@Composable
internal fun LunaFeedLabel(words: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            words,
            style = Theme[typography][label],
            color = Theme[colors][textTertiary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke(this)
    }
}

/** A glass card holding a section's rows, one under another. */
@Composable
internal fun LunaFeedCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth(), content = content) }
}

/** One lazy row of a glass card. The outline extends past joined edges, leaving only the inset divider. */
@Composable
internal fun LunaFeedGroupRow(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    if (first && last) {
        LunaFeedCard { content() }
        return
    }
    val radius = Theme[radii][radiusLarge]
    val top = if (first) radius else 0.dp
    val bottom = if (last) radius else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val edge = Theme[colors][stroke]
    val light = Theme[colors][highlight]
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Theme[colors][surface]).drawWithCache {
            val line = 1.dp.toPx()
            val half = line / 2
            val above = if (first) 0f else line
            val below = if (last) 0f else line
            val outline = shape.createOutline(
                Size((size.width - line).coerceAtLeast(0f), (size.height - line + above + below).coerceAtLeast(0f)),
                layoutDirection,
                this,
            )
            val path = Path().apply {
                addOutline(outline)
                translate(Offset(half, half - above))
            }
            val inset = radius.toPx().coerceAtMost(size.width / 2)
            onDrawWithContent {
                drawContent()
                drawPath(path, edge, style = Stroke(line))
                if (first) drawLine(light, Offset(inset, line + half), Offset(size.width - inset, line + half), line)
            }
        },
    ) {
        if (!first) LunaFeedDivider()
        content()
    }
}

/** The hairline between two rows of a card, inset to the rows' text (past a 44dp icon). */
@Composable
internal fun LunaFeedDivider(inset: Dp = 68.dp) {
    Spacer(
        Modifier
            .padding(start = inset, end = 12.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(Theme[colors][stroke]),
    )
}

/**
 * A row of a feed card: [lead] (by default a round [icon] in [tint]), the [headline] in medium weight (semibold while
 * [unread], with a gold dot), the [time] at the end, then [detail] in up to [detailLines] lines and any [extra] under it.
 * [modifier] goes on the clickable node, as [dev.hermeskotlin.ui.sessions.SwipeRow]'s screen-reader actions ask. A
 * right-click is a desktop's long press.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LunaFeedRow(
    headline: String,
    detail: String?,
    icon: ImageVector?,
    tint: Color,
    modifier: Modifier = Modifier,
    time: String? = null,
    timeColor: Color = Theme[colors][textTertiary],
    unread: Boolean = false,
    unreadLabel: String? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    detailLines: Int = 2,
    detailColor: Color = Theme[colors][textSecondary],
    letter: String? = null,
    lead: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val clicks = if (onClick != null) {
        Modifier
            .then(if (isDesktop && onLongClick != null) Modifier.onSecondaryPress(onPress = onLongClick) else Modifier)
            .combinedClickable(onClickLabel = onClickLabel, onClick = onClick, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick)
    } else {
        Modifier
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(clicks)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (lead != null) lead() else TintedIcon(icon, tint, size = TintedIconSize.Large, letter = letter)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    headline,
                    style = Theme[typography][body].copy(fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (unread) {
                    Spacer(
                        Modifier
                            .size(8.dp)
                            .background(Theme[colors][accent], CircleShape)
                            .then(if (unreadLabel != null) Modifier.clearAndSetSemantics { contentDescription = unreadLabel } else Modifier),
                    )
                }
                if (time != null) Text(time, style = Theme[typography][caption], color = timeColor, maxLines = 1)
                trailing?.invoke(this)
            }
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = Theme[typography][bodySmall],
                    color = detailColor,
                    maxLines = detailLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            extra?.invoke(this)
        }
    }
}

/**
 * A feed with nothing in it: the moon (or [icon] in a tinted circle, red for an [error]), a Sora heading, a line on what
 * shows here and an optional [action]. Centred, and scrolls when large text or a short screen can't fit it.
 */
@Composable
internal fun LunaFeedEmpty(
    headline: String,
    detail: String?,
    icon: ImageVector? = null,
    error: Boolean = false,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScrollWithBar()
                .heightIn(min = maxHeight)
                .padding(horizontal = 32.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (icon == null) {
                MoonOrb(72.dp, modifier = Modifier.padding(bottom = 12.dp))
            } else {
                TintedIcon(icon, if (error) Theme[colors][danger] else Theme[colors][tintSilver], size = TintedIconSize.Tile, modifier = Modifier.padding(bottom = 4.dp))
            }
            Text(
                headline,
                style = Theme[typography][dev.hermeskotlin.designsystem.heading],
                color = Theme[colors][text],
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (!detail.isNullOrBlank()) {
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], textAlign = TextAlign.Center)
            }
            if (action != null) {
                Spacer(Modifier.height(4.dp))
                action()
            }
        }
    }
}

/**
 * A feed on its way: [cards] glass cards of [rows] stand-in rows each, under a label, as the real ones will sit. [inset]:
 * padded to the feed's edge itself (false inside a list that already is).
 */
@Composable
internal fun LunaFeedSkeleton(cards: Int = 2, rows: Int = 3, modifier: Modifier = Modifier, inset: Boolean = true) {
    val loading = stringResource(Res.string.app_loading)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = if (inset) LunaFeedEdge else 0.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(cards) { card ->
            Skeleton(Modifier.padding(start = 12.dp, top = 8.dp).fillMaxWidth(0.28f).height(12.dp), CircleShape)
            LunaFeedCard {
                repeat(rows) { i ->
                    if (i > 0) LunaFeedDivider()
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Skeleton(Modifier.size(44.dp), CircleShape)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Skeleton(Modifier.fillMaxWidth(SKELETON_WIDTHS[(card * rows + i) % SKELETON_WIDTHS.size]).height(12.dp), CircleShape)
                            Skeleton(Modifier.fillMaxWidth(0.85f).height(10.dp), CircleShape)
                        }
                    }
                }
            }
        }
    }
}

private val SKELETON_WIDTHS = listOf(0.55f, 0.4f, 0.7f, 0.48f, 0.62f, 0.35f)

/** A steady category tint for [key] (a job's or a bot's name): the same name always gets the same one of the seven. */
@Composable
internal fun lunaFeedTint(key: String): Color = Theme[colors][LUNA_FEED_TINTS[(key.hashCode() and 0x7fffffff) % LUNA_FEED_TINTS.size]]

private val LUNA_FEED_TINTS = listOf(tintPeriwinkle, tintMint, tintAmber, tintLilac, tintSky, tintRose, tintSilver)

/**
 * An icon for a job by what its name says it does (a brief, a backup, mail, a check, a reminder, the news), so a feed's
 * rows tell apart at a glance; a bell for any other.
 */
internal fun lunaJobIcon(name: String): ImageVector {
    val n = name.lowercase()
    return when {
        LUNA_ICON_WORDS.brief.any { it in n } -> Lucide.Sunrise
        LUNA_ICON_WORDS.backup.any { it in n } -> Lucide.HardDrive
        LUNA_ICON_WORDS.mail.any { it in n } -> Lucide.Mail
        LUNA_ICON_WORDS.check.any { it in n } -> Lucide.Activity
        LUNA_ICON_WORDS.checkIn.any { it in n } -> Lucide.MessageCircle
        LUNA_ICON_WORDS.news.any { it in n } -> Lucide.Newspaper
        LUNA_ICON_WORDS.money.any { it in n } -> Lucide.Wallet
        LUNA_ICON_WORDS.remind.any { it in n } -> Lucide.AlarmClock
        else -> Lucide.BellRing
    }
}

private object LUNA_ICON_WORDS {
    val brief = listOf("brief", "morning", "daily")
    val backup = listOf("backup", "back-up", "snapshot", "sync")
    val mail = listOf("mail", "digest", "inbox")
    val check = listOf("check", "uptime", "health", "monitor", "status", "site")
    val checkIn = listOf("check-in")
    val news = listOf("news", "feed", "rss")
    val money = listOf("budget", "spend", "bill", "price", "cost")
    val remind = listOf("remind", "alarm", "wrap-up")
}

/**
 * A report's start for a feed row: [toPreview], without a heading it opens with (usually the job's own name, already
 * the row's title), unless the heading is all it has.
 */
internal fun String.lunaRowPreview(): String {
    val rest = replaceFirst(Regex("""^\s*#{1,6}[^\n]*\n"""), "")
    return (if (rest != this && rest.isNotBlank()) rest else this).toPreview()
}
