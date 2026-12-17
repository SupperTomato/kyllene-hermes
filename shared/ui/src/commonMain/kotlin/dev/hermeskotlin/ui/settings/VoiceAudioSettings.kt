package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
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
    SwitchRow(
        title = stringResource(Res.string.port_voice_sounds),
        detail = stringResource(Res.string.port_voice_sounds_detail),
        checked = settings.voiceCues,
        onCheckedChange = { on -> onUpdate { it.copy(voiceCues = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_voice_short_replies),
        detail = stringResource(Res.string.port_voice_short_replies_detail),
        checked = settings.voiceShortReplies,
        onCheckedChange = { on -> onUpdate { it.copy(voiceShortReplies = on) } },
    )
    if (!isDesktop) {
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
