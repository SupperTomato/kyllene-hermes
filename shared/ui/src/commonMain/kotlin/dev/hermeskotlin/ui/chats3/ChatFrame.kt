package dev.hermeskotlin.ui.chats3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.DraftStore
import dev.hermeskotlin.core.chats3.ChatNotificationVeil
import dev.hermeskotlin.core.chats3.ChatTab
import dev.hermeskotlin.core.chats3.OpenChatTabs
import dev.hermeskotlin.core.chats3.PrivateProfilesGuard
import dev.hermeskotlin.core.chats3.ScreenLockSignal
import dev.hermeskotlin.core.chats3.TemporaryChats
import dev.hermeskotlin.core.chats3.TemporaryLeave
import dev.hermeskotlin.core.chats3.freshAfterPause
import dev.hermeskotlin.core.chats3.lastActivityAt
import dev.hermeskotlin.core.chats3.titleWithoutTags
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.ChatTarget
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import org.koin.mp.KoinPlatform

private inline fun <reified T : Any> koinOrNull(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

/** How the frame opens another chat, starts a new one, or goes back to one. */
class Chats3Navigation(
    /** Opens [tab]'s chat, in its own profile. */
    val openTab: (ChatTab) -> Unit,
    val newChat: () -> Unit,
)

/**
 * Around the open chat: the tabs of chats opened lately (Settings › Chats), a rail of chat avatars beside it where
 * there's room, the temporary-chat switch on a new chat and the note on a temporary one, and the notes this port shows
 * (a fresh chat after a pause, a temporary chat that stayed).
 */
@Composable
fun Chats3ChatFrame(
    target: ChatTarget,
    chatState: ChatState,
    openSessionId: String?,
    chatsProfile: String?,
    railChats: List<SessionSummary>,
    railStatuses: Map<String, RowStatus>,
    navigation: Chats3Navigation,
    content: @Composable () -> Unit,
) {
    val settings = LocalAppSettings.current.chats3
    val gateway = target.gateway.gatewayUrl.value
    val tabsStore = remember { koinOrNull<OpenChatTabs>() }
    val temps = remember { koinOrNull<TemporaryChats>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tabsStore, temps) {
        tabsStore?.load()
        temps?.load()
    }
    LaunchedEffect(chatsProfile) { ChatNotificationVeil.appProfile = chatsProfile }

    // The open chat becomes (or stays) a tab once it's stored.
    val title = target.bot?.label ?: chatState.title?.takeIf { it.isNotBlank() } ?: target.title
    LaunchedEffect(settings.chatTabs, gateway, target.profile, openSessionId, title) {
        val id = openSessionId ?: return@LaunchedEffect
        if (settings.chatTabs) tabsStore?.opened(ChatTab(gateway, target.profile, id, title))
    }

    // Temporary chats: the armed new chat adopts its stored id; leaving one deletes it.
    val armed by (temps?.armed ?: MutableStateFlow(null)).collectAsState()
    val tempChats by (temps?.chats ?: MutableStateFlow(emptyList())).collectAsState()
    var keptNote by remember { mutableStateOf(false) }
    LaunchedEffect(armed, openSessionId, target.nonce) {
        val id = openSessionId ?: return@LaunchedEffect
        if (target.storedSessionId == null && armed == target.nonce) temps?.adopt(target.nonce, gateway, target.profile, id)
    }
    var lastOpen by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(gateway, openSessionId) {
        val before = lastOpen
        lastOpen = openSessionId?.let { gateway to it }
        if (before != null && before.second != openSessionId) {
            val outcome = temps?.leave(target.gateway.gatewayUrl.takeIf { it.value == before.first } ?: return@LaunchedEffect, before.second)
            if (outcome == TemporaryLeave.KeptAfterFailure) keptNote = true
            tabsStore?.takeIf { outcome == TemporaryLeave.Deleted }?.forget(before.first, before.second)
        }
    }
    // Ones a closed app left behind go the next time this gateway opens.
    LaunchedEffect(gateway) { temps?.sweep(target.gateway.gatewayUrl, except = openSessionId) }
    val temporary = openSessionId?.let { id -> tempChats.any { it.gateway == gateway && it.sessionId == id } } == true ||
        (target.storedSessionId == null && armed == target.nonce)

    // A fresh chat after a pause: checked when the app comes back, once the open chat's history says when it was last used.
    var checkPause by remember { mutableIntStateOf(1) }
    var pausedFrom by remember { mutableStateOf<ChatTab?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { checkPause++ }
    val latestState by rememberUpdatedState(chatState)
    val latestTarget by rememberUpdatedState(target)
    LaunchedEffect(checkPause, settings.freshAfterPauseMinutes) {
        val minutes = settings.freshAfterPauseMinutes
        if (minutes <= 0) return@LaunchedEffect
        val opened = latestTarget
        if (opened.storedSessionId == null) return@LaunchedEffect
        // The history comes in after the chat opens; give it a little while, then decide on what's there.
        withTimeoutOrNull(PAUSE_WAIT_MS) {
            while (!latestState.historyLoaded) delay(200)
        }
        if (latestTarget != opened) return@LaunchedEffect
        val state = latestState
        if (freshAfterPause(minutes, lastActivityAt(state), Clock.System.now().toEpochMilliseconds(), running = state.running)) {
            pausedFrom = ChatTab(gateway, opened.profile, opened.storedSessionId, title)
            navigation.newChat()
        }
    }
    LaunchedEffect(pausedFrom) {
        if (pausedFrom != null) {
            delay(PAUSE_NOTE_MS)
            pausedFrom = null
        }
    }

    // A private profile's open chat is let go when the phone locks: a new, empty chat takes its place.
    val guard = remember { koinOrNull<PrivateProfilesGuard>() }
    LaunchedEffect(guard) {
        if (guard == null) return@LaunchedEffect
        ScreenLockSignal.locks.collect {
            val open = latestTarget
            if (guard.isPrivate(open.profile ?: chatsProfile) && (open.storedSessionId != null || latestState.hasConversation)) navigation.newChat()
        }
    }

    val tabs by (tabsStore?.tabs ?: MutableStateFlow(emptyList())).collectAsState()
    Column(Modifier.fillMaxSize()) {
        if (settings.chatTabs && tabs.isNotEmpty()) {
            ChatTabsStrip(tabs.filter { it.gateway == gateway }, openSessionId, onOpen = navigation.openTab, onClose = { tab ->
                scope.launch { tabsStore?.close(tab) }
            }, onMove = { tab, index -> scope.launch { tabsStore?.move(tab, index) } }, onNew = navigation.newChat)
        }
        if (target.storedSessionId == null && openSessionId == null && temps != null && !chatState.hasConversation && target.bot == null) {
            TemporaryToggle(on = armed == target.nonce, onChange = { temps.arm(target.nonce, it) })
        } else if (temporary) {
            Note(Lucide.Timer, stringResource(Res.string.chats3_temporary_banner))
        }
        // Incognito: a temporary chat the agent's memory is also kept out of (memorybots/IncognitoChatRow.kt).
        dev.hermeskotlin.ui.memorybots.IncognitoChatRow(
            target.gateway.gatewayUrl, target.profile, target.nonce,
            newChat = target.storedSessionId == null && !chatState.hasConversation && target.bot == null,
            temporaryArmed = armed == target.nonce, openSessionId = openSessionId,
        )
        if (keptNote) Note(Lucide.Timer, stringResource(Res.string.chats3_temporary_kept), onClose = { keptNote = false })
        pausedFrom?.let { from ->
            Note(Lucide.Clock, stringResource(Res.string.chats3_fresh_after_pause), action = stringResource(Res.string.chats3_fresh_back)) {
                pausedFrom = null
                navigation.openTab(from)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val rail = settings.sessionRail && maxWidth >= RAIL_FROM
            Row(Modifier.fillMaxSize()) {
                if (rail) SessionRail(railChats, railStatuses, openSessionId, onOpen = { chat ->
                    navigation.openTab(ChatTab(gateway, chatsProfile, chat.id, chat.displayTitle))
                }, onNew = navigation.newChat)
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        }
    }
    Chats3BriefHost()
}

private const val PAUSE_WAIT_MS = 8_000L
private const val PAUSE_NOTE_MS = 8_000L
private val RAIL_FROM = 640.dp

@Composable
private fun TemporaryToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    var info by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Timer, contentDescription = null, tint = Theme[colors][if (on) accent else textMuted], modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.chats3_temporary_toggle), style = Theme[typography][bodySmall], color = Theme[colors][text])
            if (on) Text(stringResource(Res.string.chats3_temporary_explained), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
        Switch(on)
    }
}

@Composable
private fun Note(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String, action: String? = null, onClose: (() -> Unit)? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface2]).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
        if (action != null) Button(action, onClick = onAction, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        if (onClose != null) IconButton(Lucide.X, contentDescription = stringResource(Res.string.chats3_close), onClick = onClose, iconSize = 14.dp)
    }
}

