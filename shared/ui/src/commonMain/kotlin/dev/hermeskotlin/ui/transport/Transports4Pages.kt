package dev.hermeskotlin.ui.transport

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Fingerprint
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.LogIn
import com.composables.icons.lucide.LogOut
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Route
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.transport.RelayRefusal
import dev.hermeskotlin.core.transport.SshKeyException
import dev.hermeskotlin.core.transport.SshKeyProblem
import dev.hermeskotlin.core.transport.TailnetPhase
import dev.hermeskotlin.core.transport.TailnetPing
import dev.hermeskotlin.core.transport.TransportCheck
import dev.hermeskotlin.core.transport.TransportChoice
import dev.hermeskotlin.core.transport.TransportKind
import dev.hermeskotlin.core.transport.TransportRelay
import dev.hermeskotlin.core.transport.TransportSsh
import dev.hermeskotlin.core.transport.TransportUse
import dev.hermeskotlin.core.transport.Transports4Api
import dev.hermeskotlin.core.transport.transportIsTailnetHost
import dev.hermeskotlin.core.transport.transportParseTarget
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.bedside.bedsideTime
import dev.hermeskotlin.ui.reach.ReachGroup
import dev.hermeskotlin.ui.reach.ReachPageScaffold
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The pages of ways in, drawn over the app ([Transports4Overlay]). */
sealed interface TransportPage {
    /** How [gateway] (its saved address) is reached: straight, over SSH, or through the relay. */
    data class Gateway(val gateway: String) : TransportPage

    /** This phone's built-in tailnet node. */
    data object Tailnet : TransportPage

    /** A shell on [gateway]'s SSH host. */
    data class Terminal(val gateway: String) : TransportPage
}

object TransportPages {
    private val _open = MutableStateFlow<TransportPage?>(null)
    val open: StateFlow<TransportPage?> = _open.asStateFlow()

    fun show(page: TransportPage) {
        _open.value = page
    }

    fun close() {
        _open.value = null
    }
}

/** What the pages need from the app; all null in tests that draw screens without it. */
internal class Transports4Deps(
    val api: Transports4Api?,
    val store: ReachStore?,
    val gateways: GatewayRepository?,
    val settings: SettingsStore?,
)

@Composable
internal fun rememberTransports4Deps(): Transports4Deps = remember {
    val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull()
    Transports4Deps(
        api = runCatching { koin?.getOrNull<Transports4Api>() }.getOrNull(),
        store = runCatching { koin?.getOrNull<ReachStore>() }.getOrNull(),
        gateways = runCatching { koin?.getOrNull<GatewayRepository>() }.getOrNull(),
        settings = runCatching { koin?.getOrNull<SettingsStore>() }.getOrNull(),
    )
}

/** Drawn once over the app (reach/ReachOverlay.kt): whichever page of ways in is open. */
@Composable
fun Transports4Overlay() {
    val page by TransportPages.open.collectAsState()
    AnimatedVisibility(page != null, enter = fadeIn(), exit = fadeOut()) {
        val shown = page ?: return@AnimatedVisibility
        PlatformBackHandler(enabled = true) { TransportPages.close() }
        when (shown) {
            is TransportPage.Gateway -> TransportGatewayPage(shown.gateway)
            TransportPage.Tailnet -> TailnetNodePage()
            is TransportPage.Terminal -> SshTerminalPage(shown.gateway)
        }
    }
}

