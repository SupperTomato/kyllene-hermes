package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.UnstyledIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Unlink
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.desktop4.Desktop4Settings
import dev.hermeskotlin.core.desktop4.LocalComputer4Outcome
import dev.hermeskotlin.core.desktop4.LocalComputer4Shells
import dev.hermeskotlin.core.desktop4.LocalComputer4Step
import dev.hermeskotlin.core.desktop4.localComputer4Asks
import dev.hermeskotlin.core.desktop4.localComputer4ChatKey
import dev.hermeskotlin.core.desktop4.localComputer4Result
import dev.hermeskotlin.core.desktop4.localComputer4Risky
import dev.hermeskotlin.core.desktop4.localComputer4Steps
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.DialogCard
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.InfoRow
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import dev.hermeskotlin.designsystem.text as textColor

private fun desktop4SettingsStore(): SettingsStore? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull()

/**
 * The chat menu's Link this computer / Unlink this computer (desktop, with commands on in Settings › Desktop): one tap
 * each. Linking gives the chat a new random token; unlinking ends its shell and nothing of its replies runs again.
 */
@Composable
fun LocalComputer4MenuAction(gateway: String, profile: String?, sessionId: String?, dismiss: () -> Unit) {
    if (!isDesktop || sessionId == null) return
    val shells = remember { localComputer4Shells() } ?: return
    val store = remember { desktop4SettingsStore() } ?: return
    val settings by store.settings.collectAsState()
    val d4 = settings?.desktop4 ?: return
    if (!d4.localCommands) return
    val chat = localComputer4ChatKey(gateway, profile, sessionId)
    val linked = chat in d4.linkedChats
    val scope = rememberCoroutineScope()
    SheetAction(
        stringResource(if (linked) Res.string.d4_lc_menu_unlink else Res.string.d4_lc_menu_link),
        if (linked) Lucide.Unlink else Lucide.SquareTerminal,
        {
            dismiss()
            scope.launch {
                if (linked) {
                    store.update { it.copy(desktop4 = it.desktop4.unlinked(chat)) }
                    shells.close(chat)
                } else {
                    LocalComputer4Notes.forget(chat)
                    store.update { it.copy(desktop4 = it.desktop4.linked(chat)) }
                }
            }
        },
        destructive = linked,
    )
}

/** The replies of one chat already looked at: present when it was first seen here, or answered since. */
private class LocalComputer4Seen {
    var primed by mutableStateOf(false)
    val keys = mutableStateListOf<String>()
    fun has(message: ChatMessage.Assistant) = message.key in keys || "t:${message.text.hashCode()}" in keys
    fun add(message: ChatMessage.Assistant) {
        keys += message.key
        keys += "t:${message.text.hashCode()}"
    }
}

/**
 * Drawn with the open chat (App.kt): when a reply in a chat linked to this computer ends with blocks fenced for its
 * token, shows each one and runs them only on Run (commands on the always-allow list run at once, unless risky), in
 * the chat's own shell, then sends what they did as the next message. Replies already there when the chat opened, a
 * block with another token or none, and any chat not linked run nothing.
 */
