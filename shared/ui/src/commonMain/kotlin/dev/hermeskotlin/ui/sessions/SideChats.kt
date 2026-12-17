package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.bots.SideChatsState
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.app_collapsed
import dev.hermeskotlin.ui.resources.app_expanded
import dev.hermeskotlin.ui.resources.bots_try_again
import dev.hermeskotlin.ui.resources.port_side_chats
import dev.hermeskotlin.ui.resources.port_side_chats_detail
import dev.hermeskotlin.ui.resources.port_side_chats_empty
import dev.hermeskotlin.ui.resources.port_side_chats_failed
import dev.hermeskotlin.ui.resources.port_side_chats_more
import dev.hermeskotlin.ui.resources.port_side_chats_new
import org.jetbrains.compose.resources.stringResource

/**
 * The side chats a folded section still shows: none, except the open one, so folding never hides where the user
 * is. Open, all of them.
 */
internal fun visibleSideChats(sessions: List<SessionSummary>, collapsed: Boolean, selectedId: String?): List<SessionSummary> =
    if (collapsed) sessions.filter { it.id == selectedId } else sessions

/**
 * The Bots list's Side chats, under the bots: a "Side chats · [label]" toggle with a + for a new chat with the bot,
 * then its conversations as the Chats list draws them, the open one filled, and "Show more" while there are more.
 */
internal fun LazyListScope.sideChats(
    state: SideChatsState,
    label: String,
    collapsed: Boolean,
    selectedId: String?,
    statuses: Map<String, RowStatus>,
    drafts: Set<String>,
    onToggle: () -> Unit,
    onNewChat: () -> Unit,
    onOpen: (SessionSummary) -> Unit,
    onActions: (SessionSummary) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    item(key = "side-chats-label") { SideChatsToggle(label, collapsed, onToggle, onNewChat) }
    state.notice?.let { message ->
        item(key = "side-chats-notice") { MessageBanner(message, onDismiss = onDismissNotice, modifier = Modifier.padding(vertical = 4.dp)) }
    }
    items(visibleSideChats(state.sessions, collapsed, selectedId), key = { "side:${it.id}" }) { session ->
        SessionRow(
            session,
            selected = session.id == selectedId,
            showSnippet = false,
            status = statuses[session.id],
            draft = session.id in drafts,
            onClick = { onOpen(session) },
            onActions = { onActions(session) },
        )
    }
    if (collapsed) return
    sideChatsTail(state, label, onLoadMore, onRetry)
}

/** What follows the rows: Show more, a spinner, why they couldn't be read, or that there are none. */
private fun LazyListScope.sideChatsTail(state: SideChatsState, label: String, onLoadMore: () -> Unit, onRetry: () -> Unit) {
    when {
        state.sessions.isNotEmpty() -> if (state.canLoadMore) item(key = "side-chats-more") {
            if (state.loading) ListSpinner()
            else Row(Modifier.fillMaxWidth().padding(start = 4.dp)) {
                Button(stringResource(Res.string.port_side_chats_more), onClick = onLoadMore, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
        state.loading -> item(key = "side-chats-loading") { ListSpinner() }
        state.error != null -> item(key = "side-chats-error") {
            ListNotice(stringResource(Res.string.port_side_chats_failed, label, state.error), action = stringResource(Res.string.bots_try_again), onAction = onRetry)
        }
        else -> item(key = "side-chats-empty") { ListNotice(stringResource(Res.string.port_side_chats_empty, label)) }
    }
}

/** "SIDE CHATS · VIVIAN" as a toggle, its chevron down while open, with a + for a new chat with the bot. */
@Composable
private fun SideChatsToggle(label: String, collapsed: Boolean, onToggle: () -> Unit, onNewChat: () -> Unit) {
    val state = stringResource(if (collapsed) Res.string.app_collapsed else Res.string.app_expanded)
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = MinTouchTarget)
                .clip(RoundedCornerShape(Theme[radii][radiusSmall]))
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics(mergeDescendants = true) {
                    heading()
                    stateDescription = state
                }
                .padding(start = 6.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.port_side_chats, label).uppercase(),
                style = Theme[typography][eyebrow],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            UnstyledIcon(
                Lucide.ChevronDown,
                contentDescription = null,
                tint = Theme[colors][textTertiary],
                modifier = Modifier.size(14.dp).rotate(if (collapsed) -90f else 0f),
            )
        }
        IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.port_side_chats_new, label), onClick = onNewChat, tint = Theme[colors][textTertiary])
    }
}

/**
 * A bot's other chats in a sheet, from its long press: what a "New chat with <bot>" left behind, newest first, to
 * open one in the bot's profile. The Bot Chat is never listed; it is the card's own door.
 */
@Composable
internal fun BotChatsSheet(
    visible: Boolean,
    label: String,
    state: SideChatsState,
    selectedId: String?,
    statuses: Map<String, RowStatus>,
    onDismiss: () -> Unit,
    onOpen: (SessionSummary) -> Unit,
    onActions: (SessionSummary) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.port_side_chats, label), stringResource(Res.string.port_side_chats_detail, label))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(horizontal = 8.dp)) {
            items(state.sessions, key = { "sheet:${it.id}" }) { session ->
                SessionRow(
                    session,
                    selected = session.id == selectedId,
                    showSnippet = false,
                    status = statuses[session.id],
                    onClick = { onOpen(session) },
                    onActions = { onActions(session) },
                )
            }
            sideChatsTail(state, label, onLoadMore, onRetry)
        }
    }
}
