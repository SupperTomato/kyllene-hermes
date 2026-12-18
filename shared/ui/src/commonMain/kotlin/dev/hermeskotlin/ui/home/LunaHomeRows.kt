package dev.hermeskotlin.ui.home

import androidx.compose.ui.graphics.PathOperation
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Hash
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.PencilLine
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.SquareTerminal
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.CRON_SOURCE
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.isExternalSource
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.MoonOrb
import dev.hermeskotlin.designsystem.components.MoonOrbState
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowContextMenu
import dev.hermeskotlin.ui.sessions.RowMenuItem
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.ui.sessions.RowTone
import dev.hermeskotlin.ui.sessions.chatIsDone
import dev.hermeskotlin.ui.sessions.chatDoneFaint
import dev.hermeskotlin.ui.sessions.menuKeys
import dev.hermeskotlin.ui.sessions.onSecondaryPress
import dev.hermeskotlin.ui.sessions.rowStatusWords
import dev.hermeskotlin.ui.sessions.rowTone
import dev.hermeskotlin.ui.sessions.shortAge
import org.jetbrains.compose.resources.stringResource

/** The radius of Home's glass cards and lists (the design's 22). */
internal val LunaCardRadius = 22.dp

/** A row's place in its glass list: the list's corners are rounded on its first and last rows only. */
internal fun lunaSegmentShape(first: Boolean, last: Boolean): Shape = RoundedCornerShape(
    topStart = if (first) LunaCardRadius else 0.dp,
    topEnd = if (first) LunaCardRadius else 0.dp,
    bottomEnd = if (last) LunaCardRadius else 0.dp,
    bottomStart = if (last) LunaCardRadius else 0.dp,
)

/**
 * Draws one row's part of a glass list (the mockup's `.list`): the glass fill, the hairline round the whole list (its
 * top on the [first] row, its bottom on the [last]), the lit top edge, and between rows a divider inset to the text
 * ([dividerStart]).
 */
@Composable
internal fun Modifier.lunaGroupSegment(first: Boolean, last: Boolean, dividerStart: Dp = 68.dp): Modifier {
    val fill = Theme[colors][surface]
    val edge = Theme[colors][stroke]
    val lit = Theme[colors][highlight]
    return drawBehind {
        val r = LunaCardRadius.toPx()
        val w = size.width
        val h = size.height
        val hair = 1.dp.toPx()
        val top = if (first) CornerRadius(r) else CornerRadius.Zero
        val bottom = if (last) CornerRadius(r) else CornerRadius.Zero
        val body = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, top, top, bottom, bottom)) }
        drawPath(body, fill)
        // The outline of the whole list: the edges this row shares with its neighbours lie outside it and are cut off.
        val reachUp = if (first) 0f else r + hair
        val reachDown = if (last) 0f else r + hair
        val outline = Path().apply {
            addRoundRect(RoundRect(hair / 2, hair / 2 - reachUp, w - hair / 2, h - hair / 2 + reachDown, CornerRadius(r), CornerRadius(r), CornerRadius(r), CornerRadius(r)))
        }
        clipRect(0f, 0f, w, h) { drawPath(outline, edge, style = Stroke(hair)) }
        if (first) {
            // The lit top edge follows the corners as glass's does (Modifier.glass): a band inside the hairline, never a
            // straight line stopping short of them.
            fun inner(dy: Float) = RoundRect(hair, hair + dy, w - hair, h + r + dy, CornerRadius(r - hair), CornerRadius(r - hair), CornerRadius.Zero, CornerRadius.Zero)
            val upper = Path().apply { addRoundRect(inner(0f)) }
            val lower = Path().apply { addRoundRect(inner(hair)) }
            clipRect(0f, 0f, w, h) { drawPath(Path().apply { op(upper, lower, PathOperation.Difference) }, lit) }
        } else {
            drawLine(edge, Offset(dividerStart.toPx(), 0f), Offset(w - 12.dp.toPx(), 0f), strokeWidth = hair)
        }
    }
}

/** A section's label over its cards or list (the mockup's `.label`): sentence case, at 24dp, [onToggle] folds it. */
@Composable
internal fun LunaSectionLabel(
    words: String,
    modifier: Modifier = Modifier,
    tint: Color = Theme[colors][textTertiary],
    collapsed: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    toggleLabel: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(
                if (onToggle != null) {
                    Modifier.heightIn(min = 40.dp).clip(CircleShape).handCursor()
                        .combinedClickable(onClick = onToggle, onClickLabel = toggleLabel)
                } else Modifier,
            )
            .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(words, style = Theme[typography][label], color = tint, singleLine = true, modifier = Modifier.weight(1f))
        if (collapsed != null) {
            UnstyledIcon(
                Lucide.ChevronDown, contentDescription = null, tint = tint,
                modifier = Modifier.size(14.dp).rotate(if (collapsed) -90f else 0f),
            )
        }
    }
}

/**
 * The face beside a chat: the moon for Hermes's own chats (circling while a turn runs), a scheduled job's clock, a
 * messaging platform's first letter, a thread's mark; a chat waiting on the user shows what it waits for.
 */
