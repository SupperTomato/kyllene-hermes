package dev.hermeskotlin.core.voice

/*
 * Quiet notifications during a voice call (R4-1-9). With its switch on, a voice chat or call puts the phone's own Do
 * Not Disturb on in priority mode, so other notifications' chimes don't cut into the voice or reach the microphone,
 * while the user's own exceptions (alarms, starred contacts, repeat callers) still come through. The behaviour follows
 * hermes-vox's CallQuiet (chezgoulet/hermes-vox @d0708da, GPL-3.0: reimplemented from its description, nothing
 * copied): it changes Do Not Disturb only when it was off, writes down what it replaced before changing it, puts that
 * back when the call ends, the switch goes off or (after a crash) Luna starts again, and leaves alone a setting the user
 * changed meanwhile.
 */

/** Do Not Disturb as Android has it, in plain terms. */
enum class Handsfree4Dnd {
    /** Off: every notification may sound. */
    Off,

    /** Priority only: the user's own exceptions sound. */
    Priority,

    /** Alarms only. */
    Alarms,

    /** Total silence. */
    Silence,

    /** Android didn't say. */
    Unknown,
}

/** What the phone side writes down while a call is quiet: the mode set, and the one it replaced. */
data class Handsfree4QuietMark(val set: Handsfree4Dnd, val previous: Handsfree4Dnd)

object Handsfree4CallQuiet {
    /** The mode a call switches to, given the switch, Do Not Disturb access and the mode now; null leaves it alone. */
    fun plan(enabled: Boolean, granted: Boolean, current: Handsfree4Dnd): Handsfree4Dnd? = when {
        !enabled || !granted -> null
        // Already quieter than off: the user (or another app) chose it, and it isn't Luna's to change or put back.
        current != Handsfree4Dnd.Off -> null
        else -> Handsfree4Dnd.Priority
    }

    /** What to put back at the end, given what was written down and the mode now; null leaves it (the user changed it). */
    fun restoreTo(mark: Handsfree4QuietMark?, current: Handsfree4Dnd): Handsfree4Dnd? =
        if (mark == null || current != mark.set) null else mark.previous

    /** Whether the phone should be quiet now: the switch on and a voice chat or call holding the microphone. */
    fun wanted(enabled: Boolean, callOn: Boolean): Boolean = enabled && callOn
}

/** Do Not Disturb access, which only the user can give, in Android's own settings. */
interface Handsfree4DndAccess {
    /** Whether Luna may change Do Not Disturb. */
    fun granted(): Boolean

    /** Opens the system screen where the user allows it. */
    fun ask()
}

/** The phone's side of round 4's hands-free calls, set by the Android app as it starts; null elsewhere (desktop, tests). */
object Handsfree4Platform {
    @kotlin.concurrent.Volatile var dndAccess: Handsfree4DndAccess? = null
}
