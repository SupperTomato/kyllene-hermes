package dev.hermeskotlin.ui.reach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Stethoscope
import com.composables.icons.lucide.Wifi
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.reach.ReachTailscale
import dev.hermeskotlin.core.reach.ReachTailscaleStep
import dev.hermeskotlin.core.reach.ReachWake
import dev.hermeskotlin.core.reach.ReachWakeLog
import dev.hermeskotlin.core.reach.ReachWakeResult
import dev.hermeskotlin.core.reach.reachIsTailnet
import dev.hermeskotlin.core.reach.reachTailscaleStep
import dev.hermeskotlin.core.reach.retryUntilConnected
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.bedside.bedsideTime
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** What the help card offers for a link that's down, worked out from the failure and what the phone sees. */
enum class ReachHelpKind { AllowLocalNetwork, CertificateChanged, CertificateUntrusted, Tailscale, Wake }

/**
 * Which help applies to [state] for a gateway on the tailnet or not ([tailnet]), that can be woken or not
 * ([canWake]), on a platform that can drive Tailscale or not ([tailscaleAvailable]). The link has to have failed
 * more than once for Tailscale and waking to come up: one miss is often a blip.
 */
fun reachHelpFor(state: ConnectionState, tailnet: Boolean, canWake: Boolean, tailscaleAvailable: Boolean): List<ReachHelpKind> {
    val (failure, attempt) = when (state) {
        is ConnectionState.Reconnecting -> state.failure to state.attempt
        is ConnectionState.Failed -> state.failure to Int.MAX_VALUE
        else -> return emptyList()
    }
    return when (failure) {
        GatewayFailure.LocalNetworkBlocked -> listOf(ReachHelpKind.AllowLocalNetwork)
        GatewayFailure.CertificateChanged -> listOf(ReachHelpKind.CertificateChanged)
        GatewayFailure.Tls(GatewayFailure.Tls.Kind.Untrusted) -> listOf(ReachHelpKind.CertificateUntrusted)
        else -> {
            val down = failure is GatewayFailure.Unreachable && failure.kind != GatewayFailure.Unreachable.Kind.Offline ||
                failure == GatewayFailure.NoResponse
            if (!down || attempt < 2) emptyList()
            else listOfNotNull(
                ReachHelpKind.Tailscale.takeIf { tailnet && tailscaleAvailable },
                ReachHelpKind.Wake.takeIf { canWake },
            )
        }
    }
}

/** The app's objects the help needs, or nulls without Koin (previews, tests). */
internal class ReachDeps(
    val connection: GatewayConnection?,
    val gateways: GatewayRepository?,
    val store: ReachStore?,
    val tailscale: ReachTailscale,
    val wake: ReachWake?,
)

@Composable
internal fun rememberReachDeps(): ReachDeps = remember {
    val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull()
    ReachDeps(
        connection = koin?.getOrNull(),
        gateways = koin?.getOrNull(),
        store = koin?.getOrNull(),
        tailscale = koin?.getOrNull<ReachTailscale>() ?: ReachTailscale.None,
        wake = koin?.getOrNull(),
    )
}

