package dev.hermeskotlin.ui.settings

internal actual val appDesktopOnLinux: Boolean = System.getProperty("os.name") == "Linux"
