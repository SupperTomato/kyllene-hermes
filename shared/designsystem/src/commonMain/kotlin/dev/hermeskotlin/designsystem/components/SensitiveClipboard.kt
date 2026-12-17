package dev.hermeskotlin.designsystem.components

import androidx.compose.ui.platform.ClipEntry

/**
 * A plain-text clipboard entry marked sensitive (a key, a password): Android 13 and later keep it out of the
 * clipboard's preview and the keyboard's suggestions (`ClipDescription.EXTRA_IS_SENSITIVE`). Elsewhere it's plain text.
 */
expect fun sensitiveTextClipEntry(text: String): ClipEntry
