package dev.hermeskotlin.ui.chats3

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Users
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chats3.AllProfilesChatsApi
import dev.hermeskotlin.core.chats3.AllProfilesFilter
import dev.hermeskotlin.core.chats3.AllProfilesState
import dev.hermeskotlin.core.chats3.CachedChatHit
import dev.hermeskotlin.core.chats3.CachedChatSearch
import dev.hermeskotlin.core.chats3.ProfiledChat
import dev.hermeskotlin.core.chats3.SavedMessage
import dev.hermeskotlin.core.chats3.SavedMessagesStore
import dev.hermeskotlin.core.chats3.allProfilesState
import dev.hermeskotlin.core.chats3.keeps
import dev.hermeskotlin.core.chats3.searchSavedMessages
import dev.hermeskotlin.core.chats3.searchSnippet
import dev.hermeskotlin.core.chats3.searchWords
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.profiles.ProfileRoster
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.relativeTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.ListNotice
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The chats3 pages the sidebar opens in place of its list. */
enum class Chats3Page { AllProfiles, Saved }

private inline fun <reified T : Any> koinOrNull(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

/**
 * Opens a chat of [profile] (a profile name): in the list's own profile as any of its chats, in another one as that
 * profile's chat (the way a bot's other chats open).
 */
class Chats3Opener(
    val activeProfile: String?,
    val openHere: (SessionSummary) -> Unit,
    val openInProfile: (Bot, String, String) -> Unit,
) {
    fun open(profile: String?, session: SessionSummary) {
        if (profile == null || profile == activeProfile) openHere(session)
        else openInProfile(Bot(name = profile), session.id, session.displayTitle)
    }
}

@Composable
internal fun Chats3PageView(
    page: Chats3Page,
    gateway: SavedGateway,
    profile: String?,
    roster: ProfileRoster?,
    opener: Chats3Opener,
    statuses: Map<String, dev.hermeskotlin.ui.sessions.RowStatus>,
    onBack: () -> Unit,
) {
    when (page) {
        Chats3Page.AllProfiles -> AllProfilesPage(gateway, roster, opener, statuses, onBack)
        Chats3Page.Saved -> SavedMessagesPage(gateway, profile, opener, onBack)
    }
}

/** Every profile's chats in one list, newest first, with each one's profile and state. */
@Composable
private fun AllProfilesPage(gateway: SavedGateway, roster: ProfileRoster?, opener: Chats3Opener, statuses: Map<String, dev.hermeskotlin.ui.sessions.RowStatus>, onBack: () -> Unit) {
    val api = remember { koinOrNull<AllProfilesChatsApi>() }
    val attention = remember { koinOrNull<AttentionTracker>() }
    val waiting by (attention?.waiting ?: MutableStateFlow(emptyMap())).collectAsState()
    var chats by remember(gateway.url) { mutableStateOf<List<ProfiledChat>?>(null) }
    var failed by remember(gateway.url) { mutableStateOf<List<String>>(emptyList()) }
    var error by remember(gateway.url) { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf(AllProfilesFilter.All) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(gateway.url, reload) {
        val read = api ?: return@LaunchedEffect
        error = null
        when (val result = read.list(gateway.gatewayUrl) { roster?.profiles?.map { it.name }.orEmpty() }) {
            is ApiResult.Success -> {
                chats = result.value.chats
                failed = result.value.failedProfiles
            }
            is ApiResult.Failed -> error = result.message
            is ApiResult.Unavailable -> error = result.message
            else -> error = ""
        }
    }
    val labels = remember(roster) { roster?.profiles?.associate { it.name to it.label }.orEmpty() }
    val stated = remember(chats, waiting, statuses) {
        chats.orEmpty().map {
            val status = statuses[it.session.id]
            it to allProfilesState(it, status?.running == true, waiting[it.session.id] != null || status?.waiting != null)
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubpageHeader(title = stringResource(Res.string.chats3_all_profiles), onBack = onBack, actions = {
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.chats3_refresh), onClick = { reload++ })
        })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (f in AllProfilesFilter.entries) {
                Chip(
                    text = stringResource(filterLabel(f)),
                    count = stated.count { (chat, state) -> f.keeps(chat, state) }.takeIf { f != AllProfilesFilter.All },
                    selected = filter == f,
                    onClick = { filter = f },
                )
            }
        }
        if (failed.isNotEmpty()) ListNotice(stringResource(Res.string.chats3_all_profiles_failed, failed.joinToString(", ") { labels[it] ?: it }))
        val shown = stated.filter { (chat, state) -> filter.keeps(chat, state) }
        when {
            chats == null && error == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
            error != null -> EmptyState(Lucide.CloudOff, stringResource(Res.string.chats3_all_profiles_error), error.orEmpty(), error = true) {
                Button(stringResource(Res.string.chats3_refresh), onClick = { reload++ }, variant = ButtonVariant.Secondary)
            }
            shown.isEmpty() -> ListNotice(stringResource(Res.string.chats3_all_profiles_empty))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.first.key }) { (chat, state) ->
                    AllProfilesRow(chat, labels[chat.profile] ?: chat.profile, state) { opener.open(chat.profile, chat.session) }
                }
            }
        }
    }
}

