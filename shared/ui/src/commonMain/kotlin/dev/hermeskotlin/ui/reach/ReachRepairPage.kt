package dev.hermeskotlin.ui.reach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Fingerprint
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.Wifi
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.gateway.ConnectionCheck
import dev.hermeskotlin.core.gateway.ConnectionReport
import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.reach.ReachCertificateInfo
import dev.hermeskotlin.core.reach.ReachCertificates
import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.reach.ReachHomeAddressRepair
import dev.hermeskotlin.core.reach.ReachRepairOutcome
import dev.hermeskotlin.core.reach.ReachRepairStep
import dev.hermeskotlin.core.reach.reachOriginKey
import dev.hermeskotlin.core.reach.reachRepairStep
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.connect.ConnectionChecklist
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Troubleshoot connection: the connection check for the gateway, then the step its failure points to (the route
 * there, its certificate, a proxy in front of it, the sign-in, the address), with what fixes it right there. A new
 * home-network address is tested first, saved only if it answers, and put back if the live connection still fails.
 * The gateway's own address, which its chats belong to, isn't edited here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReachRepairPage(gatewayAddress: String) {
    val deps = rememberReachDeps()
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val check = remember(koin) { koin?.getOrNull<ConnectionCheck>() }
    val probe = remember(koin) { koin?.getOrNull<GatewayProbe>() }
    val certificates = remember(koin) { koin?.getOrNull<ReachCertificates>() }
    val saved = deps.gateways?.list?.collectAsState()?.value?.find(gatewayAddress)
    val state by (deps.connection?.state ?: remember { MutableStateFlow<ConnectionState>(ConnectionState.Idle) }).collectAsState()
    var round by remember { mutableStateOf(0) }
    var report by remember { mutableStateOf<ConnectionReport?>(null) }
    var running by remember { mutableStateOf(false) }
    val url = remember(gatewayAddress) { GatewayUrl.parseOrNull(gatewayAddress) }
    LaunchedEffect(round, url) {
        if (url == null || check == null) return@LaunchedEffect
        running = true
        report = ConnectionReport(emptyMap())
        report = check.run(url) { report = it }
        running = false
    }
    val step = report?.takeIf { !running }?.let(::reachRepairStep)
    val scope = rememberCoroutineScope()

    ReachPageScaffold(stringResource(Res.string.reach_repair_title), saved?.label ?: gatewayAddress.substringAfter("://")) {
        Surface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                ConnectionChecklist(results = report?.results.orEmpty(), running = running)
            }
        }
        when (step) {
            null -> Unit
            ReachRepairStep.Done -> Text(stringResource(Res.string.reach_repair_done), style = Theme[typography][body], color = Theme[colors][success])
            ReachRepairStep.Network -> ReachGroup(stringResource(Res.string.reach_repair_network), stringResource(Res.string.reach_repair_network_detail)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        stringResource(Res.string.reach_allow_local_network),
                        onClick = { scope.launch { reachAllowAndRetry(url?.host); round++ } },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Wifi,
                    )
                }
                // The help card's Tailscale and wake steps, as the live connection sees the outage.
                ReachHelpCard(state)
            }
            ReachRepairStep.Certificate -> ReachGroup(stringResource(Res.string.reach_repair_certificate), stringResource(Res.string.reach_repair_certificate_detail)) {
                if (url != null && saved != null) RepairCertificate(saved.url, url, deps, certificates) { round++ }
            }
            ReachRepairStep.Access -> ReachGroup(stringResource(Res.string.reach_repair_access), stringResource(Res.string.reach_repair_access_detail)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        stringResource(Res.string.reach_options_title),
                        onClick = { ReachPages.show(ReachPage.Options(gatewayAddress)) },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Settings2,
                    )
                    ReachProxySignInButton(gatewayAddress) { round++ }
                }
            }
            ReachRepairStep.SignIn -> ReachGroup(stringResource(Res.string.reach_repair_sign_in), stringResource(Res.string.reach_repair_sign_in_detail)) {}
            ReachRepairStep.Address -> ReachGroup(stringResource(Res.string.reach_repair_address), stringResource(Res.string.reach_repair_address_detail)) {}
        }
        if (saved != null && probe != null) HomeAddressEditor(saved.url, saved.localUrl, deps, probe) { round++ }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.reach_check_again), onClick = { round++ }, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            Button(stringResource(Res.string.reach_reconnect_now), onClick = { deps.connection?.retry() }, variant = ButtonVariant.Ghost)
            Button(
                stringResource(Res.string.reach_options_title),
                onClick = { ReachPages.show(ReachPage.Options(gatewayAddress)) },
                variant = ButtonVariant.Ghost,
                leadingIcon = Lucide.Settings2,
            )
        }
    }
}

