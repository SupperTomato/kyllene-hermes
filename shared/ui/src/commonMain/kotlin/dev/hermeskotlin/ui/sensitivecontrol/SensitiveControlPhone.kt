package dev.hermeskotlin.ui.sensitivecontrol

import androidx.compose.runtime.Composable

/**
 * The phone's side of Settings › Phone › Sensitive powers: whether Android has each power's own step done, and the
 * system pages that do them. Null on the desktop.
 */
interface SensitiveControlPhone {
    /** The Hermes keyboard is turned on in Android's keyboard list. */
    val keyboardListed: Boolean

    /** The Hermes keyboard is the one in use now. */
    val keyboardInUse: Boolean

    /** The talk key's accessibility service is on. */
    val talkKeyOn: Boolean

    val termuxInstalled: Boolean

    /** Kyllene holds Termux's "Run commands in Termux environment" permission. */
    val termuxAllowed: Boolean

    /** Android's keyboard list, where the Hermes keyboard is turned on. */
    fun openKeyboardSettings()

    /** Android's keyboard picker, to switch to the Hermes keyboard. */
    fun pickKeyboard()

    fun openAccessibilitySettings()

    /** Asks Android for Termux's Run commands permission. */
    fun askTermux()
}

@Composable
expect fun rememberSensitiveControlPhone(): SensitiveControlPhone?

/** Runs a code block in Termux on this phone; null where there's no Termux (the desktop). */
interface SensitiveTermuxRunner {
    val installed: Boolean
    val allowed: Boolean

    /** Asks Android for the Run commands permission. */
    fun ask()

    /** Hands [command] to Termux; why it couldn't, or null when it went. */
    fun run(command: SensitiveTermuxCommand): SensitiveTermuxFailure?
}

/** Why a run didn't reach Termux. */
enum class SensitiveTermuxFailure { Missing, NotAllowed, Refused }

@Composable
expect fun rememberSensitiveTermuxRunner(): SensitiveTermuxRunner?
