package dev.hermeskotlin.ui.terminal

import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.connect.LunaOnboardingDivider
import dev.hermeskotlin.ui.connect.LunaOnboardingGroup
import dev.hermeskotlin.ui.connect.LunaOnboardingRow
import com.composables.icons.lucide.ShieldAlert

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.SendHorizontal
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Slash
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.TextSelect
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.terminal.TerminalKey
import dev.hermeskotlin.core.terminal.TerminalKeys
import dev.hermeskotlin.core.terminal.TerminalModifiers
import dev.hermeskotlin.core.terminal.TerminalProblem
import dev.hermeskotlin.core.terminal.TerminalSession
import dev.hermeskotlin.core.terminal.TerminalSessionState
import dev.hermeskotlin.core.terminal.TerminalSlashCommands
import dev.hermeskotlin.core.terminal.Tmux
import dev.hermeskotlin.core.terminal.TmuxFailure
import dev.hermeskotlin.core.terminal.TmuxSession
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.rememberChangingConfigurations
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The app's terminal tabs, when the app is running with its graph (never in a test that renders screens without it). */
internal fun terminalWorkspace(): TerminalWorkspace? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<TerminalWorkspace>() }.getOrNull()

/**
 * The terminal into the gateway: tabs of Hermes' terminal UI (`/api/pty`), shells on the gateway computer
 * (`/api/host-terminal`, only once this device allows it) and tmux sessions, over the gateway's own signed-in sockets.
 * [resume] opens (or shows) the TUI on that chat.
 */
@Composable
fun TerminalPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, resume: String? = null) {
    val workspace = remember { terminalWorkspace() } ?: return
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull() }
    val appSettings by (store?.settings ?: remember { MutableStateFlow(null) }).collectAsStateWithLifecycle()
    val hostAllowed = appSettings?.terminalHostShell == true
    val setHost: (Boolean) -> Unit = { on -> store?.update { it.copy(terminalHostShell = on) } }
    LaunchedEffect(gateway, profile, resume) {
        workspace.bind(gateway, profile)
        if (resume != null) workspace.openTui(resume)
    }
    // Turning the switch off ends this device's shells on the gateway at once.
    LaunchedEffect(hostAllowed, appSettings != null) {
        if (appSettings != null && !hostAllowed) workspace.tabs.filter { it.kind != TerminalTabKind.Tui }.forEach(workspace::close)
    }
    var newOpen by remember { mutableStateOf(false) }
    var tmuxOpen by remember { mutableStateOf(false) }
    var commandsOpen by remember { mutableStateOf(false) }
    val views = remember { mutableStateMapOf<Int, TerminalViewState>() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val active = workspace.active
    val openTmux: (String) -> Unit = { name ->
        tmuxOpen = false
        newOpen = false
        workspace.openTmux(name)
    }
    val starts = TerminalStarts(
        hostAllowed = hostAllowed,
        onHostAllowed = setHost,
        onTui = { newOpen = false; workspace.openTui(null) },
        onShell = { newOpen = false; workspace.openShell() },
        onTmux = { newOpen = false; tmuxOpen = true },
    )

    Box(
        Modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.port3term_title), onBack = onBack, subtitle = profile) {
                if (active != null) IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.port3term_new), onClick = { newOpen = true })
            }
            if (active == null) {
                TerminalStartPage(starts)
                return@Column
            }
            TerminalTabStrip(workspace, onClose = workspace::close)
            val view = views.getOrPut(active.id) { TerminalViewState() }
            val st by active.session.state.collectAsStateWithLifecycle()
            TerminalStatusLine(st, onReopen = { workspace.reopen(active) })
            TerminalView(
                active.session,
                view,
                focus,
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp).clip(RoundedCornerShape(8.dp)),
            )
            view.selection?.let {
                TerminalSelectionBar(
                    onCopy = {
                        val copied = it.text(active.session.emulator)
                        scope.launch { clipboard.setClipEntry(plainTextClipEntry(copied)) }
                        view.selection = null
                    },
                    onSendToChat = {
                        if (workspace.sendToChat(it.text(active.session.emulator))) view.selection = null
                    },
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
                    tui = active.kind == TerminalTabKind.Tui,
                    onCommands = { commandsOpen = true },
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
            // The keyboard goes to the terminal as soon as a tab shows.
            LaunchedEffect(active.id) { runCatching { focus.requestFocus() } }
        }
    }

    BottomSheet(visible = newOpen, onDismiss = { newOpen = false }) {
        SheetHeader(stringResource(Res.string.port3term_new))
        TerminalStartRows(starts, inSheet = true)
    }
    TmuxSheet(visible = tmuxOpen, workspace = workspace, onDismiss = { tmuxOpen = false }, onOpen = openTmux)
    BottomSheet(visible = commandsOpen, onDismiss = { commandsOpen = false }) {
        SheetHeader(stringResource(Res.string.port3term_commands))
        TerminalSlashCommands.all.forEach { command ->
            SheetAction("${command.command} — ${command.description}", Lucide.Slash, {
                commandsOpen = false
                active?.session?.send(TerminalSlashCommands.typed(command))
                runCatching { focus.requestFocus() }
            }, maxLines = 1)
        }
    }
}

