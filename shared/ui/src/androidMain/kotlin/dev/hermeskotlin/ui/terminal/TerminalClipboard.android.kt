package dev.hermeskotlin.ui.terminal

import androidx.compose.ui.platform.ClipEntry

internal actual fun terminalClipText(entry: ClipEntry?): String? {
    val clip = entry?.clipData ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).text?.toString()
}
