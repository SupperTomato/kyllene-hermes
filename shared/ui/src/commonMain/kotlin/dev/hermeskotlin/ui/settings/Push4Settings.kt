package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldQuestion
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Vote
import com.composables.icons.lucide.WifiOff
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.push4.PUSH4_DEFAULT_RELAY
import dev.hermeskotlin.core.push4.Push4ApprovalsApi
import dev.hermeskotlin.core.push4.Push4ApprovalsStatus
import dev.hermeskotlin.core.push4.Push4ConnectorSetup
import dev.hermeskotlin.core.push4.Push4ConnectorState
import dev.hermeskotlin.core.push4.Push4PairOutcome
import dev.hermeskotlin.core.push4.Push4RelayTarget
import dev.hermeskotlin.core.push4.Push4Settings
import dev.hermeskotlin.core.push4.push4RelayCommand
import dev.hermeskotlin.core.push4.push4RelayUrlProblem
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.admin.LunaHermesNotice
import dev.hermeskotlin.ui.admin.LunaHermesTone
import dev.hermeskotlin.ui.components.ScreenScaffold
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Whether Settings › Notifications › Push and approvals is open; the settings page draws it over itself. */
internal object Push4Nav {
    var open by mutableStateOf(false)
}

private fun (((AppSettings) -> AppSettings) -> Unit).p4(change: (Push4Settings) -> Push4Settings) =
    this { it.copy(push4 = change(it.push4)) }

/** What the page shows of the gateway: its profiles, the connector's pairing of each, and luna-approvals. */
data class Push4PageState(
    val profiles: List<String> = emptyList(),
    val connector: Push4ConnectorState? = null,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val outcome: Push4PairOutcome? = null,
    val failed: String? = null,
    val approvals: Push4ApprovalsStatus? = null,
    val approvalsChecked: Boolean = false,
    /** This phone's install id on the gateway, for the relay's command. */
    val installId: String? = null,
    /** Where the relay hands pushes on this phone. */
    val target: String? = null,
)

/**
 * The page's work against the gateway: reading the profiles and how each is paired, pairing and unpairing, and
 * telling luna-approvals which approvals this phone takes. Each call is one tap's: nothing runs in the background.
 */