/** No tab open yet: what the terminal is, then the ways to open one on a glass card. */
@Composable
internal fun TerminalStartPage(starts: TerminalStarts) {
    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            stringResource(Res.string.port3term_intro),
            style = Theme[typography][body],
            color = Theme[colors][textSecondary],
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp),
        )
        TerminalStartRows(starts)
    }
}

/** What the new-terminal choices do, and the host switch they depend on. */
internal class TerminalStarts(
    val hostAllowed: Boolean,
    val onHostAllowed: (Boolean) -> Unit,
    val onTui: () -> Unit,
    val onShell: () -> Unit,
    val onTmux: () -> Unit,
)

/** The choices for a new terminal: the TUI always; a shell and tmux once this device allows a shell on the gateway. */
@Composable
internal fun TerminalStartRows(starts: TerminalStarts, inSheet: Boolean = false) {
    val rows: @Composable () -> Unit = {
        NavRow(stringResource(Res.string.port3term_new_tui), stringResource(Res.string.port3term_new_tui_detail), Lucide.SquareTerminal, onClick = starts.onTui)
        if (starts.hostAllowed) {
            Divider()
            NavRow(stringResource(Res.string.port3term_new_shell), stringResource(Res.string.port3term_new_shell_detail), Lucide.Server, onClick = starts.onShell)
            Divider()
            NavRow(stringResource(Res.string.port3term_new_tmux), stringResource(Res.string.port3term_new_tmux_detail), Lucide.Layers, onClick = starts.onTmux)
        }
        Divider()
        SwitchRow(
            stringResource(Res.string.port3term_host_switch),
            stringResource(Res.string.port3term_host_switch_detail),
            checked = starts.hostAllowed,
            onCheckedChange = starts.onHostAllowed,
        )
    }
    if (inSheet) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) { rows() }
        return
    }
    // On the page: a card of tinted rows, the shell's switch last.
    LunaOnboardingGroup(stringResource(Res.string.port3term_new)) {
        LunaOnboardingRow(Lucide.SquareTerminal, Theme[colors][tintLilac], stringResource(Res.string.port3term_new_tui), stringResource(Res.string.port3term_new_tui_detail), onClick = starts.onTui)
        if (starts.hostAllowed) {
            LunaOnboardingDivider()
            LunaOnboardingRow(Lucide.Server, Theme[colors][tintSky], stringResource(Res.string.port3term_new_shell), stringResource(Res.string.port3term_new_shell_detail), onClick = starts.onShell)
            LunaOnboardingDivider()
            LunaOnboardingRow(Lucide.Layers, Theme[colors][tintMint], stringResource(Res.string.port3term_new_tmux), stringResource(Res.string.port3term_new_tmux_detail), onClick = starts.onTmux)
        }
        LunaOnboardingDivider()
        LunaOnboardingRow(
            Lucide.ShieldAlert,
            Theme[colors][tintAmber],
            stringResource(Res.string.port3term_host_switch),
            stringResource(Res.string.port3term_host_switch_detail),
            toggled = starts.hostAllowed,
            onToggle = starts.onHostAllowed,
        )
    }
}