@Composable
fun LocalComputer4ChatOverlay(gateway: String, profile: String?, sessionId: String?, state: ChatState, onSend: (String) -> Unit) {
    if (!isDesktop || sessionId == null) return
    val shells = remember { localComputer4Shells() } ?: return
    val store = remember { desktop4SettingsStore() } ?: return
    val settings by store.settings.collectAsState()
    val d4 = settings?.desktop4 ?: return
    val chat = localComputer4ChatKey(gateway, profile, sessionId)
    val token = d4.tokenFor(chat) ?: return
    val seen = remember(chat) { LocalComputer4Seen() }
    LaunchedEffect(chat, state.historyLoaded) {
        if (state.historyLoaded && !seen.primed) {
            state.messages.filterIsInstance<ChatMessage.Assistant>().forEach(seen::add)
            seen.primed = true
        }
    }
    val last = state.messages.lastOrNull() as? ChatMessage.Assistant
    val candidate = last?.takeIf { seen.primed && !state.running && !it.streaming && !seen.has(it) }
    val steps = remember(candidate?.key, candidate?.text, token) {
        candidate?.let { runCatching { localComputer4Steps(it.text, token) }.getOrDefault(emptyList()) }.orEmpty()
    }
    if (candidate == null || steps.isEmpty()) return
    val home = shells.machine.home
    val cwd = remember(chat) { shells.forChat(chat).cwd }
    val asks = remember(steps, d4.alwaysAllow) { steps.any { localComputer4Asks(it, d4, home, cwd) } }
    val scope = rememberCoroutineScope()
    var running by remember(candidate.key) { mutableStateOf<Int?>(null) }
    val allow = remember(candidate.key) { mutableStateListOf<Int>() }

    fun finish(outcomes: List<Pair<LocalComputer4Step, LocalComputer4Outcome>>?) {
        seen.add(candidate)
        running = null
        if (outcomes != null) onSend(localComputer4Result(outcomes))
    }

    fun runAll() {
        if (running != null) return
        running = 0
        scope.launch {
            allow.forEach { i -> steps.getOrNull(i)?.takeIf { !it.isWrite }?.let { step -> store.update { s -> s.copy(desktop4 = s.desktop4.allowing(step.script)) } } }
            val shell = shells.forChat(chat)
            val outcomes = mutableListOf<Pair<LocalComputer4Step, LocalComputer4Outcome>>()
            for ((i, step) in steps.withIndex()) {
                running = i
                val run = try {
                    if (step.isWrite) shell.write(step.path!!, step.content) else shell.run(step.script, d4.commandTimeoutSeconds * 1000L)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    dev.hermeskotlin.core.desktop4.LocalComputer4Run(1, e.message ?: "failed")
                }
                outcomes += step to LocalComputer4Outcome.Ran(run.exitCode, run.output)
            }
            finish(outcomes)
        }
    }

    // Nothing to ask: every command is on the always-allow list and none is risky.
    LaunchedEffect(candidate.key, asks) { if (!asks) runAll() }
    if (!asks && running == null) return
    LocalComputer4Ask(
        steps = steps,
        host = shells.machine.host,
        risky = { localComputer4Risky(it, home, cwd) },
        allowed = allow,
        running = running,
        onRun = ::runAll,
        onRefuse = { finish(steps.map { it to LocalComputer4Outcome.Refused }) },
        onStop = { shells.close(chat) },
        onUnlink = {
            finish(null)
            scope.launch {
                store.update { it.copy(desktop4 = it.desktop4.unlinked(chat)) }
                shells.close(chat)
            }
        },
    )
}

