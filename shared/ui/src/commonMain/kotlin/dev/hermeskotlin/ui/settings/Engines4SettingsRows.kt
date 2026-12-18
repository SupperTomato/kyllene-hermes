package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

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
