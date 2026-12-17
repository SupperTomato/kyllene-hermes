package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.BedDouble
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MoonStar
import com.composables.icons.lucide.Sun
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.bedside.BedsideMode
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** Settings › Voice: bedside mode (BedsideMode.kt), opened from here, and how it behaves on this device. */
@Composable
internal fun BedsideSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    NavRow(
        title = stringResource(Res.string.port2_bedside_title),
        detail = stringResource(Res.string.port2_bedside_detail),
        icon = Lucide.BedDouble,
        onClick = BedsideMode::show,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_bedside_screen_on),
        detail = stringResource(Res.string.port2_bedside_screen_on_detail),
        checked = settings.bedsideKeepScreenOn,
        onCheckedChange = { on -> onUpdate { it.copy(bedsideKeepScreenOn = on) } },
        icon = Lucide.Sun,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_bedside_dim),
        detail = stringResource(Res.string.port2_bedside_dim_detail),
        checked = settings.bedsideDimAtNight,
        onCheckedChange = { on -> onUpdate { it.copy(bedsideDimAtNight = on) } },
        icon = Lucide.MoonStar,
    )
}

/** Settings › Notifications (phone): scheduled-job results from local alarms, without Notifications anywhere. Off by default. */
@Composable
internal fun CronAlarmSettingsRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_cron_alarms),
        detail = stringResource(Res.string.port2_cron_alarms_detail),
        checked = settings.cronAlarms,
        onCheckedChange = { on -> onUpdate { it.copy(cronAlarms = on) } },
        icon = Lucide.AlarmClock,
    )
}