/** The question before blocks run: each block as written, risky ones marked, and Run, Refuse or Unlink. */
@Composable
internal fun LocalComputer4Ask(
    steps: List<LocalComputer4Step>,
    host: String,
    risky: (LocalComputer4Step) -> Boolean,
    allowed: MutableList<Int>,
    running: Int?,
    onRun: () -> Unit,
    onRefuse: () -> Unit,
    onStop: () -> Unit,
    onUnlink: () -> Unit,
    visible: Boolean = true,
    inPlace: Boolean = false,
) {
    val title = stringResource(Res.string.d4_lc_ask_title)
    val message = if (running != null) stringResource(Res.string.d4_lc_running, running + 1, steps.size)
    else stringResource(Res.string.d4_lc_ask_message, host)
    // A short window (the cover screen): the words scroll with the steps, so more of the steps shows above the buttons.
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val compact = window < 480.dp
    val listMax = (window - if (compact) 190.dp else 240.dp).coerceIn(72.dp, 360.dp)
    val scroll = rememberScrollState()
    // Run waits until the list has been scrolled to its end once (at once when it all fits), so nothing runs unseen.
    var reachedEnd by remember(steps) { mutableStateOf(false) }
    val atEnd = scroll.maxValue == 0 || scroll.value >= scroll.maxValue
    if (atEnd && !reachedEnd) reachedEnd = true
    val seenAll = reachedEnd || atEnd
    val actions: @Composable RowScope.() -> Unit = {
        if (running != null) {
            Button(stringResource(Res.string.d4_lc_stop), onClick = onStop, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        } else {
            Button(stringResource(Res.string.d4_lc_refuse), onClick = onRefuse, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            // With several steps, the button says it runs them all; it waits until every step has been on screen.
            Button(
                if (steps.size > 1) stringResource(Res.string.d4_lc_run_all, steps.size) else stringResource(Res.string.d4_lc_run),
                onClick = onRun,
                size = ButtonSize.Small,
                enabled = seenAll,
            )
        }
    }
    // The steps scroll in what the window leaves after the title, the words and the buttons, so Run and Refuse stay on
    // screen even on the cover screen.
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.heightIn(max = listMax).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (compact) Text(message, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            steps.forEachIndexed { i, step ->
                val harm = risky(step)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Each step says what it is: a command for the shell, or a file written as it is.
                    Text(
                        if (step.isWrite) stringResource(Res.string.d4_lc_write, i + 1, steps.size, step.path.orEmpty()) else stringResource(Res.string.d4_lc_command, i + 1, steps.size),
                        style = Theme[typography][label],
                        color = Theme[colors][textColor],
                    )
                    Text(
                        (if (step.isWrite) step.content.trimEnd() else step.script.trimEnd()).take(4000),
                        style = Theme[typography][code],
                        color = Theme[colors][textColor],
                        modifier = Modifier.fillMaxWidth()
                            .background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium]))
                            .padding(10.dp),
                    )
                    if (harm) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.padding(top = 2.dp).size(16.dp))
                            Text(stringResource(Res.string.d4_lc_risky), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                        }
                    } else if (!step.isWrite && running == null) {
                        Chip(
                            stringResource(Res.string.d4_lc_always),
                            selected = i in allowed,
                            onClick = { if (i in allowed) allowed -= i else allowed += i },
                        )
                    }
                }
            }
            // Unlinking is a choice of its own, kept out of the row of Refuse and Run.
            if (running == null) {
                Button(stringResource(Res.string.d4_lc_unlink), onClick = onUnlink, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Unlink)
            }
        }
        // Why Run is greyed: it waits until every step has been scrolled into view.
        if (running == null && !seenAll) {
            Text(stringResource(Res.string.d4_lc_scroll_hint), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
    }
    // In place: the dialog's card alone, for the snapshots.
    if (inPlace) {
        DialogCard(title, message.takeIf { !compact }, actions = actions, content = content)
    } else {
        Dialog(
            visible = visible,
            onDismissRequest = { if (running == null) onRefuse() },
            title = title,
            message = message.takeIf { !compact },
            actions = actions,
            content = content,
        )
    }
}

/**
 * Settings › Desktop: Hermes running commands on this computer, off by default; with it on, how many chats are linked
 * (and unlinking them all), and the always-allow list (and clearing it). Hidden where there is no POSIX shell.
 */
@Composable
fun LocalComputer4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (!isDesktop) return
    val shells = remember { localComputer4Shells() } ?: return
    val d4 = settings.desktop4
    SwitchRow(
        title = stringResource(Res.string.d4_lc_settings_title),
        detail = stringResource(Res.string.d4_lc_settings_detail),
        checked = d4.localCommands,
        onCheckedChange = { on ->
            // Off unlinks every chat and ends their shells: turning it on again starts from nothing linked.
            if (!on) shells.closeAll()
            onUpdate { it.copy(desktop4 = if (on) it.desktop4.copy(localCommands = true) else it.desktop4.copy(localCommands = false, linkedChats = emptyMap())) }
        },
        icon = Lucide.SquareTerminal,
    )
    Divider()
    if (d4.localCommands) {
        InfoRow(stringResource(Res.string.d4_lc_linked), d4.linkedChats.size.toString())
        Divider()
        if (d4.linkedChats.isNotEmpty()) {
            ActionRow(stringResource(Res.string.d4_lc_unlink_all), Lucide.Unlink) {
                shells.closeAll()
                onUpdate { it.copy(desktop4 = it.desktop4.copy(linkedChats = emptyMap())) }
            }
            Divider()
        }
    }
    if (d4.alwaysAllow.isNotEmpty()) {
        InfoRow(stringResource(Res.string.d4_lc_allowed), d4.alwaysAllow.size.toString())
        Divider()
        ActionRow(stringResource(Res.string.d4_lc_clear_allowed), Lucide.ShieldCheck) {
            onUpdate { it.copy(desktop4 = it.desktop4.copy(alwaysAllow = emptyList())) }
        }
        Divider()
    }
}

/** Whether [settings] would let any reply run here: for tests and the settings page's summary. */
internal fun localComputer4Active(settings: Desktop4Settings, shells: LocalComputer4Shells?): Boolean =
    shells?.available == true && settings.localCommands && settings.linkedChats.isNotEmpty()
