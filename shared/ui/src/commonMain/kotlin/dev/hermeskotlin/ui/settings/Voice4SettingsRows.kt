package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.DEFAULT_SPEECH_SERVER_MODEL
import dev.hermeskotlin.core.settings.DEFAULT_SPEECH_SERVER_VOICE
import dev.hermeskotlin.core.settings.Voice4Settings
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import dev.hermeskotlin.core.voice.engines.SpeechServerAccess
import dev.hermeskotlin.core.voice.engines.SpeechServerCredentials
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_voice4_adaptive
import dev.hermeskotlin.ui.resources.port4_voice4_adaptive_detail
import dev.hermeskotlin.ui.resources.port4_voice4_digest
import dev.hermeskotlin.ui.resources.port4_voice4_digest_detail
import dev.hermeskotlin.ui.resources.port4_voice4_phantoms
import dev.hermeskotlin.ui.resources.port4_voice4_phantoms_detail
import dev.hermeskotlin.ui.resources.port4_voice4_prime
import dev.hermeskotlin.ui.resources.port4_voice4_prime_detail
import dev.hermeskotlin.ui.resources.port4_voice4_progress_model
import dev.hermeskotlin.ui.resources.port4_voice4_progress_model_detail
import dev.hermeskotlin.ui.resources.port4_voice4_server_address
import dev.hermeskotlin.ui.resources.port4_voice4_server_address_detail
import dev.hermeskotlin.ui.resources.port4_voice4_server_key
import dev.hermeskotlin.ui.resources.port4_voice4_server_key_detail
import dev.hermeskotlin.ui.resources.port4_voice4_server_key_saved
import dev.hermeskotlin.ui.resources.port4_voice4_server_model
import dev.hermeskotlin.ui.resources.port4_voice4_server_model_detail
import dev.hermeskotlin.ui.resources.port4_voice4_server_voice
import dev.hermeskotlin.ui.resources.port4_voice4_server_voice_detail
import dev.hermeskotlin.ui.resources.port4_voice4_silent_mic
import dev.hermeskotlin.ui.resources.port4_voice4_silent_mic_detail
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Settings rows for speech in and out, round 4 (voice4). Each set is called with one line from LunaSettingsPages.kt
 * (Voice chat, Speech engines) or SpeechEnginesSettings.kt (the speech server's rows).
 */

private fun AppSettings.withVoice4(change: Voice4Settings.() -> Voice4Settings): AppSettings = copy(voice4 = voice4.change())

/** Settings › Voice › Speech engines: Whisper's phantom phrases dropped. On by default. */
@Composable
internal fun Voice4PhantomRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_voice4_phantoms),
        detail = stringResource(Res.string.port4_voice4_phantoms_detail),
        checked = settings.voice4.dropWhisperPhantoms,
        onCheckedChange = { on -> onUpdate { it.withVoice4 { copy(dropWhisperPhantoms = on) } } },
    )
}

/** Settings › Voice › Voice chat: priming, the silent earphone microphone (phone only), digests, progress, volume. */
@Composable
internal fun Voice4ChatRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Voice4ChatRowsBody(settings, onUpdate, phone = !isDesktop)
}

/** The rows themselves, wherever they're drawn ([phone]: the rows only a phone has, too). */
@Composable
internal fun Voice4ChatRowsBody(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, phone: Boolean = true) {
    val v = settings.voice4
    if (phone) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port4_voice4_prime),
            detail = stringResource(Res.string.port4_voice4_prime_detail),
            checked = v.primeLockedOutput,
            onCheckedChange = { on -> onUpdate { it.withVoice4 { copy(primeLockedOutput = on) } } },
        )
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port4_voice4_silent_mic),
            detail = stringResource(Res.string.port4_voice4_silent_mic_detail),
            checked = v.silentHeadsetMicFallback,
            onCheckedChange = { on -> onUpdate { it.withVoice4 { copy(silentHeadsetMicFallback = on) } } },
        )
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_voice4_digest),
        detail = stringResource(Res.string.port4_voice4_digest_detail),
        checked = v.spokenDigest,
        onCheckedChange = { on -> onUpdate { it.withVoice4 { copy(spokenDigest = on) } } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_voice4_progress_model),
        detail = stringResource(Res.string.port4_voice4_progress_model_detail),
        checked = v.spokenProgressFromModel,
        onCheckedChange = { on -> onUpdate { it.withVoice4 { copy(spokenProgressFromModel = on) } } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port4_voice4_adaptive),
        detail = stringResource(Res.string.port4_voice4_adaptive_detail),
        checked = v.adaptiveReplyVolume,
        onCheckedChange = { on -> onUpdate { it.withVoice4 { copy(adaptiveReplyVolume = on) } } },
    )
}