/**
 * Under a failed or failing link (the chat's banner, Settings' gateway card): the fix this failure needs, as buttons.
 * Nothing when there's nothing more to do than wait.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReachHelpCard(state: ConnectionState, modifier: Modifier = Modifier) {
    val deps = rememberReachDeps()
    val gateways = deps.gateways ?: return
    val list by gateways.list.collectAsState()
    val saved = list.current ?: return
    val all by (deps.store?.all ?: return).collectAsState()
    val reach = all?.get(saved.url) ?: ReachGatewaySettings()
    val tailnet = reachIsTailnet(saved.gatewayUrl) || saved.localGatewayUrl?.let(::reachIsTailnet) == true
    val help = reachHelpFor(state, tailnet, reach.canWake, deps.tailscale.available)
    if (help.isEmpty()) return
    val scope = rememberCoroutineScope()
    Surface(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in help) when (kind) {
                ReachHelpKind.AllowLocalNetwork -> HelpBlock(stringResource(Res.string.reach_help_lnp, saved.gatewayUrl.host)) {
                    Button(
                        stringResource(Res.string.reach_allow_local_network),
                        onClick = { scope.launch { reachAllowAndRetry(saved.gatewayUrl.host) } },
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Wifi,
                    )
                }
                ReachHelpKind.CertificateChanged -> HelpBlock(stringResource(Res.string.reach_help_cert_changed, saved.gatewayUrl.host)) {
                    Button(
                        stringResource(Res.string.reach_review_certificate),
                        onClick = { ReachPages.show(ReachPage.Repair(saved.url)) },
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.ShieldAlert,
                    )
                }
                ReachHelpKind.CertificateUntrusted -> HelpBlock(stringResource(Res.string.reach_help_cert_untrusted, saved.gatewayUrl.host)) {
                    Button(
                        stringResource(Res.string.reach_review_certificate),
                        onClick = { ReachPages.show(ReachPage.Repair(saved.url)) },
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.ShieldAlert,
                    )
                }
                ReachHelpKind.Tailscale -> ReachTailscaleHelp(deps, scope)
                ReachHelpKind.Wake -> ReachWakeHelp(deps, saved, reach, scope)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    stringResource(Res.string.reach_troubleshoot),
                    onClick = { ReachPages.show(ReachPage.Repair(saved.url)) },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Stethoscope,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelpBlock(line: String, actions: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(line, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { actions() }
    }
}

/** Tailscale's steps from what the phone sees: install it, turn it on (one tap), or check the tailnet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReachTailscaleHelp(deps: ReachDeps, scope: CoroutineScope) {
    // Or Luna's own tailnet node, when this build has one and it's off (transport/Transports4Pages.kt).
    dev.hermeskotlin.ui.transport.Transports4TailnetHint()
    val tailscale = deps.tailscale
    // Looked at again every few seconds: the user may be switching it on in the other app right now.
    val step by produceState(reachTailscaleStep(tailscale.installed(), tailscale.vpnUp(), false)) {
        while (true) {
            delay(3_000)
            value = reachTailscaleStep(tailscale.installed(), tailscale.vpnUp(), false)
        }
    }
    val line = when (step) {
        ReachTailscaleStep.Install -> stringResource(Res.string.reach_ts_install)
        ReachTailscaleStep.TurnOn -> stringResource(Res.string.reach_ts_turn_on)
        ReachTailscaleStep.SameTailnet, ReachTailscaleStep.Ready -> stringResource(Res.string.reach_ts_same_tailnet)
    }
    HelpBlock(line) {
        if (step == ReachTailscaleStep.TurnOn) {
            Button(
                stringResource(Res.string.reach_ts_connect),
                onClick = {
                    if (tailscale.connect(fromTap = true)) deps.connection?.let { scope.launch { retryUntilConnected(it) } }
                },
                size = ButtonSize.Small,
            )
        }
        if (step != ReachTailscaleStep.Install) {
            Button(stringResource(Res.string.reach_ts_open), onClick = { tailscale.open() }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
        }
    }
}

/** "The computer doesn't answer", with Wake, and when the last wake-up went. */
@Composable
private fun ReachWakeHelp(deps: ReachDeps, saved: SavedGateway, reach: ReachGatewaySettings, scope: CoroutineScope) {
    val log by ReachWakeLog.last.collectAsState()
    val last = log[saved.url]
    val line = when {
        last == null -> stringResource(Res.string.reach_wake_line)
        last.result == ReachWakeResult.Sent -> stringResource(Res.string.reach_wake_sent_at, bedsideTime(last.atMillis).clock)
        last.result == ReachWakeResult.LocalNetworkBlocked -> stringResource(Res.string.reach_wake_needs_lnp)
        else -> stringResource(Res.string.reach_wake_failed)
    }
    HelpBlock(line) {
        Button(
            stringResource(Res.string.reach_wake_now),
            onClick = { scope.launch { reachWakeNow(deps, saved, reach) } },
            size = ButtonSize.Small,
            leadingIcon = Lucide.Power,
        )
    }
}

/** Wakes [saved]'s PC on the user's tap, asking for the local network first when the packet needs it. */
internal suspend fun reachWakeNow(deps: ReachDeps, saved: SavedGateway, reach: ReachGatewaySettings) {
    val wake = deps.wake ?: return
    if (reach.wakeHelperUrl.isNullOrBlank()) ReachLocalNetworkPrompt.ensure(null)
    val result = wake.wake(reach)
    ReachWakeLog.record(saved.url, result)
    if (result == ReachWakeResult.Sent) deps.connection?.let { retryUntilConnected(it, seconds = 120) }
}
