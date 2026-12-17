package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.*
import androidx.compose.runtime.Composable
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice: the voice's controls and output (how a voice chat listens, the buttons that drive it, where its
 * audio goes, its sounds and spoken lines, the screen). Called from the Voice section with one line.
 */
@Composable
internal fun ColumnScope.VoiceAudioSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    VoiceField(
        stringResource(Res.string.port_voice_input),
        when (settings.voiceInputMode) {
            VoiceInputMode.Automatic -> stringResource(Res.string.port_voice_input_automatic_detail)
            VoiceInputMode.PushToTalk -> stringResource(Res.string.port_voice_input_push_to_talk_detail)
            VoiceInputMode.Talk -> stringResource(Res.string.port_voice_input_talk_detail)
        },
    ) {
        // The control takes its labels as a plain lambda, so the words are resolved first.
        val labels = mapOf(
            VoiceInputMode.Automatic to stringResource(Res.string.port_voice_input_automatic),
            VoiceInputMode.PushToTalk to stringResource(Res.string.port_voice_input_push_to_talk),
            VoiceInputMode.Talk to stringResource(Res.string.port_voice_input_talk),
        )
        SegmentedControl(
            options = VoiceInputMode.entries,
            selected = settings.voiceInputMode,
            onSelect = { mode -> onUpdate { it.copy(voiceInputMode = mode) } },
            optionLabel = { labels.getValue(it) },
        )
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_voice_live_calls),
        detail = stringResource(Res.string.port_voice_live_calls_detail),
        checked = settings.voiceLiveCalls,
        onCheckedChange = { on -> onUpdate { it.copy(voiceLiveCalls = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_voice_sounds),
        detail = stringResource(Res.string.port_voice_sounds_detail),
        checked = settings.voiceCues,
        onCheckedChange = { on -> onUpdate { it.copy(voiceCues = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_voice_narration),
        detail = stringResource(Res.string.port_voice_narration_detail),
        checked = settings.voiceNarration,
        onCheckedChange = { on -> onUpdate { it.copy(voiceNarration = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_voice_short_replies),
        detail = stringResource(Res.string.port_voice_short_replies_detail),
        checked = settings.voiceShortReplies,
        onCheckedChange = { on -> onUpdate { it.copy(voiceShortReplies = on) } },
    )
    if (!isDesktop) {
        if (settings.voiceInputMode != VoiceInputMode.Automatic) {
            Divider()
            SwitchRow(
                title = stringResource(Res.string.port_voice_background_button),
                detail = stringResource(Res.string.port_voice_background_button_detail),
                checked = settings.voiceBackgroundButton,
                onCheckedChange = { on -> onUpdate { it.copy(voiceBackgroundButton = on) } },
            )
        }
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port_voice_headset_call_audio),
            detail = stringResource(Res.string.port_voice_headset_call_audio_detail),
            checked = settings.voiceHeadsetCallAudio,
            onCheckedChange = { on -> onUpdate { it.copy(voiceHeadsetCallAudio = on) } },
        )
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port_voice_device_speech),
            detail = stringResource(Res.string.port_voice_device_speech_detail),
            checked = settings.voiceDeviceSpeech,
            onCheckedChange = { on -> onUpdate { it.copy(voiceDeviceSpeech = on) } },
        )
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port_voice_keep_screen_on),
            detail = stringResource(Res.string.port_voice_keep_screen_on_detail),
            checked = settings.voiceKeepScreenOn,
            onCheckedChange = { on -> onUpdate { it.copy(voiceKeepScreenOn = on) } },
        )
    }
}

/** A label with its control underneath, as the Voice section's other wide controls have. */
@Composable
private fun VoiceField(title: String, detail: String, control: @Composable () -> Unit) {
    if (!settingShown(title, detail)) return
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        control()
    }
}
