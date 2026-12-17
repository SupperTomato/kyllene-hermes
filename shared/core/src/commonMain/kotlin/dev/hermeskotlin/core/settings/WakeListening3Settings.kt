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
    /**
     * Android 13+: the microphone opens the moment dictation, the assistant panel or the wake phrase starts listening,
     * before the phone's recognizer is ready, and its audio is handed to it, so the first words aren't lost; a
     * recognizer that won't take the audio is asked again with its own microphone. Off by default: it changes how the
     * phone's recognizer and the wake phrase get their audio, which hasn't been heard on a phone yet, and the Z Flip's
     * voice fixes were made on the path it replaces.
     */
    val preBufferMic: Boolean = false,
    /** Voice Match: only the enrolled voice wakes the app or cuts in. Off; on downloads its speaker model. */
    val voiceMatch: Boolean = false,
    /** With Voice Match on: the wake phrase (and the resume phrase) only for the enrolled voice. */
    val voiceMatchWake: Boolean = true,
    /** With Voice Match on: only the enrolled voice cuts in over a reply. */
    val voiceMatchCutIn: Boolean = true,
    /** How alike a voice must be to the voice print, -1..1 (cosine): 0.4 lenient, 0.5, 0.6 strict. */
    val voiceMatchThreshold: Float = 0.5f,
    /** How the phone's recognizer writes the wake phrase down as this user says it (taught in Settings), heard too. */
    val wakeLearned: List<String> = emptyList(),
    /** A second wake phrase ([wakeResumePhrases]) reopens the last voice chat and starts its voice again. Off. */
    val wakeResume: Boolean = false,
    /** The resume phrases, comma-separated, as typed in Settings. */
    val wakeResumePhrases: String = WAKE_RESUME_PHRASES_DEFAULT,
    /** Per gateway and profile (`gateway#profile`), the stored chat of the last voice chat that ended cleanly. */
    val resumeBookmarks: Map<String, String> = emptyMap(),
    /**
     * The wake phrase is listened for whenever the phone is on a charger, screen on or off, through the background
     * standby's notification (started from in sight). Off.
     */
    val wakeWhileCharging: Boolean = false,
    /**
     * Looking at the phone presses Talk while a voice chat on screen waits for it: the front camera, only then, frames
     * looked at on the phone and never kept or sent. Off.
     */
    val lookToTalk: Boolean = false,
    /** A deliberate shake with Kyllene in sight (screen on) presses Talk, or starts a voice chat when none is on. Off. */
    val shakeToTalk: Boolean = false,
)

/** What the resume phrase starts with. */
const val WAKE_RESUME_PHRASES_DEFAULT = "resume Hermes, continue Hermes"
