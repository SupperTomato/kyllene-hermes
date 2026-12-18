package dev.hermeskotlin.core.botscreen

import kotlinx.serialization.Serializable

/**
 * A bot's screen (botscreen/): one value at the end of `AppSettings` (`botScreen`), this device's only.
 *
 * Watching needs no switch: it starts only when the user taps Watch, and taking over needs a second tap. What does
 * need one is the clipboard (PR #321's "Android clipboard access"): with it on, while the user holds a bot's screen,
 * Paste sends this device's clipboard text to the bot's screen and Copy brings the text selected there to this
 * device's clipboard, each only when tapped. Off.
 */
@Serializable
data class BotScreenSettings(
    /** Copy and Paste between this device and a bot's screen while the user is in control. Off. */
    val clipboard: Boolean = false,
)
