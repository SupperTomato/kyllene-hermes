package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechInputSource
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.settings.WYOMING_STT_PORT
import dev.hermeskotlin.core.settings.WYOMING_TTS_PORT
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeech
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeechUnsupported
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import dev.hermeskotlin.core.voice.engines.SpeechModelCatalogue
import dev.hermeskotlin.core.voice.engines.SpeechModelProblem
import dev.hermeskotlin.core.voice.engines.SpeechModelSpec
import dev.hermeskotlin.core.voice.engines.SpeechModelState
import dev.hermeskotlin.core.voice.engines.SpeechRecognizerServices
import dev.hermeskotlin.core.voice.engines.WyomingAddress
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The app objects the speech engine rows work with; any may be missing (no Koin in a screenshot test, the desktop). */
private class SpeechEngineObjects(
    val engines: SpeechEngines?,
    val recognizers: SpeechRecognizerServices?,
    val audio: AudioApi?,
    val recorder: VoiceRecorder?,
    val player: SpeechPlayer?,
)

@Composable
private fun rememberSpeechEngineObjects(): SpeechEngineObjects = remember {
    val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull()
    fun <T> safe(get: () -> T?): T? = runCatching(get).getOrNull()
    SpeechEngineObjects(
        engines = safe { koin?.getOrNull<SpeechEngines>() },
        recognizers = safe { koin?.getOrNull<SpeechRecognizerServices>() },
        audio = safe { koin?.getOrNull<AudioApi>() },
        recorder = safe { koin?.getOrNull<VoiceRecorder>() },
        player = safe { koin?.getOrNull<SpeechPlayer>() },
    )
}

/**
 * Settings › Voice: which engines write recordings down and voice replies (the gateway's, self-hosted Wyoming
 * servers, a speech model on the phone), which of the phone's recognizers dictation uses, and a test of each way.
 * Starts with a divider, after the rows above it.
 */
@Composable
internal fun SpeechEnginesSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gatewayUrl: String, profile: String? = null) {
    val objects = rememberSpeechEngineObjects()
    val gateway = remember(gatewayUrl) { GatewayUrl.parseOrNull(gatewayUrl) }
    val onDevice = objects.engines?.onDeviceSpeech()?.takeIf { !isDesktop }

    Divider()
    SpeechInputRows(settings, onUpdate, gateway, onDevice)
    Divider()
    SpeechOutputRows(settings, onUpdate, gateway)
    val recognizers = objects.recognizers
    if (recognizers != null && !isDesktop) {
        Divider()
        SpeechRecognizerRows(settings, onUpdate, recognizers)
    }
    val audio = objects.audio
    if (audio != null && gateway != null) {
        val scope = rememberCoroutineScope()
        val tester = remember(audio) { SpeechEngineTester(audio, objects.recorder, objects.player, objects.engines, scope) }
        DisposableEffect(tester) { onDispose { tester.stop() } }
        Divider()
        SpeechTestRows(tester, gateway, profile)
    }
}

@Composable
private fun SpeechInputRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gateway: GatewayUrl?, onDevice: OnDeviceSpeech?) {
    val sources = SpeechInputSource.entries.filter { it != SpeechInputSource.OnDevice || onDevice != null }
    val labels = sources.associateWith { stringResource(sourceLabel(it.name)) }
    val source = settings.speechInputSource.takeIf { it in sources } ?: SpeechInputSource.Hermes
    Field(
        stringResource(Res.string.speng_input_title),
        detail = stringResource(
            when (source) {
                SpeechInputSource.Hermes -> Res.string.speng_input_hermes_detail
                SpeechInputSource.Wyoming -> Res.string.speng_input_wyoming_detail
                SpeechInputSource.OnDevice -> Res.string.speng_input_device_detail
            },
        ),
    ) {
        SegmentedControl(
            options = sources,
            selected = source,
            onSelect = { picked -> onUpdate { it.copy(speechInputSource = picked) } },
            optionLabel = { labels.getValue(it) },
        )
    }
    when (source) {
        SpeechInputSource.Wyoming -> {
            Divider()
            SpeechTextField(
                title = stringResource(Res.string.speng_stt_address),
                detail = stringResource(Res.string.speng_address_detail, defaultAddress(gateway, WYOMING_STT_PORT)),
                saved = settings.wyomingSttAddress,
                placeholder = defaultAddress(gateway, WYOMING_STT_PORT),
            ) { typed -> onUpdate { it.copy(wyomingSttAddress = typed.trim()) } }
        }
        SpeechInputSource.OnDevice -> if (onDevice != null) {
            Divider()
            SpeechModelRows(settings, onUpdate, onDevice)
        }
        SpeechInputSource.Hermes -> Unit
    }
}

