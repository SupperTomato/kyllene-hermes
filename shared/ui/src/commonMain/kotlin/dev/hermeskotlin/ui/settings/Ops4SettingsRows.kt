package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MemoryStick
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.WifiOff
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayList
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.ops4.Ops4DeviceSettings
import dev.hermeskotlin.core.ops4.Ops4HostAlert
import dev.hermeskotlin.core.ops4.Ops4HostAlertState
import dev.hermeskotlin.core.ops4.Ops4HostAlertStore
import dev.hermeskotlin.core.ops4.Ops4HostMetric
import dev.hermeskotlin.core.ops4.Ops4HostRule
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.backup.rememberNotificationAccess
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Settings › Chats › Models and usage: the iteration meter and the scheduled-jobs chip (round 4, ops4). */
@Composable
internal fun Ops4ChatSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ops4_settings_meter),
        detail = stringResource(Res.string.ops4_settings_meter_detail),
        checked = settings.ops4.iterationMeter,
        onCheckedChange = { on -> onUpdate { it.copy(ops4 = it.ops4.copy(iterationMeter = on)) } },
        icon = Lucide.Activity,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ops4_settings_jobs_chip),
        detail = stringResource(Res.string.ops4_settings_jobs_chip_detail),
        checked = settings.ops4.chatJobsChip,
        onCheckedChange = { on -> onUpdate { it.copy(ops4 = it.ops4.copy(chatJobsChip = on)) } },
        icon = Lucide.CalendarClock,
    )
}

/**
 * Settings › Notifications: host health alerts (phone only; off by default). On, it asks for notifications if the
 * app may not post them, and shows the gateways to watch, the rules and the open alerts with Acknowledge, Snooze
 * and Undo.
 */
@Composable
internal fun Ops4HostAlertsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val gateways by remember { koin?.getOrNull<GatewayRepository>()?.list ?: MutableStateFlow(GatewayList()) }.collectAsState()
    val store = remember { koin?.getOrNull<Ops4HostAlertStore>() }
    val alerts by remember { store?.state ?: MutableStateFlow(Ops4HostAlertState()) }.collectAsState()
    Ops4HostAlertsContent(settings, onUpdate, gateways, alerts, store)
}

/** The rows themselves, from what they show: drawn alone by the snapshots. */
@Composable
internal fun Ops4HostAlertsContent(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    gateways: GatewayList,
    alerts: Ops4HostAlertState,
    store: Ops4HostAlertStore?,
) {
    val device = settings.ops4Device
    val access = rememberNotificationAccess()
    fun change(transform: (Ops4DeviceSettings) -> Ops4DeviceSettings) = onUpdate { it.copy(ops4Device = transform(it.ops4Device)) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.ops4_host_alerts),
        detail = stringResource(Res.string.ops4_host_alerts_detail),
        checked = device.hostAlerts,
        onCheckedChange = { on ->
            if (on && !access.allowed) access.ask()
            change { it.copy(hostAlerts = on) }
        },
        icon = Lucide.BellRing,
    )
    if (!device.hostAlerts) return
    for (gateway in gateways.ordered) {
        Divider()
        SwitchRow(
            title = gateway.label,
            detail = stringResource(Res.string.ops4_host_gateway_detail),
            checked = gateway.url in device.hostAlertGateways,
            onCheckedChange = { on ->
                change { it.copy(hostAlertGateways = if (on) (it.hostAlertGateways + gateway.url).distinct() else it.hostAlertGateways - gateway.url) }
            },
            icon = Lucide.Server,
        )
    }
    for (metric in Ops4HostMetric.entries) {
        Divider()
        Ops4RuleRow(metric, ruleOf(device, metric)) { rule -> change { withRule(it, metric, rule) } }
    }
    Ops4OpenAlerts(alerts, store, gateways)
}

private fun ruleOf(device: Ops4DeviceSettings, metric: Ops4HostMetric): Ops4HostRule = when (metric) {
    Ops4HostMetric.Cpu -> device.hostCpu
    Ops4HostMetric.Memory -> device.hostMemory
    Ops4HostMetric.Disk -> device.hostDisk
    Ops4HostMetric.Unreachable -> device.hostUnreachable
}

private fun withRule(device: Ops4DeviceSettings, metric: Ops4HostMetric, rule: Ops4HostRule): Ops4DeviceSettings = when (metric) {
    Ops4HostMetric.Cpu -> device.copy(hostCpu = rule)
    Ops4HostMetric.Memory -> device.copy(hostMemory = rule)
    Ops4HostMetric.Disk -> device.copy(hostDisk = rule)
    Ops4HostMetric.Unreachable -> device.copy(hostUnreachable = rule)
}

@Composable
private fun metricName(metric: Ops4HostMetric): String = stringResource(
    when (metric) {
        Ops4HostMetric.Cpu -> Res.string.ops4_host_metric_cpu
        Ops4HostMetric.Memory -> Res.string.ops4_host_metric_memory
        Ops4HostMetric.Disk -> Res.string.ops4_host_metric_disk
        Ops4HostMetric.Unreachable -> Res.string.ops4_host_metric_unreachable
    },
)

