package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.GevHostApi
import dev.hermeskotlin.core.admin.GevHostPressure
import dev.hermeskotlin.core.admin.GevPressureTrigger
import dev.hermeskotlin.core.chat.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.GatewayEventsSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.admin.ProvidersPage
import dev.hermeskotlin.ui.magpie.liveClockTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.terminal.TerminalWorkspace
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/**
 * Gateway and turn status in the open chat (round 3, gateway-events), above the composer: the stalled-turn notice with
 * its Stop, a turn a restart or a drop stopped partway, a broken provider key, the gateway's computer short of memory or
 * disk, a reclaimed session, the agent's background processes as they print, its terminal read and a usage limit to ask
 * again after. Quiet: shown here only, never as a notification. Nothing without the app's chat host (a preview).
 *
 * [onStop] is this chat's own Stop (the reply only, as the task card's), not an app-wide stop.
 */
@Composable
internal fun GevChatBanners(onStop: () -> Unit, connected: Boolean) {
    val sources = remember {
        runCatching {
            val koin = KoinPlatform.getKoinOrNull()
            GevSources(koin?.getOrNull<ChatHost>(), koin?.getOrNull<SettingsStore>(), koin?.getOrNull<GevHostApi>(), koin?.getOrNull<TerminalWorkspace>())
        }.getOrNull()
    }
    val host = sources?.host ?: return
    val session by host.session.collectAsState()
    val chat = session ?: return
    val state by chat.state.collectAsState()
    val stored = sources.settings?.settings?.collectAsState()?.value
    val settings = stored?.gatewayEvents ?: GatewayEventsSettings()
    Column {
        GevResumeLine(chat, state)
        GevCredentialBanner(chat, state)
        if (settings.hostPressureBanner) sources.hostApi?.let { GevPressureBanner(chat, it) }
        GevStallNotice(state, settings.stallSeconds, connected, onStop)
        GevMoaReferences(state)
        if (settings.processOutputCards) GevProcessCards(chat, state)
        state.gev.terminalReads.firstOrNull()?.let { read -> key(read.id) { GevTerminalReadCard(chat, read, connected, sources.terminals) } }
        GevInterruptedCard(chat, state, connected)
        GevLimitCard(chat, state, settings.askAgainOnLimit)
    }
}

private class GevSources(val host: ChatHost?, val settings: SettingsStore?, val hostApi: GevHostApi?, val terminals: TerminalWorkspace?)

/** Dismissals that hold app-wide until the gateway reports something else. */
internal object GevDismissed {
    val credential = MutableStateFlow<String?>(null)
    val pressure = MutableStateFlow<String?>(null)
}

private fun gevNow(): Long = Clock.System.now().toEpochMilliseconds()

/** The mixture-of-agents call in the working line: "Reference models 2 of 3", then "Aggregating · model". */
internal fun gevMoaStep(state: ChatState): LiveStep? {
    if (!state.running) return null
    val moa = state.gev.moa ?: return null
    if (moa.aggregating) {
        return LiveStep(Words.Of(Res.string.gev_moa_aggregating), moa.aggregator?.takeIf { it.isNotBlank() })
    }
    val done = moa.refsDone ?: return LiveStep(Words.Of(Res.string.gev_moa_started), moa.label?.takeIf { it.isNotBlank() })
    val total = moa.refsTotal ?: done
    return LiveStep(Words.Of(Res.string.gev_moa_refs, listOf(done, total)), moa.label?.takeIf { it.isNotBlank() })
}

