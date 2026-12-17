package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.CallTiming
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.live_calls_settings_controls
import dev.hermeskotlin.ui.resources.live_calls_settings_controls_detail
import dev.hermeskotlin.ui.resources.live_calls_settings_last_call
import dev.hermeskotlin.ui.resources.live_calls_settings_memory
import dev.hermeskotlin.ui.resources.live_calls_settings_memory_detail
import dev.hermeskotlin.ui.resources.live_calls_settings_silence
import dev.hermeskotlin.ui.resources.live_calls_settings_silence_detail
import dev.hermeskotlin.ui.resources.live_calls_settings_silence_off
import dev.hermeskotlin.ui.resources.live_calls_settings_silence_seconds
import dev.hermeskotlin.ui.resources.live_calls_settings_watch_silence
import dev.hermeskotlin.ui.resources.live_calls_settings_watch_silence_detail
import org.jetbrains.compose.resources.stringResource

/** Whether this device can register live calls with Android's call controls (Telecom). */
internal expect fun liveCallControlsAvailable(): Boolean

/** What Live call silence offers: off, or a few whole seconds (the setting takes 1–60). */
internal val LIVE_CALLS_SILENCE_CHOICES = listOf(0, 5, 10, 20, 30, 60)

/** A stored silence as one of [LIVE_CALLS_SILENCE_CHOICES]: the nearest at or above it, so a value set elsewhere shows. */
internal fun liveCallsSilenceChoice(seconds: Int): Int =
    if (seconds <= 0) 0 else LIVE_CALLS_SILENCE_CHOICES.firstOrNull { it >= seconds } ?: LIVE_CALLS_SILENCE_CHOICES.last()

/**
 * Settings › Voice, for live calls: hang up after silence (this device's calls, and the watch's), keep and reuse their
 * transcripts, and Android's call controls. [callControls]: the device can register calls with Android Telecom.
 * [watch]: a phone, which holds the watch's calls.
 */
@Composable
internal fun LiveCallSettings(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    callControls: Boolean,
    watch: Boolean,
) {
    SilenceField(
        stringResource(Res.string.live_calls_settings_silence),
        stringResource(Res.string.live_calls_settings_silence_detail),
        settings.liveCallSilenceSeconds,
    ) { seconds -> onUpdate { it.copy(liveCallSilenceSeconds = seconds) } }
    Divider()
    if (watch) {
        SilenceField(
            stringResource(Res.string.live_calls_settings_watch_silence),
            stringResource(Res.string.live_calls_settings_watch_silence_detail),
            settings.watchLiveSilenceSeconds,
        ) { seconds -> onUpdate { it.copy(watchLiveSilenceSeconds = seconds) } }
        Divider()
    }
    SwitchRow(
        title = stringResource(Res.string.live_calls_settings_memory),
        detail = stringResource(Res.string.live_calls_settings_memory_detail),
        checked = settings.liveCallMemory,
        onCheckedChange = { on -> onUpdate { it.copy(liveCallMemory = on) } },
    )
    Divider()
    if (callControls) {
        SwitchRow(
            title = stringResource(Res.string.live_calls_settings_controls),
            detail = stringResource(Res.string.live_calls_settings_controls_detail),
            checked = settings.liveCallControls,
            onCheckedChange = { on -> onUpdate { it.copy(liveCallControls = on) } },
        )
        Divider()
    }
    // The last call the agent placed: how long from the answer to its first words (stage names and milliseconds).
    val lastCall by CallTiming.last.collectAsState()
    lastCall?.let { timing ->
        val title = stringResource(Res.string.live_calls_settings_last_call)
        if (settingShown(title, timing)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(timing, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            Divider()
        }
    }
}

@Composable
private fun SilenceField(title: String, detail: String, seconds: Int, onSelect: (Int) -> Unit) {
    if (!settingShown(title, detail)) return
    val off = stringResource(Res.string.live_calls_settings_silence_off)
    // The control takes its labels as a plain lambda, so the words are resolved first.
    val labels = LIVE_CALLS_SILENCE_CHOICES.associateWith { if (it == 0) off else null }
    val unit = stringResource(Res.string.live_calls_settings_silence_seconds, "%1\$d")
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        SegmentedControl(
            options = LIVE_CALLS_SILENCE_CHOICES,
            selected = liveCallsSilenceChoice(seconds),
            onSelect = onSelect,
            optionLabel = { labels[it] ?: unit.replace("%1\$d", it.toString()) },
        )
    }
}
