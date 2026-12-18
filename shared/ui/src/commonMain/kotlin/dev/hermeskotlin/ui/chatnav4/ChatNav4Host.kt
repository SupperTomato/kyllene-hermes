package dev.hermeskotlin.ui.chatnav4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SeenChats
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.ChatNav4Settings
import dev.hermeskotlin.ui.sessions.RowStatus
import dev.hermeskotlin.ui.sessions.SessionsViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import org.koin.mp.KoinPlatform

/**
 * What the chat screen's getting-around parts (chatnav4) need from the app: the settings, the open chat, the listed
 * chats with their marks, and opening one. Provided in App.kt; null where nothing is (previews, tests), and then they
 * draw nothing.
 */
class ChatNav4Host internal constructor(
    val settings: ChatNav4Settings,
    /** The chat open now; null for a new chat. */
    val openId: String?,
    /** The listed chats and their marks as they stand now. */
    private val read: () -> Pair<List<SessionSummary>, Map<String, RowStatus>>,
    /** Opens a chat of the list. */
    val open: (SessionSummary) -> Unit,
    /** Reads the list again from the gateway. */
    val refresh: () -> Unit,
    /** Marks a chat read (false) or unread (true). */
    val setUnread: (SessionSummary, Boolean) -> Unit,
    /** Ticks whenever the list or its marks change; collected only while a view of them is on screen. */
    internal val changes: Flow<Any?> = emptyFlow(),
    /** The profile the chats are of; null for the gateway's launch profile. */
    val profile: String? = null,
    /** Opens a chat by its id (and title, when known). */
    val openChat: (String, String?) -> Unit = { _, _ -> },
    /** Starts a new chat with [String] waiting in its composer. */
    val newChat: (String) -> Unit = {},
    /** The side chat being started, kept across the host's chats. */
    internal val sideChats: SideChatStarts = SideChatStarts(),
) {
    /** The recents switcher's cards are on screen. */
    var recentsShown by mutableStateOf(false)

    /** The listed chats and their marks, as they stand now. */
    fun listed(): Pair<List<SessionSummary>, Map<String, RowStatus>> = read()

    /** The recents as they stand now. */
    fun recents(): List<RecentCard> = listed().let { (rows, statuses) -> chatNav4Recents(rows, statuses, openId) }
}

/** The chat screen's way to the app for chatnav4's parts; null draws none of them. */
val LocalChatNav4Host = staticCompositionLocalOf<ChatNav4Host?> { null }

/**
 * Each listed chat's marks, worked out as the chat list does (SessionsViewModel.statuses) from the gateway's live
 * waits and turns and what was read, so they hold while the list itself is closed.
 */
internal fun chatNav4Statuses(rows: List<SessionSummary>, waiting: Map<String, Waiting>, running: Map<String, Boolean>, seen: SeenChats?): Map<String, RowStatus> =
    rows.mapNotNull { session ->
        val isRunning = running[session.id] == true
        RowStatus(waiting[session.id], !isRunning && seen?.isUnread(session) == true, isRunning)
            .takeIf { it.needsAttention || it.running }?.let { session.id to it }
    }.toMap()

private fun attentionOrNull(): AttentionTracker? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<AttentionTracker>() }.getOrNull()

/** The host for [sessions]' list, opening a chat through [open]. */
@Composable
fun rememberChatNav4Host(
    sessions: SessionsViewModel,
    openSessionId: String?,
    settings: ChatNav4Settings,
    profile: String? = null,
    openChat: (String, String?) -> Unit = { _, _ -> },
    newChat: (String) -> Unit = {},
    open: (SessionSummary) -> Unit,
): ChatNav4Host {
    val opener by rememberUpdatedState(open)
    val byId by rememberUpdatedState(openChat)
    val starter by rememberUpdatedState(newChat)
    val attention = remember { attentionOrNull() }
    // A side chat started here is linked once its new chat exists (ChatNav4SideChat.kt).
    val starts = remember { SideChatStarts() }
    SideChatLinker(starts, openSessionId) { kotlin.time.Clock.System.now().toEpochMilliseconds() }
    val host = remember(sessions, openSessionId, settings, profile) {
        ChatNav4Host(
            settings = settings,
            openId = openSessionId,
            read = {
                val rows = sessions.state.value.sessions
                rows to chatNav4Statuses(rows, attention?.waiting?.value.orEmpty(), attention?.running?.value.orEmpty(), sessions.seen.value)
            },
            open = { opener(it) },
            refresh = sessions::refresh,
            setUnread = sessions::setUnread,
            changes = merge(sessions.state, sessions.seen, attention?.waiting ?: emptyFlow(), attention?.running ?: emptyFlow()),
            profile = profile,
            openChat = { id, title -> byId(id, title) },
            newChat = { draft -> starter(draft) },
            sideChats = starts,
        )
    }
    return host
}
