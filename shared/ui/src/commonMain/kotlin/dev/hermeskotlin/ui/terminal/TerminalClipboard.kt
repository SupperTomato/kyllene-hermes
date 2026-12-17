package dev.hermeskotlin.ui.terminal

import androidx.compose.ui.platform.ClipEntry

/** The plain text in [entry], for a paste into the terminal; null when it holds none. */
internal expect fun terminalClipText(entry: ClipEntry?): String?
