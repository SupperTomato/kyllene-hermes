package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.GATEWAY_EVENTS_STALL_CHOICES
import dev.hermeskotlin.core.settings.GATEWAY_EVENTS_STALL_DEFAULT
import dev.hermeskotlin.core.settings.GatewayEventsSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat, gateway and turn status (round 3, gateway-events): when the chat says a turn may be stuck, asking
 * again after a usage limit (off: it's a paid turn nobody sent), the host warning and the process output cards.
 */
@Composable
internal fun GatewayEventsSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val s = settings.gatewayEvents
    fun set(change: (GatewayEventsSettings) -> GatewayEventsSettings) = onUpdate { it.copy(gatewayEvents = change(it.gatewayEvents)) }

    val title = stringResource(Res.string.gev_settings_stall)
    val detail = stringResource(Res.string.gev_settings_stall_detail)
    if (settingShown(title, detail)) {
        val off = stringResource(Res.string.gev_settings_off)
        val seconds = stringResource(Res.string.gev_settings_seconds, "%1\$d")
        val minutes = stringResource(Res.string.gev_settings_minutes, "%1\$d")
        val selected = s.stallSeconds.takeIf { it in GATEWAY_EVENTS_STALL_CHOICES } ?: GATEWAY_EVENTS_STALL_DEFAULT
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][textColor])
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            SegmentedControl(
                options = GATEWAY_EVENTS_STALL_CHOICES,
                selected = selected,
                onSelect = { value -> set { it.copy(stallSeconds = value) } },
                optionLabel = { v ->
                    when {
                        v == 0 -> off
                        v % 60 == 0 && v >= 120 -> minutes.replace("%1\$d", (v / 60).toString())
                        else -> seconds.replace("%1\$d", v.toString())
                    }
                },
            )
        }
        Divider()
    }
    GevSwitch(stringResource(Res.string.gev_settings_ask_again), stringResource(Res.string.gev_settings_ask_again_detail), s.askAgainOnLimit) { on -> set { it.copy(askAgainOnLimit = on) } }
    GevSwitch(stringResource(Res.string.gev_settings_pressure), stringResource(Res.string.gev_settings_pressure_detail), s.hostPressureBanner) { on -> set { it.copy(hostPressureBanner = on) } }
    GevSwitch(stringResource(Res.string.gev_settings_processes), stringResource(Res.string.gev_settings_processes_detail), s.processOutputCards) { on -> set { it.copy(processOutputCards = on) } }
}

@Composable
private fun GevSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    if (!settingShown(title, detail)) return
    SwitchRow(title = title, detail = detail, checked = checked, onCheckedChange = onChange)
    Divider()
}
