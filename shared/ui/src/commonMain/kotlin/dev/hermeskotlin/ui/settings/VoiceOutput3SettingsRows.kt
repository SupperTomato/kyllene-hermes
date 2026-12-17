package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoiceOutput3PhoneSettings
import dev.hermeskotlin.core.settings.VoiceOutput3Settings

/**
 * Settings › Voice, read aloud (round 3): the reply's language and the voice for each, then what only a phone has
 * ([VoiceOutput3PlatformRows]). Called from the Voice section with one line, after [VoiceOutputSettings].
 */
@Composable
internal fun ColumnScope.VoiceOutput3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gatewayUrl: String) {
    val gateway = remember(gatewayUrl) { GatewayUrl.parseOrNull(gatewayUrl) }
    VoiceOutput3PlatformRows(settings, onUpdate, gateway)
    Divider()
    SwitchRow(
        title = stringResource(Res.string.vo3_follow_title),
        detail = stringResource(Res.string.vo3_follow_detail),
        checked = settings.voiceOutput3.followAlong,
        onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3 { it.copy(followAlong = on) } } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.vo3_unplayed_title),
        detail = stringResource(Res.string.vo3_unplayed_detail),
        checked = settings.voiceOutput3.keepUnplayed,
        onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3 { it.copy(keepUnplayed = on) } } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.vo3_waves_title),
        detail = stringResource(Res.string.vo3_waves_detail),
        checked = settings.voiceOutput3.waveforms,
        onCheckedChange = { on -> onUpdate { s -> s.withVoiceOutput3 { it.copy(waveforms = on) } } },
    )
    // The voice Hermes speaks in, from a list with samples (VoicePickers.kt); each bot's is in its editor.
    if (settingShown(stringResource(Res.string.vo3_gw_voice))) dev.hermeskotlin.ui.voice.GatewayVoicePicker(profile = null, botName = null, divider = { Divider() })
}

/** The rows only a platform with a speech engine of its own has (Android): voices per language, and the rest. */
@Composable
internal expect fun ColumnScope.VoiceOutput3PlatformRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gateway: GatewayUrl?)

/** [AppSettings] with [VoiceOutput3Settings] changed by [change]. */
internal fun AppSettings.withVoiceOutput3(change: (VoiceOutput3Settings) -> VoiceOutput3Settings): AppSettings =
    copy(voiceOutput3 = change(voiceOutput3))

/** [AppSettings] with [VoiceOutput3PhoneSettings] changed by [change]. */
internal fun AppSettings.withVoiceOutput3Phone(change: (VoiceOutput3PhoneSettings) -> VoiceOutput3PhoneSettings): AppSettings =
    copy(voiceOutput3Phone = change(voiceOutput3Phone))