/** The open tabs, one chip each, with a close button; the active one stands out. */
@Composable
private fun TerminalTabStrip(workspace: TerminalWorkspace, onClose: (TerminalTab) -> Unit) {
    val activeId = workspace.active?.id
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        workspace.tabs.forEach { tab ->
            val selected = tab.id == activeId
            val name = tabLabel(tab)
            Row(
                Modifier
                    .heightIn(min = 34.dp)
                    .clip(CircleShape)
                    .background(if (selected) Theme[colors][accentSoft] else Theme[colors][surface])
                    .border(1.dp, if (selected) Theme[colors][accentStroke] else Theme[colors][stroke], CircleShape)
                    .semantics {
                        role = Role.Tab
                        this.selected = selected
                    }
                    .pointerInput(tab.id) { detectTapGestures { workspace.activeId = tab.id } }
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnstyledIcon(
                    when (tab.kind) {
                        TerminalTabKind.Tui -> Lucide.SquareTerminal
                        TerminalTabKind.Shell -> Lucide.Server
                        TerminalTabKind.Tmux -> Lucide.Layers
                    },
                    contentDescription = null,
                    tint = if (selected) Theme[colors][accentText] else Theme[colors][textSecondary],
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    name,
                    style = Theme[typography][label],
                    color = if (selected) Theme[colors][accentText] else Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp).widthIn(max = 160.dp),
                )
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.port3term_close_tab), onClick = { onClose(tab) }, iconSize = 14.dp)
            }
        }
    }
}

@Composable
private fun tabLabel(tab: TerminalTab): String {
    val st by tab.session.state.collectAsStateWithLifecycle()
    return when (tab.kind) {
        TerminalTabKind.Tmux -> tab.tmux ?: stringResource(Res.string.port3term_new_tmux)
        TerminalTabKind.Shell -> st.title?.takeIf { it.isNotBlank() } ?: st.shell ?: stringResource(Res.string.port3term_tab_shell)
        TerminalTabKind.Tui -> stringResource(Res.string.port3term_tab_tui) + (tab.session.resume?.let { " · ${it.takeLast(6)}" } ?: "")
    }
}

/** Connecting, reconnecting, or why the tab ended, with Open again. Nothing while it's open. */
@Composable
private fun TerminalStatusLine(st: TerminalSessionState, onReopen: () -> Unit) {
    val words = when (st.phase) {
        TerminalSessionState.Phase.Idle, TerminalSessionState.Phase.Open -> return
        TerminalSessionState.Phase.Connecting -> stringResource(Res.string.port3term_connecting)
        TerminalSessionState.Phase.Reconnecting -> stringResource(Res.string.port3term_reconnecting)
        TerminalSessionState.Phase.Ended -> stringResource(terminalProblemText(st.problem ?: TerminalProblem.Closed))
    }
    val ended = st.phase == TerminalSessionState.Phase.Ended
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!ended) Spinner(Modifier.size(14.dp))
        Text(
            words,
            style = Theme[typography][bodySmall],
            color = if (ended && st.problem != TerminalProblem.Exited && st.problem != TerminalProblem.Closed) Theme[colors][danger] else Theme[colors][textSecondary],
            modifier = Modifier.weight(1f),
        )
        if (ended) Button(stringResource(Res.string.port3term_reconnect), onClick = onReopen, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
    }
}

