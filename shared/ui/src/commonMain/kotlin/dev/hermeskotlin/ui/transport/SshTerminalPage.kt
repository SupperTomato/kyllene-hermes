package dev.hermeskotlin.ui.transport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.terminal.TerminalKeys
import dev.hermeskotlin.core.terminal.TerminalProblem
import dev.hermeskotlin.core.terminal.TerminalSessionState
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.terminal.TerminalKeyRow
import dev.hermeskotlin.ui.terminal.TerminalSelection
import dev.hermeskotlin.ui.terminal.TerminalSelectionBar
import dev.hermeskotlin.ui.terminal.TerminalView
import dev.hermeskotlin.ui.terminal.TerminalViewState
import dev.hermeskotlin.ui.terminal.TerminalWorkspace
import dev.hermeskotlin.ui.terminal.terminalClipText
import dev.hermeskotlin.ui.terminal.terminalProblemText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * A login shell on [gatewayAddress]'s SSH host: the gateway terminal's tab, emulator, view and touch keys, over SSH
 * instead of the gateway's own terminal socket. So it works when the gateway is down, as long as sshd is up. One tab;
 * leaving the page ends it (and the shell).
 */
@Composable
internal fun SshTerminalPage(gatewayAddress: String) {
    val deps = rememberTransports4Deps()
    val api = deps.api ?: return
    val all by (deps.store?.all ?: remember { MutableStateFlow(emptyMap<String, ReachGatewaySettings>()) }).collectAsState()
    val ssh = all?.get(gatewayAddress)?.transport?.ssh
    val url = remember(gatewayAddress) { GatewayUrl.parseOrNull(gatewayAddress) } ?: return
    val workspace = remember(gatewayAddress) {
        val links = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ChatLinks>() }.getOrNull()
        TerminalWorkspace(api.sshTerminalGateway { deps.store?.all?.value?.get(gatewayAddress)?.transport?.ssh?.takeIf { it.hostKey != null } }, links)
    }
    LaunchedEffect(workspace) {
        workspace.bind(url, null)
        if (workspace.tabs.isEmpty()) workspace.openShell()
    }
    DisposableEffect(workspace) { onDispose { workspace.closeAll() } }
    val view = remember { TerminalViewState() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    Box(
        Modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.t4_terminal_title), onBack = TransportPages::close, subtitle = ssh?.let { "${it.user}@${it.host}" })
            val active = workspace.active
            if (ssh?.hostKey == null || active == null) {
                Text(
                    stringResource(Res.string.t4_terminal_not_set_up),
                    style = Theme[typography][body],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
                return@Column
            }
            val st by active.session.state.collectAsStateWithLifecycle()
            SshTerminalStatus(st) { workspace.reopen(active) }
            TerminalView(active.session, view, focus, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp).clip(RoundedCornerShape(8.dp)))
            view.selection?.let {
                TerminalSelectionBar(
                    onCopy = {
                        val copied = it.text(active.session.emulator)
                        scope.launch { clipboard.setClipEntry(plainTextClipEntry(copied)) }
                        view.selection = null
                    },
                    onSendToChat = { if (workspace.sendToChat(it.text(active.session.emulator))) view.selection = null },
                    onSelectAll = {
                        val emu = active.session.emulator
                        view.selection = TerminalSelection(0, 0, emu.lineCount - 1, emu.cols - 1)
                    },
                    onClear = { view.selection = null },
                )
            }
            if (!isDesktop) {
                TerminalKeyRow(
                    view = view,
                    session = active.session,
                    tui = false,
                    onCommands = {},
                    onPaste = {
                        scope.launch {
                            terminalClipText(clipboard.getClipEntry())?.takeIf { it.isNotEmpty() }?.let { pasted ->
                                active.session.send(TerminalKeys.paste(pasted, active.session.emulator.bracketedPaste))
                            }
                        }
                    },
                    onKeyboard = {
                        runCatching { focus.requestFocus() }
                        keyboard?.show()
                    },
                )
            }
            LaunchedEffect(active.id) { runCatching { focus.requestFocus() } }
        }
    }
}

/** Connecting, or why the shell ended, with Open again. Nothing while it's open. */
@Composable
private fun SshTerminalStatus(st: TerminalSessionState, onReopen: () -> Unit) {
    val words = when (st.phase) {
        TerminalSessionState.Phase.Idle, TerminalSessionState.Phase.Open -> return
        TerminalSessionState.Phase.Connecting, TerminalSessionState.Phase.Reconnecting -> stringResource(Res.string.t4_terminal_connecting)
        TerminalSessionState.Phase.Ended -> when (st.problem) {
            TerminalProblem.Unreachable -> stringResource(Res.string.t4_terminal_unreachable)
            else -> stringResource(terminalProblemText(st.problem ?: TerminalProblem.Closed))
        }
    }
    val ended = st.phase == TerminalSessionState.Phase.Ended
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!ended) Spinner(Modifier.size(14.dp))
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
        if (ended) Button(stringResource(Res.string.t4_terminal_reopen), onClick = onReopen, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
    }
}
