package dev.hermeskotlin.ui.reach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Fingerprint
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.reach.ReachCertificateInfo
import dev.hermeskotlin.core.reach.ReachCertificates
import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.reach.ReachHeader
import dev.hermeskotlin.core.reach.ReachHeaderProblem
import dev.hermeskotlin.core.reach.ReachProxy
import dev.hermeskotlin.core.reach.ReachProxyType
import dev.hermeskotlin.core.reach.ReachWakeLog
import dev.hermeskotlin.core.reach.reachHeaderProblem
import dev.hermeskotlin.core.reach.reachOriginKey
import dev.hermeskotlin.core.reach.reachParseMac
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.bedside.bedsideTime
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * A gateway's connection options, all off until turned on for it: the certificates trusted for it (the user's own
 * CAs, a pinned certificate), extra headers for a proxy in front of it, a proxy to reach it through, and waking its
 * PC. Secrets (header values, the proxy's password) are kept encrypted with the sign-in and never shown back.
 */
@Composable
internal fun ReachOptionsPage(gatewayAddress: String) {
    val deps = rememberReachDeps()
    val store = deps.store
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val certificates = remember(koin) { koin?.getOrNull<ReachCertificates>() }
    val settingsStore = remember(koin) { koin?.getOrNull<SettingsStore>() }
    val saved = deps.gateways?.list?.collectAsState()?.value?.find(gatewayAddress)
    val all by (store?.all ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, ReachGatewaySettings>()) }).collectAsState()
    LaunchedEffect(store) { store?.get(gatewayAddress) }
    val reach = all?.get(gatewayAddress) ?: ReachGatewaySettings()
    val scope = rememberCoroutineScope()
    fun update(transform: (ReachGatewaySettings) -> ReachGatewaySettings) {
        scope.launch { store?.update(gatewayAddress, transform) }
    }
    val label = saved?.label ?: gatewayAddress.substringAfter("://")

    ReachPageScaffold(stringResource(Res.string.reach_options_title), label) {
        CertificateGroup(gatewayAddress, saved?.localUrl, reach, certificates, ::update)
        HeadersGroup(reach, ::update)
        ProxyGroup(reach, ::update)
        WakeGroup(gatewayAddress, reach, deps, ::update)
        if (!isDesktop && deps.tailscale.available) {
            val app = LocalAppSettings.current
            ReachGroup(stringResource(Res.string.reach_ts_group)) {
                SwitchRow(
                    title = stringResource(Res.string.reach_ts_auto),
                    detail = stringResource(Res.string.reach_ts_auto_detail),
                    checked = app.tailscaleAutoConnect,
                    onCheckedChange = { on -> settingsStore?.update { it.copy(tailscaleAutoConnect = on) } },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CertificateGroup(
    gateway: String,
    home: String?,
    reach: ReachGatewaySettings,
    certificates: ReachCertificates?,
    update: ((ReachGatewaySettings) -> ReachGatewaySettings) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // The addresses of this gateway that speak https, each with its own certificate.
    val addresses = listOfNotNull(GatewayUrl.parseOrNull(gateway), home?.let(GatewayUrl::parseOrNull))
        .filter { it.value.startsWith("https://") }
    var looked by remember { mutableStateOf<Pair<GatewayUrl, ReachCertificateInfo?>?>(null) }
    var looking by remember { mutableStateOf(false) }
    ReachGroup(stringResource(Res.string.reach_cert_group), stringResource(Res.string.reach_cert_group_detail)) {
        if (!isDesktop) {
            SwitchRow(
                title = stringResource(Res.string.reach_cert_user_cas),
                detail = stringResource(Res.string.reach_cert_user_cas_detail),
                checked = reach.trustUserCas,
                onCheckedChange = { on -> update { it.copy(trustUserCas = on) } },
                icon = Lucide.ShieldCheck,
            )
        }
        for ((origin, pin) in reach.pins) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.reach_cert_pinned, origin), style = Theme[typography][body], color = Theme[colors][text])
                    Text(pin, style = Theme[typography][caption], color = Theme[colors][textSecondary])
                }
                Button(
                    stringResource(Res.string.reach_forget),
                    onClick = { update { it.copy(pins = it.pins - origin) } },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Trash2,
                )
            }
        }
        if (addresses.isEmpty()) {
            Text(stringResource(Res.string.reach_cert_plain_http), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (address in addresses) {
                    Button(
                        stringResource(Res.string.reach_cert_check, address.host),
                        onClick = {
                            looking = true
                            scope.launch {
                                looked = address to certificates?.look(address)
                                looking = false
                            }
                        },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        loading = looking,
                        leadingIcon = Lucide.Fingerprint,
                    )
                }
            }
        }
        val shown = looked
        if (shown != null) {
            val (address, info) = shown
            if (info == null) {
                Text(stringResource(Res.string.reach_cert_none), style = Theme[typography][bodySmall], color = Theme[colors][danger])
            } else {
                val origin = reachOriginKey(address.host, address.port)
                ReachCertificateCard(
                    info = info,
                    previous = reach.pins[origin],
                    onTrust = {
                        scope.launch {
                            certificates?.trust(gateway, address, info)
                            looked = null
                        }
                    },
                )
            }
        }
    }
}