@Composable
internal fun LunaChatAvatar(session: SessionSummary, status: RowStatus?, draft: Boolean, thread: Boolean, size: Dp = 44.dp) {
    val tone = rowTone(status, draft)
    val iconSize = if (size >= 44.dp) TintedIconSize.Large else TintedIconSize.Medium
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            tone == RowTone.Approval -> TintedIcon(Lucide.ShieldAlert, Theme[colors][tintAmber], size = iconSize)
            tone == RowTone.Question -> TintedIcon(Lucide.MessageCircleQuestion, Theme[colors][tintAmber], size = iconSize)
            tone == RowTone.Background -> TintedIcon(Lucide.SquareTerminal, Theme[colors][tintMint], size = iconSize)
            thread -> TintedIcon(Lucide.Hash, Theme[colors][tintPeriwinkle], size = iconSize)
            session.source == CRON_SOURCE -> TintedIcon(Lucide.CalendarClock, Theme[colors][tintRose], size = iconSize)
            isExternalSource(session.source) -> TintedIcon(
                null, Theme[colors][tintSky], size = iconSize,
                letter = session.source.orEmpty().trim().take(1).uppercase(),
            )
            // The chat's emoji when the user turned it on and one was picked (chatnav4); a running turn keeps the moon.
            tone != RowTone.Running && dev.hermeskotlin.ui.chatnav4.ChatEmojiFace(session.id, size) -> Unit
            else -> MoonOrb(
                size * 0.8f,
                state = if (tone == RowTone.Running) MoonOrbState.Thinking else MoonOrbState.Idle,
                craters = size >= 44.dp,
            )
        }
    }
}

/** The line under a chat's title: what it's doing or waits on, else how it began; and that line's colour. */
@Composable
internal fun lunaRowLine(session: SessionSummary, status: RowStatus?, draft: Boolean, snippet: Boolean): Pair<String?, Color> {
    val tone = rowTone(status, draft)
    val words = rowStatusWords(status, draft).map { stringResource(it) }.joinToString(" · ").ifEmpty { null }
    val color = Theme[colors][
        when (tone) {
            RowTone.Approval, RowTone.Question -> warning
            RowTone.Running, RowTone.Background, RowTone.Reply -> accentText
            else -> textSecondary
        },
    ]
    if (tone == RowTone.Running) return stringResource(Res.string.luna_shell_writing) to color
    val said = (if (snippet) session.snippet else null) ?: session.preview
    val line = said?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() && it != session.displayTitle }
    // A new reply shows what was said, with the unread dot beside it; a draft or a wait says so in words.
    if (tone == RowTone.Reply && line != null) return line to Theme[colors][textSecondary]
    if (words != null) return words to color
    return line to Theme[colors][textSecondary]
}

/**
 * A chat in a glass list (the mockup's `.row`): its face, the title and when it was last active, then what it's doing
 * or how it began; a gold dot for an unread reply. Long-press (or a right-click's [menu]) for its actions. In
 * [selectionMode] the face is a tick. [compact] is the wide sidebar's tighter row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LunaChatRow(
    session: SessionSummary,
    status: RowStatus?,
    draft: Boolean,
    selected: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit,
    onActions: () -> Unit,
    modifier: Modifier = Modifier,
    menu: (() -> List<RowMenuItem>)? = null,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    thread: Boolean = false,
    projectLabel: String? = null,
    snippet: Boolean = false,
    compact: Boolean = false,
    /** A branched chat sits indented under the chat it was branched from. */
    indent: Dp = 0.dp,
    onAvatarClick: (() -> Unit)? = null,
    /** Another gateway's chat: its gateway (and profile) in a badge at the end of the preview line; null for this gateway's. */
    origin: String? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val shape = lunaSegmentShape(first, last)
    val (line, lineColor) = lunaRowLine(session, status, draft, snippet)
    val unread = status?.newReply == true
    val done = chatIsDone(session.id)
    val selectedWords = if (selectionMode) {
        stringResource(if (checked) Res.string.sessions_row_selected else Res.string.sessions_row_not_selected)
    } else null
    val avatar = if (compact) 36.dp else 44.dp
    Row(
        modifier
            .fillMaxWidth()
            .lunaGroupSegment(first, last, dividerStart = 12.dp + avatar + 12.dp)
            .clip(shape)
            .then(
                when {
                    selectionMode && checked -> Modifier.background(Theme[colors][accentSoft])
                    selected || menuOpen -> Modifier.background(Theme[colors][surface2])
                    else -> Modifier
                },
            )
            .then(if (menu != null && !selectionMode) Modifier.onSecondaryPress { menuOpen = true }.menuKeys(menu) else Modifier)
            .handCursor()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onActions,
                onLongClickLabel = stringResource(if (selectionMode) Res.string.sessions_select else Res.string.sessions_session_actions),
                interactionSource = null,
                indication = rememberHoverIndication(Theme[colors][text]),
            )
            .then(if (selectedWords != null) Modifier.semantics { stateDescription = selectedWords } else Modifier)
            .heightIn(min = if (compact) 52.dp else 66.dp)
            .padding(start = 12.dp + indent, end = 12.dp, top = if (compact) 7.dp else 11.dp, bottom = if (compact) 7.dp else 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            if (onAvatarClick != null && !selectionMode) {
                Modifier.clip(CircleShape).combinedClickable(onClick = onAvatarClick, onClickLabel = stringResource(Res.string.sessions_select))
            } else Modifier,
        ) {
            if (selectionMode) LunaCheck(checked, avatar) else LunaChatAvatar(session, status, draft, thread, avatar)
        }
        Column(Modifier.weight(1f).chatDoneFaint(done), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // The title takes the row's room; its marks follow it, and the time keeps to the end.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        session.displayTitle,
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold, fontSize = if (compact) 14.sp else 15.sp),
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (session.pinned && !thread) {
                        UnstyledIcon(Lucide.Pin, contentDescription = stringResource(Res.string.sessions_section_pinned), tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
                    }
                    if (done) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.size(13.dp))
                    dev.hermeskotlin.ui.chats3.Chats3TagChips(session.title)
                }
                Text(shortAge(session.activityAt), style = Theme[typography][caption], color = Theme[colors][textTertiary], singleLine = true)
            }
            val sub = listOfNotNull(projectLabel, line).joinToString(" · ").ifEmpty { null }
            if (sub != null || unread || origin != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Every preview starts on the title's edge; another gateway's badge closes the line, under the time.
                    Text(
                        sub.orEmpty(),
                        style = Theme[typography][bodySmall],
                        color = if (line != null) lineColor else Theme[colors][textSecondary],
                        maxLines = if (snippet) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (origin != null) dev.hermeskotlin.ui.sessions.ChatOriginBadge(origin)
                    if (unread) LunaUnreadDot() else if (origin != null) Spacer(Modifier.size(8.dp))
                }
            }
        }
    }
    if (menu != null) RowContextMenu(menuOpen, onDismiss = { menuOpen = false }, items = menu)
}

