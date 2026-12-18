package dev.hermeskotlin.core.settings

import dev.hermeskotlin.wearlink.Listen4KeywordSensitivity
import kotlinx.serialization.Serializable

/** What hears the wake phrase on the phone (listen4). */
@Serializable
enum class Listen4WakeEngineChoice {
    /** The phone's speech recognizer, matching its words (the wake phrase as it has always been). */
    Recognizer,

    /** A small keyword model on the phone (sherpa-onnx, `full` flavour, downloaded when picked), with the recognizer as fallback. */
    KeywordModel,
}

/**
 * Listening engines, round 4 (listen4): one value at the end of [AppSettings] (`listen4`). Everything here is off
 * until it's turned on.
 */
@Serializable
data class Listen4Settings(
    /** What listens for the wake phrase; the recognizer until the keyword model is picked. */
    val wakeEngine: Listen4WakeEngineChoice = Listen4WakeEngineChoice.Recognizer,
    /** How readily the keyword model wakes. */
    val keywordSensitivity: Listen4KeywordSensitivity = Listen4KeywordSensitivity.Normal,
    /**
     * In a voice chat, while you talk, the keyword model listens for "send now" (sends at once) and "hold on" (keeps
     * the turn open past the next pause). Off; needs the keyword model.
     */
    val callCommands: Boolean = false,
    /**
     * Transcribe what other apps play (Android's playback capture): Settings › Voice shows its Start button. Android
     * asks every time; it's written down on this phone with the downloaded speech model and nothing is sent until you
     * send it yourself. Off.
     */
    val playbackCapture: Boolean = false,
)