class Push4SettingsModel(
    private val gateway: GatewayUrl?,
    private val roster: suspend () -> List<String>?,
    private val setup: Push4ConnectorSetup?,
    private val approvals: Push4ApprovalsApi?,
    private val relayTarget: Push4RelayTarget?,
) {
    private val _state = MutableStateFlow(Push4PageState())
    val state: StateFlow<Push4PageState> = _state.asStateFlow()

    suspend fun load() {
        val gateway = gateway ?: return
        _state.update { it.copy(loading = true, failed = null) }
        val profiles = guard { roster() }.orEmpty().ifEmpty { listOf("default") }
        val connector = setup?.let { guard { it.state(gateway, profiles) } }
        val status = approvals?.let { guard { it.status(gateway) } }
        _state.update {
            it.copy(
                profiles = profiles, connector = connector, loading = false, approvals = status, approvalsChecked = true,
                installId = connector?.installId, target = relayTarget?.target(),
            )
        }
    }

    /** Makes this phone's install key now if needed, so the relay's command can be shown before pairing. */
    suspend fun prepare() {
        val gateway = gateway ?: return
        val id = setup?.let { guard { it.installId(gateway) } } ?: return
        _state.update { it.copy(installId = id, target = relayTarget?.target()) }
    }

    suspend fun pair(relayUrl: String, replace: Boolean): Push4PairOutcome? {
        val gateway = gateway ?: return null
        val setup = setup ?: return null
        val s = _state.value
        _state.update { it.copy(busy = true, outcome = null, failed = null) }
        val replacing = if (replace) s.connector?.taken?.map { it.profile }.orEmpty().toSet() else emptySet()
        val outcome = guard { setup.pair(gateway, s.profiles, relayUrl, replacing) }
        _state.update { it.copy(busy = false, outcome = outcome, failed = if (outcome == null) "error" else null) }
        load()
        return outcome
    }

    suspend fun unpair(): Push4PairOutcome? {
        val gateway = gateway ?: return null
        val setup = setup ?: return null
        _state.update { it.copy(busy = true, outcome = null, failed = null) }
        val outcome = guard { setup.unpair(gateway, _state.value.profiles) }
        _state.update { it.copy(busy = false, outcome = outcome) }
        load()
        return outcome
    }

    suspend fun consent(scripts: Boolean, cli: Boolean) {
        val gateway = gateway ?: return
        val status = approvals?.let { guard { it.consent(gateway, scripts, cli) } } ?: return
        _state.update { it.copy(approvals = status) }
    }

    private suspend fun <T> guard(call: suspend () -> T): T? = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

/** Settings › Notifications: the row that opens Push and approvals. */
@Composable
internal fun Push4SettingsEntry(settings: AppSettings) {
    val p = settings.push4
    Divider()
    NavRow(
        title = stringResource(Res.string.port4_push4_title),
        detail = if (p.connectorPush) stringResource(Res.string.port4_push4_entry_paired) else stringResource(Res.string.port4_push4_entry_detail),
        icon = Lucide.BellRing,
        onClick = { Push4Nav.open = true },
    )
}

/** The page, over the settings page while [Push4Nav.open]. */
@Composable
internal fun Push4SettingsOverlay(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gateway: GatewayUrl?) {
    if (!Push4Nav.open) return
    PlatformBackHandler(enabled = true) { Push4Nav.open = false }
    val koin = org.koin.mp.KoinPlatform.getKoinOrNull()
    val model = remember(gateway) {
        val connection = koin?.getOrNull<dev.hermeskotlin.core.connection.GatewayConnection>()
        val roster = connection?.let { dev.hermeskotlin.core.push4.Push4InboxRoster(it) }
        Push4SettingsModel(gateway, { roster?.names() }, koin?.getOrNull(), koin?.getOrNull(), koin?.getOrNull())
    }
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(model) { model.load() }
    // [156]: herald-push 0.9 leaves a switched-off profile out on the gateway too; older plugins ignore it (the app's
    // own filter still holds). Only with Notifications anywhere on, and only after the user changed the list here.
    val blocked = gateway?.value?.let { settings.push4.blockedProfiles[it] }.orEmpty()
    val profiles = state.profiles
    val opened = remember(gateway) { blocked }
    LaunchedEffect(blocked, profiles) {
        if (blocked == opened || !settings.pushAnywhere || gateway == null || profiles.isEmpty()) return@LaunchedEffect
        val keys = koin?.getOrNull<dev.hermeskotlin.core.push.PushKeys>() ?: return@LaunchedEffect
        val api = koin.getOrNull<dev.hermeskotlin.core.push.PushApi>() ?: return@LaunchedEffect
        runCatching { api.profiles(keys.deviceId, if (blocked.isEmpty()) null else profiles - blocked.toSet()) }
    }
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    Push4SettingsView(
        settings = settings,
        onUpdate = onUpdate,
        state = state,
        gateway = gateway?.value,
        onPair = { url, replace ->
            scope.launch {
                val outcome = model.pair(url, replace)
                if (outcome != null && outcome.paired.isNotEmpty()) onUpdate.p4 { it.copy(connectorPush = true) }
            }
        },
        onUnpair = {
            scope.launch {
                model.unpair()
                onUpdate.p4 { it.copy(connectorPush = false) }
            }
        },
        onPrepare = { scope.launch { model.prepare() } },
        onCopy = { clipboard.setText(AnnotatedString(it)) },
        onConsent = { scripts, cli -> scope.launch { model.consent(scripts, cli) } },
        onBack = { Push4Nav.open = false },
    )
}

/**
 * Settings › Notifications › Push and approvals: the official connector's push through Luna's relay (R3-0-10), which
 * profiles may notify ([156]), the push log ([158]), approvals from scripts and terminal sessions (A16, R3-32-8) and
 * answering off-network ([178]). Everything that shares or acts is off until turned on here. Stateless, for previews.
 */
@Composable
internal fun Push4SettingsView(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    state: Push4PageState,
    gateway: String?,
    onPair: (String, Boolean) -> Unit,
    onUnpair: () -> Unit,
    onPrepare: () -> Unit,
    onCopy: (String) -> Unit,
    onConsent: (Boolean, Boolean) -> Unit,
    onBack: () -> Unit,
    /** The phone's page: the connector's push and answering off-network are Android's only. */
    phone: Boolean = !isDesktop,
) {
    val own = settings.push4
    ScreenScaffold(title = stringResource(Res.string.port4_push4_title), onBack = onBack, titleMaxLines = 2) {
        LunaSettingsLook(target = null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (phone) Push4ConnectorGroup(own, state, onPair, onUnpair, onPrepare, onCopy)
                Push4ProfilesGroup(own, state, gateway, onUpdate)
                LunaGroup(stringResource(Res.string.port4_push4_section_log)) {
                    SwitchRow(
                        title = stringResource(Res.string.port4_push4_log),
                        detail = stringResource(Res.string.port4_push4_log_detail),
                        checked = own.pushLog,
                        onCheckedChange = { on -> onUpdate.p4 { it.copy(pushLog = on) } },
                        icon = Lucide.Archive,
                    )
                    Divider()
                    SwitchRow(
                        title = stringResource(Res.string.port4_push4_proposals),
                        detail = stringResource(Res.string.port4_push4_proposals_detail),
                        checked = own.proposalButtons,
                        onCheckedChange = { on -> onUpdate.p4 { it.copy(proposalButtons = on) } },
                        icon = Lucide.Vote,
                    )
                }
                Push4OutsideGroup(own, state, onUpdate, onConsent)
                if (phone) LunaGroup(stringResource(Res.string.port4_push4_section_offline)) {
                    SwitchRow(
                        title = stringResource(Res.string.port4_push4_offline),
                        detail = stringResource(Res.string.port4_push4_offline_detail),
                        checked = own.offlineAnswers,
                        onCheckedChange = { on -> onUpdate.p4 { it.copy(offlineAnswers = on) } },
                        icon = Lucide.WifiOff,
                    )
                    if (own.offlineAnswers && !settings.pushAnywhere) {
                        Push4Callout(stringResource(Res.string.port4_push4_offline_needs_push), LunaHermesTone.Warn)
                    }
                }
            }
        }
    }
}

