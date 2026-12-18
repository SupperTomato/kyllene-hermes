package dev.hermeskotlin.ui.botscreen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.CornerDownLeft
import com.composables.icons.lucide.Delete
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Hand
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.MonitorOff
import com.composables.icons.lucide.MonitorPlay
import com.composables.icons.lucide.MonitorX
import com.composables.icons.lucide.MousePointerClick
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.botscreen.BOT_SCREEN_CTRL_ALT_DEL
import dev.hermeskotlin.core.botscreen.BotScreenKey
import dev.hermeskotlin.core.botscreen.BotScreenKeyEvent
import dev.hermeskotlin.core.botscreen.BotScreenModifier
import dev.hermeskotlin.core.botscreen.BotScreenProblem
import dev.hermeskotlin.core.botscreen.botScreenChord
import dev.hermeskotlin.core.botscreen.botScreenTyping
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.KeepScreenOn
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.ListSpinner
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

/**
 * A bot's screen over the app: the live picture of the bot's own desktop, who holds it, and the user's hand on it
 * (Giton22/kyllene PR #319 and PR #321, MIT). Opening it is the tap that starts watching; Take over is a second tap,
 * after which a clear "You're in control" bar stays up with Hand back. Leaving hands the screen back. Nothing of the
 * screen is recorded or kept.
 */
@Composable
fun BotScreenPane(target: BotScreenTarget, onClose: () -> Unit, modifier: Modifier = Modifier, viewModel: BotScreenViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, target) { viewModel.bind(target) }
    DisposableEffect(viewModel) { onDispose { viewModel.leave() } }
    // The tap that opened the pane is the tap to watch: a running screen opens at once, a stopped one waits for Start.
    val stage = botScreenPaneStage(state)
    var watchedOnce by remember(target) { mutableStateOf(false) }
    LaunchedEffect(stage, watchedOnce) {
        if (stage == BotScreenPaneStage.Ready && !watchedOnce) {
            watchedOnce = true
            viewModel.watch()
        }
    }
    KeepScreenOn(stage == BotScreenPaneStage.Watching)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val clipboardOn = LocalAppSettings.current.botScreen.clipboard
    BotScreenView(
        state = state,
        botName = target.label,
        onBack = onClose,
        onStart = viewModel::start,
        onWatch = viewModel::watch,
        onRefresh = viewModel::refresh,
        onTakeOver = viewModel::takeOver,
        onHandBack = viewModel::handBack,
        onViewerEvent = viewModel::viewerEvent,
        onZoom = viewModel::setZoom,
        clipboard = clipboardOn,
        onCopy = {
            viewModel.copySelection { copied -> scope.launch { clipboard.setClipEntry(plainTextClipEntry(copied)) } }
        },
        onPaste = { handle ->
            scope.launch {
                val pasted = dev.hermeskotlin.ui.terminal.terminalClipText(clipboard.getClipEntry())?.takeIf { it.isNotEmpty() }
                if (pasted != null) handle?.paste(pasted.take(BOT_SCREEN_PASTE_LIMIT))
                viewModel.pasted(pasted != null)
            }
        },
        onNoteShown = viewModel::noteShown,
        modifier = modifier,
    )
}

/** The most a Paste sends to the bot's screen (the gateway's Xvnc takes 256 KB of clipboard; PR #321 sent 64 KB). */
internal const val BOT_SCREEN_PASTE_LIMIT = 65_536

/**
 * The bot's screen as a pure view, for the app and the snapshots: the header, who holds the screen, the picture (or
 * why there's none), and the keys and clipboard while the user is in control. [screen] draws the picture: the app's
 * viewer, or a made-up desktop in previews.
 */
