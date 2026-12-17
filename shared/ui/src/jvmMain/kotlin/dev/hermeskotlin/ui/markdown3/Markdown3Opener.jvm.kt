package dev.hermeskotlin.ui.markdown3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.awt.Desktop
import java.net.URI
import java.util.concurrent.TimeUnit

@Composable
internal actual fun rememberMarkdown3AppOpener(): (String) -> Boolean = remember { ::markdown3OpenOnDesktop }

/**
 * Opens [uri] with the desktop's handler for its scheme. On Linux the handler is asked of `xdg-mime` first: `xdg-open`
 * would otherwise hand an unknown scheme to the browser, or fail without a word. Elsewhere, AWT's Desktop.
 */
internal fun markdown3OpenOnDesktop(uri: String): Boolean {
    val scheme = uri.substringBefore(':', "").lowercase()
    if (scheme.isEmpty() || scheme.any { !(it.isLetterOrDigit() || it in "+.-") }) return false
    val linux = System.getProperty("os.name").orEmpty().lowercase().contains("linux")
    return runCatching {
        if (linux) {
            val query = ProcessBuilder("xdg-mime", "query", "default", "x-scheme-handler/$scheme")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            val handler = query.inputStream.bufferedReader().readText().trim()
            query.waitFor(3, TimeUnit.SECONDS)
            if (handler.isEmpty()) return false
            ProcessBuilder("xdg-open", uri)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            true
        } else if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI(uri))
            true
        } else {
            false
        }
    }.getOrDefault(false)
}
