package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import dev.hermeskotlin.ui.isDesktop

/**
 * Puts the phone's keyboard away and lets go of the composer's focus, so the reply that follows has the screen
 * (Settings › Hide the keyboard after sending). Nothing on a desktop, whose keyboard isn't on the screen.
 */
@Composable
internal fun rememberHideKeyboard(): () -> Unit {
    val keyboard by rememberUpdatedState(LocalSoftwareKeyboardController.current)
    val focus by rememberUpdatedState(LocalFocusManager.current)
    return {
        if (!isDesktop) {
            keyboard?.hide()
            focus.clearFocus()
        }
    }
}