/**
 * A certificate shown before it's trusted: who it's for and from, when it ends, and its fingerprint to compare with
 * the server's. When another one was trusted here before, it says so plainly: that is a replaced certificate, or
 * someone in between, and only the user can tell which.
 */
@Composable
internal fun ReachCertificateCard(info: ReachCertificateInfo, previous: String?, onTrust: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (previous != null && previous != info.pin) {
            Text(stringResource(Res.string.reach_cert_changed_warning), style = Theme[typography][bodySmall], color = Theme[colors][danger])
        }
        Text(stringResource(Res.string.reach_cert_subject, info.subject), style = Theme[typography][bodySmall], color = Theme[colors][text])
        Text(
            stringResource(if (info.selfSigned) Res.string.reach_cert_self_signed else Res.string.reach_cert_issuer, info.issuer),
            style = Theme[typography][bodySmall],
            color = Theme[colors][text],
        )
        Text(stringResource(Res.string.reach_cert_expires, bedsideTime(info.notAfterMillis).date), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        Text(stringResource(Res.string.reach_cert_fingerprint, info.fingerprint), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        if (previous != info.pin) {
            Button(stringResource(Res.string.reach_cert_trust), onClick = onTrust, size = ButtonSize.Small, leadingIcon = Lucide.ShieldCheck)
        } else {
            Text(stringResource(Res.string.reach_cert_already), style = Theme[typography][bodySmall], color = Theme[colors][success])
        }
    }
}

@Composable
private fun HeadersGroup(reach: ReachGatewaySettings, update: ((ReachGatewaySettings) -> ReachGatewaySettings) -> Unit) {
    val name = rememberTextFieldState()
    val value = rememberTextFieldState()
    var problem by remember { mutableStateOf<ReachHeaderProblem?>(null) }
    ReachGroup(stringResource(Res.string.reach_headers_group), stringResource(Res.string.reach_headers_detail)) {
        for (header in reach.headers) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // The value is a secret: never shown back.
                Text("${header.name}: ••••••", style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
                Button(
                    stringResource(Res.string.reach_forget),
                    onClick = { update { it.copy(headers = it.headers.filterNot { h -> h.name == header.name }) } },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Trash2,
                )
            }
        }
        TextField(state = name, label = stringResource(Res.string.reach_header_name), placeholder = "X-Api-Key")
        TextField(
            state = value,
            label = stringResource(Res.string.reach_header_value),
            password = true,
            error = problem?.let { headerProblemText(it) },
        )
        Button(
            stringResource(Res.string.reach_header_add),
            onClick = {
                val n = name.text.toString().trim()
                val v = value.text.toString()
                problem = reachHeaderProblem(n, v, reach.headers)
                if (problem == null) {
                    update { it.copy(headers = it.headers + ReachHeader(n, v)) }
                    name.clearText()
                    value.clearText()
                }
            },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            leadingIcon = Lucide.Plus,
        )
    }
}