/** The tabs: each chat's name, × to take it off the strip (it stays on the gateway), a long press and drag to move it. */
@Composable
private fun ChatTabsStrip(
    tabs: List<ChatTab>,
    openSessionId: String?,
    onOpen: (ChatTab) -> Unit,
    onClose: (ChatTab) -> Unit,
    onMove: (ChatTab, Int) -> Unit,
    onNew: () -> Unit,
) {
    val untitled = stringResource(Res.string.chats3_saved_untitled)
    Row(
        Modifier.fillMaxWidth().height(if (isDesktop) 34.dp else 40.dp).background(Theme[colors][surface]).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = tab.sessionId == openSessionId
            var drag by remember(tab) { mutableFloatStateOf(0f) }
            Row(
                Modifier.widthIn(max = 200.dp)
                    .background(if (selected) Theme[colors][surface2] else Color.Transparent, RoundedCornerShape(8.dp))
                    .border(1.dp, if (selected) Theme[colors][stroke] else Color.Transparent, RoundedCornerShape(8.dp))
                    .pointerInput(tab, index) {
                        detectDragGesturesAfterLongPress(
                            onDragEnd = {
                                val steps = (drag / TAB_STEP_PX).toInt()
                                if (steps != 0) onMove(tab, index + steps)
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f },
                        ) { change, amount ->
                            change.consume()
                            drag += amount.x
                        }
                    }
                    .clickable { onOpen(tab) }
                    .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tab.title?.takeIf { it.isNotBlank() }?.let(::titleWithoutTags) ?: untitled,
                    style = Theme[typography][caption],
                    color = Theme[colors][if (selected) text else textSecondary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.chats3_close_tab), onClick = { onClose(tab) }, iconSize = 12.dp, modifier = Modifier.size(28.dp))
            }
        }
        IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.chats3_new_tab), onClick = onNew, iconSize = 14.dp, modifier = Modifier.size(30.dp))
    }
}