@Composable
internal fun BotScreenView(
    state: BotScreenUiState,
    botName: String,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onWatch: () -> Unit,
    onRefresh: () -> Unit = {},
    onTakeOver: () -> Unit,
    onHandBack: () -> Unit,
    onViewerEvent: (BotScreenViewerEvent) -> Unit = {},
    onZoom: (Float) -> Unit = {},
    clipboard: Boolean = false,
    onCopy: () -> Unit = {},
    onPaste: (BotScreenViewerHandle?) -> Unit = {},
    onNoteShown: () -> Unit = {},
    modifier: Modifier = Modifier,
    screen: @Composable (onHandle: (BotScreenViewerHandle) -> Unit, area: Modifier) -> Unit = { onHandle, area ->
        BotScreenViewer(state.streamUrl.orEmpty(), viewOnly = !state.holding, onHandle = onHandle, onEvent = onViewerEvent, modifier = area)
    },
) {
    val stage = botScreenPaneStage(state)
    var handle by remember { mutableStateOf<BotScreenViewerHandle?>(null) }
    // The page carries out the zoom and the lease; it is told again once the screen shows, in case it wasn't up yet.
    LaunchedEffect(handle, state.zoom) { handle?.setZoom(state.zoom) }
    LaunchedEffect(handle, state.holding, state.stage) { handle?.viewOnly(!state.holding) }
    val held = remember { mutableStateListOf<BotScreenModifier>() }
    LaunchedEffect(state.holding) { if (!state.holding) held.clear() }
    fun send(events: List<BotScreenKeyEvent>) {
        val h = handle ?: return
        if (!state.holding) return
        events.forEach { h.key(it.keysym, it.down) }
    }
    fun press(keysym: Int) {
        send(botScreenChord(keysym, held.toList()))
        held.clear()
    }
    BoxWithConstraints(modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val compact = maxHeight < 420.dp || maxWidth < 360.dp
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .padding(bottom = 8.dp)
                // On a keyboard, the keys with no character go to the bot's screen while the user holds it.
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || !state.holding) return@onPreviewKeyEvent false
                    val key = botScreenKeyFor(event.key) ?: return@onPreviewKeyEvent false
                    val mods = buildList {
                        if (event.isCtrlPressed) add(BotScreenModifier.Ctrl)
                        if (event.isAltPressed) add(BotScreenModifier.Alt)
                    }
                    send(botScreenChord(key.keysym, mods))
                    true
                },
        ) {
            SubpageHeader(
                stringResource(Res.string.botscreen_title, botName),
                onBack,
                subtitle = if (compact) null else botScreenSubtitle(state),
                actions = {
                    IconButton(Lucide.RefreshCw, stringResource(Res.string.botscreen_check_again), onClick = onRefresh)
                },
            )
            if (state.supported && state.status != null && stage in BotScreenControlStages) {
                BotScreenControl(state, compact, onTakeOver, onHandBack, canTakeOver = stage == BotScreenPaneStage.Watching)
            }
            state.problem?.takeIf { stage == BotScreenPaneStage.Watching || stage == BotScreenPaneStage.Ready }?.let {
                BotScreenProblemLine(botScreenProblemText(it))
            }
            val shape = RoundedCornerShape(Theme[radii][radiusMedium])
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(shape)
                    // In control, the picture carries the accent's frame, as Hermes Desktop's viewer does.
                    .then(if (state.holding) Modifier.border(BorderStroke(2.dp, Theme[colors][accent]), shape) else Modifier.border(BorderStroke(1.dp, Theme[colors][stroke]), shape)),
            ) {
                state.streamUrl?.let { screen({ handle = it }, Modifier.fillMaxSize()) }
                BotScreenStageContent(stage, state, botName, onStart, onWatch, onRefresh)
            }
            if (stage == BotScreenPaneStage.Watching) {
                // On the cover screen the picture needs the room; a pinch still zooms it there.
                if (!compact) BotScreenZoomRow(state.zoom, onZoom)
                if (state.holding) {
                    BotScreenKeys(
                        held = held,
                        compact = compact,
                        onKey = ::press,
                        onToggle = { mod -> if (mod in held) held.remove(mod) else held.add(mod) },
                        onCtrlAltDel = { send(BOT_SCREEN_CTRL_ALT_DEL); held.clear() },
                        onTyped = { typed -> send(botScreenTyping(typed, held.toList())); held.clear() },
                    )
                    if (clipboard) BotScreenClipRow(state, onCopy = onCopy, onPaste = { onPaste(handle) })
                }
            }
            state.note?.let { note ->
                BotScreenNoteLine(note)
                LaunchedEffect(note) {
                    kotlinx.coroutines.delay(BOT_SCREEN_NOTE_MS)
                    onNoteShown()
                }
            }
        }
    }
}

