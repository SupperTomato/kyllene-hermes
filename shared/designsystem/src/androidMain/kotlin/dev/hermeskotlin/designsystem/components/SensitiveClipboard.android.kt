package dev.hermeskotlin.designsystem.components

import android.content.ClipData
import android.os.PersistableBundle
import androidx.compose.ui.platform.ClipEntry

/** `ClipDescription.EXTRA_IS_SENSITIVE`'s name; older Androids ignore it, and some keyboards read it anyway. */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

actual fun sensitiveTextClipEntry(text: String): ClipEntry {
    val clip = ClipData.newPlainText("", text)
    clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    return ClipEntry(clip)
}
