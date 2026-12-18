package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.lazy.itemsIndexed
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.tintLilac
import dev.hermeskotlin.designsystem.tintPeriwinkle
import dev.hermeskotlin.designsystem.tintSilver
import dev.hermeskotlin.designsystem.tintSky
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
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.List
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
import dev.hermeskotlin.core.files4.chatFiles4Merge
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
    /** The stored chat, for reading older files from the gateway on a tap; null for a chat not stored yet. */
    sessionId: String? = null,
) {
    val media = koinInject<MediaApi>()
    var grid by rememberSaveable { mutableStateOf(false) }
    val older = rememberChatFiles4Older(gateway, profile, sessionId, cwd)
    val thumbnails = remember(gateway, profile, sessionId) { ChatFiles4Thumbnails() }
    var scope by rememberSaveable { mutableStateOf(initialScope) }
    var viewing by remember { mutableStateOf<GatewayFile?>(null) }
    val thisChat = stringResource(Res.string.portmedia_files_this_chat)
    val allChats = stringResource(Res.string.portmedia_files_all_chats)
    Dialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = viewing == null, onBack = onDismiss)
        FolderPageFrame {
            SubpageHeader(stringResource(Res.string.portmedia_files_title), onBack = onDismiss)
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SegmentedControl(
                    options = ChatFilesScope.entries,
                    selected = scope,
                    onSelect = { scope = it },
                    optionLabel = { if (it == ChatFilesScope.ThisChat) thisChat else allChats },
                    optionIcon = { if (it == ChatFilesScope.ThisChat) Lucide.Files else Lucide.Library },
                    modifier = Modifier.weight(1f),
                )
                // List or grid, for this chat's files (upstream PR #690's grid).
                if (scope == ChatFilesScope.ThisChat) {
                    IconButton(
                        if (grid) Lucide.List else Lucide.LayoutGrid,
                        contentDescription = stringResource(if (grid) Res.string.files4_files_as_list else Res.string.files4_files_as_grid),
                        onClick = { grid = !grid },
                    )
                }
            }
            when (scope) {
                ChatFilesScope.ThisChat -> ThisChatFiles(
                    messages, cwd, onOpen = { viewing = it }, modifier = Modifier.weight(1f).fillMaxWidth(),
                    older = older, grid = grid, thumbnails = thumbnails,
                    loadThumbnail = { file -> chatFiles4Thumbnail(media.download(gateway, file.path, profile)) },
                )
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
private fun ThisChatFiles(
    messages: List<ChatMessage>,
    cwd: String?,
    onOpen: (GatewayFile) -> Unit,
    modifier: Modifier,
    older: ChatFiles4OlderState? = null,
    grid: Boolean = false,
    thumbnails: ChatFiles4Thumbnails = remember { ChatFiles4Thumbnails() },
    loadThumbnail: suspend (GatewayFile) -> androidx.compose.ui.graphics.ImageBitmap? = { null },
) {
    // The transcript's files, newest first, then older ones read on a tap (core files4/ChatFiles4History.kt).
    val live = remember(messages, cwd) { runCatching { documentsOf(messages, cwd) }.getOrDefault(emptyList()).asReversed() }
    val olderFound = older?.found
    val documents = remember(live, olderFound) { chatFiles4Merge(live, olderFound?.documents.orEmpty()) }
    val produced = remember(documents) { documents.filter { it.origin == DocumentOrigin.Produced } }
    val sent = remember(documents) { documents.filter { it.origin == DocumentOrigin.Sent } }
    val footer: @Composable () -> Unit = {
        ChatFiles4Footer(available = older != null, older = olderFound, loading = older?.loading == true, onMore = { older?.more(live) })
    }
    if (documents.isEmpty()) {
        Column(modifier) {
            EmptyState(Lucide.Files, stringResource(Res.string.portmedia_files_none), stringResource(Res.string.portmedia_files_none_detail))
            footer()
        }
        return
    }
    if (grid) {
        ChatFiles4Grid(documents, thumbnails, loadThumbnail, onOpen, modifier, footer)
        return
    }
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        if (produced.isNotEmpty()) {
            item(key = "h-produced") { SectionLabel(stringResource(Res.string.portmedia_files_from_agent), produced.size) }
            itemsIndexed(produced, key = { _, it -> "p:" + (it.file?.path ?: it.name) }) { i, it ->
                DocumentRow(it, null, onOpen, first = i == 0, last = i == produced.lastIndex)
            }
        }
        if (sent.isNotEmpty()) {
            item(key = "h-sent") { SectionLabel(stringResource(Res.string.portmedia_files_from_you), sent.size) }
            itemsIndexed(sent, key = { _, it -> "s:" + (it.file?.path ?: it.name) }) { i, it ->
                DocumentRow(it, null, onOpen, first = i == 0, last = i == sent.lastIndex)
            }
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
        item(key = "older") { footer() }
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
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 10.dp),
                    )
                }
                itemsIndexed(items, key = { _, it -> "${it.sessionId}|${it.document?.file?.path ?: it.link}" }) { i, item ->
                    val document = item.document
                    val first = i == 0
                    val last = i == items.lastIndex
                    if (document != null) {
                        DocumentRow(document, item, onOpen, onOpenChat, first, last)
                    } else {
                        LinkRow(item, onClick = { runCatching { uriHandler.openUri(item.link.orEmpty()) } }, onOpenChat, first, last)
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
    // Sentence case at the page's 24dp edge, its count in gold, over a glass card of rows.
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(heading, style = Theme[typography][label], color = Theme[colors][textTertiary])
        Text(count.toString(), style = Theme[typography][label], color = Theme[colors][accentText])
    }
}