@Composable
private fun RepairCertificate(gateway: String, url: GatewayUrl, deps: ReachDeps, certificates: ReachCertificates?, onTrusted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<ReachCertificateInfo?>(null) }
    var looked by remember { mutableStateOf(false) }
    val all by (deps.store?.all ?: remember { MutableStateFlow(emptyMap<String, ReachGatewaySettings>()) }).collectAsState()
    val origin = remember(url) { reachOriginKey(url.host, url.port) }
    val previous = all?.get(gateway)?.pins?.get(origin)
    LaunchedEffect(url) {
        info = certificates?.look(url)
        looked = true
    }
    val shown = info
    when {
        !looked -> Text(stringResource(Res.string.reach_checking), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        shown == null -> Text(stringResource(Res.string.reach_cert_none), style = Theme[typography][bodySmall], color = Theme[colors][danger])
        else -> ReachCertificateCard(shown, previous) {
            scope.launch {
                certificates?.trust(gateway, url, shown)
                deps.connection?.retry()
                onTrusted()
            }
        }
    }
    Button(
        stringResource(Res.string.reach_cert_more),
        onClick = { ReachPages.show(ReachPage.Options(gateway)) },
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
        leadingIcon = Lucide.Fingerprint,
    )
}

/** The gateway's home-network address, edited, tested, saved only if it works, and put back if the link still fails. */
@Composable
private fun HomeAddressEditor(gateway: String, current: String?, deps: ReachDeps, probe: GatewayProbe, onDone: () -> Unit) {
    val field = rememberTextFieldState(current.orEmpty())
    var busy by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<ReachRepairOutcome?>(null) }
    val scope = rememberCoroutineScope()
    val gateways = deps.gateways ?: return
    val connection = deps.connection ?: return
    ReachGroup(stringResource(Res.string.reach_repair_home), stringResource(Res.string.reach_repair_home_detail)) {
        TextField(
            state = field,
            label = stringResource(Res.string.reach_repair_home_field),
            placeholder = "http://192.168.1.10:9119",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Button(
            stringResource(Res.string.reach_repair_home_try),
            loading = busy,
            onClick = {
                busy = true
                outcome = null
                scope.launch {
                    val repair = ReachHomeAddressRepair(
                        probe = { url ->
                            ReachLocalNetworkPrompt.ensure(url.host)
                            probe.probe(url)
                        },
                        setLocalUrl = { gateways.setLocalUrl(gateway, it) },
                        reconnect = { gateways.all().find(gateway)?.let { connection.start(it) } },
                        state = connection.state,
                    )
                    outcome = repair.apply(current, field.text.toString())
                    busy = false
                    onDone()
                }
            },
            size = ButtonSize.Small,
        )
        outcome?.let {
            Text(
                stringResource(
                    when (it) {
                        ReachRepairOutcome.Saved -> Res.string.reach_repair_home_saved
                        ReachRepairOutcome.RolledBack -> Res.string.reach_repair_home_rolled_back
                        ReachRepairOutcome.NotAnswering -> Res.string.reach_repair_home_not_answering
                    },
                ),
                style = Theme[typography][bodySmall],
                color = if (it == ReachRepairOutcome.Saved) Theme[colors][success] else Theme[colors][danger],
            )
        }
    }
}
