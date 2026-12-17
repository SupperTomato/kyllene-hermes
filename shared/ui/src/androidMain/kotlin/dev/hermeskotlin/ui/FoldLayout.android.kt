package dev.hermeskotlin.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/** The fold that crosses this activity's window, from Jetpack WindowManager; null on a phone without one. */
@Composable
internal actual fun rememberFoldHinge(): FoldHinge? {
    val context = LocalContext.current
    val hinges = remember(context) {
        val activity = context.findActivity() ?: return@remember emptyFlow<FoldHinge?>()
        runCatching { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity) }
            .getOrNull()
            ?.map { info -> info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()?.toHinge() }
            ?: emptyFlow<FoldHinge?>()
    }
    return hinges.collectAsState(null).value
}

private fun FoldingFeature.toHinge() = FoldHinge(
    halfOpened = state == FoldingFeature.State.HALF_OPENED,
    horizontal = orientation == FoldingFeature.Orientation.HORIZONTAL,
    left = bounds.left.toFloat(),
    top = bounds.top.toFloat(),
    right = bounds.right.toFloat(),
    bottom = bounds.bottom.toFloat(),
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
