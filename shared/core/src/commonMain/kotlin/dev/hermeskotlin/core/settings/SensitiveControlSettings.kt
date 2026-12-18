package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/** Which volume key the talk key listens to (R3-20-2). The Flip's side key can't be filtered, so only these two. */
@Serializable
enum class SensitiveTalkKeyButton { VolumeDown, VolumeUp }

/** How the talk key is pressed to talk (R3-20-2): a short press always keeps changing the volume. */
@Serializable
enum class SensitiveTalkKeyGestureKind {
    /** Hold the key to talk; let go to send. */
    Hold,

    /** Press it twice quickly to start talking; press it once more to send. */
    DoublePress,
}

/**
 * Sensitive Android powers, round 3 (sensitive-control): one value at the end of [AppSettings] (`sensitiveControl`).
 * Every power is off, and each also needs its own step in Android (pick the keyboard, turn the key service on in
 * Accessibility, allow Termux's Run commands): this device's only, never in a backup.
 */
@Serializable
data class SensitiveControlSettings(
    /** The Hermes keyboard (R3-20-1) is offered to Android: its component stays disabled while this is off. Off. */
    val keyboard: Boolean = false,
    /** The keyboard's first transform asked and was agreed to: the field's text goes to Hermes as a paid turn. */
    val keyboardTransformsAgreed: Boolean = false,
    /** The language the keyboard's Translate writes in, as the person names it. */
    val keyboardTranslateTo: String = "English",
    /** A volume key held (or pressed twice) in any app talks to Hermes (R3-20-2): its service stays disabled while off. Off. */
    val talkKey: Boolean = false,
    /** Which volume key. */
    val talkKeyButton: SensitiveTalkKeyButton = SensitiveTalkKeyButton.VolumeDown,
    /** Hold to talk, or press twice. */
    val talkKeyGesture: SensitiveTalkKeyGestureKind = SensitiveTalkKeyGestureKind.Hold,
    /** "Run in Termux on this phone" under a reply's code blocks (R3-33-6). Off. */
    val termux: Boolean = false,
)
