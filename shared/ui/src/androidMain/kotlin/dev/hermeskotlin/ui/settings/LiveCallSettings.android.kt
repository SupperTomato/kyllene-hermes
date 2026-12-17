package dev.hermeskotlin.ui.settings

import dev.hermeskotlin.core.voice.VoiceKeepAlive
import org.koin.mp.KoinPlatform

/** The app's call keeper says; a host without one (previews, tests) has none. */
internal actual fun liveCallControlsAvailable(): Boolean =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<VoiceKeepAlive>()?.supportsCallControls() }.getOrNull() == true