internal fun terminalProblemText(problem: TerminalProblem): StringResource = when (problem) {
    TerminalProblem.NotSupported -> Res.string.port3term_problem_not_supported
    TerminalProblem.SignIn -> Res.string.port3term_problem_sign_in
    TerminalProblem.Forbidden -> Res.string.port3term_problem_forbidden
    TerminalProblem.Unreachable -> Res.string.port3term_problem_unreachable
    TerminalProblem.Disabled -> Res.string.port3term_problem_disabled
    TerminalProblem.Exited -> Res.string.port3term_problem_exited
    TerminalProblem.Expired -> Res.string.port3term_problem_expired
    TerminalProblem.Capacity -> Res.string.port3term_problem_capacity
    TerminalProblem.Failed -> Res.string.port3term_problem_failed
    TerminalProblem.TakenOver -> Res.string.port3term_problem_taken_over
    TerminalProblem.Closed -> Res.string.port3term_problem_closed
}

/** Copy, Send to chat (a code block in a chat's composer), Select all, and clearing the selection. */
@Composable
internal fun TerminalSelectionBar(onCopy: () -> Unit, onSendToChat: () -> Unit, onSelectAll: () -> Unit, onClear: () -> Unit) {
    // Not in a horizontal scroll: a Button's label takes the width left to it, which a scroll leaves unbounded.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(stringResource(Res.string.port3term_send_to_chat), onClick = onSendToChat, size = ButtonSize.Small, leadingIcon = Lucide.SendHorizontal, modifier = Modifier.weight(1f, fill = false))
        Button(stringResource(Res.string.port3term_copy), onClick = onCopy, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Copy, modifier = Modifier.weight(1f, fill = false))
        IconButton(Lucide.TextSelect, contentDescription = stringResource(Res.string.port3term_select_all), onClick = onSelectAll)
        IconButton(Lucide.X, contentDescription = stringResource(Res.string.port3term_clear_selection), onClick = onClear)
    }
}

/**
 * The phone's touch keys (hermes-agent-mobile's extra-keys row, MIT): Esc, Tab, sticky Ctrl and Alt that change the
 * next key, the arrows, and the characters a phone keyboard hides; Paste; the TUI's slash commands; the keyboard.
 * Tapping them never takes the keyboard's focus.
 */
@Composable
internal fun TerminalKeyRow(
    view: TerminalViewState,
    session: TerminalSession,
    tui: Boolean,
    onCommands: () -> Unit,
    onPaste: () -> Unit,
    onKeyboard: () -> Unit,
) {
    fun sendKey(key: TerminalKey) {
        session.send(TerminalKeys.sequence(key, view.modifiers, session.emulator.appCursorKeys))
        view.clearSticky()
        view.scrollBack = 0
    }
    fun sendChar(c: String) {
        session.send(TerminalKeys.applyModifiers(c, view.modifiers))
        view.clearSticky()
        view.scrollBack = 0
    }
    Row(
        Modifier.fillMaxWidth().background(Theme[colors][surface]).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TouchKey(stringResource(Res.string.port3term_key_esc)) { sendKey(TerminalKey.Escape) }
        TouchKey(stringResource(Res.string.port3term_key_tab)) { sendKey(TerminalKey.Tab) }
        TouchKey(stringResource(Res.string.port3term_key_ctrl), on = view.ctrl) { view.ctrl = !view.ctrl }
        TouchKey(stringResource(Res.string.port3term_key_alt), on = view.alt) { view.alt = !view.alt }
        TouchKey(icon = Lucide.ArrowLeft, description = "←") { sendKey(TerminalKey.Left) }
        TouchKey(icon = Lucide.ArrowUp, description = "↑") { sendKey(TerminalKey.Up) }
        TouchKey(icon = Lucide.ArrowDown, description = "↓") { sendKey(TerminalKey.Down) }
        TouchKey(icon = Lucide.ArrowRight, description = "→") { sendKey(TerminalKey.Right) }
        listOf("/", "-", "|", "~", "_").forEach { c -> TouchKey(c) { sendChar(c) } }
        TouchKey("Home") { sendKey(TerminalKey.Home) }
        TouchKey("End") { sendKey(TerminalKey.End) }
        TouchKey("PgUp") { sendKey(TerminalKey.PageUp) }
        TouchKey("PgDn") { sendKey(TerminalKey.PageDown) }
        TouchKey(icon = Lucide.ClipboardPaste, description = stringResource(Res.string.port3term_paste), onTap = onPaste)
        if (tui) TouchKey(icon = Lucide.Slash, description = stringResource(Res.string.port3term_commands), onTap = onCommands)
        TouchKey(icon = Lucide.Keyboard, description = stringResource(Res.string.port3term_keyboard), onTap = onKeyboard)
    }
}

