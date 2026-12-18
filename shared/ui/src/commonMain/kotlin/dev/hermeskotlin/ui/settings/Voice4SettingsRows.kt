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

