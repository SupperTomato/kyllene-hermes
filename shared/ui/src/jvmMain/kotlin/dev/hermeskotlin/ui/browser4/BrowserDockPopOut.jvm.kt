package dev.hermeskotlin.ui.browser4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import dev.hermeskotlin.ui.LocalWindowControls
import dev.hermeskotlin.ui.WindowControls

/** A desktop can pop the pane out into a window of its own. */
internal actual val browser4PopOutSupported: Boolean = true

/**
 * The pane in a window of its own, beside the app's: the system draws this window's title bar, so the main window's
 * buttons are none of its business. Closing it docks the pane again; the browser's hold, if the user has it, stays.
 */
@Composable
internal actual fun Browser4PopOutWindow(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberWindowState(size = DpSize(960.dp, 680.dp))
    Window(onCloseRequest = onClose, state = state, title = title) {
        androidx.compose.runtime.LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(420, 360) }
        CompositionLocalProvider(LocalWindowControls provides WindowControls.None, content = content)
    }
}