@Composable
private fun TouchKey(
    keyText: String? = null,
    icon: ImageVector? = null,
    description: String? = null,
    on: Boolean = false,
    onTap: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .heightIn(min = 38.dp)
            .widthIn(min = 40.dp)
            .clip(shape)
            .background(if (on) Theme[colors][accent] else Theme[colors][surface3])
            .semantics {
                role = Role.Button
                (description ?: keyText)?.let { contentDescription = it }
                onClick { onTap(); true }
            }
            .pointerInput(onTap) { detectTapGestures { onTap() } }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][text], modifier = Modifier.size(16.dp))
        } else {
            Text(keyText.orEmpty(), style = Theme[typography][code], color = if (on) Theme[colors][background] else Theme[colors][text])
        }
    }
}

/**
 * The gateway's tmux sessions: open one as a tab (made if new), rename it, or end it (asked first). Read through a
 * throwaway host shell each time the sheet opens.
 */
@Composable
private fun TmuxSheet(visible: Boolean, workspace: TerminalWorkspace, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var loading by remember { mutableStateOf(false) }
    var sessions by remember { mutableStateOf<List<TmuxSession>?>(null) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var ending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun load() {
        loading = true
        failure = null
        scope.launch {
            workspace.listTmux().onSuccess { sessions = it }.onFailure { failure = it }
            loading = false
        }
    }
    LaunchedEffect(visible) { if (visible) load() }
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.port3term_new_tmux), stringResource(Res.string.port3term_new_tmux_detail))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                stringResource(Res.string.port3term_tmux_new),
                onClick = { onOpen(workspace.newTmuxName(sessions.orEmpty().map { it.name })) },
                size = ButtonSize.Small,
                leadingIcon = Lucide.Plus,
                modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.port3term_refresh), onClick = ::load, enabled = !loading)
        }
        when {
            loading && sessions == null -> Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner(Modifier.size(16.dp))
                Text(stringResource(Res.string.port3term_tmux_loading), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
            sessions?.isEmpty() == true -> Text(
                stringResource(Res.string.port3term_tmux_empty),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(16.dp),
            )
        }
        failure?.let { TmuxFailureLine(it) }
        sessions.orEmpty().forEach { s ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = Theme[typography][code], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(Res.string.port3term_tmux_counts, s.windows, s.attached),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                    )
                }
                Button(stringResource(Res.string.port3term_tmux_open), onClick = { onOpen(s.name) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.port3term_tmux_rename), onClick = { renaming = s.name }, enabled = !busy)
                IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.port3term_tmux_end), onClick = { ending = s.name }, enabled = !busy)
            }
        }
    }
    // Renaming: the new name must be one tmux keeps as typed.
    val nameField = rememberTextFieldState()
    LaunchedEffect(renaming) { renaming?.let { nameField.setTextAndPlaceCursorAtEnd(it) } }
    val typed = nameField.text.toString()
    val clean = Tmux.cleanName(typed)
    Dialog(
        visible = renaming != null,
        onDismissRequest = { renaming = null },
        title = stringResource(Res.string.port3term_tmux_rename),
        actions = {
            Button(stringResource(Res.string.port3term_cancel), onClick = { renaming = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(Res.string.port3term_tmux_rename),
                enabled = clean != null && clean != renaming && !busy,
                onClick = {
                    val from = renaming ?: return@Button
                    val to = clean ?: return@Button
                    busy = true
                    scope.launch {
                        workspace.renameTmux(from, to).onFailure { failure = it }
                        busy = false
                        renaming = null
                        load()
                    }
                },
                size = ButtonSize.Small,
            )
        },
    ) {
        TextField(
            nameField,
            label = stringResource(Res.string.port3term_tmux_name),
            supportingText = stringResource(Res.string.port3term_tmux_name_rule),
            error = if (typed.isNotEmpty() && clean == null) stringResource(Res.string.port3term_tmux_name_rule) else null,
            autofocus = true,
        )
    }
    // Ending a session stops what runs in it: asked first.
    Dialog(
        visible = ending != null,
        onDismissRequest = { ending = null },
        title = stringResource(Res.string.port3term_tmux_end_title, ending.orEmpty()),
        message = stringResource(Res.string.port3term_tmux_end_message),
        actions = {
            Button(stringResource(Res.string.port3term_cancel), onClick = { ending = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(Res.string.port3term_tmux_end),
                enabled = !busy,
                onClick = {
                    val name = ending ?: return@Button
                    busy = true
                    scope.launch {
                        workspace.killTmux(name).onFailure { failure = it }
                        busy = false
                        ending = null
                        load()
                    }
                },
                variant = ButtonVariant.Danger,
                size = ButtonSize.Small,
            )
        },
    )
}

@Composable
private fun TmuxFailureLine(failure: Throwable) {
    val problem = (failure as? TmuxFailure)?.problem
    val detail = (failure as? TmuxFailure)?.detail
    val words = when {
        problem != null -> stringResource(terminalProblemText(problem))
        detail != null -> stringResource(Res.string.port3term_tmux_failed, detail)
        else -> stringResource(Res.string.port3term_tmux_timeout)
    }
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

/** Whether the chat's terminal page is open over the chat, and on which chat. */
class TerminalPanel {
    var open by mutableStateOf(false)
    var resume by mutableStateOf<String?>(null)
}

@Composable
fun rememberTerminalPanel(): TerminalPanel = remember { TerminalPanel() }

/** The chat menu's row: Open in terminal, the Hermes TUI on this chat. [dismiss] closes the menu first. */
@Composable
fun ChatTerminalMenuAction(panel: TerminalPanel, sessionId: String?, dismiss: () -> Unit) {
    if (terminalWorkspace() == null) return
    SheetAction(stringResource(Res.string.port3term_menu), Lucide.SquareTerminal, {
        dismiss()
        panel.resume = sessionId
        panel.open = true
    })
}

/**
 * The terminal over the chat (from the chat menu), and what the app does for the terminal wherever it shows: a
 * selection sent to a chat closes the pages over the chat ([onSentToChat]) so the share picker and the chat show, and
 * leaving the signed-in screens (sign-out, another gateway or profile) ends every tab.
 */
@Composable
fun TerminalOverlay(panel: TerminalPanel, gateway: GatewayUrl, profile: String?, onSentToChat: () -> Unit) {
    val workspace = remember { terminalWorkspace() } ?: return
    val changing = rememberChangingConfigurations()
    DisposableEffect(workspace, gateway, profile) {
        onDispose { if (!changing()) workspace.closeAll() }
    }
    LaunchedEffect(workspace) {
        workspace.sentToChat.collect {
            panel.open = false
            onSentToChat()
        }
    }
    if (panel.open) {
        PlatformBackHandler(enabled = true) { panel.open = false }
        TerminalPage(gateway, profile, onBack = { panel.open = false }, resume = panel.resume)
    }
}
