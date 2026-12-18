package dev.hermeskotlin.wear

import androidx.compose.ui.graphics.Color

/** What the orb shows. */
enum class OrbMood {
    /** Waiting to be asked: tonight’s moon. */
    Idle,

    /** Hearing you: the moon is full and its rings ripple with your voice. */
    Listening,

    /** Hermes works: a gold arc circles it. */
    Working,

    /** The reply is read aloud: the full moon’s glow follows the voice. */
    Speaking,

    /** Hermes waits on an answer given on the phone: amber, with the arc. */
    Waiting,

    /** Something went wrong: red and still. */
    Failed,
}

/** Luna's gold as the orb's and halo's tint until the phone sends its accent (the phone's default is Gold too). */
val LunaAccent = Color(0xFFF2CE86)

/** Gold as text, for the context ring. */
val LunaAccentText = Color(0xFFF6DBA5)

/** Night's warning and danger (DESIGN.md tokens). */
val Amber = Color(0xFFF3C27E)
val Danger = Color(0xFFFF9494)

/** The color the moon's arc, rings and the halo take for [mood]. */
fun orbTint(mood: OrbMood, accent: Color = LunaAccent): Color = when (mood) {
    OrbMood.Waiting -> Amber
    OrbMood.Failed -> Danger
    else -> accent
}

/** The context ring's color: the accent, amber from three quarters full, red from nine tenths. */
internal fun contextTint(fill: Float, accentText: Color = LunaAccentText): Color = when {
    fill >= 0.9f -> Danger
    fill >= 0.75f -> Amber
    else -> accentText
}
