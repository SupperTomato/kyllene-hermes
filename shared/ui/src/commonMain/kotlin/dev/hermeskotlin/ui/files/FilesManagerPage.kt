package dev.hermeskotlin.ui.files

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.clip

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.File
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderInput
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Upload
import com.composeunstyled.DropdownMenuPanelScope
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.files.FilesManagerApi
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PageRowHeight
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.chat.FolderBrowserState
import dev.hermeskotlin.ui.chat.FolderPageFrame
import dev.hermeskotlin.ui.chat.GatewayFileViewer
import dev.hermeskotlin.ui.chat.WorkingFolderPicker
import dev.hermeskotlin.ui.chat.fileDownload
import dev.hermeskotlin.ui.chat.fileLoad
import dev.hermeskotlin.ui.chat.fileSaver
import dev.hermeskotlin.ui.chat.folderProblemText
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.ListSkeleton
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

/**
 * Gateway admin › Files: the gateway computer's folders as a file manager, from its home folder. Changes go through
 * the gateway's own file routes (FilesManagerApi), only where its file browser may go.
 */
@Composable
internal fun FilesManagerPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit) {
    val koin = getKoin()
    val folders = remember { koin.getOrNull<GatewayFolders>() }
    val api = remember { koin.getOrNull<FilesManagerApi>() }
    val media = remember { koin.getOrNull<MediaApi>() }
    if (folders == null || api == null || media == null) return
    val scope = rememberCoroutineScope()
    val state = remember(gateway, profile) { FolderBrowserState(folders, gateway, profile, "~/", root = null, scope = scope) }
    var viewing by remember { mutableStateOf<GatewayFile?>(null) }
    PlatformBackHandler(enabled = viewing == null) { if (!state.up()) onBack() }
    FilesPageFrame {
        SubpageHeader(stringResource(Res.string.files3_title), onBack = { if (!state.up()) onBack() }, subtitle = state.dir)
        FilesManagedList(state, api, gateway, profile, onFile = { viewing = GatewayFile(it.path) }, modifier = Modifier.weight(1f).fillMaxWidth())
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

/**
 * The folder [state] shows, with the file manager's tools: Upload and New folder above it, and on each entry Rename,
 * Move, Delete (asked first, naming what goes) and the extra rows [entryItems] adds (a download to the device).
 */
@Composable
internal fun FilesManagedList(
    state: FolderBrowserState,
    api: FilesManagerApi,
    gateway: GatewayUrl,
    profile: String?,
    onFile: (FolderEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val controller = remember(state, api) {
        FilesManagerController(api, gateway, profile, scope, dir = { state.dir }, reload = state::reload)
    }
    val picker = rememberFilesUploadPicker(onPicked = controller::upload, onError = { controller.notice = FilesNotice.Failed("", it) })
    var naming by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<FolderEntry?>(null) }
    var moving by remember { mutableStateOf<FolderEntry?>(null) }
    val extra = filesEntryExtras(gateway, profile)
    Column(modifier) {
        val idle = controller.busy == null && state.contents?.problem == null
        FilesToolbar(idle, onUpload = picker::pick, onNewFolder = { naming = true }, extra = extra.toolbar)
        controller.busy?.let { FilesBusyLine(it) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val contents = state.contents
            when {
                contents == null -> ListSkeleton()
                contents.problem != null && contents.entries.isEmpty() -> EmptyState(
                    Lucide.CloudOff,
                    stringResource(Res.string.portmedia_folder_failed),
                    folderProblemText(contents),
                    error = true,
                ) {
                    Button(stringResource(Res.string.chat_retry), onClick = state::reload, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
                }
                contents.entries.isEmpty() -> EmptyState(
                    Lucide.Folder,
                    stringResource(Res.string.portmedia_folder_empty),
                    stringResource(Res.string.files3_empty_detail),
                )
                else -> FilesEntryCard(
                    contents.entries,
                    enabled = controller.busy == null,
                    canMove = controller.canMove,
                    onOpen = { entry -> if (entry.dir) state.open(entry) else onFile(entry) },
                    onRename = { renaming = it },
                    onMove = { moving = it },
                    onDelete = { controller.askDelete(it) },
                    extraItems = { entry -> extra.items(this, entry) },
                )
            }
            FilesNoticeToast(controller.notice, onDismiss = { controller.notice = null }, Modifier.align(Alignment.BottomCenter))
        }
    }
    FilesNameDialog(
        visible = naming,
        title = stringResource(Res.string.files3_new_folder),
        detail = stringResource(Res.string.files3_new_folder_detail, state.dir),
        initial = "",
        action = stringResource(Res.string.files3_create),
        onDismiss = { naming = false },
        onDone = {
            naming = false
            controller.newFolder(it)
        },
    )
    renaming?.let { entry ->
        FilesNameDialog(
            visible = true,
            title = stringResource(Res.string.files3_rename_title, entry.name),
            detail = stringResource(Res.string.files3_rename_detail, GatewayFolders.parentOf(entry.path) ?: entry.path),
            initial = entry.name,
            action = stringResource(Res.string.files3_rename),
            onDismiss = { renaming = null },
            onDone = {
                renaming = null
                controller.rename(entry, it)
            },
        )
    }
    moving?.let { entry ->
        WorkingFolderPicker(
            gateway,
            profile,
            current = GatewayFolders.parentOf(entry.path),
            onPick = {
                moving = null
                controller.move(entry, it)
            },
            onDismiss = { moving = null },
        )
    }
    FilesConfirmDialog(controller)
    extra.dialogs()
}

/** The file manager's page: the sky behind it, clear of the system bars. */
@Composable
internal fun FilesPageFrame(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing), content = content)
}

/** Upload and New folder, then what [extra] adds, as quiet glass buttons 12dp in from the edge. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FilesToolbar(idle: Boolean, onUpload: () -> Unit, onNewFolder: () -> Unit, extra: @Composable () -> Unit = {}) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(stringResource(Res.string.files3_upload), onClick = onUpload, enabled = idle, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Upload)
        Button(stringResource(Res.string.files3_new_folder), onClick = onNewFolder, enabled = idle, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.FolderPlus)
        extra()
    }
}

/**
 * A folder's entries on one glass card that hugs them (and scrolls inside when there are more than fit), folders in
 * amber and files in silver, dividers inset to the names.
 */
@Composable
internal fun FilesEntryCard(
    entries: List<FolderEntry>,
    enabled: Boolean,
    canMove: Boolean,
    onOpen: (FolderEntry) -> Unit,
    onRename: (FolderEntry) -> Unit,
    onMove: (FolderEntry) -> Unit,
    onDelete: (FolderEntry) -> Unit,
    extraItems: @Composable DropdownMenuPanelScope.(FolderEntry) -> Unit = {},
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Surface(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxWidth().clip(shape)) {
            itemsIndexed(entries, key = { _, it -> (if (it.dir) "d:" else "f:") + it.name }) { i, entry ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 54.dp).height(1.dp).background(Theme[colors][stroke]))
                FilesEntryRow(
                    entry,
                    onOpen = { onOpen(entry) },
                    enabled = enabled,
                    canMove = canMove,
                    onRename = { onRename(entry) },
                    onMove = { onMove(entry) },
                    onDelete = { onDelete(entry) },
                    extraItems = { extraItems(entry) },
                )
            }
        }
    }
}

