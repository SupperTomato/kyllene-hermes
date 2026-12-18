package dev.hermeskotlin.core.storage

import java.io.File

/** The desktop app's own folder: %APPDATA%\Luna, ~/Library/Application Support/Luna, or $XDG_DATA_HOME/luna. */
val appDataDir: File by lazy {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val home = System.getProperty("user.home")
    val dir = when {
        os.startsWith("windows") -> File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "Luna")
        os.startsWith("mac") -> File(home, "Library/Application Support/Luna")
        else -> File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "luna")
    }
    dir.apply { mkdirs() }
}