/** Settings, under the gateway's connection: its ways in, its SSH terminal, and the phone's tailnet node. */
@Composable
fun Transports4SettingsSection(gateway: SavedGateway?) {
    val deps = rememberTransports4Deps()
    val api = deps.api ?: return
    val all by (deps.store?.all ?: remember { MutableStateFlow(emptyMap<String, ReachGatewaySettings>()) }).collectAsState()
    val choice = gateway?.let { all?.get(it.url)?.transport } ?: TransportChoice()
    val tailnet = api.tailnet
    val node by tailnet.status.collectAsState()
    val tailnetShown = !isDesktop && tailnet.available
    if (gateway == null && !tailnetShown) return
    Section(stringResource(Res.string.t4_section)) {
        if (gateway != null) {
            NavRow(
                stringResource(Res.string.t4_gateway_title),
                stringResource(transportKindDetail(choice)),
                Lucide.Route,
                onClick = { TransportPages.show(TransportPage.Gateway(gateway.url)) },
            )
            if (choice.ssh?.hostKey != null) {
                Divider()
                NavRow(
                    stringResource(Res.string.t4_terminal_title),
                    stringResource(Res.string.t4_terminal_row_detail, choice.ssh!!.host),
                    Lucide.SquareTerminal,
                    onClick = { TransportPages.show(TransportPage.Terminal(gateway.url)) },
                )
            }
        }
        if (tailnetShown) {
            if (gateway != null) Divider()
            NavRow(
                stringResource(Res.string.t4_tailnet_title),
                stringResource(tailnetPhaseText(node.phase)),
                Lucide.Network,
                onClick = { TransportPages.show(TransportPage.Tailnet) },
            )
        }
    }
}

private fun transportKindDetail(choice: TransportChoice) = when {
    choice.kind == TransportKind.Ssh && choice.routed -> Res.string.t4_kind_ssh_on
    choice.kind == TransportKind.Relay && choice.routed -> Res.string.t4_kind_relay_on
    choice.kind != TransportKind.Direct -> Res.string.t4_kind_unfinished
    else -> Res.string.t4_kind_direct_on
}

/** How one gateway is reached. Direct until the user picks SSH or the relay and finishes setting it up. */
@Composable
internal fun TransportGatewayPage(address: String) {
    val deps = rememberTransports4Deps()
    val all by (deps.store?.all ?: remember { MutableStateFlow(emptyMap<String, ReachGatewaySettings>()) }).collectAsState()
    LaunchedEffect(deps.store) { deps.store?.get(address) }
    val choice = all?.get(address)?.transport ?: TransportChoice()
    val saved = deps.gateways?.list?.collectAsState()?.value?.find(address)
    val scope = rememberCoroutineScope()
    fun update(transform: (TransportChoice) -> TransportChoice) {
        scope.launch { deps.store?.update(address) { it.copy(transport = transform(it.transport)) } }
    }
    TransportGatewayView(
        label = saved?.label ?: address.substringAfter("://"),
        address = address,
        choice = choice,
        api = deps.api,
        update = ::update,
    )
}

/** The gateway page's content, from its data: drawn alone in snapshots. */
@Composable
internal fun TransportGatewayView(
    label: String,
    address: String,
    choice: TransportChoice,
    api: Transports4Api?,
    update: ((TransportChoice) -> TransportChoice) -> Unit,
    /** The last look at the SSH host's key, for snapshots; the page starts with none. */
    lastCheck: T4HostCheck? = null,
) {
    val status = api?.status?.collectAsState()?.value?.get(address)
    ReachPageScaffold(stringResource(Res.string.t4_gateway_title), label, edge = T4PageEdge) {
        ReachGroup(stringResource(Res.string.t4_how_group)) {
            val labels = mapOf(
                TransportKind.Direct to stringResource(Res.string.t4_kind_direct),
                TransportKind.Ssh to stringResource(Res.string.t4_kind_ssh),
                TransportKind.Relay to stringResource(Res.string.t4_kind_relay),
            )
            SegmentedControl(
                options = TransportKind.entries,
                selected = choice.kind,
                onSelect = { k -> update { it.copy(kind = k) } },
                optionLabel = { labels.getValue(it) },
            )
            // What the chosen way does, right under the selector.
            T4WayDetail(
                stringResource(
                    when (choice.kind) {
                        TransportKind.Direct -> Res.string.t4_how_direct
                        TransportKind.Ssh -> Res.string.t4_how_ssh
                        TransportKind.Relay -> Res.string.t4_how_relay
                    },
                ),
            )
            T4Note(stringResource(Res.string.t4_how_note))
            if (choice.kind != TransportKind.Direct) {
                T4Switch(
                    stringResource(Res.string.t4_use_fallback),
                    stringResource(Res.string.t4_use_fallback_detail),
                    checked = choice.use == TransportUse.WhenDirectFails,
                    onCheckedChange = { on -> update { it.copy(use = if (on) TransportUse.WhenDirectFails else TransportUse.Always) } },
                )
                if (!choice.routed) {
                    Text(stringResource(Res.string.t4_not_ready), style = Theme[typography][bodySmall], color = Theme[colors][warning])
                }
            }
            if (status != null) {
                T4Outcome(
                    if (status.ok) stringResource(Res.string.t4_status_ok) else stringResource(Res.string.t4_status_failed, status.problem.orEmpty()),
                    ok = status.ok,
                    tone = if (status.ok) Theme[colors][success] else Theme[colors][danger],
                )
            }
        }
        if (choice.kind == TransportKind.Ssh || choice.ssh != null) {
            SshHostGroup(address, choice, api, update, lastCheck)
            SshKeyGroup(api)
        }
        if (choice.kind == TransportKind.Relay || choice.relay != null) {
            RelayGroup(address, choice, api, update)
        }
    }
}

