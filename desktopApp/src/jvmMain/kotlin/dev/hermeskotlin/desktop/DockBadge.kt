package dev.hermeskotlin.desktop

import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.Variant
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.Taskbar
import java.awt.Window
import java.awt.image.BufferedImage

/** Where the count goes: the dock's or taskbar's icon. [show] with 0 clears it. */
internal fun interface DockBadgeSink {
    fun show(count: Int)
}

/**
 * The number of chats waiting on the user (an approval, a question or other input), on the app's icon in the dock or
 * taskbar while [SettingsStore]'s `dockBadge` is on, cleared as they're answered and when it's turned off. On Linux it
 * goes by the Unity launcher API (`com.canonical.Unity.LauncherEntry`, which KDE's task manager, Dash to Dock and
 * Plank read); on macOS on the Dock icon; on Windows as an overlay on the taskbar button.
 */
internal object DockBadge {

    /** Follows the count until cancelled; it's cleared when it ends. */
    suspend fun follow(settings: SettingsStore, waiting: Flow<Int>, sink: DockBadgeSink) {
        try {
            settings.settings.filterNotNull().map { it.dockBadge }.distinctUntilChanged().collectLatest { on ->
                if (!on) {
                    sink.show(0)
                    return@collectLatest
                }
                waiting.map { dockBadgeCount(it) }.distinctUntilChanged().collect(sink::show)
            }
        } finally {
            runCatching { sink.show(0) }
        }
    }

    /** The sink for this desktop; [window] is the main window, which Windows' overlay goes on. Null where there's none. */
    fun sinkFor(osName: String?, window: () -> Window?): DockBadgeSink? = when {
        osName == "Linux" -> LinuxLauncherEntry(launcherAppUri(System.getenv("FLATPAK_ID"), inFlatpak))
        osName.orEmpty().startsWith("Mac") -> taskbar(Taskbar.Feature.ICON_BADGE_NUMBER)?.let { taskbar ->
            DockBadgeSink { count -> runCatching { taskbar.setIconBadge(if (count > 0) count.toString() else null) } }
        }
        osName.orEmpty().startsWith("Windows") -> taskbar(Taskbar.Feature.ICON_BADGE_IMAGE_WINDOW)?.let { taskbar ->
            DockBadgeSink { count -> window()?.let { w -> runCatching { taskbar.setWindowIconBadge(w, if (count > 0) badgeImage(count) else null) } } }
        }
        else -> null
    }

    private fun taskbar(feature: Taskbar.Feature): Taskbar? = runCatching {
        Taskbar.getTaskbar().takeIf { Taskbar.isTaskbarSupported() && it.isSupported(feature) }
    }.getOrNull()

    /** A small red disc with the count, for Windows' overlay. */
    private fun badgeImage(count: Int): BufferedImage {
        val size = 32
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.color = Color(0xD9, 0x30, 0x25)
            g.fillOval(0, 0, size, size)
            g.color = Color.WHITE
            val label = dockBadgeLabel(count)
            g.font = Font(Font.SANS_SERIF, Font.BOLD, if (label.length > 1) 15 else 20)
            val metrics = g.fontMetrics
            g.drawString(label, (size - metrics.stringWidth(label)) / 2, (size - metrics.height) / 2 + metrics.ascent)
        } finally {
            g.dispose()
        }
        return image
    }
}

/** The count shown: what's waiting, at most 99. */
internal fun dockBadgeCount(waiting: Int): Int = waiting.coerceIn(0, 99)

/** The count as Windows' small overlay draws it: past 9, "9+". */
internal fun dockBadgeLabel(count: Int): String = if (count > 9) "9+" else count.toString()

/**
 * The desktop entry the launcher API names this app by: the Flatpak's ID, or the entry the .deb installs (jpackage
 * names it `<package>-<app>.desktop`, here `kyllene-Kyllene.desktop`).
 */
internal fun launcherAppUri(flatpakId: String?, inFlatpak: Boolean): String {
    val id = flatpakId?.trim()?.takeIf { inFlatpak && it.isNotEmpty() } ?: DEB_DESKTOP_ID
    return "application://$id.desktop"
}

private const val DEB_DESKTOP_ID = "kyllene-Kyllene"

/** `com.canonical.Unity.LauncherEntry.Update(app_uri, {"count": x, "count-visible": b})`, as Telegram and others send it. */
@DBusInterfaceName("com.canonical.Unity.LauncherEntry")
internal interface LauncherEntryWire : DBusInterface {
    class Update(path: String, val appUri: String, val properties: Map<String, Variant<*>>) : DBusSignal(path, appUri, properties)
}

/**
 * Sends the launcher API's signal on the session bus. One connection, opened on the first count and kept for later
 * ones; a bus that can't be reached makes this do nothing.
 */
private class LinuxLauncherEntry(private val appUri: String) : DockBadgeSink {
    private var bus: DBusConnection? = null
    private var failed = false
    private var last: Int? = null

    override fun show(count: Int) {
        if (failed || last == count) return
        last = count
        runCatching {
            val connection = bus ?: DBusConnectionBuilder.forSessionBus().withShared(false).build().also { bus = it }
            connection.sendMessage(
                LauncherEntryWire.Update(
                    "/app/kyllene/LauncherEntry",
                    appUri,
                    mapOf("count" to Variant(count.toLong()), "count-visible" to Variant(count > 0)),
                ),
            )
        }.onFailure { failed = true }
    }
}

/** Runs [DockBadge.follow] off the UI thread: D-Bus calls block. */
internal suspend fun followDockBadge(settings: SettingsStore, attention: AttentionTracker, window: () -> Window?) {
    val sink = DockBadge.sinkFor(System.getProperty("os.name"), window) ?: return
    withContext(Dispatchers.IO) { DockBadge.follow(settings, attention.waiting.map { it.size }, sink) }
}
