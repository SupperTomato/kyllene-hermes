package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The chat transcript and composer's own settings, under Show tool activity: each row starts with its divider, so the
 * section reads as one list.
 */
@Composable
internal fun TranscriptPortSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_show_routines),
        detail = stringResource(Res.string.settings_show_routines_detail),
        checked = settings.showRoutines,
        onCheckedChange = { on -> onUpdate { it.copy(showRoutines = on) } },
        icon = Lucide.AlarmClock,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_context_bar),
        detail = stringResource(Res.string.settings_context_bar_detail),
        checked = settings.showContextBar,
        onCheckedChange = { on -> onUpdate { it.copy(showContextBar = on) } },
        icon = Lucide.Gauge,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.settings_turn_stats),
        detail = stringResource(Res.string.settings_turn_stats_detail),
        checked = settings.replyTimingsFromGateway,
        onCheckedChange = { on -> onUpdate { it.copy(replyTimingsFromGateway = on) } },
        icon = Lucide.Timer,
    )
}
