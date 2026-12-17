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
import dev.hermeskotlin.core.settings.LIVE_CALLS3_CAP_CHOICES
import dev.hermeskotlin.core.settings.LIVE_CALLS3_STANDBY_CHOICES
import dev.hermeskotlin.core.settings.LIVE_CALLS3_STILL_THERE_CHOICES
import dev.hermeskotlin.core.settings.LiveCalls3Settings
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** The prices Settings offers for a minute of the live voice; null is the engine's own estimate. */
internal val LIVE_CALLS3_PRICE_CHOICES: List<Double?> = listOf(null, 0.0, 0.05, 0.10, 0.30)

/**
 * Settings › Voice, live calls round 3: the call cap and its price, follow-ups, parallel tasks, standby, the still-there
 * check, captions in the notification, music in the gaps, the preflight, keeping calls in the chat, markers, phone calls,
 * pictures on the call screen, the screen at the ear and the link's sounds. Android-only ones are left out on the desktop.
 */
@Composable
internal fun LiveCalls3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val s = settings.liveCalls3
    fun set(change: (LiveCalls3Settings) -> LiveCalls3Settings) = onUpdate { it.copy(liveCalls3 = change(it.liveCalls3)) }

    val off = stringResource(Res.string.lc3_settings_off)
    val minutes = stringResource(Res.string.lc3_settings_minutes, "%1\$d")
    val seconds = stringResource(Res.string.lc3_settings_seconds, "%1\$d")
    Choices(
        stringResource(Res.string.lc3_settings_cap), stringResource(Res.string.lc3_settings_cap_detail),
        LIVE_CALLS3_CAP_CHOICES, s.capMinutes.takeIf { it in LIVE_CALLS3_CAP_CHOICES } ?: LIVE_CALLS3_CAP_CHOICES.first { it >= s.capMinutes.coerceAtLeast(0) || it == LIVE_CALLS3_CAP_CHOICES.last() },
        { if (it == 0) off else minutes.replace("%1\$d", it.toString()) },
    ) { value -> set { it.copy(capMinutes = value) } }
    val estimate = stringResource(Res.string.lc3_settings_price_engine)
    Choices(
        stringResource(Res.string.lc3_settings_price), stringResource(Res.string.lc3_settings_price_detail),
        LIVE_CALLS3_PRICE_CHOICES, s.usdPerMinute.takeIf { it in LIVE_CALLS3_PRICE_CHOICES },
        { price -> price?.let { dev.hermeskotlin.ui.chat.usd(it) } ?: estimate },
    ) { value -> set { it.copy(usdPerMinute = value) } }
    val steer = stringResource(Res.string.lc3_settings_followups_steer)
    val replace = stringResource(Res.string.lc3_settings_followups_replace)
    Choices(
        stringResource(Res.string.lc3_settings_followups), stringResource(Res.string.lc3_settings_followups_detail),
        listOf(RunningSend.Steer, RunningSend.StopAndSend), if (s.followUps == RunningSend.StopAndSend) RunningSend.StopAndSend else RunningSend.Steer,
        { if (it == RunningSend.StopAndSend) replace else steer },
    ) { value -> set { it.copy(followUps = value) } }
    Switch(stringResource(Res.string.lc3_settings_tasks), stringResource(Res.string.lc3_settings_tasks_detail), s.parallelTasks) { on -> set { it.copy(parallelTasks = on) } }
    Choices(
        stringResource(Res.string.lc3_settings_standby), stringResource(Res.string.lc3_settings_standby_detail),
        LIVE_CALLS3_STANDBY_CHOICES, s.standbySeconds.takeIf { it in LIVE_CALLS3_STANDBY_CHOICES } ?: 0,
        { if (it == 0) off else seconds.replace("%1\$d", it.toString()) },
    ) { value -> set { it.copy(standbySeconds = value) } }
    Choices(
        stringResource(Res.string.lc3_settings_still_there), stringResource(Res.string.lc3_settings_still_there_detail),
        LIVE_CALLS3_STILL_THERE_CHOICES, s.stillThereSeconds.takeIf { it in LIVE_CALLS3_STILL_THERE_CHOICES } ?: 0,
        { if (it == 0) off else seconds.replace("%1\$d", it.toString()) },
    ) { value -> set { it.copy(stillThereSeconds = value) } }
    Switch(stringResource(Res.string.lc3_settings_preflight), stringResource(Res.string.lc3_settings_preflight_detail), s.preflight) { on -> set { it.copy(preflight = on) } }
    Switch(stringResource(Res.string.lc3_settings_visuals), stringResource(Res.string.lc3_settings_visuals_detail), s.showVisuals) { on -> set { it.copy(showVisuals = on) } }
    Switch(stringResource(Res.string.lc3_settings_keep_in_chat), stringResource(Res.string.lc3_settings_keep_in_chat_detail), s.keepInChat) { on -> set { it.copy(keepInChat = on) } }
    Switch(stringResource(Res.string.lc3_settings_markers), stringResource(Res.string.lc3_settings_markers_detail), s.callMarkers) { on -> set { it.copy(callMarkers = on) } }
    Switch(stringResource(Res.string.lc3_settings_link_sounds), stringResource(Res.string.lc3_settings_link_sounds_detail), s.linkSounds) { on -> set { it.copy(linkSounds = on) } }
    if (!isDesktop) {
        Switch(stringResource(Res.string.lc3_settings_captions_notification), stringResource(Res.string.lc3_settings_captions_notification_detail), s.captionsInNotification) { on -> set { it.copy(captionsInNotification = on) } }
        Switch(stringResource(Res.string.lc3_settings_gap_music), stringResource(Res.string.lc3_settings_gap_music_detail), s.gapMusic) { on -> set { it.copy(gapMusic = on) } }
        Switch(stringResource(Res.string.lc3_settings_phone_calls), stringResource(Res.string.lc3_settings_phone_calls_detail), s.pauseForPhoneCalls) { on -> set { it.copy(pauseForPhoneCalls = on) } }
        Switch(stringResource(Res.string.lc3_settings_proximity), stringResource(Res.string.lc3_settings_proximity_detail), s.proximity) { on -> set { it.copy(proximity = on) } }
    }
}

@Composable
private fun Switch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    if (!settingShown(title, detail)) return
    SwitchRow(title = title, detail = detail, checked = checked, onCheckedChange = onChange)
    Divider()
}

@Composable
private fun <T> Choices(title: String, detail: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    if (!settingShown(title, detail)) return
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][textColor])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        SegmentedControl(options = options, selected = selected, onSelect = onSelect, optionLabel = label)
    }
    Divider()
}
