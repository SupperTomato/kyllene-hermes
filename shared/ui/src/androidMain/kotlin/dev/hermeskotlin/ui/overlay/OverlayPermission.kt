package dev.hermeskotlin.ui.overlay

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * "Display over other apps", the one permission every window Kyllene floats over other apps needs (the voice-chat
 * bubble, the pet): whether it's granted, and the system page that grants it. Asked for only when such a window is
 * turned on.
 */
object OverlayPermission {
    fun granted(context: Context): Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    /** Opens the system's page for this app's permission (the list of apps, where the phone has no page per app). */
    fun ask(context: Context) {
        val page = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(page)
        } catch (_: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