/** A gold dot for something not yet read, said as "Unread". */
@Composable
internal fun LunaUnreadDot(modifier: Modifier = Modifier) {
    val unread = stringResource(Res.string.luna_shell_unread_dot)
    Box(modifier.size(8.dp).background(Theme[colors][accent], CircleShape).semantics { contentDescription = unread })
}

/** A row's tick while picking several chats, in the face's place. */
@Composable
private fun LunaCheck(checked: Boolean, size: Dp) {
    Box(Modifier.size(size).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        if (checked) {
            Box(Modifier.size(24.dp).background(Theme[colors][accent], CircleShape), contentAlignment = Alignment.Center) {
                UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][onAccent], modifier = Modifier.size(15.dp))
            }
        } else {
            Box(Modifier.size(24.dp).background(Theme[colors][surface2], CircleShape).border(1.5.dp, Theme[colors][strokeStrong], CircleShape))
        }
    }
}

/**
 * A pinned chat as a glass card (the mockup's `.pin`), two to a row: its face and when it was last active (or how many
 * replies wait, as a badge), the title over two lines, then what it's doing or how it began. A chat Hermes is working
 * in has a gold edge and glow, and says "Hermes is writing…".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LunaPinnedCard(
    session: SessionSummary,
    status: RowStatus?,
    draft: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onActions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tone = rowTone(status, draft)
    val running = tone == RowTone.Running
    val shape = RoundedCornerShape(LunaCardRadius)
    val (line, lineColor) = lunaRowLine(session, status, draft, snippet = false)
    val soft = Theme[colors][accentSoft]
    Column(
        modifier
            .heightIn(min = 122.dp)
            .glass(shape)
            .then(if (running) Modifier.border(1.dp, Theme[colors][accentStroke], shape) else Modifier)
            .then(
                if (running) Modifier.drawBehind { drawRect(Brush.verticalGradient(0f to soft, 0.75f to soft.copy(alpha = 0f))) }
                else Modifier,
            )
            .then(if (selected) Modifier.background(Theme[colors][surface2]) else Modifier)
            .handCursor()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onActions,
                onLongClickLabel = stringResource(Res.string.sessions_session_actions),
                interactionSource = null,
                indication = rememberHoverIndication(Theme[colors][text]),
            )
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
            LunaChatAvatar(session, status, draft, thread = false, size = 34.dp)
            Spacer(Modifier.weight(1f))
            if (status?.newReply == true) LunaUnreadDot() else {
                Text(shortAge(session.activityAt), style = Theme[typography][caption], color = Theme[colors][textTertiary], singleLine = true)
            }
        }
        Spacer(Modifier.weight(1f).heightIn(min = 12.dp))
        Text(
            session.displayTitle,
            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold, lineHeight = 19.sp),
            color = Theme[colors][text],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (line != null) {
            Text(
                line,
                style = Theme[typography][caption],
                color = if (running || tone != RowTone.Idle) lineColor else Theme[colors][textSecondary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** Two pinned cards side by side, 10dp apart; a lone last one keeps half the width. */
@Composable
internal fun LunaPinnedPair(left: @Composable (Modifier) -> Unit, right: (@Composable (Modifier) -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        left(Modifier.weight(1f))
        if (right != null) right(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
    }
}