@Composable
private fun DocumentRow(
    document: SessionDocument,
    item: LibraryItem?,
    onOpen: (GatewayFile) -> Unit,
    onOpenChat: ((String, String) -> Unit)? = null,
    first: Boolean = true,
    last: Boolean = true,
) {
    val file = document.file
    val icon = when {
        document.isImage -> Lucide.ImageIcon
        document.name.substringAfterLast('.', "").lowercase() in setOf("md", "txt", "pdf", "doc", "docx", "html", "csv") -> Lucide.FileText
        else -> Lucide.File
    }
    EntryRow(
        icon = icon,
        tint = Theme[colors][
            when {
                document.isImage -> tintLilac
                icon == Lucide.FileText -> tintPeriwinkle
                else -> tintSilver
            },
        ],
        first = first,
        last = last,
        title = document.name,
        subtitle = item?.chatTitle ?: file?.folder,
        enabled = file != null,
        onClick = { file?.let(onOpen) },
        onSubtitle = item?.let { i -> onOpenChat?.let { open -> { open(i.sessionId, i.chatTitle) } } },
    )
}

@Composable
private fun LinkRow(item: LibraryItem, onClick: () -> Unit, onOpenChat: (String, String) -> Unit, first: Boolean = true, last: Boolean = true) {
    val link = item.link.orEmpty()
    EntryRow(
        icon = Lucide.Link,
        tint = Theme[colors][tintSky],
        first = first,
        last = last,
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
    tint: androidx.compose.ui.graphics.Color,
    first: Boolean,
    last: Boolean,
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
            .lunaSegment(first, last)
            .heightIn(min = PageRowHeight)
            .handCursor()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = LunaSheetRowEdge, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, if (enabled) tint else Theme[colors][tintSilver])
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = Theme[typography][body],
                color = if (enabled) Theme[colors][textColor] else Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            subtitle?.let {
                Text(
                    it,
                    style = Theme[typography][bodySmall],
                    color = if (onSubtitle != null) Theme[colors][accentText] else Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (onSubtitle != null) Modifier.handCursor().clickable(onClick = onSubtitle) else Modifier,
                )
            }
        }
    }
}
