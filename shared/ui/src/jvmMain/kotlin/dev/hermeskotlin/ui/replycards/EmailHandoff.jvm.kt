package dev.hermeskotlin.ui.replycards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.replycards.EmailDraft
import java.awt.Desktop
import java.net.URI

/** The desktop's mail app through `mailto:` (Desktop.mail, else xdg-open on Linux). */
@Composable
internal actual fun rememberEmailHandoff(): EmailHandoff = remember { DesktopEmailHandoff }

private object DesktopEmailHandoff : EmailHandoff {
    override val hasGmail: Boolean = false

    override fun openInGmail(draft: EmailDraft) = openInMailApp(draft)

    override fun openInMailApp(draft: EmailDraft) {
        val uri = draft.mailto()
        Thread {
            val viaDesktop = runCatching {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MAIL)) {
                    Desktop.getDesktop().mail(URI(uri))
                    true
                } else false
            }.getOrDefault(false)
            if (!viaDesktop && System.getProperty("os.name").orEmpty().lowercase().contains("linux")) {
                runCatching { ProcessBuilder("xdg-open", uri).start() }
            }
        }.apply { isDaemon = true }.start()
    }
}