/** One line card in the chat's colours: an [icon] in [tint], words, then [actions] or a ×. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GevBanner(
    message: String,
    icon: ImageVector,
    tint: Color,
    detail: String? = null,
    onDismiss: (() -> Unit)? = null,
    live: Boolean = false,
    below: (@Composable ColumnScope.() -> Unit)? = null,
    actions: (@Composable FlowRowScope.() -> Unit)? = null,
) {
    Surface(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()) {
        Column(
            Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                .let { if (live) it.semantics { liveRegion = LiveRegionMode.Polite } else it },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(message, style = Theme[typography][bodySmall], color = Theme[colors][textColor])
                    detail?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
                }
                if (onDismiss != null) IconButton(Lucide.X, contentDescription = stringResource(Res.string.gev_dismiss), onClick = onDismiss)
            }
            below?.invoke(this)
            if (actions != null) {
                // Wraps rather than scrolls: a design-system Button in a scrolling row shrinks to one letter.
                FlowRow(
                    Modifier.fillMaxWidth().padding(end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = actions,
                )
            }
        }
    }
}

/** A deferred resume loading the history on the gateway, or a reclaimed session being opened again. */
@Composable
private fun GevResumeLine(chat: ChatSession, state: ChatState) {
    val reclaim = state.gev.reclaim
    when {
        reclaim?.failed == true -> GevBanner(
            stringResource(Res.string.gev_reclaim_failed),
            Lucide.CircleAlert,
            Theme[colors][warning],
            detail = gevReclaimWhy(reclaim.reason),
            onDismiss = chat::gevDismissReclaim,
        ) {
            Button(stringResource(Res.string.gev_reconnect), onClick = { chat.gevDismissReclaim(); chat.retry() }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw)
        }
        reclaim != null -> GevBanner(stringResource(Res.string.gev_reclaim_resuming), Lucide.RefreshCw, Theme[colors][accentText], detail = gevReclaimWhy(reclaim.reason), live = true)
        else -> state.gev.resumeProgress?.let { progress ->
            if (progress.failed) {
                GevBanner(
                    stringResource(Res.string.gev_resume_failed),
                    Lucide.CircleAlert,
                    Theme[colors][danger],
                    detail = progress.message,
                    onDismiss = chat::gevDismissResumeProgress,
                )
            } else {
                GevBanner(stringResource(Res.string.gev_resume_loading), Lucide.RefreshCw, Theme[colors][accentText], live = true)
            }
        }
    }
}

@Composable
private fun gevReclaimWhy(reason: String): String? = when (reason) {
    "idle_timeout" -> stringResource(Res.string.gev_reclaim_idle)
    "lru_evict" -> stringResource(Res.string.gev_reclaim_evicted)
    "ws_orphan_reap" -> stringResource(Res.string.gev_reclaim_orphan)
    else -> null
}

