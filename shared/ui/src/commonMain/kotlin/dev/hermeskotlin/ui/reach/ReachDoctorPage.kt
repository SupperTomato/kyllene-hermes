package dev.hermeskotlin.ui.reach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleHelp
import com.composables.icons.lucide.ClipboardCopy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.push.PushSetup
import dev.hermeskotlin.core.push.PushStatus
import dev.hermeskotlin.core.reach.LocalNetworkAccess
import dev.hermeskotlin.core.reach.ReachDoctorCheck
import dev.hermeskotlin.core.reach.ReachDoctorInputs
import dev.hermeskotlin.core.reach.ReachDoctorMark
import dev.hermeskotlin.core.reach.ReachDoctorRow
import dev.hermeskotlin.core.reach.reachDoctor
import dev.hermeskotlin.core.reach.reachDoctorReport
import dev.hermeskotlin.core.reach.reachIsTailnet
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.LocalAppVersion
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Check this phone's setup: everything the phone needs for Hermes, checked at once, each with ✓, ✗ or ?
 * and one way to fix it, and a report to copy that names no address.
 */
@Composable
internal fun ReachDoctorPage() {
    val deps = rememberReachDeps()
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val access = remember(koin) { koin?.getOrNull<LocalNetworkAccess>() }
    val push = remember(koin) { koin?.getOrNull<PushSetup>() }
    val settings = LocalAppSettings.current
    val version = LocalAppVersion.current
    var round by remember { mutableStateOf(0) }
    val state by (deps.connection?.state ?: remember { MutableStateFlow<ConnectionState>(ConnectionState.Idle) }).collectAsState()
    val roundTrip by remember(state) {
        (state as? ConnectionState.Connected)?.client?.roundTrip?.millis ?: flowOf(null)
    }.collectAsState(null)
    val pushStatus by (push?.status ?: remember { MutableStateFlow(PushStatus()) }).collectAsState()
    val device = rememberReachDeviceState()
    val gateway = deps.gateways?.list?.collectAsState()?.value?.current
    val tailnet = gateway != null && (reachIsTailnet(gateway.gatewayUrl) || gateway.localGatewayUrl?.let(::reachIsTailnet) == true)
    val tailscale = deps.tailscale
    val rows = remember(state, roundTrip, device, pushStatus, round, gateway) {
        reachDoctor(
            ReachDoctorInputs(
                connection = state,
                roundTripMillis = roundTrip,
                localNetworkAllowed = access?.takeIf { it.enforced }?.granted(),
                tailnet = tailnet,
                tailscaleInstalled = if (tailscale.available) tailscale.installed() else null,
                vpnUp = if (tailscale.available) tailscale.vpnUp() else null,
                notificationsAllowed = device.notificationsAllowed,
                batteryUnrestricted = device.batteryUnrestricted,
                microphoneAllowed = device.microphoneAllowed,
                pushWanted = !isDesktop && settings.pushAnywhere,
                pushPluginReady = when (pushStatus.state) {
                    PushStatus.State.On -> true
                    PushStatus.State.NotInstalled, PushStatus.State.Outdated, PushStatus.State.Failed -> false
                    else -> null
                },
            ),
        )
    }
    val scope = rememberCoroutineScope()
    val mic = rememberMicrophonePermission()
    val openBattery = rememberReachBatterySettings()
    val openNotifications = rememberReachNotificationSettings()
    val openApp = rememberReachAppSettings()
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    ReachPageScaffold(stringResource(Res.string.reach_doctor_title), stringResource(Res.string.reach_doctor_detail)) {
        Surface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (row in rows) {
                    DoctorLine(row) {
                        when (row.check) {
                            ReachDoctorCheck.Gateway, ReachDoctorCheck.SignIn -> if (row.mark == ReachDoctorMark.Problem && gateway != null) {
                                Button(stringResource(Res.string.reach_troubleshoot), onClick = { ReachPages.show(ReachPage.Repair(gateway.url)) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                            }
                            ReachDoctorCheck.LocalNetwork -> if (row.mark == ReachDoctorMark.Problem) {
                                Button(stringResource(Res.string.reach_allow_local_network), onClick = { scope.launch { reachAllowAndRetry(gateway?.gatewayUrl?.host); round++ } }, size = ButtonSize.Small)
                            }
                            ReachDoctorCheck.Tailscale -> if (row.mark == ReachDoctorMark.Problem) {
                                if (tailscale.installed()) Button(stringResource(Res.string.reach_ts_connect), onClick = { tailscale.connect(fromTap = true); round++ }, size = ButtonSize.Small)
                            }
                            ReachDoctorCheck.Notifications -> if (row.mark == ReachDoctorMark.Problem && openNotifications != null) {
                                Button(stringResource(Res.string.reach_open_settings), onClick = openNotifications, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                            }
                            ReachDoctorCheck.Battery -> if (row.mark == ReachDoctorMark.Problem && openBattery != null) {
                                ReachBatteryAdviceBlock(device.batteryAdvice)
                                Button(stringResource(Res.string.reach_open_settings), onClick = openBattery, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                            }
                            ReachDoctorCheck.Microphone -> if (row.mark == ReachDoctorMark.Problem) {
                                Button(
                                    stringResource(Res.string.reach_allow),
                                    onClick = { mic.withMicrophone(onDenied = { openApp?.invoke() }, onGranted = { round++ }) },
                                    size = ButtonSize.Small,
                                )
                            }
                            ReachDoctorCheck.PushAnywhere -> Unit
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.reach_check_again), onClick = { round++; copied = false }, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
            Button(
                stringResource(if (copied) Res.string.reach_copied else Res.string.reach_copy_report),
                onClick = {
                    clipboard.setText(AnnotatedString(reachDoctorReport(rows, version, if (isDesktop) "desktop" else "android")))
                    copied = true
                },
                variant = ButtonVariant.Ghost,
                leadingIcon = Lucide.ClipboardCopy,
            )
        }
    }
}

@Composable
private fun DoctorLine(row: ReachDoctorRow, fix: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val (icon, tint) = when (row.mark) {
                ReachDoctorMark.Ok -> Lucide.CircleCheck to Theme[colors][success]
                ReachDoctorMark.Problem -> Lucide.CircleAlert to Theme[colors][danger]
                ReachDoctorMark.Unknown, ReachDoctorMark.NotNeeded -> Lucide.CircleHelp to Theme[colors][textSecondary]
            }
            UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f)) {
                Text(doctorTitle(row.check), style = Theme[typography][body], color = Theme[colors][text])
                Text(
                    doctorDetail(row) + (row.detail?.let { " · $it" } ?: ""),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
            }
        }
        fix()
    }
}

@Composable
private fun doctorTitle(check: ReachDoctorCheck): String = stringResource(
    when (check) {
        ReachDoctorCheck.Gateway -> Res.string.reach_doc_gateway
        ReachDoctorCheck.SignIn -> Res.string.reach_doc_sign_in
        ReachDoctorCheck.LocalNetwork -> Res.string.reach_doc_local_network
        ReachDoctorCheck.Tailscale -> Res.string.reach_doc_tailscale
        ReachDoctorCheck.Notifications -> Res.string.reach_doc_notifications
        ReachDoctorCheck.Battery -> Res.string.reach_doc_battery
        ReachDoctorCheck.Microphone -> Res.string.reach_doc_microphone
        ReachDoctorCheck.PushAnywhere -> Res.string.reach_doc_push
    },
)

@Composable
private fun doctorDetail(row: ReachDoctorRow): String = stringResource(
    when (row.mark) {
        ReachDoctorMark.Ok -> Res.string.reach_doc_ok
        ReachDoctorMark.Problem -> when (row.check) {
            ReachDoctorCheck.Gateway -> Res.string.reach_doc_gateway_bad
            ReachDoctorCheck.SignIn -> Res.string.reach_doc_sign_in_bad
            ReachDoctorCheck.LocalNetwork -> Res.string.reach_doc_local_network_bad
            ReachDoctorCheck.Tailscale -> Res.string.reach_doc_tailscale_bad
            ReachDoctorCheck.Notifications -> Res.string.reach_doc_notifications_bad
            ReachDoctorCheck.Battery -> Res.string.reach_doc_battery_bad
            ReachDoctorCheck.Microphone -> Res.string.reach_doc_microphone_bad
            ReachDoctorCheck.PushAnywhere -> Res.string.reach_doc_push_bad
        }
        ReachDoctorMark.Unknown, ReachDoctorMark.NotNeeded -> Res.string.reach_doc_unknown
    },
)
