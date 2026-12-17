package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.LiveTranscriptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.koin.mp.KoinPlatform

/**
 * How the app listens, beside the recorder: the gateway's live words ([transcriptions]) and this device's listening
 * settings, read as they are when each listen starts.
 */
class VoiceListening(
    val transcriptions: LiveTranscriptions? = null,
    val settings: StateFlow<AppSettings?> = MutableStateFlow(null),
) {
    /** The settings now; the defaults before they've loaded. */
    val prefs: AppSettings get() = settings.value ?: AppSettings()

    companion object {
        /**
         * The app's, where it has one (Koin's `VoiceListening`); otherwise none, as in tests and previews: no live
         * words, the default settings. So every screen's voice listens the same way without each passing it on.
         */
        fun fromApp(): VoiceListening =
            runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceListening>() }.getOrNull() ?: VoiceListening()
    }
}
