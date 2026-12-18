package dev.hermeskotlin.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.Files
import com.composables.icons.lucide.FolderInput
import com.composables.icons.lucide.FolderCheck
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.components.Toast
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

/** Which of the chat's file pages is open, from the chat menu. */
@Stable
internal class ChatFilesPanels {
    var filesOpen by mutableStateOf(false)
    var folderOpen by mutableStateOf(false)
    /** What the last folder change said, shown briefly; [failed] picks its icon. */
    var notice by mutableStateOf<Pair<String, Boolean>?>(null)
}

@Composable
internal fun rememberChatFilesPanels(): ChatFilesPanels = remember { ChatFilesPanels() }

/** The chat menu's rows for them: Files in this chat, and Working folder. [dismiss] closes the menu first. */
@Composable
internal fun ChatFilesMenuActions(panels: ChatFilesPanels, dismiss: () -> Unit) {
    SheetAction(stringResource(Res.string.portmedia_files_menu), Lucide.Files, {
        dismiss()
        panels.filesOpen = true
    })
    SheetAction(stringResource(Res.string.portmedia_cwd_menu), Lucide.FolderInput, {
        dismiss()
        panels.folderOpen = true
    })
}

/**
 * The pages the chat menu opens, over the chat: its Files (and the Library), and the working-folder picker, which
 * moves the open chat with `session.cwd.set` (a chat not made yet just starts there).
 */
@Composable
internal fun ChatFilesOverlays(
    panels: ChatFilesPanels,
    gateway: GatewayUrl,
    profile: String?,
    chat: ChatState,
    onOpenChat: (sessionId: String, title: String) -> Unit,
) {
    val koin = getKoin()
    val host = remember(koin) { koin.getOrNull<ChatHost>() }
    val scope = rememberCoroutineScope()
    if (panels.filesOpen) {
        ChatFilesPage(
            gateway = gateway,
            profile = profile,
            messages = chat.messages,
            cwd = chat.workingFolder,
            onOpenChat = onOpenChat,
            onDismiss = { panels.filesOpen = false },
            sessionId = chat.storedSessionId,
        )
    }
    if (panels.folderOpen) {
        WorkingFolderPicker(
            gateway = gateway,
            profile = profile,
            current = chat.workingFolder,
            onPick = { folder ->
                panels.folderOpen = false
                scope.launch {
                    val session = host?.session?.value
                    val failure = session?.setWorkingFolder(folder) ?: getString(Res.string.portmedia_folder_offline)
                    panels.notice = when {
                        failure == null -> getString(Res.string.portmedia_cwd_moved, folder) to false
                        "busy" in failure -> getString(Res.string.portmedia_cwd_busy) to true
                        else -> failure to true
                    }
                }
            },
            onDismiss = { panels.folderOpen = false },
        )
    }
    val notice = panels.notice
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        delay(4_000)
        panels.notice = null
    }
    Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(visible = notice != null, enter = fadeIn(), exit = fadeOut()) {
            notice?.let { (text, failed) ->
                Toast(
                    text,
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                    icon = if (failed) Lucide.CircleAlert else Lucide.FolderCheck,
                    onDismiss = { panels.notice = null },
                )
            }
        }
    }
}
