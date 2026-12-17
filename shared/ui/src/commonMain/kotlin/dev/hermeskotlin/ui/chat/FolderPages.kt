package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * The files under a project's folder on the gateway, as a browser: it opens at the project's root, a folder steps
 * in, Back goes up one and closes at the root, and a file opens in the viewer. Read through the project's profile,
 * so another profile's file at the same path is not this one.
 */
@Composable
internal fun ProjectFilesPage(gateway: GatewayUrl, profile: String?, title: String, folder: String, onBack: () -> Unit) {
    val folders = koinInject<GatewayFolders>()
    val media = koinInject<MediaApi>()
    val scope = rememberCoroutineScope()
    val state = remember(gateway, profile, folder) { FolderBrowserState(folders, gateway, profile, folder, root = folder, scope = scope) }
    var viewing by remember { mutableStateOf<GatewayFile?>(null) }
    PlatformBackHandler(enabled = viewing == null) { if (!state.up()) onBack() }
    FolderPageFrame {
        SubpageHeader(
            title,
            onBack = { if (!state.up()) onBack() },
            subtitle = relativeTo(folder, state.dir),
        )
        // Upload, new folder, rename, move and delete there too (files/FilesManagerPage.kt).
        val manager = remember { org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<dev.hermeskotlin.core.files.FilesManagerApi>() }
        if (manager != null) {
            dev.hermeskotlin.ui.files.FilesManagedList(state, manager, gateway, profile, onFile = { viewing = GatewayFile(it.path) }, modifier = Modifier.weight(1f).fillMaxWidth())
        } else {
            FolderList(state, showFiles = true, onFile = { viewing = GatewayFile(it.path) }, modifier = Modifier.weight(1f).fillMaxWidth())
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

/** [dir] under [root] as `root/…/dir`, or [dir] itself when it isn't under it. */
internal fun relativeTo(root: String, dir: String): String {
    val base = root.trimEnd('/')
    val here = dir.trimEnd('/')
    if (here == base) return base.ifEmpty { "/" }
    if (here.startsWith("$base/")) return base.substringAfterLast('/') + here.removePrefix(base)
    return dir
}

/**
 * The chat's working folder, changed by browsing the gateway's folders (Desktop's folder picker): the folder the
 * chat is in now, quick ways to the home folder, the profile's default folder and the repository the chat is in,
 * and Use this folder, which hands it to [onPick]. Files are left out: only a folder can be picked.
 */
@Composable
internal fun WorkingFolderPicker(gateway: GatewayUrl, profile: String?, current: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val folders = koinInject<GatewayFolders>()
    val scope = rememberCoroutineScope()
    val state = remember(gateway, profile) { FolderBrowserState(folders, gateway, profile, current ?: "~/", root = null, scope = scope) }
    val defaultFolder by produceState<String?>(null, gateway, profile) { value = folders.defaultFolder(gateway, profile) }
    val repoRoot by produceState<String?>(null, gateway, profile, current) {
        value = current?.let { folders.gitRoot(gateway, profile, it) }?.takeIf { it.trimEnd('/') != current.trimEnd('/') }
    }
    Dialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = true) { if (!state.up()) onDismiss() }
        FolderPageFrame {
            SubpageHeader(
                stringResource(Res.string.portmedia_cwd_title),
                onBack = { if (!state.up()) onDismiss() },
                subtitle = state.dir,
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(stringResource(Res.string.portmedia_cwd_home), onClick = { state.go("~/") }, variant = ButtonVariant.Outline, size = ButtonSize.Small, leadingIcon = Lucide.House)
                defaultFolder?.let { folder ->
                    Button(stringResource(Res.string.portmedia_cwd_default), onClick = { state.go(folder) }, variant = ButtonVariant.Outline, size = ButtonSize.Small, leadingIcon = Lucide.FolderOpen)
                }
                repoRoot?.let { folder ->
                    Button(stringResource(Res.string.portmedia_cwd_repo), onClick = { state.go(folder) }, variant = ButtonVariant.Outline, size = ButtonSize.Small, leadingIcon = Lucide.FolderGit2)
                }
            }
            // Starred and recent folders (chats3/Chats3Extras.kt).
            dev.hermeskotlin.ui.chats3.Chats3FolderMarks(gateway, state.dir, onGo = state::go)
            current?.let {
                Text(
                    stringResource(Res.string.portmedia_cwd_now, it),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            FolderList(state, showFiles = false, onFile = {}, modifier = Modifier.weight(1f).fillMaxWidth())
            Button(
                stringResource(Res.string.portmedia_cwd_use),
                onClick = {
                    dev.hermeskotlin.ui.chats3.chats3FolderUsed(gateway, state.dir)
                    onPick(state.dir)
                },
                enabled = state.contents?.problem == null,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }
}
