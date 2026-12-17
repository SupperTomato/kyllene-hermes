package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.HandsFreeEndOfSpeech
import dev.hermeskotlin.core.settings.WakeListening3Settings
import dev.hermeskotlin.core.voice.engines.*
import dev.hermeskotlin.core.voice.handsfree.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The hands-free model packs, when this build has them; null in a screenshot test, on the desktop, or in `foss`. */
@Composable
internal fun rememberWakeListening3Models(): HandsFreeModels? = remember {
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<HandsFreeModels>() }.getOrNull()
}

/** Changes the hands-free listening part of the settings. */
internal fun wakeListening3Update(
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    change: (WakeListening3Settings) -> WakeListening3Settings,
) = onUpdate { it.copy(wakeListening3 = change(it.wakeListening3)) }

/**
 * Settings › Voice rows for hands-free listening (phone only): what ends a hands-free turn and its models. Each row
 * starts with its own divider, after the rows above it.
 */
@Composable
internal fun WakeListening3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    val models = rememberWakeListening3Models()
    WakeListening3EndOfSpeechRows(settings, onUpdate, models?.endOfSpeech)
    // Android 13+: the microphone opens before the phone's recognizer is ready (PreBufferedMic).
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wl3_prebuffer),
        detail = stringResource(Res.string.wl3_prebuffer_detail),
        checked = settings.wakeListening3.preBufferMic,
        onCheckedChange = { on -> wakeListening3Update(onUpdate) { it.copy(preBufferMic = on) } },
    )
    // Only your voice wakes it or cuts in (WakeListening3VoiceMatch.kt).
    WakeListening3VoiceMatchRows(settings, onUpdate, models?.speaker)
    WakeListening3LookRow(settings, onUpdate)
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wl3_shake_title),
        detail = stringResource(Res.string.wl3_shake_detail),
        checked = settings.wakeListening3.shakeToTalk,
        onCheckedChange = { on -> wakeListening3Update(onUpdate) { it.copy(shakeToTalk = on) } },
    )
}

/** Look to talk: on or off (off by default); turning it on asks for the camera. */
@Composable
private fun WakeListening3LookRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val camera = dev.hermeskotlin.ui.voice.rememberWakeListening3CameraPermission()
    var refused by remember { mutableStateOf(false) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wl3_look_title),
        detail = stringResource(Res.string.wl3_look_detail),
        checked = settings.wakeListening3.lookToTalk,
        onCheckedChange = { on ->
            if (!on) wakeListening3Update(onUpdate) { it.copy(lookToTalk = false) }
            else camera.withMicrophone(onDenied = { refused = true }) {
                refused = false
                wakeListening3Update(onUpdate) { it.copy(lookToTalk = true) }
            }
        },
    )
    if (refused) Text(
        stringResource(Res.string.wl3_look_camera_needed),
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        style = Theme[typography][bodySmall],
        color = Theme[colors][warning],
    )
}

@Composable
private fun WakeListening3EndOfSpeechRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, pack: HandsFreeModelPack?) {
    val prefs = settings.wakeListening3
    Divider()
    if (pack == null) {
        // The `foss` build: no native runtime, so no models; it listens by loudness as always.
        InfoRow(stringResource(Res.string.wl3_end_title), stringResource(Res.string.wl3_end_loudness_detail), alert = stringResource(Res.string.wl3_models_not_in_build))
        return
    }
    val labels = HandsFreeEndOfSpeech.entries.associateWith { stringResource(wakeListening3EndLabel(it)) }
    var asked by remember { mutableStateOf<HandsFreeEndOfSpeech?>(null) }
    val state by pack.state.collectAsState()
    Field(
        stringResource(Res.string.wl3_end_title),
        detail = stringResource(
            when (prefs.endOfSpeech) {
                HandsFreeEndOfSpeech.Loudness -> Res.string.wl3_end_loudness_detail
                HandsFreeEndOfSpeech.Silero -> Res.string.wl3_end_silero_detail
                HandsFreeEndOfSpeech.SmartTurn -> Res.string.wl3_end_smart_detail
            },
        ),
    ) {
        SegmentedControl(
            options = HandsFreeEndOfSpeech.entries,
            selected = prefs.endOfSpeech,
            onSelect = { picked ->
                // The models come down only once the download is agreed to, with its size shown.
                if (picked != HandsFreeEndOfSpeech.Loudness && state != HandsFreePackState.Installed) asked = picked
                else wakeListening3Update(onUpdate) { it.copy(endOfSpeech = picked) }
            },
            optionLabel = { labels.getValue(it) },
        )
    }
    if (prefs.endOfSpeech != HandsFreeEndOfSpeech.Loudness || state != HandsFreePackState.NotInstalled) {
        Divider()
        WakeListening3PackRow(
            pack = pack,
            title = stringResource(Res.string.wl3_end_models),
            about = stringResource(Res.string.wl3_end_models_detail, formatBytes(pack.spec.totalBytes)),
            onDeleted = { wakeListening3Update(onUpdate) { it.copy(endOfSpeech = HandsFreeEndOfSpeech.Loudness) } },
        )
    }
    WakeListening3DownloadDialog(pack, asked?.let { labels.getValue(it) }, onDismiss = { asked = null }) {
        val picked = asked ?: return@WakeListening3DownloadDialog
        pack.download()
        wakeListening3Update(onUpdate) { it.copy(endOfSpeech = picked) }
        asked = null
    }
}

