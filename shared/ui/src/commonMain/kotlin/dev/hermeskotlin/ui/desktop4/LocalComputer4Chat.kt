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
import dev.hermeskotlin.core.desktop4.LocalComputer4Risk
import dev.hermeskotlin.core.desktop4.localComputer4RiskReasons
import dev.hermeskotlin.designsystem.components.scrollbar
import dev.hermeskotlin.designsystem.LocalDesktopLayout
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
        reasons = { localComputer4RiskReasons(it, home, cwd) },
        // Where the chat's shell is now (it follows each `cd`), as the user would write it.
        folder = localComputer4Shown(shells.forChat(chat).cwd, home),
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

/**
 * The question before blocks run: where they run (the computer, as you, the shell's folder), each block as written
 * with a risky one's rule on it, and Refuse or Run, side by side and the same size. Run waits until the list has been
 * scrolled to its end once.
 */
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
    /** The rules a risky step hit, for its badge (whether it is risky is [risky]'s answer alone). */
    reasons: (LocalComputer4Step) -> List<LocalComputer4Risk> = { emptyList() },
    /** The chat's shell's folder as shown (`~/Projects`), when known. */
    folder: String? = null,
) {
    val title = stringResource(Res.string.d4_lc_ask_title)
    val intro = if (running != null) stringResource(Res.string.d4_lc_running, running + 1, steps.size)
    else stringResource(Res.string.d4_lc_ask_message)
    // A short window (the cover screen): the words scroll with the steps, so more of the steps shows above the buttons.
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val compact = window < 480.dp
    // What the title, where it runs, the risk line, the hint and two stacked answers take, so Refuse always shows.
    val listMax = (window - if (compact) 180.dp else 430.dp).coerceIn(72.dp, 440.dp)
    val scroll = rememberScrollState()
    // Run waits until the list has been scrolled to its end once (at once when it all fits), so nothing runs unseen.
    var reachedEnd by remember(steps) { mutableStateOf(false) }
    val atEnd = scroll.maxValue == 0 || scroll.value >= scroll.maxValue
    if (atEnd && !reachedEnd) reachedEnd = true
    val seenAll = reachedEnd || atEnd
    val shortHost = localComputer4ShortHost(host)
    val runLabel = if (steps.size > 1) stringResource(Res.string.d4_lc_run_all_on, steps.size, shortHost) else stringResource(Res.string.d4_lc_run_on, shortHost)
    val runShort = if (steps.size > 1) stringResource(Res.string.d4_lc_run_all, steps.size) else stringResource(Res.string.d4_lc_run)
    val actions: @Composable RowScope.() -> Unit = {
        if (running != null) {
            Button(stringResource(Res.string.d4_lc_stop), onClick = onStop, modifier = Modifier.weight(1f), variant = ButtonVariant.Danger)
        } else {
            // Refuse and Run the same size: side by side when Run's words fit half the width, else one above the other
            // (the cover screen drops the computer's name, shown just above, instead).
            LocalComputer4Answers(
                refuse = stringResource(Res.string.d4_lc_refuse),
                run = runLabel,
                runShort = runShort,
                compact = compact,
                seenAll = seenAll,
                onRefuse = onRefuse,
                onRun = onRun,
            )
        }
    }
    val header: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // On the cover screen the title says enough: where it runs comes first.
            if (!compact || running != null) Text(intro, style = Theme[typography][bodySmall], color = Theme[colors][textColor])
            LocalComputer4Where(host, folder, compact)
        }
    }
    // The steps scroll in what the window leaves after the title, the words and the buttons, so Run and Refuse stay on
    // screen even on the cover screen.
    val content: @Composable ColumnScope.() -> Unit = {
        if (!compact) header()
        Column(
            Modifier.padding(top = if (compact) 0.dp else 4.dp).heightIn(max = listMax)
                .localComputer4ScrollFade(scroll).scrollbar(scroll).verticalScroll(scroll)
                // Clear of the desktop's scrollbar, so no block runs under it.
                .padding(end = if (LocalDesktopLayout.current) 12.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (compact) header()
            steps.forEachIndexed { i, step ->
                val harm = risky(step)
                LocalComputer4StepView(
                    index = i,
                    total = steps.size,
                    step = step,
                    harm = harm,
                    reasons = if (harm) reasons(step) else emptyList(),
                    // Offered exactly where Run would save it: a command that isn't risky, before anything runs.
                    allowOffered = !harm && !step.isWrite && running == null,
                    allowed = i in allowed,
                    onAllow = { if (i in allowed) allowed -= i else allowed += i },
                )
            }
            // Unlinking is a choice of its own, kept out of the row of Refuse and Run.
            if (running == null) {
                Button(stringResource(Res.string.d4_lc_unlink), onClick = onUnlink, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Unlink)
            }
        }
        if (running == null) {
            val riskyCount = steps.count(risky)
            if (riskyCount > 0) LocalComputer4RiskySummary(riskyCount, steps.size)
        }
        // Why Run is greyed: it waits until every step has been scrolled into view.
        if (running == null && !seenAll) LocalComputer4ScrollHint()
    }
    // In place: the dialog's card alone, for the snapshots.
    if (inPlace) {
        DialogCard(title, null, actions = actions, content = content)
    } else {
        Dialog(
            visible = visible,
            onDismissRequest = { if (running == null) onRefuse() },
            title = title,
            message = null,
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
