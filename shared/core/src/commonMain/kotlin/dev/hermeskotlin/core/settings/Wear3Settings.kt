package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/** How a question asked on the Pebble is written down. */
@Serializable
enum class Wear3PebbleSpeech {
    /** Pebble's dictation while it can be had; when it can't (the phone offline, its service down), the watch records and the phone writes it down. */
    Auto,

    /** Always Pebble's dictation, as before. */
    PebbleDictation,

    /** Always recorded on the watch and written down on the phone, by the engine picked in Settings › Voice. */
    Phone,
}

/**
 * Watch and wearables, round 3 (wear3): one value at the end of [AppSettings] (`wear3`). The Pebble's speaker and
 * microphone, and the camera in voice mode. What listens, scans or uploads by itself is off until it's turned on.
 */
@Serializable
data class Wear3Settings(
    /** The reply's own voice plays on a Pebble with a speaker (Pebble Time 2, Pebble 2 Duo, Round 2). Off. */
    val pebbleSpeaker: Boolean = false,
    /** How a question asked on the Pebble is written down; Auto falls back to the phone only when dictation fails. */
    val pebbleSpeech: Wear3PebbleSpeech = Wear3PebbleSpeech.Auto,
    /** Voice memos recorded on the Pebble land in the notes inbox when they reach the phone. On: the watch sends only those picked there. */
    val pebbleMemos: Boolean = true,
    /** In a voice chat, a photo goes with what's said when the words ask for one ("look at this", "read this"). Off. */
    val visionWhenAsked: Boolean = false,
    /** With [visionWhenAsked]: a photo also goes with each thing said while the scene in front has changed since the last one. Off. */
    val visionNewScenes: Boolean = false,
)

/**
 * This phone's Bluetooth voice pendant (wear3): kept on the device, never in a backup, since its address means nothing
 * on another phone. Off: nothing scans, nothing stays connected.
 */
@Serializable
data class Wear3DeviceSettings(
    /** Keep a Bluetooth link to the pendant picked, take what's said into it, and show replies on its screen. Off. */
    val pendant: Boolean = false,
    /** The pendant picked, by its Bluetooth address; null for none yet. */
    val pendantAddress: String? = null,
    /** What it calls itself, for Settings. */
    val pendantName: String? = null,
    /** The reply and the agent's status are written to its screen (a Hermes Buddy has one; an Omi pendant doesn't). */
    val pendantReplies: Boolean = true,
)