private const val TAB_STEP_PX = 120f

/**
 * A narrow rail of chat avatars beside the open chat, for one-tap switching: pinned chats first, then the newest,
 * each a square with its first letter and a dot when it's working, waiting or has a new reply.
 */
@Composable
private fun SessionRail(chats: List<SessionSummary>, statuses: Map<String, RowStatus>, openSessionId: String?, onOpen: (SessionSummary) -> Unit, onNew: () -> Unit) {
    val shown = remember(chats) { (chats.filter { it.pinned } + chats.filterNot { it.pinned }).filterNot { it.archived }.take(RAIL_CHATS) }
    Column(
        Modifier.width(RAIL_WIDTH).fillMaxHeight().background(Theme[colors][surface]).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.chats3_new_tab), onClick = onNew, iconSize = 16.dp, modifier = Modifier.size(40.dp))
        if (shown.isEmpty()) {
            Text(stringResource(Res.string.chats3_rail_empty), style = Theme[typography][caption].copy(fontSize = 10.sp), color = Theme[colors][textMuted], textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
        }
        LazyColumn(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            items(shown, key = { it.id }) { chat ->
                val status = statuses[chat.id]
                val selected = chat.id == openSessionId
                Column(
                    Modifier.width(RAIL_WIDTH).clickable { onOpen(chat) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Box(
                            Modifier.size(30.dp).background(Theme[colors][if (selected) accent else surface2], RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(railInitial(chat.displayTitle), style = Theme[typography][label], color = Theme[colors][if (selected) onAccent else text])
                        }
                        val dot = when {
                            status?.waiting != null -> Theme[colors][warning]
                            status?.running == true -> Theme[colors][accent]
                            status?.newReply == true -> Theme[colors][success]
                            else -> null
                        }
                        if (dot != null) Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(dot, CircleShape))
                    }
                    Text(
                        titleWithoutTags(chat.displayTitle),
                        style = Theme[typography][caption].copy(fontSize = 9.sp, lineHeight = 11.sp),
                        color = Theme[colors][textSecondary],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 3.dp),
                    )
                }
            }
        }
    }
}

/** A chat's letter on the rail: the first letter or digit of its title. */
internal fun railInitial(title: String): String = title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"

private const val RAIL_CHATS = 40
private val RAIL_WIDTH = 56.dp
