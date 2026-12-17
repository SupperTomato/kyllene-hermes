package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Settings for the round-3 phone tools, kept together in [AppSettings.phoneTools3] so they take one field there. Every
 * one of them is off or empty by default, and none is ever restored from a backup (the field is device-local): each
 * needs the user's say-so and an Android permission on this phone.
 */
@Serializable
data class PhoneTools3Settings(
    /**
     * Alarms and timers the agent sets are kept and rung by Kyllene itself (an exact alarm, a full-screen alarm over the
     * lock screen with Stop and Snooze), so the agent can list and cancel them; off, they go to the clock app as before.
     */
    val alarmsInApp: Boolean = false,
    /** The Calls and messages tool may place a call itself (after the user's Allow) instead of filling in the dialer. */
    val callDirect: Boolean = false,
    /** The Calls and messages tool may send a text itself (after the user's Allow) instead of filling in the messages app. */
    val smsDirect: Boolean = false,
    /** The intent actions and app packages the Intents tool may send to; nothing else is sent. */
    val intentAllow: List<String> = emptyList(),
    /** Phone actions the agent writes into its replies show as tiles that run on a tap. */
    val actionTiles: Boolean = false,
)