private const val BOT_SCREEN_NOTE_MS = 3_000L

/** The stages that show who holds the screen. */
private val BotScreenControlStages = setOf(BotScreenPaneStage.Watching, BotScreenPaneStage.Opening, BotScreenPaneStage.Ready, BotScreenPaneStage.Failed)

/** The size and placement of the screen, under the title. */
@Composable
private fun botScreenSubtitle(state: BotScreenUiState): String? {
    val status = state.status ?: return null
    if (!status.running || status.geometry.isBlank()) return null
    return if (status.inSandbox) stringResource(Res.string.botscreen_subtitle_sandbox, status.geometry) else stringResource(Res.string.botscreen_subtitle, status.geometry)
}

/** Who holds the screen and the button that changes it: Take over (a second tap) or, in control, Hand back. */
@Composable
private fun BotScreenControl(state: BotScreenUiState, compact: Boolean, onTakeOver: () -> Unit, onHandBack: () -> Unit, canTakeOver: Boolean) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val inControl = state.holding
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .then(
                if (inControl) Modifier.clip(shape).background(Theme[colors][accentSoft]).border(BorderStroke(1.dp, Theme[colors][accentStroke]), shape)
                else Modifier.glass(shape),
            )
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        com.composeunstyled.UnstyledIcon(
            if (inControl) Lucide.Hand else Lucide.Eye,
            contentDescription = null,
            tint = Theme[colors][if (inControl) accentText else textSecondary],
            modifier = Modifier.size(20.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                botScreenHolderLabel(state),
                style = Theme[typography][label],
                color = Theme[colors][if (inControl) accentText else dev.hermeskotlin.designsystem.text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!compact) Text(
                stringResource(if (inControl) Res.string.botscreen_in_control_detail else Res.string.botscreen_watching_detail),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (inControl) {
            Button(stringResource(Res.string.botscreen_hand_back), onClick = onHandBack, size = ButtonSize.Small, loading = state.busy)
        } else {
            Button(
                stringResource(Res.string.botscreen_take_over),
                onClick = onTakeOver,
                size = ButtonSize.Small,
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.MousePointerClick,
                enabled = canTakeOver && !state.busy,
                loading = state.busy,
            )
        }
    }
}

@Composable
private fun botScreenHolderLabel(state: BotScreenUiState): String = when {
    state.holding -> stringResource(Res.string.botscreen_you_in_control)
    state.lease?.heldByHuman == true -> stringResource(Res.string.botscreen_someone_in_control)
    else -> stringResource(Res.string.botscreen_bot_in_control, state.target?.label ?: "Hermes")
}

/** What the gateway or the viewer said went wrong. */
@Composable
private fun BotScreenProblemLine(message: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        com.composeunstyled.UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(16.dp))
        Text(message, style = Theme[typography][bodySmall], color = Theme[colors][danger])
    }
}

