package dev.hermeskotlin.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource

/*
 * The Android permissions the round-3 tools need, asked for when the user turns the tool on (PhoneToolAccess.android.kt
 * calls these with one line each): the photos for Latest photos (or the ones the user picks, Android 14), the call log,
 * precise location for Wi-Fi names. Calls, texts and emails need nothing until direct calling or texting is chosen.
 */

/** The permissions [tool] still lacks, to ask for together; empty when it has what it needs. */
internal fun tools3Missing(context: Context, tool: PhoneTool): Array<String> {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return when (tool) {
        PhoneTool.Photos -> when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                if (granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) emptyArray()
                else arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                if (granted(Manifest.permission.READ_MEDIA_IMAGES)) emptyArray() else arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) emptyArray() else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        PhoneTool.CallLog -> if (granted(Manifest.permission.READ_CALL_LOG)) emptyArray() else arrayOf(Manifest.permission.READ_CALL_LOG)
        PhoneTool.Wifi -> if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) emptyArray()
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        // Round 4: the Texts tool (Messages4Access.android.kt).
        else -> messages4Missing(context, tool)
    }
}

/** What the page says while [tool] lacks its permission. */
internal fun tools3NeedText(tool: PhoneTool): StringResource? = when (tool) {
    PhoneTool.Photos -> Res.string.pt3_need_photos
    PhoneTool.CallLog -> Res.string.pt3_need_calllog
    PhoneTool.Wifi -> Res.string.pt3_need_wifi
    else -> messages4NeedText(tool)
}
