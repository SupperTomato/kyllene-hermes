package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.ui.approvals3.Approvals3ModeOffDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.ShieldOff
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ApprovalMode
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.readApprovalMode
import dev.hermeskotlin.core.chat.writeApprovalMode
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The chat top bar's approval mode (Manual, Smart, Off) in one tap, as Hermes Desktop's approval-mode menu: a shield
 * that says the mode, opening a menu to change it. Nothing shows until the gateway has said which mode it's in, or
 * with Settings › Approval mode in the top bar off. Reads the open chat straight from Koin, so a screen drawn
 * without it (a preview) shows none.
 */
@Composable
internal fun ApprovalModeButton() {
    if (!LocalAppSettings.current.approvalModeButton) return
    val host = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ChatHost>() }.getOrNull() } ?: return
    val session by host.session.collectAsState()
    val chat = session ?: return
    val state by (chat.state).collectAsState()
    var mode by remember(chat) { mutableStateOf<ApprovalMode?>(null) }
    // Read again whenever the chat attaches (a reconnect, another profile): the mode is the profile's.
    LaunchedEffect(chat, state.runtimeSessionId) {
        if (state.runtimeSessionId != null) chat.readApprovalMode()?.let { mode = it }
    }
    val shown = mode ?: return
    var open by remember { mutableStateOf(false) }
    // Off lets Hermes run commands without asking: it asks first (approvals3), Manual and Smart stay one tap.
    var askOff by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val label = stringResource(Res.string.port2_approval_mode_button, approvalModeLabel(shown))
    val manual = approvalModeLabel(ApprovalMode.Manual)
    val smart = approvalModeLabel(ApprovalMode.Smart)
    val off = approvalModeLabel(ApprovalMode.Off)
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            for ((choice, text) in listOf(ApprovalMode.Manual to manual, ApprovalMode.Smart to smart, ApprovalMode.Off to off)) {
                MenuChoice(text, approvalModeIcon(choice), selected = choice == shown, onClick = {
                    open = false
                    when {
                        choice == shown -> Unit
                        choice == ApprovalMode.Off -> askOff = true
                        else -> scope.launch { chat.writeApprovalMode(choice)?.let { mode = it } }
                    }
                })
            }
        },
    ) {
        BarButton(
            approvalModeIcon(shown),
            label,
            onClick = { open = true },
            tint = if (shown == ApprovalMode.Off) Theme[colors][warning] else Theme[colors][textSecondary],
        )
    }
    Approvals3ModeOffDialog(askOff, onDismiss = { askOff = false }) {
        chat.writeApprovalMode(ApprovalMode.Off)?.let { mode = it }
    }
}

@Composable
private fun approvalModeLabel(mode: ApprovalMode): String = stringResource(
    when (mode) {
        ApprovalMode.Manual -> Res.string.port2_approval_mode_manual
        ApprovalMode.Smart -> Res.string.port2_approval_mode_smart
        ApprovalMode.Off -> Res.string.port2_approval_mode_off
    },
)

private fun approvalModeIcon(mode: ApprovalMode): ImageVector = when (mode) {
    ApprovalMode.Manual -> Lucide.Shield
    ApprovalMode.Smart -> Lucide.ShieldCheck
    ApprovalMode.Off -> Lucide.ShieldOff
}
