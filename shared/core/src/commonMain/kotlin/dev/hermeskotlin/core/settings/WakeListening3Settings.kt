package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/** What decides that the speaker has finished, in a hands-free voice chat. */
@Serializable
enum class HandsFreeEndOfSpeech {
    /** The level against the room's own, as before (the default). */
    Loudness,

    /** Silero VAD on the phone tells speech from noise, frame by frame. */
    Silero,

    /** Silero, and Smart Turn says at each pause whether the sentence sounds finished. */
    SmartTurn,
}

/**
 * Settings › Voice, hands-free listening (round 3): one value at the end of [AppSettings] (`wakeListening3`). Everything
 * here that listens on its own, watches a sensor or downloads a model is off until it's turned on.
 */
@Serializable
data class WakeListening3Settings(
    /** What ends a hands-free turn; anything but loudness downloads its models (`full` flavour only). */
    val endOfSpeech: HandsFreeEndOfSpeech = HandsFreeEndOfSpeech.Loudness,
)