@Composable
private fun SpeechOutputRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gateway: GatewayUrl?) {
    // This phone (Kokoro) only where Kokoro can be had (Engines4SettingsRows.kt).
    val outputs = SpeechOutputSource.entries.filter { it != SpeechOutputSource.OnPhone || engines4PhoneVoiceOffered() }
    val labels = outputs.associateWith { stringResource(sourceLabel(it.name)) }
    Field(
        stringResource(Res.string.speng_output_title),
        detail = stringResource(
            when (settings.speechOutputSource) {
                SpeechOutputSource.Hermes -> Res.string.speng_output_hermes_detail
                SpeechOutputSource.Wyoming -> Res.string.speng_output_wyoming_detail
                SpeechOutputSource.SpeechServer -> Res.string.port4_voice4_output_server_detail
                SpeechOutputSource.OnPhone -> Res.string.engines4_phone_detail
            },
        ),
    ) {
        SegmentedControl(
            options = outputs,
            selected = settings.speechOutputSource.takeIf { it in outputs } ?: SpeechOutputSource.Hermes,
            onSelect = { picked -> onUpdate { it.copy(speechOutputSource = picked) } },
            optionLabel = { labels.getValue(it) },
        )
    }
    if (settings.speechOutputSource == SpeechOutputSource.OnPhone && SpeechOutputSource.OnPhone in outputs) Engines4PhoneVoiceRow()
    if (settings.speechOutputSource == SpeechOutputSource.Wyoming) {
        Divider()
        SpeechTextField(
            title = stringResource(Res.string.speng_tts_address),
            detail = stringResource(Res.string.speng_address_detail, defaultAddress(gateway, WYOMING_TTS_PORT)),
            saved = settings.wyomingTtsAddress,
            placeholder = defaultAddress(gateway, WYOMING_TTS_PORT),
        ) { typed -> onUpdate { it.copy(wyomingTtsAddress = typed.trim()) } }
        Divider()
        SpeechTextField(
            title = stringResource(Res.string.speng_tts_voice),
            detail = stringResource(Res.string.speng_tts_voice_detail),
            saved = settings.wyomingTtsVoice,
            placeholder = "en_US-lessac-medium",
        ) { typed -> onUpdate { it.copy(wyomingTtsVoice = typed.trim()) } }
    }
    // An OpenAI-compatible speech server (voice4): its address, key, model and voice (Voice4SettingsRows.kt).
    if (settings.speechOutputSource == SpeechOutputSource.SpeechServer) SpeechServerRows(settings, onUpdate)
}

private fun sourceLabel(name: String): StringResource = when (name) {
    "Wyoming" -> Res.string.speng_source_wyoming
    "OnDevice" -> Res.string.speng_source_device
    "SpeechServer" -> Res.string.port4_voice4_source_server
    "OnPhone" -> Res.string.engines4_phone_source
    else -> Res.string.speng_source_hermes
}

private fun defaultAddress(gateway: GatewayUrl?, port: Int): String =
    WyomingAddress.resolve("", gateway, port)?.toString() ?: "host:$port"

/** A text setting saved as typed, once typing rests. */
@OptIn(FlowPreview::class)
@Composable
private fun SpeechTextField(title: String, detail: String, saved: String, placeholder: String, onSave: (String) -> Unit) {
    val state = rememberTextFieldState(saved)
    val current by rememberUpdatedState(saved)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.distinctUntilChanged().debounce(SPEECH_SETTLE_MS).collect { typed ->
            if (typed.trim() != current) save(typed)
        }
    }
    Field(title, detail = detail) {
        TextField(state, Modifier.fillMaxWidth(), placeholder = placeholder)
    }
}