@Composable
private fun Push4ConnectorGroup(
    own: Push4Settings,
    state: Push4PageState,
    onPair: (String, Boolean) -> Unit,
    onUnpair: () -> Unit,
    onPrepare: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val connector = state.connector
    LunaGroup(stringResource(Res.string.port4_push4_section_connector)) {
        Push4Note(stringResource(Res.string.port4_push4_connector_note))
        when {
            connector?.missing == true -> Push4Callout(stringResource(Res.string.port4_push4_connector_missing), LunaHermesTone.Warn)
            state.loading && connector == null -> Push4Note(stringResource(Res.string.port4_push4_loading))
        }
        connector?.profiles?.forEach { row ->
            Divider()
            val (words, tone) = when {
                row.ours -> stringResource(Res.string.port4_push4_profile_paired, "@" + row.profile) to LunaHermesTone.Good
                row.other && row.operatorSet -> stringResource(Res.string.port4_push4_profile_operator, "@" + row.profile) to LunaHermesTone.Warn
                // A status line: the replace warning below says what pairing would do to it.
                row.other -> stringResource(Res.string.port4_push4_profile_other, "@" + row.profile) to LunaHermesTone.Info
                row.error != null -> stringResource(Res.string.port4_push4_profile_error, "@" + row.profile) to LunaHermesTone.Bad
                else -> stringResource(Res.string.port4_push4_profile_unpaired, "@" + row.profile) to LunaHermesTone.Info
            }
            Push4Callout(words, tone)
        }
        val taken = connector?.taken.orEmpty().filter { !it.operatorSet }
        var replace by remember(taken.size) { mutableStateOf(false) }
        if (taken.isNotEmpty()) {
            Divider()
            Push4Callout(stringResource(Res.string.port4_push4_replace_warning, taken.joinToString(", ") { "@" + it.profile }), LunaHermesTone.Warn)
            SwitchRow(
                title = stringResource(Res.string.port4_push4_replace),
                detail = stringResource(Res.string.port4_push4_replace_detail),
                checked = replace,
                onCheckedChange = { replace = it },
                icon = Lucide.TriangleAlert,
            )
        }
        if (connector?.missing != true) {
            Divider()
            val relay = rememberTextFieldState(connector?.relayUrl?.takeIf { it.isNotBlank() } ?: PUSH4_DEFAULT_RELAY)
            val problem = push4RelayUrlProblem(relay.text.toString())
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    relay,
                    Modifier.fillMaxWidth(),
                    label = stringResource(Res.string.port4_push4_relay_url),
                    error = problem,
                    supportingText = if (problem == null) stringResource(Res.string.port4_push4_relay_url_hint) else null,
                )
                val installId = state.installId
                val target = state.target
                if (installId != null && target != null) {
                    Push4Callout(stringResource(Res.string.port4_push4_relay_running), LunaHermesTone.Warn)
                    Text(push4RelayCommand(installId, target), style = Theme[typography][code], color = Theme[colors][textSecondary])
                    Button(
                        stringResource(Res.string.port4_push4_copy_command),
                        onClick = { onCopy(push4RelayCommand(installId, target)) },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Copy,
                    )
                } else if (target == null && state.approvalsChecked) {
                    Push4Callout(stringResource(Res.string.port4_push4_no_target), LunaHermesTone.Warn)
                } else if (installId == null) {
                    Button(stringResource(Res.string.port4_push4_show_command), onClick = onPrepare, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        stringResource(if (connector?.paired == true) Res.string.port4_push4_pair_again else Res.string.port4_push4_pair),
                        onClick = { onPair(relay.text.toString(), replace) },
                        enabled = problem == null && !state.busy && connector != null,
                        loading = state.busy,
                    )
                    if (connector?.paired == true || own.connectorPush) {
                        Button(stringResource(Res.string.port4_push4_unpair), onClick = onUnpair, variant = ButtonVariant.Ghost, enabled = !state.busy)
                    }
                }
            }
        }
        state.outcome?.let { outcome ->
            Divider()
            val words = when {
                outcome.missing -> stringResource(Res.string.port4_push4_connector_missing)
                outcome.failed.isNotEmpty() -> stringResource(Res.string.port4_push4_outcome_failed, outcome.failed.entries.joinToString("; ") { "@${it.key}: ${it.value}" })
                outcome.skipped.isNotEmpty() -> stringResource(Res.string.port4_push4_outcome_skipped, outcome.skipped.joinToString(", ") { "@$it" })
                else -> stringResource(Res.string.port4_push4_outcome_done)
            }
            Push4Callout(words, if (outcome.failed.isEmpty() && !outcome.missing) LunaHermesTone.Good else LunaHermesTone.Warn)
        }
    }
}

