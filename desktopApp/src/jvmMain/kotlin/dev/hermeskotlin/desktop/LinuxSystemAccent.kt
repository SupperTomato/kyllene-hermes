package dev.hermeskotlin.desktop

import androidx.compose.ui.graphics.Color
import dev.hermeskotlin.ui.SystemAccent
import kotlin.concurrent.thread
import org.freedesktop.dbus.Container
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

/**
 * The Linux desktop's accent colour, from the settings portal's `org.freedesktop.appearance` `accent-color` (GNOME 47
 * and KDE Plasma 6 publish it), for Settings › Accent › System. Read once, off the main thread, at launch; a desktop
 * without one leaves [SystemAccent] empty and the app on blue.
 */
internal object LinuxSystemAccent {
    fun start() {
        if (System.getProperty("os.name") != "Linux") return
        thread(name = "kyllene-system-accent", isDaemon = true) {
            read()?.let { SystemAccent.color = Color(it) }
        }
    }

    private fun read(): Int? = try {
        Class.forName("com.sun.security.auth.module.UnixSystem")
        val builder = DBusConnectionBuilder.forSessionBus()
        builder.withShared(false).transportConfig().withTimeout(1_500)
        builder.build().use { bus ->
            val daemon = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            val owner = try { daemon.GetNameOwner(NAME) } catch (_: Exception) {
                try { daemon.StartServiceByName(NAME, UInt32(0)); daemon.GetNameOwner(NAME) } catch (_: Exception) { null }
            }
            owner?.let { argb(bus.getRemoteObject(it, PATH, SettingsPortal::class.java).Read("org.freedesktop.appearance", "accent-color")) }
        }
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }

    /** The portal's `(ddd)` of sRGB components in 0..1, perhaps wrapped in variants, as opaque ARGB; null otherwise. */
    internal fun argb(value: Any?): Int? {
        var inner = value
        while (inner is Variant<*>) inner = inner.value
        val parts = when (inner) {
            is List<*> -> inner
            is Array<*> -> inner.toList()
            is Container -> inner.parameters.toList()
            else -> return null
        }
        if (parts.size != 3) return null
        val rgb = parts.map { part ->
            var c = part
            while (c is Variant<*>) c = c.value
            val n = (c as? Number)?.toDouble() ?: return null
            if (!n.isFinite() || n !in 0.0..1.0) return null
            (n * 255.0 + 0.5).toInt()
        }
        return (0xFF shl 24) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]
    }

    private const val NAME = "org.freedesktop.portal.Desktop"
    private const val PATH = "/org/freedesktop/portal/desktop"
}