/** What the last look at an SSH host's key found. */
internal enum class T4HostOutcome { Trusted, NotTrusted, Changed, Unreachable }

/** The last look at an SSH host's key: when, what it showed ([seen], null when it couldn't be reached), and so what. */
internal class T4HostCheck(val atMillis: Long, val seen: String?, val outcome: T4HostOutcome)

internal fun t4HostOutcome(trusted: String?, seen: String?): T4HostOutcome = when {
    seen == null -> T4HostOutcome.Unreachable
    trusted == null -> T4HostOutcome.NotTrusted
    sameKeyLine(trusted, seen) -> T4HostOutcome.Trusted
    else -> T4HostOutcome.Changed
}

private fun t4Now(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SshHostGroup(
    address: String,
    choice: TransportChoice,
    api: Transports4Api?,
    update: ((TransportChoice) -> TransportChoice) -> Unit,
    initialCheck: T4HostCheck?,
) {
    val ssh = choice.ssh
    val host = rememberTextFieldState(ssh?.host.orEmpty())
    val port = rememberTextFieldState(ssh?.port?.toString() ?: "22")
    val user = rememberTextFieldState(ssh?.user.orEmpty())
    val target = rememberTextFieldState(ssh?.target.orEmpty())
    var invalid by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var check by remember(ssh?.host, ssh?.port) { mutableStateOf(initialCheck) }
    var result by remember(ssh) { mutableStateOf<TransportCheck?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(ssh?.host, ssh?.port, ssh?.user, ssh?.target) {
        if (ssh != null) {
            host.setTextAndPlaceCursorAtEnd(ssh.host)
            port.setTextAndPlaceCursorAtEnd(ssh.port.toString())
            user.setTextAndPlaceCursorAtEnd(ssh.user)
            target.setTextAndPlaceCursorAtEnd(ssh.target.orEmpty())
        }
    }
    ReachGroup(stringResource(Res.string.t4_ssh_group), stringResource(Res.string.t4_ssh_detail)) {
        T4Field(host, stringResource(Res.string.t4_ssh_host), placeholder = "ssh.example.net")
        T4Field(port, stringResource(Res.string.t4_ssh_port), placeholder = "22", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        T4Field(user, stringResource(Res.string.t4_ssh_user))
        T4Field(
            target,
            stringResource(Res.string.t4_ssh_target),
            placeholder = "127.0.0.1:9119",
            helper = stringResource(Res.string.t4_ssh_target_detail),
            error = if (invalid) stringResource(Res.string.t4_ssh_invalid) else null,
        )
        Button(
            stringResource(Res.string.t4_save),
            onClick = {
                val h = host.text.toString().trim()
                val p = port.text.toString().trim().toIntOrNull()
                val u = user.text.toString().trim()
                val t = target.text.toString().trim()
                invalid = h.isEmpty() || h.any { it.isWhitespace() || it == '/' } || p == null || p !in 1..65535 || u.isEmpty() ||
                    (t.isNotEmpty() && transportParseTarget(t) == null)
                if (invalid) return@Button
                update {
                    val old = it.ssh
                    // Another host or port is another machine: its key must be trusted again.
                    val keep = old?.hostKey?.takeIf { old.host.equals(h, ignoreCase = true) && old.port == p }
                    it.copy(ssh = TransportSsh(h, p!!, u, t.ifEmpty { null }, keep))
                }
            },
            // The form's commit: filled in the text colour, apart from the outlined checks below it.
            variant = ButtonVariant.Inverse,
            size = ButtonSize.Medium,
            leadingIcon = Lucide.Check,
        )
        if (ssh != null && api != null) {
            val trusted = ssh.hostKey
            // The host's key is the check that matters: the trusted one, then looking at what the host shows now.
            if (trusted != null) T4Fingerprint(stringResource(Res.string.t4_ssh_trusted_label), api.sshFingerprint(trusted))
            Button(
                stringResource(Res.string.t4_ssh_look),
                onClick = {
                    looking = true
                    scope.launch {
                        val seen = api.lookAtSshHostKey(ssh)
                        check = T4HostCheck(t4Now(), seen, t4HostOutcome(ssh.hostKey, seen))
                        looking = false
                    }
                },
                loading = looking,
                variant = ButtonVariant.Outline,
                leadingIcon = Lucide.Fingerprint,
            )
            check?.let { c ->
                val time = bedsideTime(c.atMillis).clock
                val (words, tone) = when (c.outcome) {
                    T4HostOutcome.Trusted -> stringResource(Res.string.t4_last_check_trusted, time) to Theme[colors][success]
                    T4HostOutcome.NotTrusted -> stringResource(Res.string.t4_last_check_unknown, time) to Theme[colors][warning]
                    T4HostOutcome.Changed -> stringResource(Res.string.t4_last_check_changed, time) to Theme[colors][danger]
                    T4HostOutcome.Unreachable -> stringResource(Res.string.t4_last_check_unreachable, time) to Theme[colors][danger]
                }
                T4Outcome(words, ok = c.outcome == T4HostOutcome.Trusted, tone = tone)
                if (c.outcome == T4HostOutcome.Changed) {
                    Text(stringResource(Res.string.t4_ssh_changed_warning), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                }
                val seen = c.seen
                if (seen != null && c.outcome != T4HostOutcome.Trusted) {
                    T4Fingerprint(stringResource(Res.string.t4_ssh_seen_label), api.sshFingerprint(seen))
                    Text(stringResource(Res.string.t4_ssh_seen_compare), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                    Button(
                        stringResource(Res.string.t4_ssh_trust),
                        onClick = {
                            update { it.copy(ssh = it.ssh?.copy(hostKey = seen)) }
                            check = T4HostCheck(t4Now(), seen, T4HostOutcome.Trusted)
                        },
                        // A changed key is trusted only deliberately: never the page's loudest button.
                        variant = if (c.outcome == T4HostOutcome.Changed) ButtonVariant.Secondary else ButtonVariant.Primary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Fingerprint,
                    )
                }
            }
            if (trusted != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        stringResource(Res.string.t4_test),
                        onClick = {
                            testing = true
                            scope.launch {
                                val gatewayTarget = ssh.target?.let(::transportParseTarget) ?: gatewayHostPort(address)
                                val r = if (gatewayTarget != null) api.checkSshTunnel(ssh, gatewayTarget) else api.checkSsh(ssh)
                                result = r
                                when (r) {
                                    is TransportCheck.HostKeyChanged -> check = T4HostCheck(t4Now(), r.seen, T4HostOutcome.Changed)
                                    is TransportCheck.HostKeyUnknown -> check = T4HostCheck(t4Now(), r.seen, T4HostOutcome.NotTrusted)
                                    else -> Unit
                                }
                                testing = false
                            }
                        },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        loading = testing,
                        leadingIcon = Lucide.Activity,
                    )
                    Button(
                        stringResource(Res.string.t4_terminal_open),
                        onClick = { TransportPages.show(TransportPage.Terminal(address)) },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.SquareTerminal,
                    )
                }
            }
            result?.let { CheckResult(it) }
            T4Remove(
                stringResource(Res.string.t4_ssh_remove),
                stringResource(Res.string.t4_ssh_remove_title),
                stringResource(Res.string.t4_ssh_remove_detail),
                visible = askRemove,
                onAsk = { askRemove = true },
                onDismiss = { askRemove = false },
            ) { update { it.copy(kind = if (it.kind == TransportKind.Ssh) TransportKind.Direct else it.kind, ssh = null) } }
        }
    }
}

/** This device's SSH key: made here or pasted, its fingerprint shown and its public line copied to the host. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SshKeyGroup(api: Transports4Api?) {
    api ?: return
    val public by api.sshPublicKey.collectAsState()
    LaunchedEffect(api) { api.loadSshKey() }
    val pasted = rememberTextFieldState()
    val passphrase = rememberTextFieldState()
    var importing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<SshKeyProblem?>(null) }
    var busy by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    ReachGroup(stringResource(Res.string.t4_key_group), stringResource(Res.string.t4_key_detail)) {
        val key = public
        if (key != null) {
            T4Fingerprint(stringResource(Res.string.t4_key_fingerprint_label), api.sshFingerprint(key))
        } else {
            Text(stringResource(Res.string.t4_key_none), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (key != null) {
                Button(
                    stringResource(Res.string.t4_key_copy),
                    onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(key)) } },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Copy,
                )
            } else {
                Button(
                    stringResource(Res.string.t4_key_make),
                    onClick = {
                        busy = true
                        scope.launch {
                            runCatching { api.generateSshKey() }
                            busy = false
                        }
                    },
                    size = ButtonSize.Small,
                    loading = busy,
                    leadingIcon = Lucide.KeyRound,
                )
            }
            Button(
                stringResource(Res.string.t4_key_import),
                onClick = { importing = !importing },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = Lucide.ClipboardPaste,
            )
        }
        if (importing) {
            T4Field(
                pasted,
                stringResource(Res.string.t4_key_paste),
                singleLine = false,
                maxLines = 6,
                error = problem?.let { stringResource(keyProblemText(it)) },
            )
            T4Field(passphrase, stringResource(Res.string.t4_key_passphrase), password = true)
            Button(
                stringResource(Res.string.t4_key_import_go),
                onClick = {
                    busy = true
                    scope.launch {
                        problem = try {
                            api.importSshKey(pasted.text.toString(), passphrase.text.toString().ifEmpty { null })
                            pasted.clearText()
                            importing = false
                            null
                        } catch (e: SshKeyException) {
                            e.reason
                        }
                        passphrase.clearText()
                        busy = false
                    }
                },
                size = ButtonSize.Small,
                loading = busy,
            )
        }
        if (key != null) {
            T4Remove(
                stringResource(Res.string.t4_key_remove),
                stringResource(Res.string.t4_key_remove_title),
                stringResource(Res.string.t4_key_remove_detail),
                visible = askRemove,
                onAsk = { askRemove = true },
                onDismiss = { askRemove = false },
            ) { scope.launch { api.forgetSshKey() } }
        }
    }
}

private fun keyProblemText(problem: SshKeyProblem) = when (problem) {
    SshKeyProblem.NotAKey -> Res.string.t4_key_bad
    SshKeyProblem.Passphrase -> Res.string.t4_key_bad_passphrase
    SshKeyProblem.Unsupported -> Res.string.t4_key_unsupported
}

/** Pairing with a gateway host through the relay: its link, both keys' fingerprints to compare, and the check. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelayGroup(
    address: String,
    choice: TransportChoice,
    api: Transports4Api?,
    update: ((TransportChoice) -> TransportChoice) -> Unit,
) {
    api ?: return
    val relay = choice.relay
    val link = rememberTextFieldState()
    var bad by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<TransportRelay?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TransportCheck?>(null) }
    var mine by remember { mutableStateOf<String?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api) { mine = runCatching { api.relayDeviceFingerprint() }.getOrNull() }
    ReachGroup(stringResource(Res.string.t4_relay_group), stringResource(Res.string.t4_relay_detail)) {
        if (relay != null) {
            Text(stringResource(Res.string.t4_relay_paired_with, relay.name ?: relay.room, relay.relay.substringAfter("://")), style = Theme[typography][body], color = Theme[colors][text])
            T4Fingerprint(stringResource(Res.string.t4_relay_host_key_label), api.relayFingerprint(relay.hostKey))
            if (relay.token != null) {
                Text(stringResource(Res.string.t4_relay_not_paired_yet), style = Theme[typography][bodySmall], color = Theme[colors][warning])
            }
        }
        mine?.let { T4Fingerprint(stringResource(Res.string.t4_relay_device_key_label), it) }
        // Once paired, the link field waits behind "Pair again" so the card doesn't ask for what's already done.
        val paired = relay != null && relay.token == null
        if (paired) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    stringResource(Res.string.t4_test),
                    onClick = {
                        busy = true
                        scope.launch {
                            result = api.checkRelay(address, relay!!)
                            busy = false
                        }
                    },
                    size = ButtonSize.Small,
                    loading = busy,
                    leadingIcon = Lucide.Activity,
                )
                Button(
                    stringResource(Res.string.t4_relay_pair_again),
                    onClick = { pairing = !pairing },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Link,
                )
            }
        }
        if (!paired || pairing) {
            T4Field(
                link,
                stringResource(Res.string.t4_relay_link),
                placeholder = "luna-relay://pair?…",
                helper = stringResource(Res.string.t4_relay_link_detail),
                error = if (bad) stringResource(Res.string.t4_relay_link_bad) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Button(
                stringResource(Res.string.t4_relay_read),
                onClick = {
                    pending = api.parseRelayLink(link.text.toString())
                    bad = pending == null
                },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Link,
            )
        }
        pending?.let { p ->
            T4Fingerprint(stringResource(Res.string.t4_relay_compare_label), api.relayFingerprint(p.hostKey))
            Button(
                stringResource(Res.string.t4_relay_pair),
                onClick = {
                    busy = true
                    scope.launch {
                        // Saved first (not routed while the code is unspent); the check spends the code.
                        update { it.copy(relay = p) }
                        result = api.checkRelay(address, p)
                        if (result == TransportCheck.Ok) {
                            pending = null
                            pairing = false
                            link.clearText()
                        }
                        busy = false
                    }
                },
                size = ButtonSize.Small,
                loading = busy,
                leadingIcon = Lucide.Fingerprint,
            )
        }
        if (relay != null && !paired) {
            Button(
                stringResource(Res.string.t4_test),
                onClick = {
                    busy = true
                    scope.launch {
                        result = api.checkRelay(address, relay)
                        busy = false
                    }
                },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                loading = busy,
                leadingIcon = Lucide.Activity,
            )
        }
        result?.let { CheckResult(it) }
        if (relay != null) {
            T4Remove(
                stringResource(Res.string.t4_relay_remove),
                stringResource(Res.string.t4_relay_remove_title),
                stringResource(Res.string.t4_relay_remove_detail),
                visible = askRemove,
                onAsk = { askRemove = true },
                onDismiss = { askRemove = false },
            ) { update { it.copy(kind = if (it.kind == TransportKind.Relay) TransportKind.Direct else it.kind, relay = null) } }
        }
    }
}

/** What a check found, in plain words. */
@Composable
private fun CheckResult(check: TransportCheck) {
    val (words, ok) = when (check) {
        TransportCheck.Ok -> stringResource(Res.string.t4_check_ok) to true
        is TransportCheck.HostKeyUnknown -> stringResource(Res.string.t4_check_key_unknown) to false
        is TransportCheck.HostKeyChanged -> stringResource(Res.string.t4_ssh_changed_warning) to false
        is TransportCheck.KeyRefused ->
            stringResource(if (check.noKey) Res.string.t4_check_no_key else Res.string.t4_check_key_refused) to false
        is TransportCheck.RelayRefused -> stringResource(
            when (check.reason) {
                RelayRefusal.HostOffline -> Res.string.t4_check_host_offline
                RelayRefusal.NotPaired -> Res.string.t4_check_not_paired
                RelayRefusal.WrongHost -> Res.string.t4_check_wrong_host
                RelayRefusal.Unreachable -> Res.string.t4_check_relay_unreachable
            },
        ) to false
        is TransportCheck.Failed -> stringResource(Res.string.t4_check_failed, check.message) to false
    }
    Text(words, style = Theme[typography][bodySmall], color = if (ok) Theme[colors][success] else Theme[colors][danger])
}

private fun sameKeyLine(a: String, b: String): Boolean =
    a.trim().split(' ').take(2) == b.trim().split(' ').take(2)

/** The gateway's host and port from its saved address, as the SSH host would reach it by default. */
private fun gatewayHostPort(address: String): Pair<String, Int>? {
    val url = GatewayUrl.parseOrNull(address) ?: return null
    return runCatching { url.host to url.port }.getOrNull()
}

/**
 * The built-in tailnet node: what it does and shares in plain words, its switch, its name, signing in and out, its
 * state and devices, a ping to the gateway, and removing it from the phone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TailnetNodePage(deps: Transports4Deps = rememberTransports4Deps()) {
    val api = deps.api
    val node = api?.tailnet
    val app = LocalAppSettings.current
    val on = app.transports4.tailnetNode
    val status = node?.status?.collectAsState()?.value
    val name = rememberTextFieldState(app.transports4.tailnetName)
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var ping by remember { mutableStateOf<TailnetPing?>(null) }
    var askRemove by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val gatewayHost = deps.gateways?.list?.collectAsState()?.value?.primary?.url
        ?.let { GatewayUrl.parseOrNull(it)?.host }?.takeIf(::transportIsTailnetHost)
    LaunchedEffect(on) { if (on) node?.refresh() }
    ReachPageScaffold(stringResource(Res.string.t4_tailnet_title), edge = T4PageEdge) {
        // The switch first, so a small screen (the cover) shows it without scrolling; what it does right under it.
        ReachGroup(stringResource(Res.string.t4_tailnet_what)) {
            T4Switch(
                stringResource(Res.string.t4_tailnet_switch),
                stringResource(Res.string.t4_tailnet_switch_detail),
                checked = on,
                onCheckedChange = { v -> deps.settings?.update { it.copy(transports4 = it.transports4.copy(tailnetNode = v)) } },
            )
            Text(stringResource(Res.string.t4_tailnet_what_detail), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            T4Field(
                name,
                stringResource(Res.string.t4_tailnet_name),
                placeholder = "luna-phone",
                helper = stringResource(Res.string.t4_tailnet_name_detail),
            )
            Button(
                stringResource(Res.string.t4_save),
                onClick = { deps.settings?.update { it.copy(transports4 = it.transports4.copy(tailnetName = name.text.toString().trim())) } },
                variant = ButtonVariant.Inverse,
                size = ButtonSize.Medium,
                leadingIcon = Lucide.Check,
            )
        }
        if (on && status != null && node != null) {
            ReachGroup(stringResource(Res.string.t4_tailnet_state)) {
                Text(stringResource(tailnetPhaseText(status.phase)), style = Theme[typography][body], color = Theme[colors][text])
                status.error?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][danger]) }
                if (status.name != null) {
                    Text(stringResource(Res.string.t4_tailnet_as, status.name!!, status.ip.orEmpty()), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                }
                status.tailnet?.let { Text(stringResource(Res.string.t4_tailnet_on, it), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
                status.health.take(3).forEach { Text(it, style = Theme[typography][caption], color = Theme[colors][warning]) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (status.phase) {
                        TailnetPhase.NeedsLogin -> {
                            val link = status.authUrl
                            if (link != null) {
                                Button(stringResource(Res.string.t4_tailnet_open_login), onClick = { runCatching { uri.openUri(link) } }, size = ButtonSize.Small, leadingIcon = Lucide.Globe)
                            } else {
                                Button(stringResource(Res.string.t4_tailnet_sign_in), onClick = { scope.launch { node.signIn() } }, size = ButtonSize.Small, leadingIcon = Lucide.LogIn)
                            }
                        }
                        TailnetPhase.Running -> {
                            if (gatewayHost != null) {
                                Button(
                                    stringResource(Res.string.t4_tailnet_ping),
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            ping = node.ping(gatewayHost)
                                            busy = false
                                        }
                                    },
                                    variant = ButtonVariant.Secondary,
                                    size = ButtonSize.Small,
                                    loading = busy,
                                    leadingIcon = Lucide.Activity,
                                )
                            }
                            Button(stringResource(Res.string.t4_tailnet_sign_out), onClick = { scope.launch { node.signOut() } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.LogOut)
                        }
                        else -> Unit
                    }
                    Button(stringResource(Res.string.t4_tailnet_refresh), onClick = { scope.launch { node.refresh() } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw)
                }
                ping?.let { p ->
                    Text(
                        if (p.ok) stringResource(Res.string.t4_tailnet_ping_ok, ((p.millis ?: 0.0) + 0.5).toInt(), p.path.orEmpty()) else stringResource(Res.string.t4_check_failed, p.error.orEmpty()),
                        style = Theme[typography][bodySmall],
                        color = if (p.ok) Theme[colors][success] else Theme[colors][danger],
                    )
                }
            }
            if (status.peers.isNotEmpty()) {
                ReachGroup(stringResource(Res.string.t4_tailnet_devices)) {
                    status.peers.take(12).forEach { peer ->
                        Column {
                            Text(peer.name.ifBlank { peer.dns }, style = Theme[typography][body], color = Theme[colors][text])
                            Text(
                                listOfNotNull(
                                    peer.ip,
                                    stringResource(if (peer.online) Res.string.t4_tailnet_online else Res.string.t4_tailnet_offline),
                                    peer.direct?.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.t4_tailnet_direct) }
                                        ?: peer.relay?.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.t4_tailnet_relayed, it) },
                                ).joinToString(" · "),
                                style = Theme[typography][caption],
                                color = Theme[colors][textSecondary],
                            )
                        }
                    }
                }
            }
        }
        ReachGroup(stringResource(Res.string.t4_tailnet_remove_group), stringResource(Res.string.t4_tailnet_remove_detail)) {
            T4Remove(
                stringResource(Res.string.t4_tailnet_remove),
                stringResource(Res.string.t4_tailnet_remove_title),
                stringResource(Res.string.t4_tailnet_remove_detail),
                visible = askRemove,
                onAsk = { askRemove = true },
                onDismiss = { askRemove = false },
            ) {
                scope.launch {
                    deps.settings?.update { it.copy(transports4 = it.transports4.copy(tailnetNode = false)) }
                    node?.forget()
                }
            }
        }
    }
}

internal fun tailnetPhaseText(phase: TailnetPhase) = when (phase) {
    TailnetPhase.Unavailable -> Res.string.t4_tailnet_unavailable
    TailnetPhase.Off -> Res.string.t4_tailnet_off
    TailnetPhase.Starting -> Res.string.t4_tailnet_starting
    TailnetPhase.NeedsLogin -> Res.string.t4_tailnet_needs_login
    TailnetPhase.NeedsApproval -> Res.string.t4_tailnet_needs_approval
    TailnetPhase.Running -> Res.string.t4_tailnet_running
    TailnetPhase.Stopped -> Res.string.t4_tailnet_stopped
    TailnetPhase.Error -> Res.string.t4_tailnet_error
}

/**
 * Under the tailnet help (reach/ReachHelp.kt): Luna's own node as the other way, when this phone's build has it and
 * it's off. Nothing otherwise.
 */
@Composable
fun Transports4TailnetHint() {
    if (isDesktop) return
    val api = rememberTransports4Deps().api ?: return
    if (!api.tailnet.available || LocalAppSettings.current.transports4.tailnetNode) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.t4_tailnet_hint), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        Button(
            stringResource(Res.string.t4_tailnet_hint_button),
            onClick = { TransportPages.show(TransportPage.Tailnet) },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            leadingIcon = Lucide.Network,
        )
    }
}

/** The ways-in pages' cards sit on the title's edge, so the gateway's name under it lines up with them. */
private val T4PageEdge = 16.dp
