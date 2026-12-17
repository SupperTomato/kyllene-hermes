package dev.hermeskotlin.ui.rooms

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.ui.chat.DictationButton
import dev.hermeskotlin.ui.hasVoice
import dev.hermeskotlin.ui.inbox.Words
import dev.hermeskotlin.ui.inbox.words
import dev.hermeskotlin.ui.rememberChangingConfigurations
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.VoiceController
import dev.hermeskotlin.ui.voice.briefError
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import org.koin.core.Koin
import org.koin.mp.KoinPlatform

/**
 * The chat's dictation, in a room's composer: the phone's recognizer or the gateway's speech-to-text, as Settings ›
 * Voice picks, with the words shown as they're said. A room has no profile of its own, so the gateway writes it down
 * with its default profile's speech-to-text.
 */
class RoomDictation(
    private val voice: VoiceController,
    /** The app's settings: the dictation switch, engine and language. */
    val settings: StateFlow<AppSettings?>,
    private val composer: TextFieldState,
    private val gateway: () -> GatewayUrl?,
) {
    val state: StateFlow<DictationState> get() = voice.dictation

    /** Dictates into the composer, or finishes the dictation in progress. */
    fun toggle() {
        val url = gateway() ?: return
        if (voice.dictation.value.recording) return voice.finishDictation()
        val picked = settings.value ?: AppSettings()
        val typed = composer.text.toString()
        // The words so far show in the composer as they're said, unless the person edits it meanwhile.
        var shown = typed
        fun withSpoken(base: String, spoken: String) = if (base.isBlank()) spoken else "${base.trimEnd()} $spoken"
        voice.startDictation(
            url,
            null,
            picked.dictationEngine,
            language = dictationLanguageFor(picked.dictationLanguage)?.tag,
            onPartial = { partial ->
                if (composer.text.toString() == shown) {
                    shown = withSpoken(typed, partial)
                    composer.setTextAndPlaceCursorAtEnd(shown)
                }
            },
            // Cancelled (another room, the app went away): the half-said words go, what was typed stays.
            onCancelled = { if (shown != typed && composer.text.toString() == shown) composer.setTextAndPlaceCursorAtEnd(typed) },
        ) { text ->
            val current = composer.text.toString()
            composer.setTextAndPlaceCursorAtEnd(withSpoken(if (current == shown) typed else current, text))
        }
    }

    /** Herald went out of sight, or another room opened: nothing should still be listening. */
    fun cancel() = voice.cancelDictation()

    fun dismissError() = voice.dismissDictationError()

    companion object {
        /** A room's dictation with the app's microphone and speech-to-text; none where the app has no Koin (previews). */
        fun fromApp(scope: CoroutineScope, composer: TextFieldState, gateway: () -> GatewayUrl?): RoomDictation? =
            runCatching { KoinPlatform.getKoinOrNull()?.let { roomDictation(it, scope, composer, gateway) } }.getOrNull()

        private fun roomDictation(koin: Koin, scope: CoroutineScope, composer: TextFieldState, gateway: () -> GatewayUrl?) = RoomDictation(
            VoiceController(koin.get(), koin.get(), koin.get(), scope, koin.get<CoroutineScope>(), deviceDictation = koin.getOrNull()),
            koin.get<SettingsStore>().settings,
            composer,
            gateway,
        )
    }
}

/**
 * The mic beside a room's Send, as the chat's composer has it: hidden on a desktop and while dictation is off in
 * Settings. What it couldn't do (nothing heard, the microphone refused) shows as the room's notice.
 */
@Composable
internal fun RoomDictationButton(dictation: RoomDictation?, enabled: Boolean, onNotice: (Words) -> Unit) {
    dictation ?: return
    val state = dictation.state.collectAsState().value
    val settings = dictation.settings.collectAsState().value ?: AppSettings()
    if (!hasVoice || !(settings.dictation || state.active)) return
    // Dictation stops when the app leaves the room; a turn of the phone isn't leaving it.
    val changingConfigurations = rememberChangingConfigurations()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!changingConfigurations()) dictation.cancel() }
    LaunchedEffect(state.error) {
        state.error?.let { error ->
            onNotice(Words.Raw(briefError(error)))
            dictation.dismissError()
        }
    }
    val microphone = rememberMicrophonePermission()
    DictationButton(state, enabled = enabled, onClick = {
        microphone.withMicrophone(onDenied = { onNotice(words(Res.string.chat_notice_dictation_mic)) }) { dictation.toggle() }
    })
}
