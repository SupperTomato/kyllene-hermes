package dev.hermeskotlin.core.phone.tools3

import kotlinx.serialization.Serializable

/**
 * An alarm or a timer the agent set that Kyllene keeps and rings itself (Settings → Phone tools → Alarms → Kyllene
 * keeps and rings them). [at] is a one-off ring (a timer, or an alarm for a date); a clock alarm has [hour], [minute]
 * and the [days] it repeats on (`mon`…`sun`), none for once. [profile] is the agent that set it, when the gateway said.
 */
@Serializable
data class Tools3KeptAlarm(
    val id: String,
    /** `alarm` or `timer`. */
    val kind: String,
    val label: String? = null,
    val at: Long? = null,
    val hour: Int? = null,
    val minute: Int? = null,
    val days: List<String> = emptyList(),
    val profile: String? = null,
    /** Ringing now. */
    val alerting: Boolean = false,
    /** Snoozed: rings again then, before its own next time. */
    val snoozedUntil: Long? = null,
    /** A timer's length, for the list. */
    val seconds: Int? = null,
)
