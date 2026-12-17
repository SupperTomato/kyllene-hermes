package dev.hermeskotlin.ui.bedside

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun BedsideBrightness(dim: Boolean) {
    val context = LocalContext.current
    DisposableEffect(context, dim) {
        val window = context.bedsideActivity()?.window
        if (!dim || window == null) return@DisposableEffect onDispose {}
        val before = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = BEDSIDE_NIGHT_BRIGHTNESS }
        onDispose {
            window.attributes = window.attributes.apply {
                screenBrightness = if (before == BEDSIDE_NIGHT_BRIGHTNESS) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else before
            }
        }
    }
}

/** The window's brightness at night: near the bottom of the panel's range, still readable in the dark. */
private const val BEDSIDE_NIGHT_BRIGHTNESS = 0.02f

private tailrec fun Context.bedsideActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.bedsideActivity()
    else -> null
}