/** One rule: its switch, and while on its threshold, how long before it alerts and how long before it clears. */
@Composable
private fun Ops4RuleRow(metric: Ops4HostMetric, rule: Ops4HostRule, onChange: (Ops4HostRule) -> Unit) {
    val unreachable = metric == Ops4HostMetric.Unreachable
    val summary = if (unreachable) {
        stringResource(Res.string.ops4_host_rule_unreachable, rule.alertMinutes)
    } else {
        stringResource(Res.string.ops4_host_rule, rule.threshold, rule.alertMinutes, rule.clearMinutes)
    }
    SwitchRow(
        title = metricName(metric),
        detail = summary,
        checked = rule.on,
        onCheckedChange = { onChange(rule.copy(on = it)) },
        icon = when (metric) {
            Ops4HostMetric.Cpu -> Lucide.Cpu
            Ops4HostMetric.Memory -> Lucide.MemoryStick
            Ops4HostMetric.Disk -> Lucide.HardDrive
            Ops4HostMetric.Unreachable -> Lucide.WifiOff
        },
    )
    if (!rule.on) return
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 8.dp)) {
        if (!unreachable) {
            Ops4Stepper(stringResource(Res.string.ops4_host_step_threshold, rule.threshold), {
                onChange(rule.copy(threshold = (rule.threshold - 5).coerceAtLeast(50)))
            }, { onChange(rule.copy(threshold = (rule.threshold + 5).coerceAtMost(99))) })
        }
        Ops4Stepper(stringResource(Res.string.ops4_host_step_after, rule.alertMinutes), {
            onChange(rule.copy(alertMinutes = stepMinutes(rule.alertMinutes, -1)))
        }, { onChange(rule.copy(alertMinutes = stepMinutes(rule.alertMinutes, 1))) })
        if (!unreachable) {
            Ops4Stepper(stringResource(Res.string.ops4_host_step_clear, rule.clearMinutes), {
                onChange(rule.copy(clearMinutes = stepMinutes(rule.clearMinutes, -1)))
            }, { onChange(rule.copy(clearMinutes = stepMinutes(rule.clearMinutes, 1))) })
        }
    }
}

/** The minutes a rule waits, in the steps a 15-minute check can tell apart. */
internal val OPS4_MINUTE_STEPS = listOf(0, 15, 30, 45, 60, 90, 120, 180, 240)

internal fun stepMinutes(current: Int, direction: Int): Int {
    val at = OPS4_MINUTE_STEPS.indexOfFirst { it >= current }.let { if (it < 0) OPS4_MINUTE_STEPS.lastIndex else it }
    return OPS4_MINUTE_STEPS[(at + direction).coerceIn(0, OPS4_MINUTE_STEPS.lastIndex)]
}

@Composable
private fun Ops4Stepper(label: String, onLess: () -> Unit, onMore: () -> Unit) {
    // The value on the left, its two buttons on the right: every rule's buttons line up in one column.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
        IconButton(Lucide.Minus, contentDescription = stringResource(Res.string.ops4_host_less, label), onClick = onLess)
        IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.ops4_host_more, label), onClick = onMore)
    }
}

/** The alerts open now, each with Acknowledge and Snooze 1 h, or Undo once one was chosen. */
@Composable
private fun Ops4OpenAlerts(state: Ops4HostAlertState, store: Ops4HostAlertStore?, gateways: GatewayList) {
    val open = state.open
    if (open.isEmpty()) return
    val scope = rememberCoroutineScope()
    for (alert in open) {
        Divider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.size(16.dp))
                val label = gateways.gateways.firstOrNull { it.url == alert.gateway }?.label ?: alert.gateway.substringAfter("://")
                Text(stringResource(Res.string.ops4_host_open, metricName(alert.metric), label), style = Theme[typography][body], color = Theme[colors][text])
            }
            Ops4AlertStatus(alert)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (alert.track.acknowledged || alert.track.snoozedUntil != null) {
                    Button(stringResource(Res.string.ops4_host_undo), onClick = { scope.launch { store?.undo(alert.gateway, alert.metric) } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                } else {
                    Button(stringResource(Res.string.ops4_host_ack), onClick = { scope.launch { store?.acknowledge(alert.gateway, alert.metric) } }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                    Button(stringResource(Res.string.ops4_host_snooze), onClick = {
                        scope.launch { store?.snooze(alert.gateway, alert.metric, kotlin.time.Clock.System.now().toEpochMilliseconds() + 60 * 60_000L) }
                    }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                }
            }
        }
    }
}

@Composable
private fun Ops4AlertStatus(alert: Ops4HostAlert) {
    val words = when {
        alert.track.acknowledged -> stringResource(Res.string.ops4_host_acknowledged)
        alert.track.snoozedUntil != null -> stringResource(Res.string.ops4_host_snoozed)
        alert.metric == Ops4HostMetric.Unreachable -> stringResource(Res.string.ops4_host_unreachable_now)
        else -> stringResource(Res.string.ops4_host_value_now, alert.track.value?.toInt() ?: 0)
    }
    Text(words, style = Theme[typography][caption], color = Theme[colors][textTertiary])
}
