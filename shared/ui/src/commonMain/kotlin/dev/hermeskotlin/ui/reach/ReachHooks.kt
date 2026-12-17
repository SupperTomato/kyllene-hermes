package dev.hermeskotlin.ui.reach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Stethoscope
import com.composables.icons.lucide.Wifi
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.reach.ReachCertificateInfo
import dev.hermeskotlin.core.reach.ReachCertificates
import dev.hermeskotlin.core.reach.reachIsTailnet
import dev.hermeskotlin.core.reach.reachRoundTripLabel
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Settings: the Connection section (the gateway's options, troubleshooting, the phone's setup, what works). */
@Composable
fun ReachSettingsSection(gateway: SavedGateway?) {
    Section(stringResource(Res.string.reach_section)) {
        if (gateway != null) {
            NavRow(
                title = stringResource(Res.string.reach_options_title),
                detail = stringResource(Res.string.reach_options_row_detail),
                icon = Lucide.Settings2,
                onClick = { ReachPages.show(ReachPage.Options(gateway.url)) },
            )
            Divider()
            NavRow(
                title = stringResource(Res.string.reach_repair_title),
                detail = stringResource(Res.string.reach_repair_row_detail),
                icon = Lucide.Stethoscope,
                onClick = { ReachPages.show(ReachPage.Repair(gateway.url)) },
            )
            Divider()
        }
        NavRow(
            title = stringResource(Res.string.reach_doctor_title),
            detail = stringResource(Res.string.reach_doctor_row_detail),
            icon = Lucide.ListChecks,
            onClick = { ReachPages.show(ReachPage.Doctor) },
        )
        if (gateway != null) {
            Divider()
            NavRow(
                title = stringResource(Res.string.reach_caps_title),
                detail = stringResource(Res.string.reach_caps_row_detail),
                icon = Lucide.Activity,
                onClick = { ReachPages.show(ReachPage.Capabilities) },
            )
        }
    }
}

/** The connection indicator's words while connected: the route (home network, Tailscale) and the round trip. */
@Composable
fun reachConnectedLabel(state: ConnectionState.Connected): String {
    val millis by remember(state.client) { state.client.roundTrip.millis }.collectAsState()
    val base = stringResource(Res.string.app_connected)
    val route = when {
        state.reachedAt != state.gateway -> stringResource(Res.string.reach_route_home)
        reachIsTailnet(state.reachedAt) -> stringResource(Res.string.reach_route_tailscale)
        else -> null
    }
    return listOfNotNull(base, route, millis?.let(::reachRoundTripLabel)).joinToString(" · ")
}

/** The chat's help under the reconnect banner (and for a link down for good, where no banner shows). */
@Composable
fun ReachChatHelp() {
    val connection = rememberReachDeps().connection ?: return
    val state by connection.state.collectAsState()
    ReachHelpCard(state, Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
}

/**
 * Under the connect screen's result: what fixes it from here. Android 17 holding the local network back gets the
 * permission's ask; a certificate the phone doesn't trust gets the certificate to look at and trust, and (Android)
 * the user's own CAs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReachProbeHelp(result: ProbeResult?, onRetest: () -> Unit) {
    val scope = rememberCoroutineScope()
    when (result) {
        is ProbeResult.LocalNetworkBlocked -> Button(
            stringResource(Res.string.reach_allow_local_network),
            onClick = { scope.launch { if (ReachLocalNetworkPrompt.ensure(result.url.host)) onRetest() } },
            leadingIcon = Lucide.Wifi,
        )
        is ProbeResult.Untrusted -> UntrustedHelp(result.url, onRetest)
        else -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UntrustedHelp(url: GatewayUrl, onRetest: () -> Unit) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val certificates = remember(koin) { koin?.getOrNull<ReachCertificates>() } ?: return
    val store = rememberReachDeps().store
    val scope = rememberCoroutineScope()
    var info by remember(url) { mutableStateOf<ReachCertificateInfo?>(null) }
    var previous by remember(url) { mutableStateOf<String?>(null) }
    LaunchedEffect(url) {
        info = certificates.look(url)
        previous = certificates.pinned(url.value, url)
    }
    Surface {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            info?.let { shown ->
                ReachCertificateCard(shown, previous) {
                    scope.launch {
                        certificates.trust(url.value, url, shown)
                        onRetest()
                    }
                }
            }
            if (!isDesktop && store != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        stringResource(Res.string.reach_cert_user_cas),
                        onClick = {
                            scope.launch {
                                store.update(url.value) { it.copy(trustUserCas = true) }
                                onRetest()
                            }
                        },
                        variant = ButtonVariant.Secondary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.ShieldCheck,
                    )
                }
            }
        }
    }
}

/** For flows with nothing else to collect. */
internal val reachNoMillis = flowOf<Long?>(null)