private fun filterLabel(filter: AllProfilesFilter) = when (filter) {
    AllProfilesFilter.All -> Res.string.chats3_filter_all
    AllProfilesFilter.Active -> Res.string.chats3_filter_active
    AllProfilesFilter.Unread -> Res.string.chats3_filter_unread
}

@Composable
private fun AllProfilesRow(chat: ProfiledChat, profileLabel: String, state: AllProfilesState, onOpen: () -> Unit) {
    val (word, tone) = when (state) {
        AllProfilesState.Working -> Res.string.chats3_state_working to Theme[colors][accent]
        AllProfilesState.NeedsYou -> Res.string.chats3_state_needs_you to Theme[colors][warning]
        AllProfilesState.NewReply -> Res.string.chats3_state_new_reply to Theme[colors][success]
        AllProfilesState.Ready -> Res.string.chats3_state_ready to Theme[colors][textMuted]
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (state == AllProfilesState.Ready) Color.Transparent else tone, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(chat.session.displayTitle, style = Theme[typography][body], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileBadge(profileLabel)
                Text(stringResource(word), style = Theme[typography][caption], color = tone, maxLines = 1)
            }
        }
        Text(relativeTime(chat.session.activityAt), style = Theme[typography][caption], color = Theme[colors][textMuted], maxLines = 1)
    }
}