@Composable
private fun headerProblemText(problem: ReachHeaderProblem): String = stringResource(
    when (problem) {
        ReachHeaderProblem.BadName -> Res.string.reach_header_bad_name
        ReachHeaderProblem.Reserved -> Res.string.reach_header_reserved
        ReachHeaderProblem.BadValue -> Res.string.reach_header_bad_value
        ReachHeaderProblem.Duplicate -> Res.string.reach_header_duplicate
    },
)

/** Direct, an HTTP proxy, or SOCKS5: what the proxy row offers. */
private enum class ProxyChoice { Direct, Http, Socks5 }

@Composable
private fun ProxyGroup(reach: ReachGatewaySettings, update: ((ReachGatewaySettings) -> ReachGatewaySettings) -> Unit) {
    val current = reach.proxy
    var choice by remember(current) {
        mutableStateOf(
            when (current?.type) {
                null -> ProxyChoice.Direct
                ReachProxyType.Http -> ProxyChoice.Http
                ReachProxyType.Socks5 -> ProxyChoice.Socks5
            },
        )
    }
    val host = rememberTextFieldState(current?.host.orEmpty())
    val port = rememberTextFieldState(current?.port?.toString().orEmpty())
    val user = rememberTextFieldState(current?.user.orEmpty())
    val password = rememberTextFieldState()
    var invalid by remember { mutableStateOf(false) }
    LaunchedEffect(current) {
        host.setTextAndPlaceCursorAtEnd(current?.host.orEmpty())
        port.setTextAndPlaceCursorAtEnd(current?.port?.toString().orEmpty())
        user.setTextAndPlaceCursorAtEnd(current?.user.orEmpty())
    }
    ReachGroup(stringResource(Res.string.reach_proxy_group), stringResource(Res.string.reach_proxy_detail)) {
        val labels = mapOf(
            ProxyChoice.Direct to stringResource(Res.string.reach_proxy_direct),
            ProxyChoice.Http to "HTTP",
            ProxyChoice.Socks5 to "SOCKS5",
        )
        SegmentedControl(options = ProxyChoice.entries, selected = choice, onSelect = { choice = it }, optionLabel = { labels.getValue(it) })
        if (choice != ProxyChoice.Direct) {
            TextField(state = host, label = stringResource(Res.string.reach_proxy_host), placeholder = "127.0.0.1")
            TextField(
                state = port,
                label = stringResource(Res.string.reach_proxy_port),
                placeholder = if (choice == ProxyChoice.Socks5) "1080" else "8080",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                error = if (invalid) stringResource(Res.string.reach_proxy_invalid) else null,
            )
            if (choice == ProxyChoice.Http) {
                TextField(state = user, label = stringResource(Res.string.reach_proxy_user))
                TextField(
                    state = password,
                    label = stringResource(Res.string.reach_proxy_password),
                    password = true,
                    supportingText = if (current?.password != null) stringResource(Res.string.reach_secret_kept) else null,
                )
            }
        }
        Button(
            stringResource(Res.string.reach_save),
            onClick = {
                if (choice == ProxyChoice.Direct) {
                    invalid = false
                    update { it.copy(proxy = null) }
                    return@Button
                }
                val h = host.text.toString().trim()
                val p = port.text.toString().trim().toIntOrNull()
                invalid = h.isEmpty() || p == null || p !in 1..65535 || h.any { it.isWhitespace() || it == '/' }
                if (invalid) return@Button
                val type = if (choice == ProxyChoice.Socks5) ReachProxyType.Socks5 else ReachProxyType.Http
                val typed = password.text.toString()
                val proxy = ReachProxy(
                    type = type,
                    host = h,
                    port = p!!,
                    user = user.text.toString().trim().takeIf { type == ReachProxyType.Http && it.isNotEmpty() },
                    // Blank keeps the saved password; it is never shown back to be retyped.
                    password = if (type != ReachProxyType.Http) null else typed.takeIf { it.isNotEmpty() } ?: current?.password,
                )
                update { it.copy(proxy = proxy) }
                password.clearText()
            },
            size = ButtonSize.Small,
        )
    }
}

