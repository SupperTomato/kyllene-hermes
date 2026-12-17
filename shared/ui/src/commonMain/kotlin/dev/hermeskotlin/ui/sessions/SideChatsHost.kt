package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.bots.SideChatsState
import dev.hermeskotlin.ui.bots.SideChatsViewModel
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** What the sidebar holds of a bot's other chats: the list's state, the bot it's for, and what's being asked. */
@Stable
internal class SideChatsHost(val model: SideChatsViewModel) {
    var state by mutableStateOf(SideChatsState())
    var bot by mutableStateOf<Bot?>(null)
    var sheetOpen by mutableStateOf(false)
    var actionTarget by mutableStateOf<SessionSummary?>(null)
    var renameTarget by mutableStateOf<SessionSummary?>(null)
    var deleteTarget by mutableStateOf<SessionSummary?>(null)

    /** A long press's Chats: that bot's chats, in a sheet. */
    fun showSheet(of: Bot) {
        model.show(of.name)
        sheetOpen = true
    }
}

/**
 * The Bots list's side chats, following the chat open in [openProfile] to its bot, read again as the sidebar
 * shows ([visible]) and started over on another gateway.
 */
@Composable
internal fun rememberSideChats(
    gateway: GatewayUrl,
    openProfile: String?,
    bots: List<Bot>,
    visible: Boolean,
    model: SideChatsViewModel = koinViewModel(),
): SideChatsHost {
    val host = remember(model) { SideChatsHost(model) }
    host.state = model.state.collectAsStateWithLifecycle().value
    LaunchedEffect(gateway) { model.bind(gateway) }
    val names = remember(bots) { bots.map { it.name }.toSet() }
    LaunchedEffect(openProfile, names) { model.follow(openProfile, names) }
    // A chat may have started or moved on since the list was read: read it again as the sidebar opens.
    LaunchedEffect(visible) { if (visible) model.refresh() }
    host.bot = host.state.bot?.let { name -> bots.firstOrNull { it.name == name } }
    return host
}

/** The Side chats section for [BotsRoster]'s slot: nothing until a bot's chat has been open. */
@Composable
internal fun sideChatsSection(
    host: SideChatsHost,
    selectedId: String?,
    statuses: Map<String, RowStatus>,
    drafts: Set<String>,
    onOpenBotSession: (Bot, String, String) -> Unit,
    onNewBotChat: (Bot) -> Unit,
): LazyListScope.() -> Unit {
    val settingsStore = koinInject<SettingsStore>()
    val collapsed = settingsStore.settings.collectAsStateWithLifecycle().value?.sideChatsCollapsed ?: false
    val bot = host.bot ?: return {}
    val state = host.state
    return {
        sideChats(
            state = state,
            label = bot.label,
            collapsed = collapsed,
            selectedId = selectedId,
            statuses = statuses,
            drafts = drafts,
            onToggle = { settingsStore.update { it.copy(sideChatsCollapsed = !it.sideChatsCollapsed) } },
            onNewChat = { onNewBotChat(bot) },
            onOpen = { session -> if (session.id != selectedId) onOpenBotSession(bot, session.id, session.displayTitle) },
            onActions = { host.actionTarget = it },
            onLoadMore = host.model::loadMore,
            onRetry = host.model::refresh,
            onDismissNotice = host.model::dismissNotice,
        )
    }
}

/** The sheet of a bot's chats and the long-press actions on one of them (pin, rename, archive, delete). */
@Composable
internal fun SideChatsDialogs(
    host: SideChatsHost,
    selectedId: String?,
    statuses: Map<String, RowStatus>,
    /** Where the Chats list is, where a chat left open is remembered. */
    profile: String?,
    onOpenBotSession: (Bot, String, String) -> Unit,
    onDeleted: (SessionSummary) -> Unit,
) {
    val bot = host.bot
    BotChatsSheet(
        visible = host.sheetOpen && bot != null,
        label = bot?.label.orEmpty(),
        state = host.state,
        selectedId = selectedId,
        statuses = statuses,
        onDismiss = { host.sheetOpen = false },
        onOpen = { session ->
            host.sheetOpen = false
            if (bot != null && session.id != selectedId) onOpenBotSession(bot, session.id, session.displayTitle)
        },
        onActions = { host.actionTarget = it },
        onLoadMore = host.model::loadMore,
        onRetry = host.model::refresh,
    )
    SessionActionsSheet(
        session = host.actionTarget,
        onDismiss = { host.actionTarget = null },
        onTogglePinned = host.model::togglePinned,
        onRename = { host.renameTarget = it },
        onToggleArchived = host.model::archive,
        onDelete = { host.deleteTarget = it },
    )
    RenameDialog(host.renameTarget, onDismiss = { host.renameTarget = null }, onRename = host.model::rename)
    DeleteDialog(
        host.deleteTarget,
        onDismiss = { host.deleteTarget = null },
        onDelete = {
            host.model.delete(it, rememberedIn = profile)
            onDeleted(it)
        },
    )
}
