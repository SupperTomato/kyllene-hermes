package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessagesSquare
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chatnav4.SideChatLink
import dev.hermeskotlin.core.chatnav4.SideChatLinkStore
import dev.hermeskotlin.core.chatnav4.sideChatQuote
import dev.hermeskotlin.core.chatnav4.sideChatsOf
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Side chats in the app (chatnav4, R4-1-20): "Side chat about this" on a reply starts a new chat with the reply quoted
 * in its composer; once its first message makes it a chat, it is linked to the chat it came from (on this device),
 * kept out of the chat list, shown as a chip at the top of that chat, and has a "Back to …" chip of its own.
 */

internal fun sideChatStoreOrNull(): SideChatLinkStore? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SideChatLinkStore>() }.getOrNull()

/** A side chat asked for and not yet made: the chat it is about, and the chats that already were when it was asked. */
data class SideChatStart(val parentId: String, val parentTitle: String?, val quote: String, val known: Set<String>)

/**
 * What a chat opening means for a side chat being started: still waiting (a new chat, not sent yet), dropped (back to
 * the parent or on to a chat that already was), or made (a chat that didn't exist before: link it). Returns the start
 * still waiting, and the link to make.
 */
fun sideChatOpened(start: SideChatStart?, openedId: String?, now: Long): Pair<SideChatStart?, Pair<String, SideChatLink>?> = when {
    start == null -> null to null
    openedId == null -> start to null
    openedId == start.parentId || openedId in start.known -> null to null
    else -> null to (openedId to SideChatLink(start.parentId, start.parentTitle, start.quote.take(160), now))
}

/** The side chat being started, held across chats while its new chat waits for its first message. */
class SideChatStarts {
    var pending: SideChatStart? = null
}

/** [rows] without the side chats: they are reached from the chat they came from, not from the list. */
@Composable
fun withoutSideChats(rows: List<SessionSummary>): List<SessionSummary> {
    val store = remember { sideChatStoreOrNull() } ?: return rows
    LaunchedEffect(store) { store.load() }
    val links by store.links.collectAsState()
    if (links.isEmpty()) return rows
    return remember(rows, links) { rows.filter { it.id !in links } }
}

/** "Side chat about this" for a reply's menu ([text] is the reply), where the chat screen has a host and a chat. */
@Composable
internal fun sideChatReplyItems(text: String): List<RowMenuItem> {
    val host = LocalChatNav4Host.current ?: return emptyList()
    if (host.openId == null || text.isBlank()) return emptyList()
    val label = stringResource(Res.string.port4_chatnav4_side_start)
    return listOf(RowMenuItem(label, Lucide.MessagesSquare) { host.startSideChat(text) })
}

/** Starts a side chat about [text] from the open chat. */
fun ChatNav4Host.startSideChat(text: String) {
    val parent = openId ?: return
    val (rows, _) = listed()
    sideChats.pending = SideChatStart(parent, rows.firstOrNull { it.id == parent }?.displayTitle, text.trim(), rows.mapTo(HashSet()) { it.id })
    newChat(sideChatQuote(text))
}

/** Links the side chat being started once its chat exists ([openId] is the chat open now). */
@Composable
internal fun SideChatLinker(starts: SideChatStarts, openId: String?, clock: () -> Long) {
    LaunchedEffect(openId) {
        val (still, link) = sideChatOpened(starts.pending, openId, clock())
        starts.pending = still
        if (link != null) sideChatStoreOrNull()?.link(link.first, link.second)
    }
}

/**
 * The chips at the top of a chat: in a side chat, the way back to the chat it came from; in a chat with side chats,
 * one chip each (newest first). Returns whether any showed, so what else sits at the top makes room.
 */
@Composable
internal fun SideChatStrip(host: ChatNav4Host, top: Dp): Boolean {
    val openId = host.openId ?: return false
    val store = remember { sideChatStoreOrNull() } ?: return false
    LaunchedEffect(store) { store.load() }
    val links by store.links.collectAsState()
    val back = links[openId]
    val children = remember(links, openId) { sideChatsOf(links, openId) }
    if (back == null && children.isEmpty()) return false
    val titles = remember(children) { host.listed().first.associate { it.id to it.displayTitle } }
    val parentFallback = stringResource(Res.string.port4_chatnav4_side_parent)
    val untitled = stringResource(Res.string.port4_chatnav4_side_untitled)
    SideChatChipRow(
        backTitle = back?.let { it.parentTitle ?: titles[it.parentId] ?: parentFallback },
        children = children.map { (id, link) -> id to (titles[id] ?: link.quote.lineSequence().firstOrNull()?.take(40)?.takeIf(String::isNotBlank) ?: untitled) },
        top = top,
        onBack = { back?.let { host.openChat(it.parentId, it.parentTitle) } },
        onOpen = { id -> host.openChat(id, titles[id]) },
    )
    return true
}

/** The strip as drawn, from plain data (snapshots draw this): the way back first, then each side chat by its title. */
@Composable
internal fun SideChatChipRow(backTitle: String?, children: List<Pair<String, String>>, top: Dp, onBack: () -> Unit, onOpen: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = top + 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (backTitle != null) SideChatChip(Lucide.ArrowLeft, stringResource(Res.string.port4_chatnav4_side_back, backTitle), strong = true, onClick = onBack)
        children.forEach { (id, title) -> SideChatChip(Lucide.CornerDownRight, title, strong = false) { onOpen(id) } }
    }
}

@Composable
private fun SideChatChip(icon: ImageVector, words: String, strong: Boolean, onClick: () -> Unit) {
    val ink = Theme[colors][if (strong) accentText else textSecondary]
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .widthIn(max = 240.dp)
            .clip(CircleShape)
            // On the ground first: the chat's lines run under the strip.
            .background(Theme[colors][background], CircleShape)
            .background(Theme[colors][if (strong) accentSoft else surface2], CircleShape)
            .border(1.dp, Theme[colors][if (strong) accentStroke else strokeStrong], CircleShape)
            .handCursor()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