/**
 * Settings › Voice › Speech engines, with the speech server picked: its address and key (kept in the encrypted store
 * with the gateways' credentials, never in settings), and the model and voice it's asked for.
 */
@Composable
internal fun SpeechServerRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val credentials = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SpeechServerCredentials>() }.getOrNull() }
    val engines = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SpeechEngines>() }.getOrNull() }
    val scope = rememberCoroutineScope()
    // What's stored, read before the fields are drawn, so the address field starts with it.
    val loaded by produceState<Array<SpeechServerAccess?>?>(if (credentials == null) arrayOf(null) else null, credentials) {
        value = arrayOf(runCatching { credentials?.load() }.getOrNull())
    }
    val saved = (loaded ?: return)[0]
    SpeechServerRowsBody(
        settings = settings,
        onUpdate = onUpdate,
        savedAddress = saved?.address.orEmpty(),
        keySaved = saved?.key?.isNotBlank() == true,
        onSaveAccess = { address, key ->
            scope.launch {
                val keep = key ?: runCatching { credentials?.load()?.key }.getOrNull().orEmpty()
                runCatching { credentials?.save(address, keep) }
                // The server just set gets its chance at once, rather than after a failure's minute.
                engines?.retryNow()
            }
        },
    )
}

/** The speech server's rows, drawn from what's given: [onSaveAccess] gets the address and a new key (null: keep it). */
@OptIn(FlowPreview::class)
@Composable
internal fun SpeechServerRowsBody(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    savedAddress: String,
    keySaved: Boolean,
    onSaveAccess: (String, String?) -> Unit,
) {
    val save by rememberUpdatedState(onSaveAccess)
    val address = rememberTextFieldState(savedAddress)
    val key = rememberTextFieldState("")
    LaunchedEffect(address) {
        snapshotFlow { address.text.toString() }.drop(1).distinctUntilChanged().debounce(SERVER_SETTLE_MS).collect { typed -> save(typed.trim(), null) }
    }
    LaunchedEffect(key) {
        snapshotFlow { key.text.toString() }.drop(1).distinctUntilChanged().debounce(SERVER_SETTLE_MS).collect { typed ->
            if (typed.isNotBlank()) save(address.text.toString().trim(), typed.trim())
        }
    }
    Divider()
    Field(stringResource(Res.string.port4_voice4_server_address), detail = stringResource(Res.string.port4_voice4_server_address_detail)) {
        TextField(address, Modifier.fillMaxWidth(), placeholder = "http://host:8880")
    }
    Divider()
    Field(stringResource(Res.string.port4_voice4_server_key), detail = stringResource(Res.string.port4_voice4_server_key_detail)) {
        TextField(
            key,
            Modifier.fillMaxWidth(),
            placeholder = if (keySaved) stringResource(Res.string.port4_voice4_server_key_saved) else null,
            password = true,
        )
    }
    Divider()
    ServerSettingField(
        title = stringResource(Res.string.port4_voice4_server_model),
        detail = stringResource(Res.string.port4_voice4_server_model_detail),
        saved = settings.voice4.speechServerModel,
        placeholder = DEFAULT_SPEECH_SERVER_MODEL,
    ) { typed -> onUpdate { it.withVoice4 { copy(speechServerModel = typed) } } }
    Divider()
    ServerSettingField(
        title = stringResource(Res.string.port4_voice4_server_voice),
        detail = stringResource(Res.string.port4_voice4_server_voice_detail),
        saved = settings.voice4.speechServerVoice,
        placeholder = DEFAULT_SPEECH_SERVER_VOICE,
    ) { typed -> onUpdate { it.withVoice4 { copy(speechServerVoice = typed) } } }
}

/** A text setting saved as typed, once typing rests. */
@OptIn(FlowPreview::class)
@Composable
private fun ServerSettingField(title: String, detail: String, saved: String, placeholder: String, onSave: (String) -> Unit) {
    val state = rememberTextFieldState(saved)
    val current by rememberUpdatedState(saved)
    val save by rememberUpdatedState(onSave)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.distinctUntilChanged().debounce(SERVER_SETTLE_MS).collect { typed ->
            if (typed.trim() != current) save(typed.trim())
        }
    }
    Field(title, detail = detail) {
        TextField(state, Modifier.fillMaxWidth(), placeholder = placeholder)
    }
}

private const val SERVER_SETTLE_MS = 600L