/** A Copy or Paste that just finished. */
@Composable
private fun BotScreenNoteLine(note: BotScreenClipNote) {
    val words = stringResource(
        when (note) {
            BotScreenClipNote.Copied -> Res.string.botscreen_note_copied
            BotScreenClipNote.Pasted -> Res.string.botscreen_note_pasted
            BotScreenClipNote.NothingSelected -> Res.string.botscreen_note_nothing_selected
            BotScreenClipNote.CopyFailed -> Res.string.botscreen_note_copy_failed
            BotScreenClipNote.ClipboardEmpty -> Res.string.botscreen_note_clipboard_empty
        },
    )
    Text(
        words,
        style = Theme[typography][bodySmall],
        color = Theme[colors][textSecondary],
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** The words for a problem: the app's own, or the gateway's when it gave any. */
@Composable
internal fun botScreenProblemText(problem: BotScreenProblem): String = when (problem.kind) {
    BotScreenProblem.Kind.Unreachable -> stringResource(Res.string.botscreen_problem_unreachable)
    BotScreenProblem.Kind.Gateway -> problem.detail?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.botscreen_problem_gateway)
    BotScreenProblem.Kind.NoScreen -> stringResource(Res.string.botscreen_unsupported_title)
    BotScreenProblem.Kind.ViewerFailed -> stringResource(
        when (problem.detail) {
            "too-old" -> Res.string.botscreen_viewer_too_old
            "refused" -> Res.string.botscreen_viewer_refused
            "closed" -> Res.string.botscreen_viewer_dropped
            "no-browser", "no-page" -> Res.string.botscreen_viewer_no_browser
            else -> Res.string.botscreen_viewer_failed
        },
    )
    BotScreenProblem.Kind.Closed -> stringResource(Res.string.botscreen_viewer_closed)
    BotScreenProblem.Kind.NotOpen -> stringResource(Res.string.botscreen_problem_not_open)
    BotScreenProblem.Kind.Refused -> stringResource(Res.string.botscreen_problem_refused)
}

/** The picture's place when there's no picture yet: a spinner, or why not and what to do. */
@Composable
private fun BotScreenStageContent(stage: BotScreenPaneStage, state: BotScreenUiState, botName: String, onStart: () -> Unit, onWatch: () -> Unit, onRefresh: () -> Unit) {
    when (stage) {
        BotScreenPaneStage.Watching -> Unit
        BotScreenPaneStage.Looking, BotScreenPaneStage.Opening -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ListSpinner() }
        BotScreenPaneStage.Unsupported -> EmptyState(
            Lucide.MonitorX,
            stringResource(Res.string.botscreen_unsupported_title),
            stringResource(Res.string.botscreen_unsupported_body),
        )
        BotScreenPaneStage.HostUnsupported -> EmptyState(
            Lucide.MonitorX,
            stringResource(Res.string.botscreen_host_title),
            stringResource(Res.string.botscreen_host_body),
        )
        BotScreenPaneStage.NotInstalled -> BotScreenNotInstalled(state, onRefresh)
        BotScreenPaneStage.Blocked -> EmptyState(
            Lucide.TriangleAlert,
            stringResource(Res.string.botscreen_blocked_title),
            state.status?.blocker ?: "",
            error = true,
            action = { Button(stringResource(Res.string.botscreen_check_again), onClick = onRefresh, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw) },
        )
        BotScreenPaneStage.Stopped -> EmptyState(
            Lucide.MonitorOff,
            stringResource(Res.string.botscreen_stopped_title),
            stringResource(Res.string.botscreen_stopped_body, botName),
            action = { Button(stringResource(Res.string.botscreen_start), onClick = onStart, leadingIcon = Lucide.MonitorPlay) },
        )
        BotScreenPaneStage.Ready -> EmptyState(
            Lucide.Monitor,
            stringResource(Res.string.botscreen_ready_title, botName),
            stringResource(Res.string.botscreen_ready_body),
            action = { Button(stringResource(Res.string.botscreen_watch), onClick = onWatch, leadingIcon = Lucide.Eye) },
        )
        BotScreenPaneStage.Failed -> EmptyState(
            Lucide.MonitorOff,
            stringResource(Res.string.botscreen_failed_title),
            state.problem?.let { botScreenProblemText(it) } ?: stringResource(Res.string.botscreen_viewer_failed),
            error = true,
            action = { Button(stringResource(Res.string.botscreen_open_again), onClick = onWatch, leadingIcon = Lucide.MonitorPlay) },
        )
    }
}

