package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.LiveCallEngine
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.qwen.QwenLivePlatform
import dev.hermeskotlin.core.voice.qwen.QwenLiveServer
import dev.hermeskotlin.core.voice.qwen.QwenLiveServers
import dev.hermeskotlin.core.voice.qwen.qwenLivePlatform
import dev.hermeskotlin.core.voice.qwen.qwenLiveWebSocketUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Voice › Voice chat › Live calls (round 4, engines4): which voice model a live call talks through, and the
 * Qwen-Audio server's address, key and voice, kept in the device's encrypted store (never in settings, which sync and
 * back up). Starts with a divider, after the rows above it.
 */
@Composable
internal fun Engines4LiveEngineRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val engine = settings.engines4.liveEngine
    val gptLive = stringResource(Res.string.engines4_engine_gpt_live)
    val qwen = stringResource(Res.string.engines4_engine_qwen)
    Divider()
    Field(
        stringResource(Res.string.engines4_engine_title),
        detail = stringResource(
            when (engine) {
                LiveCallEngine.GptLive -> Res.string.engines4_engine_gpt_live_detail
                LiveCallEngine.Qwen -> Res.string.engines4_engine_qwen_detail
            },
        ),
    ) {
        SegmentedControl(
            options = LiveCallEngine.entries,
            selected = engine,
            onSelect = { picked -> onUpdate { it.copy(engines4 = it.engines4.copy(liveEngine = picked)) } },
            optionLabel = { if (it == LiveCallEngine.Qwen) qwen else gptLive },
        )
    }
    if (engine == LiveCallEngine.Qwen) Engines4QwenServerRows()
}

/** The Qwen server rows, with the app's store and the device's Qwen calls; nothing where there are none (tests). */
@Composable
private fun Engines4QwenServerRows() {
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<KeyValueStore>() }.getOrNull() } ?: return
    val platform = remember { runCatching { qwenLivePlatform() }.getOrNull() }
    val servers = remember(store) { QwenLiveServers(store) }
    var loaded by remember { mutableStateOf<QwenLiveServer?>(null) }
    LaunchedEffect(servers) { loaded = runCatching { servers.load() }.getOrNull() ?: QwenLiveServer() }
    val saved = loaded ?: return
    Engines4QwenServerEditor(saved, platform) { server -> servers.save(server) }
}

/** Typed values saved once typing rests; [check] asks the server for a session. */
@OptIn(FlowPreview::class)
@Composable
private fun Engines4QwenServerEditor(saved: QwenLiveServer, platform: QwenLivePlatform?, save: suspend (QwenLiveServer) -> Unit) {
    val address = rememberTextFieldState(saved.address)
    val key = rememberTextFieldState(saved.key)
    val voice = rememberTextFieldState(saved.voice)
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<Engines4CheckResult?>(null) }
    LaunchedEffect(address, key, voice) {
        snapshotFlow { QwenLiveServer(address.text.toString(), key.text.toString(), voice.text.toString()) }
            .distinctUntilChanged()
            .debounce(ENGINES4_SETTLE_MS)
            .collect { typed ->
                runCatching { save(typed) }
                result = null
            }
    }
    Engines4QwenServerView(
        address = address,
        key = key,
        voice = voice,
        result = result,
        canCheck = platform != null,
        onCheck = {
            val url = qwenLiveWebSocketUrl(address.text.toString()) ?: return@Engines4QwenServerView
            val made = platform ?: return@Engines4QwenServerView
            result = Engines4CheckResult.Checking
            scope.launch {
                val keyText = key.text.toString().trim().ifEmpty { null }
                val failure = runCatching { made.check(url, keyText) }.getOrElse { it.message ?: "" }
                result = if (failure == null) Engines4CheckResult.Ok else Engines4CheckResult.Failed(failure)
            }
        },
    )
}

/** Where a check of the Qwen server stands. */
internal sealed interface Engines4CheckResult {
    data object Checking : Engines4CheckResult
    data object Ok : Engines4CheckResult
    data class Failed(val why: String) : Engines4CheckResult
}