@Composable
private fun WakeGroup(gateway: String, reach: ReachGatewaySettings, deps: ReachDeps, update: ((ReachGatewaySettings) -> ReachGatewaySettings) -> Unit) {
    val mac = rememberTextFieldState(reach.wakeMac.orEmpty())
    val broadcast = rememberTextFieldState(reach.wakeBroadcast.orEmpty())
    val helper = rememberTextFieldState(reach.wakeHelperUrl.orEmpty())
    var invalid by remember { mutableStateOf(false) }
    LaunchedEffect(reach.wakeMac, reach.wakeBroadcast, reach.wakeHelperUrl) {
        mac.resetIfIdle(reach.wakeMac.orEmpty())
        broadcast.resetIfIdle(reach.wakeBroadcast.orEmpty())
        helper.resetIfIdle(reach.wakeHelperUrl.orEmpty())
    }
    val scope = rememberCoroutineScope()
    val log by ReachWakeLog.last.collectAsState()
    ReachGroup(stringResource(Res.string.reach_wake_group), stringResource(Res.string.reach_wake_detail)) {
        TextField(
            state = mac,
            label = stringResource(Res.string.reach_wake_mac),
            placeholder = "aa:bb:cc:dd:ee:ff",
            error = if (invalid) stringResource(Res.string.reach_wake_mac_invalid) else null,
        )
        TextField(state = broadcast, label = stringResource(Res.string.reach_wake_broadcast), placeholder = "255.255.255.255")
        TextField(
            state = helper,
            label = stringResource(Res.string.reach_wake_helper),
            supportingText = stringResource(Res.string.reach_wake_helper_detail),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        SwitchRow(
            title = stringResource(Res.string.reach_wake_auto),
            detail = stringResource(Res.string.reach_wake_auto_detail),
            checked = reach.autoWake,
            onCheckedChange = { on -> update { it.copy(autoWake = on) } },
            enabled = reach.canWake,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                stringResource(Res.string.reach_save),
                onClick = {
                    val m = mac.text.toString().trim()
                    invalid = m.isNotEmpty() && reachParseMac(m) == null
                    if (invalid) return@Button
                    update {
                        it.copy(
                            wakeMac = m.takeIf { v -> v.isNotEmpty() },
                            wakeBroadcast = broadcast.text.toString().trim().takeIf { v -> v.isNotEmpty() },
                            wakeHelperUrl = helper.text.toString().trim().takeIf { v -> v.isNotEmpty() },
                            autoWake = it.autoWake && m.isNotEmpty(),
                        )
                    }
                },
                size = ButtonSize.Small,
            )
            val saved = deps.gateways?.list?.value?.find(gateway)
            if (reach.canWake && saved != null) {
                Button(
                    stringResource(Res.string.reach_wake_now),
                    onClick = { scope.launch { reachWakeNow(deps, saved, reach) } },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Power,
                )
            }
        }
        log[gateway]?.let { entry ->
            Text(
                stringResource(Res.string.reach_wake_sent_at, bedsideTime(entry.atMillis).clock),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
    }
}

/** Puts [value] in the field unless the user is typing something else there. */
private fun TextFieldState.resetIfIdle(value: String) {
    if (text.isEmpty()) setTextAndPlaceCursorAtEnd(value)
}
