package dev.hermeskotlin.core.phonecontrol4

import kotlinx.serialization.Serializable

/**
 * Screen control for the agent (round 4, phonecontrol4), kept in `AppSettings.phoneControl4`. Everything is off by
 * default and never comes from a backup (the field is device-local). The `phone_control` tool itself is switched on with
 * the other phone tools (`phoneToolsOn`); what's here is how it may reach the screen and for how long.
 */
@Serializable
data class PhoneControl4Settings(
    /**
     * Luna's own control service may be turned on in Android's Accessibility settings. While off, its component is
     * disabled, so Android doesn't even list it there.
     */
    val accessibility: Boolean = false,
    /** Control through Shizuku, which runs with the shell's rights (full build only). */
    val shizuku: Boolean = false,
    /** How long one approved control session lasts before it ends by itself, in minutes. */
    val sessionMinutes: Int = DEFAULT_SESSION_MINUTES,
    /** The agent may take screenshots during a session (sent to the gateway as small JPEGs). */
    val screenshots: Boolean = false,
    /** Apps the agent may never touch, on top of the built-in ones (banking, passwords, Luna, the system's own). */
    val blockedApps: List<String> = emptyList(),
) {
    /** The session length actually used: one of [SESSION_CHOICES]. */
    val minutes: Int get() = sessionMinutes.coerceIn(SESSION_CHOICES.first(), SESSION_CHOICES.last())

    /** Whether any way to the screen is on. */
    val anyWay: Boolean get() = accessibility || shizuku

    companion object {
        const val DEFAULT_SESSION_MINUTES = 10
        val SESSION_CHOICES = listOf(5, 10, 30)
    }
}
