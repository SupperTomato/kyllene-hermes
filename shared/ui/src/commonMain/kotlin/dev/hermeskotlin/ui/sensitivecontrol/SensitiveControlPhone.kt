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

    /** Android's keyboard list, where the Hermes keyboard is turned on. */
    fun openKeyboardSettings()

    /** Android's keyboard picker, to switch to the Hermes keyboard. */
    fun pickKeyboard()

    fun openAccessibilitySettings()
}

@Composable
expect fun rememberSensitiveControlPhone(): SensitiveControlPhone?

