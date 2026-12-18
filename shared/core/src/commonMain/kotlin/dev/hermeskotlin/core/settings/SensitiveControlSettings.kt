package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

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
)
