package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.remember
import dev.hermeskotlin.designsystem.components.SkyBackground
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.tintAmber
import dev.hermeskotlin.core.media.GatewayFile
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.File
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.files.FolderContents
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.files.FolderProblem
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PageRowHeight
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.ListSkeleton
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * A folder on the gateway being browsed: the folder shown ([dir]), its entries once read, and where Back stops
 * ([root]; null lets it climb to `/`). One per page; [scope] is the page's.
 */
@Stable
internal class FolderBrowserState(
    private val folders: GatewayFolders,
    private val gateway: GatewayUrl,
    private val profile: String?,
    start: String,
    private val root: String?,
    private val scope: CoroutineScope,
) {
    var dir by mutableStateOf(GatewayFolders.normalized(start))
        private set
    var contents by mutableStateOf<FolderContents?>(null)
        private set
    private var job: Job? = null

    init {
        load()
    }

    /** Whether Back goes up a folder here, rather than closing the page. */
    val canGoUp: Boolean get() = GatewayFolders.parentOf(dir) != null && !sameFolder(dir, root)

    fun open(entry: FolderEntry) {
        if (!entry.dir) return
        go(entry.path)
    }

    /** Up one folder; false at [root] or the top, where the page closes instead. */
    fun up(): Boolean {
        if (!canGoUp) return false
        go(GatewayFolders.parentOf(dir) ?: return false)
        return true
    }

    fun go(folder: String) {
        dir = folder
        contents = null
        load()
    }

    fun reload() {
        contents = null
        load()
    }

    private fun load() {
        val asked = dir
        job?.cancel()
        job = scope.launch {
            val read = folders.list(gateway, profile, asked)
            if (dir == asked) contents = read
        }
    }

    private fun sameFolder(a: String, b: String?) = b != null && a.trimEnd('/') == b.trimEnd('/')
}

/** Words for why a folder couldn't be listed. */
@Composable
internal fun folderProblemText(contents: FolderContents): String = when (contents.problem) {
    FolderProblem.NotFound -> stringResource(Res.string.portmedia_folder_not_found)
    FolderProblem.Denied -> stringResource(Res.string.portmedia_folder_denied)
    FolderProblem.NotAFolder -> stringResource(Res.string.portmedia_folder_not_folder)
    FolderProblem.OldGateway -> stringResource(Res.string.portmedia_folder_old_gateway)
    FolderProblem.Offline -> contents.detail ?: stringResource(Res.string.portmedia_folder_offline)
    FolderProblem.Other, null -> contents.detail ?: stringResource(Res.string.portmedia_folder_failed)
}

/**
 * The folder [state] shows as a list: folders first with a chevron, then files ([showFiles]); a folder steps in,
 * a file goes to [onFile]. Fills the space it's given.
 */
@Composable
internal fun FolderList(state: FolderBrowserState, showFiles: Boolean, onFile: (FolderEntry) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        val contents = state.contents
        val shown = contents?.entries?.filter { showFiles || it.dir }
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
            shown.isNullOrEmpty() -> EmptyState(
                Lucide.Folder,
                stringResource(if (showFiles) Res.string.portmedia_folder_empty else Res.string.portmedia_folder_no_subfolders),
                stringResource(Res.string.portmedia_folder_empty_detail),
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 4.dp, bottom = 16.dp)) {
                // One glass card of rows, as Settings lists its pages.
                itemsIndexed(shown, key = { _, it -> (if (it.dir) "d:" else "f:") + it.name }) { index, entry ->
                    FolderEntryRow(entry, first = index == 0, last = index == shown.lastIndex, onClick = { if (entry.dir) state.open(entry) else onFile(entry) })
                }
                if (contents.more) {
                    item(key = "more") {
                        Text(
                            stringResource(Res.string.portmedia_folder_more),
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][textTertiary],
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderEntryRow(entry: FolderEntry, first: Boolean, last: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .lunaSegment(first, last, divider = LunaSheetRowEdge + 30.dp + 12.dp)
            .heightIn(min = PageRowHeight)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = LunaSheetRowEdge, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (entry.dir) {
            TintedIcon(Lucide.Folder, Theme[colors][tintAmber], size = TintedIconSize.Small)
        } else {
            val kind = remember(entry.name) { GatewayFile("/" + entry.name).kind }
            TintedIcon(kindIcon(kind), kindTint(kind), size = TintedIconSize.Small)
        }
        Text(
            entry.name,
            style = Theme[typography][body],
            color = Theme[colors][textColor],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (entry.dir) {
            UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        }
    }
}

/** A full-window page frame for the browsers: the app's background, clear of the system bars. */
@Composable
internal fun FolderPageFrame(content: @Composable ColumnScope.() -> Unit) {
    // Luna's sky behind the page, as behind every screen.
    SkyBackground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            content()
        }
    }
}
