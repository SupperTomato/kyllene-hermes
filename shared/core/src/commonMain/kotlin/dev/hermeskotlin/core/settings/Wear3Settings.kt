package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Watch and wearables, round 3 (wear3): one value at the end of [AppSettings] (`wear3`): the camera in voice mode.
 * What listens, scans or uploads by itself is off until it's turned on. Settings saved or backed up by an older
 * version may hold fields this one dropped: the settings' Json ignores keys it doesn't know.
 */
@Serializable
data class Wear3Settings(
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
