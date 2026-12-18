package dev.hermeskotlin.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.files.FilesDownloadState
import dev.hermeskotlin.core.files.FilesDownloadTask
import dev.hermeskotlin.core.files.FilesDownloads
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.components.ScreenScaffoldEdge
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** The download queue, when the app has one. */
internal fun filesDownloads(): FilesDownloads? = org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<FilesDownloads>()

/** The file manager's download rows: Downloads in its toolbar, Download to this device on each file. */
@Composable
internal fun filesEntryExtras(gateway: GatewayUrl, profile: String?): FilesEntryExtras {
    val downloads = remember { filesDownloads() } ?: return FilesEntryExtras()
    var showing by remember { mutableStateOf(false) }
    val tasks by downloads.tasks.collectAsState()
    val active = tasks.count { it.state == FilesDownloadState.Running || it.state == FilesDownloadState.Queued }
    val label = if (active > 0) stringResource(Res.string.files3_downloads_active, active) else stringResource(Res.string.files3_downloads)
    val download = stringResource(Res.string.files3_download)
    return FilesEntryExtras(
        toolbar = {
            Button(label, onClick = { showing = true }, variant = ButtonVariant.Outline, size = ButtonSize.Small, leadingIcon = Lucide.Download)
        },
        items = { entry ->
            if (!entry.dir) MenuAction(download, Lucide.Download) {
                downloads.enqueue(gateway, profile, entry.path, entry.name)
                showing = true
            }
        },
        dialogs = { if (showing) FilesDownloadsPage(downloads, onBack = { showing = false }) },
    )
}

/** The downloads, newest last: progress, where each went, why one failed; Cancel, Retry, Clear finished. */
@Composable
internal fun FilesDownloadsPage(downloads: FilesDownloads, onBack: () -> Unit) {
    val tasks by downloads.tasks.collectAsState()
    WindowDialog(onDismissRequest = onBack, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = true, onBack = onBack)
        FilesDownloadsView(tasks, onBack, downloads::cancel, downloads::retry, downloads::clearEnded)
    }
}

@Composable
internal fun FilesDownloadsView(
    tasks: List<FilesDownloadTask>,
    onBack: () -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onClearEnded: () -> Unit,
) {
    ScreenScaffold(title = stringResource(Res.string.files3_downloads), onBack = onBack, scrollable = false) {
        if (tasks.isEmpty()) {
            FilesDownloadsNote(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Column(Modifier.weight(1f)) {
                EmptyState(Lucide.Download, stringResource(Res.string.files3_downloads_none), stringResource(Res.string.files3_downloads_none_detail))
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = ScreenScaffoldEdge, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { FilesDownloadsNote(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
                items(tasks, key = { it.id }) { task ->
                    FilesDownloadRow(task, onCancel, onRetry)
                }
            }
            if (tasks.any { it.state == FilesDownloadState.Done || it.state == FilesDownloadState.Failed || it.state == FilesDownloadState.Cancelled }) {
                Button(
                    stringResource(Res.string.files3_downloads_clear),
                    onClick = onClearEnded,
                    variant = ButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenScaffoldEdge, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun FilesDownloadsNote(modifier: Modifier) {
    Text(stringResource(Res.string.files3_downloads_detail), modifier = modifier, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

@Composable
private fun FilesDownloadRow(task: FilesDownloadTask, onCancel: (String) -> Unit, onRetry: (String) -> Unit) {
    val (icon, tint) = when (task.state) {
        FilesDownloadState.Queued -> Lucide.Clock to Theme[colors][tintSky]
        FilesDownloadState.Running -> Lucide.Download to Theme[colors][accentText]
        FilesDownloadState.Done -> Lucide.Check to Theme[colors][success]
        FilesDownloadState.Failed -> Lucide.CircleAlert to Theme[colors][danger]
        FilesDownloadState.Cancelled -> Lucide.X to Theme[colors][textSecondary]
    }
    Surface(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TintedIcon(icon, tint, size = TintedIconSize.Small)
                Text(task.name, modifier = Modifier.weight(1f), style = Theme[typography][body], color = Theme[colors][textColor])
            }
            Text(
                filesDownloadStatus(task),
                style = Theme[typography][bodySmall],
                color = if (task.state == FilesDownloadState.Failed) Theme[colors][danger] else Theme[colors][textSecondary],
            )
            if (task.state == FilesDownloadState.Running) task.fraction?.let { FilesProgressBar(it) }
            when (task.state) {
                FilesDownloadState.Running, FilesDownloadState.Queued ->
                    Button(stringResource(Res.string.common_cancel), onClick = { onCancel(task.id) }, variant = ButtonVariant.Ghost, modifier = Modifier.align(Alignment.End))
                FilesDownloadState.Failed, FilesDownloadState.Cancelled ->
                    Button(stringResource(Res.string.chat_retry), onClick = { onRetry(task.id) }, variant = ButtonVariant.Ghost, modifier = Modifier.align(Alignment.End))
                FilesDownloadState.Done -> Unit
            }
        }
    }
}

@Composable
private fun filesDownloadStatus(task: FilesDownloadTask): String = when (task.state) {
    FilesDownloadState.Queued -> if (task.done > 0) stringResource(Res.string.files3_download_resuming, filesSize(task.done)) else stringResource(Res.string.files3_download_waiting)
    FilesDownloadState.Running -> if (task.total > 0) stringResource(Res.string.files3_download_progress, filesSize(task.done), filesSize(task.total))
    else filesSize(task.done)
    FilesDownloadState.Done -> stringResource(Res.string.files3_download_saved, task.savedTo.orEmpty())
    FilesDownloadState.Failed -> stringResource(Res.string.files3_download_failed, task.reason.orEmpty())
    FilesDownloadState.Cancelled -> stringResource(Res.string.files3_download_cancelled)
}

/** [bytes] as `12.4 MB`. */
internal fun filesSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "${(bytes / 100_000_000) / 10.0} GB"
    bytes >= 1_000_000 -> "${(bytes / 100_000) / 10.0} MB"
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes B"
}