/** The Qwen server's rows as drawn, from their fields and the last check: no app objects, for snapshots. */
@Composable
internal fun Engines4QwenServerView(
    address: TextFieldState,
    key: TextFieldState,
    voice: TextFieldState,
    result: Engines4CheckResult?,
    canCheck: Boolean,
    onCheck: () -> Unit,
) {
    val typed = address.text.toString()
    val valid = qwenLiveWebSocketUrl(typed) != null
    Divider()
    Field(stringResource(Res.string.engines4_qwen_address), detail = stringResource(Res.string.engines4_qwen_address_detail)) {
        TextField(
            address,
            Modifier.fillMaxWidth(),
            placeholder = "192.168.1.20:8787",
            error = if (typed.isNotBlank() && !valid) stringResource(Res.string.engines4_qwen_address_invalid) else null,
        )
    }
    Divider()
    Field(stringResource(Res.string.engines4_qwen_key), detail = stringResource(Res.string.engines4_qwen_key_detail)) {
        TextField(key, Modifier.fillMaxWidth(), password = true)
    }
    Divider()
    Field(stringResource(Res.string.engines4_qwen_voice), detail = stringResource(Res.string.engines4_qwen_voice_detail)) {
        TextField(voice, Modifier.fillMaxWidth(), placeholder = "longanqian_v3.1")
    }
    Divider()
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val status = when {
            !canCheck -> stringResource(Res.string.engines4_qwen_unavailable)
            !valid -> stringResource(Res.string.engines4_qwen_not_set_up)
            result == Engines4CheckResult.Checking -> stringResource(Res.string.engines4_qwen_checking)
            result == Engines4CheckResult.Ok -> stringResource(Res.string.engines4_qwen_check_ok)
            result is Engines4CheckResult.Failed -> result.why.ifBlank { stringResource(Res.string.engines4_qwen_check_failed) }
            else -> null
        }
        val tone = when (result) {
            is Engines4CheckResult.Failed -> Theme[colors][warning]
            Engines4CheckResult.Ok -> Theme[colors][success]
            else -> Theme[colors][textSecondary]
        }
        if (status != null) Text(status, style = Theme[typography][bodySmall], color = if (!canCheck || !valid) Theme[colors][textSecondary] else tone)
        Button(
            stringResource(Res.string.engines4_qwen_check),
            onClick = onCheck,
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            enabled = canCheck && valid && result != Engines4CheckResult.Checking,
            loading = result == Engines4CheckResult.Checking,
        )
    }
    Divider()
    // What a call shares, in full: InfoRow would cut it at two lines.
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(Res.string.engines4_qwen_privacy_title), style = Theme[typography][body], color = Theme[colors][text])
        Text(stringResource(Res.string.engines4_qwen_privacy), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
    }
}

private const val ENGINES4_SETTLE_MS = 600L

/** Kokoro can be had on this device (Android's `full` flavour): Settings offers This phone as the voice of replies. */
internal fun engines4PhoneVoiceOffered(): Boolean = !isDesktop && runCatching { VoiceOutput3Services.kokoro() }.getOrNull() != null

/** Whether Kokoro is here to read replies, under Who voices replies › This phone. */
@Composable
internal fun Engines4PhoneVoiceRow() {
    val kokoro = remember { runCatching { VoiceOutput3Services.kokoro() }.getOrNull() } ?: return
    val state by kokoro.state.collectAsState()
    Engines4PhoneVoiceView(ready = state == KokoroState.Installed && kokoro.unsupported() == null)
}

/** The row as drawn: Kokoro ready, or where to get it. */
@Composable
internal fun Engines4PhoneVoiceView(ready: Boolean) {
    Divider()
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Text(
            stringResource(if (ready) Res.string.engines4_phone_ready else Res.string.engines4_phone_missing),
            style = Theme[typography][bodySmall],
            color = if (ready) Theme[colors][success] else Theme[colors][warning],
        )
    }
}
