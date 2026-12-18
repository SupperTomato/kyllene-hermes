package dev.hermeskotlin.desktop

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.loadSvgPainter
import androidx.compose.ui.unit.Density
import java.awt.Desktop

/*
 * Luna in the tray: the crescent alone rather than the app's tile, which at 16-22 px read as a dark square. macOS
 * wants menu bar icons monochrome and tints them itself (a template image); Windows and Linux panels show colour, so
 * there it's the crescent in a gold deep enough for a light panel and a dark one.
 */

/** Which tray picture this system wants: the template on macOS, the gold crescent elsewhere. */
internal fun lunaTrayResource(osName: String?): String =
    if (osName.orEmpty().startsWith("Mac")) "luna-tray-mono.svg" else "luna-tray.svg"

/**
 * Makes macOS draw tray pictures as template images, in the menu bar's own colour (light or dark, and dimmed when the
 * menu bar is). AWT reads it as it starts, so this is set before anything else, as [followSystemAppearance] is.
 */
internal fun useTrayTemplateImages(osName: String?) {
    if (osName.orEmpty().startsWith("Mac")) System.setProperty("apple.awt.enableTemplateImages", "true")
}

/** The tray's picture for this system ([lunaTrayResource]). */
internal fun lunaTrayIcon(osName: String? = System.getProperty("os.name")): Painter =
    Thread.currentThread().contextClassLoader.getResourceAsStream(lunaTrayResource(osName))!!.use { loadSvgPainter(it, Density(1f)) }

/** macOS's own \u201cAbout Luna\u201d in the app menu opens Luna's About window, where the system offers it. */
internal fun followAboutMenu(open: () -> Unit) {
    runCatching {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_ABOUT)) {
            Desktop.getDesktop().setAboutHandler { open() }
        }
    }
}