/** [156]: a switch per profile; off keeps it from notifying, pushing to or ringing this phone. */
@Composable
private fun Push4ProfilesGroup(own: Push4Settings, state: Push4PageState, gateway: String?, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (gateway == null || state.profiles.isEmpty()) return
    LunaGroup(stringResource(Res.string.port4_push4_section_profiles)) {
        Push4Note(stringResource(Res.string.port4_push4_profiles_note))
        state.profiles.forEach { profile ->
            Divider()
            SwitchRow(
                title = "@$profile",
                detail = null,
                checked = own.allows(gateway, profile),
                onCheckedChange = { on -> onUpdate.p4 { it.withProfile(gateway, profile, on) } },
                icon = if (own.allows(gateway, profile)) Lucide.BellRing else Lucide.BellOff,
            )
        }
    }
}

/** A16 and R3-32-8: approvals asked from outside a chat, each kind off until turned on here and on the gateway. */
@Composable
private fun Push4OutsideGroup(own: Push4Settings, state: Push4PageState, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onConsent: (Boolean, Boolean) -> Unit) {
    LunaGroup(stringResource(Res.string.port4_push4_section_outside)) {
        Push4Callout(stringResource(Res.string.port4_push4_outside_note), LunaHermesTone.Info)
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port4_push4_scripts),
            detail = stringResource(Res.string.port4_push4_scripts_detail),
            checked = own.scriptApprovals,
            onCheckedChange = { on ->
                onUpdate.p4 { it.copy(scriptApprovals = on) }
                onConsent(on, own.cliApprovals)
            },
            icon = Lucide.SquareTerminal,
        )
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port4_push4_cli),
            detail = stringResource(Res.string.port4_push4_cli_detail),
            checked = own.cliApprovals,
            onCheckedChange = { on ->
                onUpdate.p4 { it.copy(cliApprovals = on) }
                onConsent(own.scriptApprovals, on)
            },
            icon = Lucide.Terminal,
        )
        if ((own.scriptApprovals || own.cliApprovals) && state.approvalsChecked) {
            val status = state.approvals
            val words = when {
                status == null -> stringResource(Res.string.port4_push4_outside_missing)
                own.scriptApprovals && !status.scripts -> stringResource(Res.string.port4_push4_outside_scripts_off)
                own.cliApprovals && !status.cli -> stringResource(Res.string.port4_push4_outside_cli_off)
                else -> null
            }
            if (words != null) Push4Callout(words, LunaHermesTone.Warn)
            else Push4Callout(stringResource(Res.string.port4_push4_outside_ready), LunaHermesTone.Good)
        }
    }
}

@Composable
private fun Push4Callout(words: String, tone: LunaHermesTone) {
    val icon = when (tone) {
        LunaHermesTone.Good -> Lucide.CircleCheck
        LunaHermesTone.Info -> Lucide.Info
        LunaHermesTone.Warn -> Lucide.TriangleAlert
        LunaHermesTone.Bad -> Lucide.ShieldQuestion
    }
    LunaHermesNotice(icon, words, tone, Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
}

@Composable
private fun Push4Note(said: String) {
    Text(
        said,
        style = Theme[typography][bodySmall],
        color = Theme[colors][textSecondary],
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
    )
}
