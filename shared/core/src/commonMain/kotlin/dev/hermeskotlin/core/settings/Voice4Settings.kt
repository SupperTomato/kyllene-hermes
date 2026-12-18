package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Speech in and out, round 4 (voice4): one value at the end of [AppSettings] (`voice4`). The speech server's address
 * and key are not here: they are kept with the app's other credentials (SpeechServerCredentials), never in settings,
 * backups or logs.
 */
@Serializable
data class Voice4Settings(
    /**
     * A transcript from the on-device or Wyoming Whisper that is only one of Whisper's known phantom phrases ("Thanks
     * for watching", "Subtitles by…") or a pure repeat is dropped before it's sent, with a "heard only noise" hint
     * (WhisperPhantoms.kt). A plain fix: on.
     */
    val dropWhisperPhantoms: Boolean = true,
)
