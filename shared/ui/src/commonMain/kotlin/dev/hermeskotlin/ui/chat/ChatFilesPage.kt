package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Files
import com.composables.icons.lucide.Image as ImageIcon
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatOutputsLibrary
import dev.hermeskotlin.core.chat.DocumentOrigin
import dev.hermeskotlin.core.chat.LibraryContents
import dev.hermeskotlin.core.chat.LibraryItem
import dev.hermeskotlin.core.chat.SessionDocument
import dev.hermeskotlin.core.chat.documentsOf
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PageRowHeight
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.ListSkeleton
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Which files the page lists: this chat's, sent and delivered, or what the agent made across the recent chats. */
internal enum class ChatFilesScope { ThisChat, AllChats }

/**
 * The files a chat has carried, from the chat menu (the Documents sheet): what the agent delivered, then what the
 * person sent, newest first, worked out from the open transcript and stored nowhere. All chats is the Library: the
 * files and links the agent produced across the recent chats, read from their transcripts on the gateway. A file
 * is fetched only when opened, in the same viewer a delivered file opens in; a link opens in the browser.
 */
@Composable
internal fun ChatFilesPage(
    gateway: GatewayUrl,
    profile: String?,
    messages: List<ChatMessage>,
    /** The chat's folder, where a file the prompt named relatively is looked for. */
    cwd: String?,
    onOpenChat: (sessionId: String, title: String) -> Unit,
    onDismiss: () -> Unit,
    initialScope: ChatFilesScope = ChatFilesScope.ThisChat,
) {
    val media = koinInject<MediaApi>()
    var scope by rememberSaveable { mutableStateOf(initialScope) }
    var viewing by remember { mutableStateOf<GatewayFile?>(null) }
    val thisChat = stringResource(Res.string.portmedia_files_this_chat)
    val allChats = stringResource(Res.string.portmedia_files_all_chats)
    Dialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = viewing == null, onBack = onDismiss)
        FolderPageFrame {
            SubpageHeader(stringResource(Res.string.portmedia_files_title), onBack = onDismiss)
            SegmentedControl(
                options = ChatFilesScope.entries,
                selected = scope,
                onSelect = { scope = it },
                optionLabel = { if (it == ChatFilesScope.ThisChat) thisChat else allChats },
                optionIcon = { if (it == ChatFilesScope.ThisChat) Lucide.Files else Lucide.Library },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
            when (scope) {
                ChatFilesScope.ThisChat -> ThisChatFiles(messages, cwd, onOpen = { viewing = it }, modifier = Modifier.weight(1f).fillMaxWidth())
                ChatFilesScope.AllChats -> LibraryFiles(
                    gateway, profile,
                    onOpen = { viewing = it },
                    onOpenChat = { id, title -> onDismiss(); onOpenChat(id, title) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
        viewing?.let { open ->
            GatewayFileViewer(
                open,
                onDismiss = { viewing = null },
                load = { media.fileLoad(gateway, it, profile) },
                download = { media.fileDownload(gateway, it, profile) },
                saver = remember(media, gateway, profile) { media.fileSaver(gateway, profile) },
            )
        }
    }
}

@Composable
private fun ThisChatFiles(messages: List<ChatMessage>, cwd: String?, onOpen: (GatewayFile) -> Unit, modifier: Modifier) {
    val documents = remember(messages, cwd) { documentsOf(messages, cwd) }
    val produced = remember(documents) { documents.filter { it.origin == DocumentOrigin.Produced }.asReversed() }
    val sent = remember(documents) { documents.filter { it.origin == DocumentOrigin.Sent }.asReversed() }
    if (documents.isEmpty()) {
        Column(modifier) {
            EmptyState(Lucide.Files, stringResource(Res.string.portmedia_files_none), stringResource(Res.string.portmedia_files_none_detail))
        }
        return
    }
    LazyColumn(modifier) {
        if (produced.isNotEmpty()) {
            item(key = "h-produced") { SectionLabel(stringResource(Res.string.portmedia_files_from_agent), produced.size) }
            items(produced, key = { "p:" + (it.file?.path ?: it.name) }) { DocumentRow(it, null, onOpen) }
        }
        if (sent.isNotEmpty()) {
            item(key = "h-sent") { SectionLabel(stringResource(Res.string.portmedia_files_from_you), sent.size) }
            items(sent, key = { "s:" + (it.file?.path ?: it.name) }) { DocumentRow(it, null, onOpen) }
        }
        if (documents.any { it.file == null }) {
            item(key = "note") {
                Text(
                    stringResource(Res.string.portmedia_files_unopenable),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryFiles(
    gateway: GatewayUrl,
    profile: String?,
    onOpen: (GatewayFile) -> Unit,
    onOpenChat: (String, String) -> Unit,
    modifier: Modifier,
) {
    val library = koinInject<ChatOutputsLibrary>()
    val uriHandler = LocalUriHandler.current
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(gateway, profile) { mutableStateOf<ApiResult<LibraryContents>?>(null) }
    LaunchedEffect(gateway, profile, attempt) {
        result = null
        result = library.collect(gateway, profile)
    }
    when (val read = result) {
        null -> Column(modifier) { ListSkeleton() }
        is ApiResult.Success -> {
            val items = read.value.items
            if (items.isEmpty()) {
                Column(modifier) {
                    EmptyState(Lucide.Library, stringResource(Res.string.portmedia_library_none), stringResource(Res.string.portmedia_library_none_detail))
                }
                return
            }
            LazyColumn(modifier) {
                item(key = "summary") {
                    Text(
                        stringResource(Res.string.portmedia_library_summary, read.value.chatsRead),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                items(items, key = { "${it.sessionId}|${it.document?.file?.path ?: it.link}" }) { item ->
                    val document = item.document
                    if (document != null) {
                        DocumentRow(document, item, onOpen, onOpenChat)
                    } else {
                        LinkRow(item, onClick = { runCatching { uriHandler.openUri(item.link.orEmpty()) } }, onOpenChat)
                    }
                }
            }
        }
        else -> Column(modifier) {
            EmptyState(
                Lucide.CloudOff,
                stringResource(Res.string.portmedia_library_failed),
                (read as? ApiResult.Unavailable)?.message ?: (read as? ApiResult.Failed)?.message ?: stringResource(Res.string.portmedia_folder_offline),
                error = true,
            ) {
                Button(stringResource(Res.string.chat_retry), onClick = { attempt++ }, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            }
        }
    }
}

@Composable
private fun SectionLabel(heading: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(heading, style = Theme[typography][label], color = Theme[colors][textSecondary])
        Text(count.toString(), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun DocumentRow(
    document: SessionDocument,
    item: LibraryItem?,
    onOpen: (GatewayFile) -> Unit,
    onOpenChat: ((String, String) -> Unit)? = null,
) {
    val file = document.file
    val icon = when {
        document.isImage -> Lucide.ImageIcon
        document.name.substringAfterLast('.', "").lowercase() in setOf("md", "txt", "pdf", "doc", "docx", "html", "csv") -> Lucide.FileText
        else -> Lucide.File
    }
    EntryRow(
        icon = icon,
        title = document.name,
        subtitle = item?.chatTitle ?: file?.folder,
        enabled = file != null,
        onClick = { file?.let(onOpen) },
        onSubtitle = item?.let { i -> onOpenChat?.let { open -> { open(i.sessionId, i.chatTitle) } } },
    )
}

@Composable
private fun LinkRow(item: LibraryItem, onClick: () -> Unit, onOpenChat: (String, String) -> Unit) {
    val link = item.link.orEmpty()
    EntryRow(
        icon = Lucide.Link,
        title = link.substringAfter("://").removePrefix("www.").ifEmpty { link },
        subtitle = item.chatTitle,
        enabled = true,
        onClick = onClick,
        onSubtitle = { onOpenChat(item.sessionId, item.chatTitle) },
    )
}

@Composable
private fun EntryRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: () -> Unit,
    /** Opens the chat the item came from (the Library); null in a chat's own list. */
    onSubtitle: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = PageRowHeight)
            .handCursor()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = if (enabled) Theme[colors][accentText] else Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = Theme[typography][bodySmall],
                color = if (enabled) Theme[colors][textColor] else Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            subtitle?.let {
                Text(
                    it,
                    style = Theme[typography][caption],
                    color = if (onSubtitle != null) Theme[colors][accentText] else Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (onSubtitle != null) Modifier.handCursor().clickable(onClick = onSubtitle) else Modifier,
                )
            }
        }
    }
}