/** The profile's provider key failed its probe: say so before a prompt or a call is spent on it; Fix opens Providers. */
@Composable
private fun GevCredentialBanner(chat: ChatSession, state: ChatState) {
    val problem = state.gev.credentialWarning ?: return
    val dismissed by GevDismissed.credential.collectAsState()
    var fixing by remember { mutableStateOf(false) }
    if (dismissed != problem) {
        GevBanner(
            stringResource(Res.string.gev_credential_title),
            Lucide.KeyRound,
            Theme[colors][warning],
            detail = problem,
            onDismiss = { GevDismissed.credential.value = problem },
        ) {
            Button(stringResource(Res.string.gev_credential_fix), onClick = { fixing = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
    BottomSheet(visible = fixing, onDismiss = { fixing = false }) {
        Box(Modifier.fillMaxWidth().heightIn(max = 720.dp)) {
            if (fixing) ProvidersPage(chat.gateway, chat.profile, onBack = { fixing = false }, onSessionExpired = { fixing = false })
        }
    }
}

/**
 * The gateway's computer short of memory or disk, or restarted out of memory (`/api/status`), read while the chat is in
 * sight: once on opening, then every few minutes. An unknown reading neither raises nor clears it.
 */
@Composable
private fun GevPressureBanner(chat: ChatSession, api: GevHostApi) {
    var pressure by remember(chat.gateway) { mutableStateOf(GevHostPressure()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chat.gateway, chat.profile) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val read = api.status(chat.gateway, chat.profile)
                if (read is ApiResult.Success) pressure = GevHostPressure.reconcile(pressure, read.value)
                delay(GEV_PRESSURE_READ_MS)
            }
        }
    }
    val trigger = pressure.trigger ?: return
    val dismissed by GevDismissed.pressure.collectAsState()
    if (dismissed == pressure.dismissKey) return
    val critical = trigger == GevPressureTrigger.DiskCritical || trigger == GevPressureTrigger.MemoryCritical
    val message = stringResource(
        when (trigger) {
            GevPressureTrigger.DiskCritical -> Res.string.gev_pressure_disk_critical
            GevPressureTrigger.MemoryCritical -> Res.string.gev_pressure_memory_critical
            GevPressureTrigger.OomRestart -> Res.string.gev_pressure_oom
            GevPressureTrigger.DiskElevated -> Res.string.gev_pressure_disk_elevated
            GevPressureTrigger.MemoryElevated -> Res.string.gev_pressure_memory_elevated
        },
    )
    val detail = when (trigger) {
        GevPressureTrigger.DiskCritical, GevPressureTrigger.DiskElevated ->
            pressure.diskFreeMb?.let { stringResource(Res.string.gev_pressure_disk_free, gevMegabytes(it)) }
        GevPressureTrigger.MemoryCritical, GevPressureTrigger.MemoryElevated ->
            pressure.memoryAvailableMb?.let { stringResource(Res.string.gev_pressure_memory_free, gevMegabytes(it)) }
        GevPressureTrigger.OomRestart -> stringResource(Res.string.gev_pressure_oom_detail)
    }
    GevBanner(
        message,
        if (trigger == GevPressureTrigger.DiskCritical || trigger == GevPressureTrigger.DiskElevated) Lucide.HardDrive else Lucide.TriangleAlert,
        if (critical) Theme[colors][danger] else Theme[colors][warning],
        detail = detail,
        onDismiss = { GevDismissed.pressure.value = pressure.dismissKey },
    )
}

/** Megabytes as "820 MB" or "3.4 GB". */
internal fun gevMegabytes(mb: Double): String =
    if (mb < 1024) "${mb.toLong()} MB" else "${(mb / 1024 * 10).toLong() / 10.0} GB"

private const val GEV_PRESSURE_READ_MS = 5 * 60_000L

/**
 * The running turn has sent nothing for [thresholdSeconds] while no tool works and nothing waits on the person: the
 * model call may hang (the socket's heartbeat can't tell). Any event clears it; Stop ends the reply.
 */
@Composable
private fun GevStallNotice(state: ChatState, thresholdSeconds: Int, connected: Boolean, onStop: () -> Unit) {
    if (thresholdSeconds <= 0 || !state.running || !connected) return
    var now by remember { mutableLongStateOf(gevNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = gevNow()
            delay(1_000)
        }
    }
    val silence = state.gevSilenceMillis(now) ?: return
    if (silence < thresholdSeconds * 1_000L) return
    GevBanner(
        stringResource(Res.string.gev_stall_title, runningTime(silence / 1_000)),
        Lucide.Hourglass,
        Theme[colors][warning],
        detail = stringResource(Res.string.gev_stall_detail),
        live = true,
    ) {
        Button(stringResource(Res.string.gev_stall_stop), onClick = onStop, variant = ButtonVariant.Danger, size = ButtonSize.Small)
    }
}

/** Each reference model's answer of the running mixture-of-agents call, folded under one line. */
@Composable
private fun GevMoaReferences(state: ChatState) {
    val refs = state.gev.moa?.references?.takeIf { state.running && it.isNotEmpty() } ?: return
    var open by remember { mutableStateOf(false) }
    GevBanner(
        stringResource(Res.string.gev_moa_references, refs.size),
        Lucide.Layers,
        Theme[colors][accentText],
        below = if (!open) null else ({
            Column(
                Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                refs.forEach { ref ->
                    Text(ref.label, style = Theme[typography][label], color = Theme[colors][textSecondary])
                    Text(ref.text, style = Theme[typography][bodySmall], color = Theme[colors][textColor])
                }
            }
        }),
    ) {
        Button(
            stringResource(if (open) Res.string.gev_hide else Res.string.gev_show),
            onClick = { open = !open },
            variant = ButtonVariant.Ghost,
            size = ButtonSize.Small,
            leadingIcon = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
        )
    }
}

/** What the agent's background processes print, live: the last line folded, the bounded tail open. */
@Composable
private fun GevProcessCards(chat: ChatSession, state: ChatState) {
    state.gev.processes.forEach { process -> key(process.processId) { GevProcessCard(chat, process) } }
}

@Composable
private fun GevProcessCard(chat: ChatSession, process: GevProcessOutput) {
    var open by remember { mutableStateOf(false) }
    GevBanner(
        stringResource(if (process.closed) Res.string.gev_process_closed else Res.string.gev_process_running, process.processId.removePrefix("proc_").take(12)),
        Lucide.Terminal,
        if (process.closed) Theme[colors][textTertiary] else Theme[colors][success],
        detail = process.lastLine?.take(160),
        onDismiss = { chat.gevDismissProcess(process.processId) },
        below = if (!open) null else ({
            Box(
                Modifier.fillMaxWidth().padding(end = 10.dp)
                    .background(Theme[colors][well], RoundedCornerShape(8.dp))
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
                    .padding(8.dp),
            ) {
                Text(process.tail, style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace), color = Theme[colors][textColor])
            }
        }),
    ) {
        Button(
            stringResource(if (open) Res.string.gev_hide else Res.string.gev_process_output),
            onClick = { open = !open },
            variant = ButtonVariant.Ghost,
            size = ButtonSize.Small,
            leadingIcon = if (open) Lucide.ChevronDown else Lucide.ChevronRight,
        )
    }
}

/**
 * The agent asks for the terminal's text (`terminal.read`). The card says what it will get, exactly, before anything
 * goes: this device's open terminal screen, pasted text, or nothing. It goes away when the agent's wait is over.
 */
@Composable
private fun GevTerminalReadCard(chat: ChatSession, read: GevTerminalRead, connected: Boolean, terminals: TerminalWorkspace?) {
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(gevNow()) }
    val received = remember(read.id) { read.receivedAtMillis ?: gevNow() }
    LaunchedEffect(read.id) {
        while (true) {
            now = gevNow()
            if (now - received >= GEV_TERMINAL_READ_SECONDS * 1_000L) {
                chat.gevExpireTerminalRead(read)
                break
            }
            delay(1_000)
        }
    }
    val left = (GEV_TERMINAL_READ_SECONDS - (now - received) / 1_000).coerceAtLeast(0)
    // What goes when Send is tapped: null until a choice is made; "" is nothing. Pasting derives it from the field.
    var picked by remember(read.id) { mutableStateOf<String?>(null) }
    var pasting by remember(read.id) { mutableStateOf(false) }
    var failure by remember(read.id) { mutableStateOf<String?>(null) }
    val pasted = rememberTextFieldState()
    val screen = terminals?.active?.session?.emulator
    val value = if (pasting) gevTerminalReadPasted(pasted.text.toString()) else picked
    GevBanner(
        stringResource(Res.string.gev_terminal_read_title),
        Lucide.Terminal,
        Theme[colors][accentText],
        detail = failure ?: stringResource(Res.string.gev_terminal_read_detail, left.toInt()),
        live = true,
        below = {
            if (pasting) {
                TextField(state = pasted, placeholder = stringResource(Res.string.gev_terminal_read_paste_hint), singleLine = false, maxLines = 6, modifier = Modifier.fillMaxWidth().padding(end = 10.dp))
            }
            value?.let { shown ->
                Text(
                    if (shown.isEmpty()) stringResource(Res.string.gev_terminal_read_gets_nothing) else stringResource(Res.string.gev_terminal_read_gets),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                )
                if (shown.isNotEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(end = 10.dp)
                            .background(Theme[colors][well], RoundedCornerShape(8.dp))
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) {
                        Text(shown, style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace), color = Theme[colors][textColor])
                    }
                }
            }
        },
    ) {
        if (screen != null) {
            Button(stringResource(Res.string.gev_terminal_read_screen), onClick = {
                pasting = false
                picked = gevTerminalReadValue(screen.screenText(), read.start, read.count, screen.rows)
            }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        Button(stringResource(Res.string.gev_terminal_read_paste), onClick = { pasting = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        Button(stringResource(Res.string.gev_terminal_read_nothing), onClick = {
            pasting = false
            picked = ""
        }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        val chosen = value
        Button(
            stringResource(Res.string.gev_terminal_read_send),
            onClick = { if (chosen != null) scope.launch { failure = chat.gevAnswerTerminalRead(read, chosen) } },
            enabled = connected && chosen != null,
            size = ButtonSize.Small,
        )
    }
}

/**
 * A turn that a gateway restart lost, or one that stopped while the link was down and whose reply looks unfinished:
 * says what finished last and offers to carry on (a fixed prompt, sent on the tap). Prompts held after a Stop can go.
 */
@Composable
private fun GevInterruptedCard(chat: ChatSession, state: ChatState, connected: Boolean) {
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf<String?>(null) }
    val card = state.gev.interrupted?.takeIf { state.gevShowsInterrupted() }
    if (card != null) {
        val lost = state.gev.lostTurns.size
        val step = card.lastStep?.let { tool ->
            val done = toolDone(tool)
            val title = done.title.text()
            stringResource(Res.string.gev_interrupted_last_step, done.detail?.let { "$title · $it" } ?: title)
        } ?: card.lastTodo?.let { stringResource(Res.string.gev_interrupted_last_todo, it) }
        val detail = listOfNotNull(failure, step, if (lost > 0) stringResource(Res.string.gev_interrupted_lost, lost) else null).joinToString("\n").ifBlank { null }
        GevBanner(
            stringResource(if (card.restart) Res.string.gev_interrupted_restart else Res.string.gev_interrupted_title),
            Lucide.RotateCcw,
            Theme[colors][warning],
            detail = detail,
            onDismiss = if (lost > 0) null else chat::gevDismissInterrupted,
        ) {
            if (lost > 0) {
                Button(stringResource(Res.string.gev_interrupted_discard), onClick = {
                    scope.launch { failure = chat.gevDiscardLostTurns() }
                }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = connected)
            }
            Button(stringResource(Res.string.gev_interrupted_continue), onClick = {
                scope.launch { if (chat.gevContinue() == SendOutcome.NotSent) failure = chat.state.value.error }
            }, size = ButtonSize.Small, enabled = connected)
        }
    }
    if (state.gev.queueHeld && !state.running) {
        GevBanner(
            stringResource(Res.string.gev_queue_held, state.gev.heldCount),
            Lucide.Info,
            Theme[colors][accentText],
            detail = failure.takeIf { card == null },
        ) {
            Button(stringResource(Res.string.gev_queue_send_now), onClick = {
                scope.launch { failure = chat.gevResumeQueue() }
            }, size = ButtonSize.Small, enabled = connected)
        }
    }
}

/**
 * The reply stopped on a usage limit that says when it lifts. Asking again is a paid turn nobody sent: it's scheduled
 * only by a tap here or by the setting, and the card then says what goes and when, with Cancel.
 */
@Composable
private fun GevLimitCard(chat: ChatSession, state: ChatState, auto: Boolean) {
    val hit = state.gev.limitHit ?: return
    LaunchedEffect(hit.resetsAtMillis, auto) {
        if (auto && !hit.armed && !hit.cancelled && hit.promptText != null) chat.gevArmAskAgain()
    }
    val lifts = liveClockTime(hit.resetsAtMillis)
    if (hit.armed) {
        GevBanner(
            stringResource(Res.string.gev_limit_armed, liveClockTime(hit.askAgainAtMillis())),
            Lucide.Hourglass,
            Theme[colors][accentText],
            detail = stringResource(Res.string.gev_limit_armed_detail, hit.promptText.orEmpty().take(200)),
        ) {
            Button(stringResource(Res.string.gev_limit_cancel), onClick = chat::gevCancelAskAgain, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    } else {
        GevBanner(
            stringResource(Res.string.gev_limit_title, lifts),
            Lucide.Hourglass,
            Theme[colors][warning],
            detail = hit.message?.takeIf { it.isNotBlank() },
            onDismiss = chat::gevDismissLimit,
        ) {
            if (hit.promptText != null) {
                Button(stringResource(Res.string.gev_limit_ask_again), onClick = { chat.gevArmAskAgain() }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
    }
}
