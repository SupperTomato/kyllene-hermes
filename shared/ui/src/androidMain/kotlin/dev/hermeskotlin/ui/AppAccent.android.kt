package dev.hermeskotlin.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** Material You's primary accent (Android 12 and later); a new wallpaper's colours come with a configuration change. */
@Composable
internal actual fun platformSystemAccent(): Color? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null
        else runCatching { Color(context.getColor(android.R.color.system_accent1_500)) }.getOrNull()
    }
}