/** More of the file manager that another part of the area adds: toolbar buttons, entry menu rows, their dialogs. */
internal class FilesEntryExtras(
    val toolbar: @Composable () -> Unit = {},
    val items: @Composable DropdownMenuPanelScope.(FolderEntry) -> Unit = {},
    val dialogs: @Composable () -> Unit = {},
)

@Composable
private fun FilesBusyLine(busy: FilesBusy) {
    val words = when (busy.kind) {
        FilesBusyKind.Upload -> stringResource(Res.string.files3_uploading, busy.label, busy.fraction?.let { "${(it * 100).toInt()}%" } ?: "")
        FilesBusyKind.Folder -> stringResource(Res.string.files3_making, busy.label)
        FilesBusyKind.Rename -> stringResource(Res.string.files3_renaming, busy.label)
        FilesBusyKind.Delete -> stringResource(Res.string.files3_deleting, busy.label)
        FilesBusyKind.Move -> stringResource(Res.string.files3_moving, busy.label)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spinner(Modifier.size(14.dp))
            Text(words, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        busy.fraction?.let { FilesProgressBar(it, Modifier.padding(top = 6.dp)) }
    }
}

/** A thin bar filled to [fraction]. */
@Composable
internal fun FilesProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Box(modifier.fillMaxWidth().height(4.dp).background(Theme[colors][surface3], shape)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(Theme[colors][accent], shape))
    }
}