@Composable
internal fun ProfileBadge(label: String) {
    Text(
        label,
        style = Theme[typography][caption],
        color = Theme[colors][textSecondary],
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(Theme[colors][surface2], RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** The saved messages of this gateway: each with its chat and age, opening to its whole text. */
@Composable
private fun SavedMessagesPage(gateway: SavedGateway, profile: String?, opener: Chats3Opener, onBack: () -> Unit) {
    val store = remember { koinOrNull<SavedMessagesStore>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(store) { store?.load() }
    val all by (store?.saved ?: MutableStateFlow(emptyList())).collectAsState()
    val mine = all.filter { it.gateway == gateway.gatewayUrl.value }
    var shown by remember { mutableStateOf<SavedMessage?>(null) }
    var removed by remember { mutableStateOf<SavedMessage?>(null) }
    LaunchedEffect(removed) {
        if (removed != null) {
            delay(5_000)
            removed = null
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SubpageHeader(title = stringResource(Res.string.chats3_saved), onBack = onBack, subtitle = stringResource(Res.string.chats3_saved_detail))
            if (mine.isEmpty()) {
                EmptyState(Lucide.Bookmark, stringResource(Res.string.chats3_saved_empty), stringResource(Res.string.chats3_saved_empty_detail))
            } else LazyColumn(Modifier.fillMaxSize()) {
                items(mine, key = { it.id }) { saved -> SavedRow(saved) { shown = saved } }
            }
        }
        removed?.let { gone ->
            Toast(
                stringResource(Res.string.chats3_saved_removed),
                modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp),
                actionLabel = stringResource(Res.string.chats3_undo),
                onAction = {
                    removed = null
                    scope.launch { store?.restore(gone) }
                },
            )
        }
    }
    SavedMessageDialog(
        shown,
        onDismiss = { shown = null },
        onOpen = { saved ->
            shown = null
            opener.open(saved.profile ?: profile, SessionSummary(saved.sessionId, title = saved.chatTitle))
        },
        onRemove = { saved ->
            shown = null
            scope.launch { removed = store?.remove(saved.id) }
        },
    )
}

@Composable
private fun SavedRow(saved: SavedMessage, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                saved.chatTitle?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.chats3_saved_untitled),
                style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text("·", style = Theme[typography][caption], color = Theme[colors][textMuted])
            Text(relativeTime(saved.savedAt / 1000.0), style = Theme[typography][caption], color = Theme[colors][textMuted], maxLines = 1)
        }
        Text(saved.text.trim(), style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** A saved message's whole text, with Open in chat, Copy and Remove. */
@Composable
private fun SavedMessageDialog(saved: SavedMessage?, onDismiss: () -> Unit, onOpen: (SavedMessage) -> Unit, onRemove: (SavedMessage) -> Unit) {
    var last by remember { mutableStateOf(saved) }
    if (saved != null) last = saved
    val shown = last ?: return
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    Dialog(
        visible = saved != null,
        onDismissRequest = onDismiss,
        title = shown.chatTitle?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.chats3_saved_untitled),
        actions = {
            Button(stringResource(Res.string.chats3_remove), onClick = { onRemove(shown) }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.chats3_copy), onClick = { clipboard.setText(AnnotatedString(shown.text)) }, variant = ButtonVariant.Secondary)
            Button(stringResource(Res.string.chats3_open_in_chat), onClick = { onOpen(shown) })
        },
    ) {
        SelectionContainer(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Text(shown.text, style = Theme[typography][body], color = Theme[colors][text])
        }
    }
}

/**
 * Over the sidebar's search results: saved messages that match, and (when the gateway's search couldn't answer, or
 * always while it's out of reach) matches in the chats kept on this device.
 */
@Composable
internal fun Chats3SearchExtras(gateway: SavedGateway, profile: String?, query: String, gatewayFailed: Boolean, opener: Chats3Opener) {
    val words = searchWords(query)
    if (query.trim().length < 2) return
    val saved = remember { koinOrNull<SavedMessagesStore>() }
    val search = remember { koinOrNull<CachedChatSearch>() }
    val all by (saved?.saved ?: MutableStateFlow(emptyList())).collectAsState()
    LaunchedEffect(saved) { saved?.load() }
    val savedHits = remember(all, query) { searchSavedMessages(all, gateway.gatewayUrl.value, query).take(5) }
    var local by remember(gateway.url, profile) { mutableStateOf<List<CachedChatHit>>(emptyList()) }
    LaunchedEffect(query, gatewayFailed, gateway.url, profile) {
        local = emptyList()
        if (!gatewayFailed || search == null) return@LaunchedEffect
        delay(250)
        local = search.search(gateway.gatewayUrl, profile, query)
    }
    if (savedHits.isEmpty() && local.isEmpty()) return
    Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
        if (savedHits.isNotEmpty()) {
            SectionTitle(Lucide.Bookmark, stringResource(Res.string.chats3_search_saved))
            savedHits.forEach { hit ->
                HitRow(hit.chatTitle, searchSnippet(hit.text, words) ?: hit.preview) {
                    opener.open(hit.profile ?: profile, SessionSummary(hit.sessionId, title = hit.chatTitle))
                }
            }
        }
        if (local.isNotEmpty()) {
            SectionTitle(Lucide.HardDrive, stringResource(Res.string.chats3_search_on_device))
            local.forEach { hit ->
                HitRow(hit.title, hit.snippet) { opener.open(profile, SessionSummary(hit.sessionId, title = hit.title)) }
            }
        }
    }
}

@Composable
private fun SectionTitle(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textMuted], modifier = Modifier.size(12.dp))
        Text(label, style = Theme[typography][caption], color = Theme[colors][textMuted])
    }
}

@Composable
private fun HitRow(title: String?, snippet: String, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.chats3_saved_untitled), style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(snippet, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The chips over the chat list that open this port's pages: every profile's chats (where there's more than one
 * profile) and the saved messages (once there are any).
 */
@Composable
internal fun Chats3ListEntries(gateway: SavedGateway, roster: ProfileRoster?, onOpen: (Chats3Page) -> Unit) {
    val saved = remember { koinOrNull<SavedMessagesStore>() }
    LaunchedEffect(saved) { saved?.load() }
    val all by (saved?.saved ?: MutableStateFlow(emptyList())).collectAsState()
    val savedCount = all.count { it.gateway == gateway.gatewayUrl.value }
    val profiles = roster?.profiles?.size ?: 0
    if (profiles < 2 && savedCount == 0) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 6.dp, end = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (profiles >= 2) Chip(text = stringResource(Res.string.chats3_all_profiles), selected = false, onClick = { onOpen(Chats3Page.AllProfiles) })
        if (savedCount > 0) Chip(text = stringResource(Res.string.chats3_saved), count = savedCount, selected = false, onClick = { onOpen(Chats3Page.Saved) })
    }
}

/** The Users icon for the all-profiles entry, where a menu wants one. */
val Chats3AllProfilesIcon get() = Lucide.Users
