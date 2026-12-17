package dev.hermeskotlin.designsystem.components

import androidx.compose.ui.platform.ClipEntry

actual fun sensitiveTextClipEntry(text: String): ClipEntry = plainTextClipEntry(text)