/** Not installed on the gateway host: the exact command to run there, to copy, and Check again. */
@Composable
private fun BotScreenNotInstalled(state: BotScreenUiState, onRefresh: () -> Unit) {
    val status = state.status
    val command = status?.installCommand
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    EmptyState(
        Lucide.Monitor,
        stringResource(Res.string.botscreen_not_installed_title),
        if (status?.inSandbox == true) stringResource(Res.string.botscreen_not_installed_sandbox) else stringResource(Res.string.botscreen_not_installed_body),
        action = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (command != null) {
                    CopyableOnDesktop {
                        Text(
                            command,
                            style = Theme[typography][code],
                            color = Theme[colors][dev.hermeskotlin.designsystem.text],
                            modifier = Modifier.clip(RoundedCornerShape(Theme[radii][radiusSmall])).background(Theme[colors][well]).padding(10.dp),
                        )
                    }
                    Button(
                        stringResource(if (copied) Res.string.botscreen_copied else Res.string.botscreen_copy_command),
                        onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(command)); copied = true } },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                    )
                } else if (status != null && status.missing.isNotEmpty()) {
                    Text(stringResource(Res.string.botscreen_missing, status.missing.joinToString(", ")), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                }
                Button(stringResource(Res.string.botscreen_check_again), onClick = onRefresh, leadingIcon = Lucide.RefreshCw)
            }
        },
    )
}

/** How close the screen is looked at, and the buttons that change it (a desktop has no pinch). */
@Composable
private fun BotScreenZoomRow(zoom: Float, onZoom: (Float) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        IconButton(Lucide.ZoomOut, stringResource(Res.string.botscreen_zoom_out), onClick = { onZoom(botScreenZoomOut(zoom)) }, enabled = zoom > 1f)
        Text("${(zoom * 100).roundToInt()}%", style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.widthIn(min = 48.dp))
        IconButton(Lucide.ZoomIn, stringResource(Res.string.botscreen_zoom_in), onClick = { onZoom(botScreenZoomIn(zoom)) }, enabled = zoom < BOT_SCREEN_ZOOM_STEPS.last())
    }
}

/**
 * The keys a phone keyboard lacks (PR #321's phone controls): sticky Ctrl, Alt, Shift and Super for the next key,
 * Esc, Tab, the arrows, Enter, Backspace and Ctrl+Alt+Del, then a field whose typing goes straight to the bot's screen.
 */
@Composable
private fun BotScreenKeys(
    held: List<BotScreenModifier>,
    compact: Boolean,
    onKey: (Int) -> Unit,
    onToggle: (BotScreenModifier) -> Unit,
    onCtrlAltDel: () -> Unit,
    onTyped: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (mod in BotScreenModifier.entries) {
            Chip(botScreenModifierLabel(mod), selected = mod in held, onClick = { onToggle(mod) })
        }
        Chip("Esc", selected = false, onClick = { onKey(BotScreenKey.Escape.keysym) })
        Chip("Tab", selected = false, onClick = { onKey(BotScreenKey.Tab.keysym) })
        BotScreenKeyIcon(Lucide.ArrowLeft, stringResource(Res.string.botscreen_key_left)) { onKey(BotScreenKey.Left.keysym) }
        BotScreenKeyIcon(Lucide.ArrowUp, stringResource(Res.string.botscreen_key_up)) { onKey(BotScreenKey.Up.keysym) }
        BotScreenKeyIcon(Lucide.ArrowDown, stringResource(Res.string.botscreen_key_down)) { onKey(BotScreenKey.Down.keysym) }
        BotScreenKeyIcon(Lucide.ArrowRight, stringResource(Res.string.botscreen_key_right)) { onKey(BotScreenKey.Right.keysym) }
        BotScreenKeyIcon(Lucide.Delete, stringResource(Res.string.botscreen_key_backspace)) { onKey(BotScreenKey.Backspace.keysym) }
        BotScreenKeyIcon(Lucide.CornerDownLeft, stringResource(Res.string.botscreen_key_enter)) { onKey(BotScreenKey.Enter.keysym) }
        Chip("Ctrl+Alt+Del", selected = false, onClick = onCtrlAltDel)
    }
    if (!compact) BotScreenTypeField(onTyped)
}