@Composable
private fun FilesEntryRow(
    entry: FolderEntry,
    onOpen: () -> Unit,
    enabled: Boolean,
    canMove: Boolean,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    extraItems: @Composable DropdownMenuPanelScope.() -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(PageRowHeight, 56.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 12.dp, end = 0.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(
            if (entry.dir) Lucide.Folder else Lucide.File,
            Theme[colors][if (entry.dir) tintPeriwinkle else tintSilver],
            size = TintedIconSize.Small,
        )
        Text(
            entry.name,
            style = Theme[typography][body],
            color = Theme[colors][textColor],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (entry.dir) UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        DropdownMenu(
            expanded = menu,
            onExpandedChange = { menu = it },
            items = {
                MenuAction(stringResource(Res.string.files3_rename), Lucide.Pencil, onRename)
                if (canMove) MenuAction(stringResource(Res.string.files3_move), Lucide.FolderInput, onMove)
                extraItems()
                MenuAction(stringResource(Res.string.files3_delete), Lucide.Trash2, onDelete)
            },
            anchor = {
                IconButton(
                    Lucide.EllipsisVertical,
                    contentDescription = stringResource(Res.string.files3_entry_menu, entry.name),
                    onClick = { menu = true },
                    enabled = enabled,
                    iconSize = 16.dp,
                )
            },
        )
    }
}

/** Asks for a name: a new folder's, or an entry's new one. */
@Composable
private fun FilesNameDialog(
    visible: Boolean,
    title: String,
    detail: String,
    initial: String,
    action: String,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    val name = rememberTextFieldState(initial)
    LaunchedEffect(visible, initial) { if (visible) name.setTextAndPlaceCursorAtEnd(initial) }
    val valid = FilesManagerApi.validName(name.text.toString())
    val submit = { if (valid) onDone(name.text.toString().trim()) }
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = title,
        message = detail,
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(action, onClick = submit, enabled = valid, size = ButtonSize.Small)
        },
    ) {
        TextField(
            state = name,
            autofocus = true,
            error = if (name.text.isNotEmpty() && !valid) stringResource(Res.string.files3_bad_name) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
        )
    }
}

/** Delete, delete a folder with everything in it, or replace an uploaded file: each named in full before it goes. */
@Composable
private fun FilesConfirmDialog(controller: FilesManagerController) {
    val asked = controller.confirm
    val title: String
    val detail: String
    val yes: String
    val onYes: () -> Unit
    var onNo: () -> Unit = controller::dismissConfirm
    var noLabel = stringResource(Res.string.common_cancel)
    when (asked) {
        null -> return
        is FilesConfirm.Delete -> {
            title = stringResource(if (asked.entry.dir) Res.string.files3_delete_folder_title else Res.string.files3_delete_title, asked.entry.name)
            detail = stringResource(Res.string.files3_delete_detail, asked.entry.path)
            yes = stringResource(Res.string.files3_delete)
            onYes = controller::confirmDelete
        }
        is FilesConfirm.DeleteAll -> {
            title = stringResource(Res.string.files3_delete_all_title, asked.entry.name)
            detail = stringResource(Res.string.files3_delete_all_detail, asked.entry.path)
            yes = stringResource(Res.string.files3_delete_all)
            onYes = controller::confirmDelete
        }
        is FilesConfirm.Replace -> {
            title = stringResource(Res.string.files3_replace_title, asked.file.name)
            detail = stringResource(Res.string.files3_replace_detail, asked.folder, asked.file.name)
            yes = stringResource(Res.string.files3_replace)
            onYes = { controller.answerReplace(true) }
            onNo = { controller.answerReplace(false) }
            noLabel = stringResource(Res.string.files3_keep)
        }
    }
    Dialog(
        visible = true,
        onDismissRequest = onNo,
        title = title,
        message = detail,
        actions = {
            Button(noLabel, onClick = onNo, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(yes, onClick = onYes, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

@Composable
private fun FilesNoticeToast(notice: FilesNotice?, onDismiss: () -> Unit, modifier: Modifier) {
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        delay(4_000)
        onDismiss()
    }
    val words = notice?.let { filesNoticeText(it) } ?: return
    Box(modifier.padding(14.dp)) {
        Toast(words, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(), onDismiss = onDismiss)
    }
}

@Composable
internal fun filesNoticeText(notice: FilesNotice): String = when (notice) {
    is FilesNotice.Uploaded -> if (notice.count == 1) stringResource(Res.string.files3_uploaded, notice.name)
    else stringResource(Res.string.files3_uploaded_many, notice.count)
    is FilesNotice.Made -> stringResource(Res.string.files3_made, notice.name)
    is FilesNotice.Renamed -> stringResource(Res.string.files3_renamed, notice.name)
    is FilesNotice.Deleted -> stringResource(Res.string.files3_deleted, notice.name)
    is FilesNotice.Moved -> stringResource(Res.string.files3_moved, notice.name, notice.folder)
    is FilesNotice.Exists -> stringResource(Res.string.files3_exists, notice.name)
    FilesNotice.BadName -> stringResource(Res.string.files3_bad_name)
    FilesNotice.MoveUnsupported -> stringResource(Res.string.files3_move_unsupported)
    is FilesNotice.RenameUnsupported -> stringResource(Res.string.files3_rename_unsupported) + (notice.detail?.let { " ($it)" } ?: "")
    FilesNotice.Expired -> stringResource(Res.string.files3_expired)
    is FilesNotice.Failed -> stringResource(Res.string.files3_failed, notice.message.ifBlank { notice.name })
}
