package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.FolderClosed
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.ChatNav4SmartFolder
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowStatus
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Smart folders (chatnav4, R4-2-12): folders the user makes in the chat list that gather the chats whose titles start
 * with a prefix ("Standup", "[cron]"), moving them out of the list or showing them in both, with their counts of chats,
 * unread replies and waits, each remembered open or folded. After iris's smartFolders.ts (SmelterLabs/iris @d8a2f0d,
 * MIT), written afresh for the Kotlin list. With none made, the list is as it was.
 */

/** One folder as the list shows it: its chats, and how many have an unread reply or wait on the user. */
data class SmartFolderGroup(val folder: ChatNav4SmartFolder, val chats: List<SessionSummary>, val unread: Int, val waiting: Int)

/** Whether [title] starts with [prefix], ignoring case and the spaces round both; a blank prefix gathers nothing. */
internal fun smartFolderMatches(title: String, prefix: String): Boolean {
    val p = prefix.trim()
    return p.isNotEmpty() && title.trim().startsWith(p, ignoreCase = true)
}

/**
 * The folders with at least one chat, each chat in the first folder that matches it, and the chats the list keeps
 * below them: all but those gathered by a folder that moves them out. Order is kept within each.
 */
fun smartFolderGroups(chats: List<SessionSummary>, folders: List<ChatNav4SmartFolder>, statuses: Map<String, RowStatus>): Pair<List<SmartFolderGroup>, List<SessionSummary>> {
    if (folders.isEmpty()) return emptyList<SmartFolderGroup>() to chats
    val byFolder = LinkedHashMap<ChatNav4SmartFolder, MutableList<SessionSummary>>()
    val movedOut = HashSet<String>()
    for (chat in chats) {
        val folder = folders.firstOrNull { smartFolderMatches(chat.displayTitle, it.prefix) } ?: continue
        byFolder.getOrPut(folder) { mutableListOf() } += chat
        if (!folder.alsoInList) movedOut += chat.id
    }
    val groups = folders.mapNotNull { folder ->
        val gathered = byFolder[folder]?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        SmartFolderGroup(
            folder,
            gathered,
            unread = gathered.count { statuses[it.id]?.newReply == true },
            waiting = gathered.count { statuses[it.id]?.waiting != null },
        )
    }
    return groups to chats.filter { it.id !in movedOut }
}

/** The folders and which are folded, as Settings has them; [toggle] folds or opens one and remembers it. */
class SmartFoldersState internal constructor(
    val folders: List<ChatNav4SmartFolder>,
    val closed: Set<String>,
    val toggle: (String) -> Unit,
)

private fun settingsStoreOrNull(): SettingsStore? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull()

/** The smart folders of Settings › Chats › Chat list, for the list to draw. */
@Composable
fun rememberSmartFolders(): SmartFoldersState {
    val nav = LocalAppSettings.current.chatNav4
    return SmartFoldersState(nav.smartFolders, nav.smartFoldersClosed.toSet()) { name ->
        settingsStoreOrNull()?.update { s ->
            val shut = s.chatNav4.smartFoldersClosed
            s.copy(chatNav4 = s.chatNav4.copy(smartFoldersClosed = if (name in shut) shut - name else shut + name))
        }
    }
}

/**
 * Draws [state]'s folders into the list ([scope]) above the recent chats: each a heading with its counts that folds,
 * and while open its chats through [row] (the chat, first, last). Returns the chats the list goes on to show.
 */
fun smartFolderItems(
    scope: LazyListScope,
    state: SmartFoldersState,
    chats: List<SessionSummary>,
    statuses: Map<String, RowStatus>,
    row: @Composable (SessionSummary, Boolean, Boolean) -> Unit,
): List<SessionSummary> {
    if (state.folders.isEmpty()) return chats
    val (groups, rest) = smartFolderGroups(chats, state.folders, statuses)
    for (group in groups) {
        val name = group.folder.name
        val open = name !in state.closed
        scope.item(key = "smart-folder:$name", contentType = "smart-folder") {
            SmartFolderHeader(group, open) { state.toggle(name) }
        }
        if (open) {
            // Keyed apart from the list's own rows: a folder that also keeps its chats in the list shows them twice.
            scope.itemsIndexed(group.chats, key = { _, s -> "smart-folder:$name:${s.id}" }) { i, s ->
                row(s, i == 0, i == group.chats.lastIndex)
            }
        }
    }
    return rest
}

/** A folder's heading: its icon and name, how many chats, unread and waiting, and a chevron; a tap folds it. */
@Composable
internal fun SmartFolderHeader(group: SmartFolderGroup, open: Boolean, onToggle: () -> Unit) {
    // What needs the user first; the number of chats only when nothing does, so the line stays short.
    val counts = listOfNotNull(
        group.waiting.takeIf { it > 0 }?.let { stringResource(Res.string.port4_chatnav4_folders_waiting, it) },
        group.unread.takeIf { it > 0 }?.let { stringResource(Res.string.port4_chatnav4_folders_unread, it) },
    ).ifEmpty {
        listOf(
            if (group.chats.size == 1) stringResource(Res.string.port4_chatnav4_folders_one_chat)
            else stringResource(Res.string.port4_chatnav4_folders_chats, group.chats.size),
        )
    }.joinToString(" \u00B7 ")
    val state = stringResource(if (open) Res.string.port4_chatnav4_folders_open else Res.string.port4_chatnav4_folders_folded)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .handCursor()
            .clickable(onClick = onToggle)
            .semantics(mergeDescendants = true) {
                heading()
                stateDescription = state
            }
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(if (open) Lucide.FolderOpen else Lucide.FolderClosed, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(16.dp))
        Text(
            group.folder.name,
            style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
            color = Theme[colors][text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp),
        )
        Text(
            counts,
            style = Theme[typography][caption],
            color = Theme[colors][if (group.waiting > 0) warning else textTertiary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp).rotate(if (open) 0f else -90f))
    }
}
