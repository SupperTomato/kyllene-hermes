package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice: how replies are spoken and played (levelling quiet lines, the still-working tone, telling the agent
 * what wasn't heard, mood tags), then what only a phone has ([VoiceOutputPlatformSettings]): the phone's own voice,
 * the floating bubble, notifications read aloud. Called from the Voice section with one line.
 */
@Composable
internal fun ColumnScope.VoiceOutputSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_level),
        detail = stringResource(Res.string.port2_vo_level_detail),
        checked = settings.voiceLevelQuiet,
        onCheckedChange = { on -> onUpdate { it.copy(voiceLevelQuiet = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_tone),
        detail = stringResource(Res.string.port2_vo_tone_detail),
        checked = settings.voiceWaitingTone,
        onCheckedChange = { on -> onUpdate { it.copy(voiceWaitingTone = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_feedback),
        detail = stringResource(Res.string.port2_vo_feedback_detail),
        checked = settings.voicePlaybackFeedback,
        onCheckedChange = { on -> onUpdate { it.copy(voicePlaybackFeedback = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_mood),
        detail = stringResource(Res.string.port2_vo_mood_detail),
        checked = settings.voiceMoodTags,
        onCheckedChange = { on -> onUpdate { it.copy(voiceMoodTags = on) } },
    )
    VoiceOutputPlatformSettings(settings, onUpdate)
}

/** The phone's own voice, the floating bubble and notifications read aloud, where the platform has them (Android). */
@Composable
internal expect fun ColumnScope.VoiceOutputPlatformSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit)

/** The quiet hours Settings offers for notifications read aloud, as (start, end) minutes of the day; equal is none. */
internal val NOTICE_QUIET_HOURS = listOf(0 to 0, 22 * 60 to 7 * 60, 23 * 60 to 7 * 60, 21 * 60 to 8 * 60)

/** "22:00–07:00". */
internal fun quietHoursLabel(start: Int, end: Int): String {
    fun at(m: Int) = "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
    return "${at(start)}–${at(end)}"
}

/** "1.25×". */
internal fun speechStepLabel(step: Float): String = (if (step % 1f == 0f) step.toInt().toString() else step.toString()) + "×"
