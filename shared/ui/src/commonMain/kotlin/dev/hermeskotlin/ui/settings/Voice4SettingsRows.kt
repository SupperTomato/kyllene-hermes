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
import dev.hermeskotlin.core.settings.Voice4Settings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port4_voice4_phantoms
import dev.hermeskotlin.ui.resources.port4_voice4_phantoms_detail
import dev.hermeskotlin.ui.resources.port4_voice4_prime
import dev.hermeskotlin.ui.resources.port4_voice4_prime_detail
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
}

