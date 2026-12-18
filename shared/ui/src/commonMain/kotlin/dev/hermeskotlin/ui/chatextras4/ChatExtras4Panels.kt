package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share2
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chatextras4.forMeChatKey
import dev.hermeskotlin.core.chatextras4.forMeSessionId
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The chat menu's chatextras4 sheets: For me and Share replay. Remembered by the app beside the chat menu. */
@Stable
class ChatExtras4Panels {
    var forMeOpen by mutableStateOf(false)
    var replayOpen by mutableStateOf(false)
}

@Composable
fun rememberChatExtras4Panels(): ChatExtras4Panels = remember { ChatExtras4Panels() }

/** The chat menu's rows: For me (with its open count) and Share replay. */
@Composable
fun ChatExtras4MenuActions(panels: ChatExtras4Panels, dismiss: () -> Unit) {
    SheetAction(stringResource(Res.string.cx4_forme_title), Lucide.ListChecks, {
        dismiss()
        panels.forMeOpen = true
    })
    SheetAction(stringResource(Res.string.cx4_replay_menu), Lucide.Share2, {
        dismiss()
        panels.replayOpen = true
    })
}

/** The sheets the chat menu's rows open, for the chat [sessionId] in [profile] on [gateway]. */
@Composable
fun ChatExtras4Overlays(panels: ChatExtras4Panels, gateway: GatewayUrl, profile: String?, sessionId: String?, state: ChatState, title: String) {
    val store = remember { forMeStore() }
    ForMeSheet(panels.forMeOpen, store, sessionId?.let { forMeChatKey(gateway.value, profile, it) }, onDismiss = { panels.forMeOpen = false })
    ReplaySheet(panels.replayOpen, state, title, sessionId, onDismiss = { panels.replayOpen = false })
}

/**
 * The chat list's For me section, above Pinned: the open tasks of the chats [sessions] lists, each with its chat's
 * title (a tap opens the chat). Nothing shows while none is open. One item, so it costs the list nothing when empty.
 */
fun forMeListItems(list: LazyListScope, sessions: List<SessionSummary>, onOpen: (SessionSummary) -> Unit) {
    list.item(key = "chatextras4-forme", contentType = "chatextras4-forme") { ForMeListSection(sessions, onOpen) }
}

@Composable
private fun ForMeListSection(sessions: List<SessionSummary>, onOpen: (SessionSummary) -> Unit) {
    val store = remember { forMeStore() } ?: return
    LaunchedEffect(store) { store.load() }
    val all by store.tasks.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val byId = remember(sessions) { sessions.associateBy { it.id } }
    val open = remember(all, byId) {
        all.flatMap { (key, tasks) ->
            val chat = byId[forMeSessionId(key)] ?: return@flatMap emptyList()
            tasks.filter { it.open }.map { Triple(key, chat, it) }
        }.sortedByDescending { it.third.at }
    }
    if (open.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val shown = if (expanded) open else open.take(FOLDED_ROWS)
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        dev.hermeskotlin.ui.home.LunaSectionLabel(
            stringResource(Res.string.cx4_forme_section, open.size),
            collapsed = (!expanded).takeIf { open.size > FOLDED_ROWS },
            onToggle = { expanded = !expanded }.takeIf { open.size > FOLDED_ROWS },
            toggleLabel = stringResource(if (expanded) Res.string.cx4_forme_show_less else Res.string.cx4_forme_show_all),
        )
        shown.forEach { (key, chat, task) ->
            ForMeTaskRow(
                task,
                onToggle = { scope.launch { store.toggle(key, task.id) } },
                onRemove = null,
                chatTitle = chat.title?.takeIf { it.isNotBlank() },
                onOpenChat = { onOpen(chat) },
            )
        }
    }
}

/** Rows shown before Show all. */
private const val FOLDED_ROWS = 3