@Composable
private fun botScreenModifierLabel(mod: BotScreenModifier): String = when (mod) {
    BotScreenModifier.Ctrl -> "Ctrl"
    BotScreenModifier.Alt -> "Alt"
    BotScreenModifier.Shift -> "Shift"
    BotScreenModifier.Super -> stringResource(Res.string.botscreen_key_super)
}

@Composable
private fun BotScreenKeyIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(icon, description, onClick = onClick, iconSize = 18.dp)
}

/** A field whose typing goes to the bot's screen as keys: a key, not a message, so it empties as it sends. */
@Composable
private fun BotScreenTypeField(onTyped: (String) -> Unit) {
    val field = remember { TextFieldState() }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { typed ->
            if (typed.isNotEmpty()) {
                onTyped(typed)
                field.clearText()
            }
        }
    }
    TextField(
        state = field,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        placeholder = stringResource(Res.string.botscreen_type_here),
        autofocus = false,
    )
}

/** Copy and Paste with this device's clipboard, when Settings allows it (off by default). */
@Composable
private fun BotScreenClipRow(state: BotScreenUiState, onCopy: () -> Unit, onPaste: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(stringResource(Res.string.botscreen_paste), onClick = onPaste, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ClipboardPaste)
        if (state.copy == BotScreenCopySupport.Available) {
            Button(stringResource(Res.string.botscreen_copy), onClick = onCopy, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.ClipboardCopy)
        } else if (state.copy == BotScreenCopySupport.MissingPlugin) {
            Text(stringResource(Res.string.botscreen_copy_needs_plugin), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
        }
    }
}

/** The named key a keyboard key means, or null for a key that is only a character (the field types those). */
internal fun botScreenKeyFor(key: Key): BotScreenKey? = when (key) {
    Key.Escape -> BotScreenKey.Escape
    Key.Enter, Key.NumPadEnter -> BotScreenKey.Enter
    Key.Backspace -> BotScreenKey.Backspace
    Key.Tab -> BotScreenKey.Tab
    Key.DirectionLeft -> BotScreenKey.Left
    Key.DirectionRight -> BotScreenKey.Right
    Key.DirectionUp -> BotScreenKey.Up
    Key.DirectionDown -> BotScreenKey.Down
    Key.MoveHome -> BotScreenKey.Home
    Key.MoveEnd -> BotScreenKey.End
    Key.PageUp -> BotScreenKey.PageUp
    Key.PageDown -> BotScreenKey.PageDown
    Key.Delete -> BotScreenKey.Delete
    Key.Insert -> BotScreenKey.Insert
    Key.F1 -> BotScreenKey.F1
    Key.F2 -> BotScreenKey.F2
    Key.F3 -> BotScreenKey.F3
    Key.F4 -> BotScreenKey.F4
    Key.F5 -> BotScreenKey.F5
    Key.F6 -> BotScreenKey.F6
    Key.F7 -> BotScreenKey.F7
    Key.F8 -> BotScreenKey.F8
    Key.F9 -> BotScreenKey.F9
    Key.F10 -> BotScreenKey.F10
    Key.F11 -> BotScreenKey.F11
    Key.F12 -> BotScreenKey.F12
    else -> null
}