@Composable
private fun SpeechModelRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onDevice: OnDeviceSpeech) {
    val states by onDevice.states.collectAsState()
    val scope = rememberCoroutineScope()
    val unsupported = remember(onDevice) { onDevice.unsupported() }
    InfoRow(
        stringResource(Res.string.speng_models_title),
        stringResource(Res.string.speng_models_detail),
        alert = when (unsupported) {
            OnDeviceSpeechUnsupported.NotArm64 -> stringResource(Res.string.speng_model_unsupported_arm)
            OnDeviceSpeechUnsupported.EngineMissing -> stringResource(Res.string.speng_model_unsupported_engine)
            null -> null
        },
    )
    if (unsupported != null) return
    var asked by remember { mutableStateOf<SpeechModelSpec?>(null) }
    var deleting by remember { mutableStateOf<SpeechModelSpec?>(null) }
    for (model in onDevice.models) {
        Divider()
        val state = states[model.id] ?: SpeechModelState.NotInstalled
        SpeechModelRow(
            model = model,
            state = state,
            inUse = settings.onDeviceSpeechModel == model.id,
            onUse = { onUpdate { it.copy(onDeviceSpeechModel = model.id) } },
            onDownload = { asked = model },
            onStop = { onDevice.cancel(model.id) },
            onDelete = { deleting = model },
        )
    }
    val toDownload = asked
    Dialog(
        visible = toDownload != null,
        onDismissRequest = { asked = null },
        title = stringResource(Res.string.speng_download_title, toDownload?.label.orEmpty()),
        message = toDownload?.let { model ->
            stringResource(Res.string.speng_download_message, formatBytes(model.totalBytes), formatBytes(onDevice.freeBytes())) +
                if (onDevice.metered()) " " + stringResource(Res.string.speng_download_metered) else ""
        },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { asked = null }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.speng_model_download), onClick = {
                toDownload?.let { model ->
                    onDevice.download(model.id)
                    onUpdate { it.copy(onDeviceSpeechModel = model.id) }
                }
                asked = null
            })
        },
    )
    val toDelete = deleting
    Dialog(
        visible = toDelete != null,
        onDismissRequest = { deleting = null },
        title = stringResource(Res.string.speng_delete_title, toDelete?.label.orEmpty()),
        message = toDelete?.let { stringResource(Res.string.speng_delete_message, formatBytes(it.totalBytes)) },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { deleting = null }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.speng_model_delete), variant = ButtonVariant.Danger, onClick = {
                toDelete?.let { model -> scope.launch { onDevice.delete(model.id) } }
                deleting = null
            })
        },
    )
}

@Composable
private fun SpeechModelRow(
    model: SpeechModelSpec,
    state: SpeechModelState,
    inUse: Boolean,
    onUse: () -> Unit,
    onDownload: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
) {
    val size = formatBytes(model.totalBytes)
    val about = stringResource(if (model == SpeechModelCatalogue.parakeet) Res.string.speng_model_parakeet_detail else Res.string.speng_model_whisper_detail, size)
    val status = when (state) {
        SpeechModelState.NotInstalled -> null
        SpeechModelState.Installed -> stringResource(Res.string.speng_model_installed, size)
        is SpeechModelState.Downloading -> stringResource(Res.string.speng_model_downloading, formatBytes(state.received), formatBytes(state.total))
        is SpeechModelState.Failed -> stringResource(
            when (state.problem) {
                SpeechModelProblem.NoSpace -> Res.string.speng_model_failed_space
                SpeechModelProblem.Network -> Res.string.speng_model_failed_network
                SpeechModelProblem.Checksum -> Res.string.speng_model_failed_checksum
                SpeechModelProblem.Unsupported, SpeechModelProblem.Other -> Res.string.speng_model_failed_other
            },
        )
    }
    if (!settingShown(model.label, about)) return
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(model.label, style = Theme[typography][body], color = Theme[colors][text])
            Text(about, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            if (status != null) {
                Text(status, style = Theme[typography][bodySmall], color = if (state is SpeechModelState.Failed) Theme[colors][warning] else Theme[colors][textSecondary])
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (state) {
                SpeechModelState.Installed -> {
                    Button(
                        stringResource(if (inUse) Res.string.speng_model_in_use else Res.string.speng_model_use),
                        onClick = onUse,
                        enabled = !inUse,
                        size = ButtonSize.Small,
                        variant = ButtonVariant.Secondary,
                    )
                    Button(stringResource(Res.string.speng_model_delete), onClick = onDelete, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                }
                is SpeechModelState.Downloading -> {
                    Spinner(Modifier.size(18.dp))
                    Button(stringResource(Res.string.speng_model_stop), onClick = onStop, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                }
                SpeechModelState.NotInstalled, is SpeechModelState.Failed -> {
                    Button(stringResource(Res.string.speng_model_download), onClick = onDownload, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                    // A part already downloaded can go too.
                    if (state is SpeechModelState.Failed) {
                        Button(stringResource(Res.string.speng_model_delete), onClick = onDelete, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                    }
                }
            }
        }
    }
}

private const val SPEECH_SETTLE_MS = 500L