private fun wakeListening3EndLabel(engine: HandsFreeEndOfSpeech): StringResource = when (engine) {
    HandsFreeEndOfSpeech.Loudness -> Res.string.wl3_end_loudness
    HandsFreeEndOfSpeech.Silero -> Res.string.wl3_end_silero
    HandsFreeEndOfSpeech.SmartTurn -> Res.string.wl3_end_smart
}

/** Asks before [pack] downloads, with its size, the free space, and whether the network is metered. */
@Composable
internal fun WakeListening3DownloadDialog(pack: HandsFreeModelPack, what: String?, onDismiss: () -> Unit, onDownload: () -> Unit) {
    Dialog(
        visible = what != null,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.speng_download_title, what.orEmpty()),
        message = what?.let {
            stringResource(Res.string.speng_download_message, formatBytes(pack.spec.totalBytes), formatBytes(pack.freeBytes())) +
                if (pack.metered()) " " + stringResource(Res.string.speng_download_metered) else ""
        },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.speng_model_download), onClick = onDownload)
        },
    )
}

/** A model pack: what it is, where its download stands, and Download, Stop or Delete. */
@Composable
internal fun WakeListening3PackRow(pack: HandsFreeModelPack, title: String, about: String, onDeleted: () -> Unit = {}) {
    val state by pack.state.collectAsState()
    val scope = rememberCoroutineScope()
    val size = formatBytes(pack.spec.totalBytes)
    val status = when (val now = state) {
        HandsFreePackState.NotInstalled -> null
        HandsFreePackState.Installed -> stringResource(Res.string.speng_model_installed, size)
        is HandsFreePackState.Downloading -> stringResource(Res.string.speng_model_downloading, formatBytes(now.done), formatBytes(now.total))
        is HandsFreePackState.Failed -> stringResource(
            when (now.problem) {
                SpeechModelProblem.NoSpace -> Res.string.speng_model_failed_space
                SpeechModelProblem.Network -> Res.string.speng_model_failed_network
                SpeechModelProblem.Checksum -> Res.string.speng_model_failed_checksum
                SpeechModelProblem.Unsupported, SpeechModelProblem.Other -> Res.string.speng_model_failed_other
            },
        )
    }
    if (!settingShown(title, about)) return
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][text])
            Text(about, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            if (status != null) {
                Text(status, style = Theme[typography][bodySmall], color = if (state is HandsFreePackState.Failed) Theme[colors][warning] else Theme[colors][textSecondary])
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (state) {
                HandsFreePackState.Installed -> Button(stringResource(Res.string.speng_model_delete), onClick = {
                    scope.launch { pack.delete() }
                    onDeleted()
                }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                is HandsFreePackState.Downloading -> {
                    Spinner(Modifier.size(18.dp))
                    Button(stringResource(Res.string.speng_model_stop), onClick = pack::cancel, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                }
                HandsFreePackState.NotInstalled, is HandsFreePackState.Failed -> {
                    Button(stringResource(Res.string.speng_model_download), onClick = pack::download, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                    if (state is HandsFreePackState.Failed) {
                        Button(stringResource(Res.string.speng_model_delete), onClick = {
                            scope.launch { pack.delete() }
                            onDeleted()
                        }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                    }
                }
            }
        }
    }
}
