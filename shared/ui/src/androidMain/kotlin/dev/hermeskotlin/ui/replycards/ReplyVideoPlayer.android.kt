package dev.hermeskotlin.ui.replycards

import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import dev.hermeskotlin.ui.chat.WIDGET_URL
import dev.hermeskotlin.ui.chat.createWidgetWebView

/**
 * The video's player in the widget viewer's own WebView (no files, storage, popups or permissions), with network
 * allowed for this one card only, because the user pressed Play on it. Gone when the card closes.
 */
@Composable
internal actual fun ReplyVideoPlayer(page: String, name: String, modifier: Modifier): Boolean {
    val context = LocalContext.current
    val view = remember(page) { createWidgetWebView(context, name, { page }, {}, network = true) {} }
    DisposableEffect(view) {
        onDispose { view.stopLoading(); view.destroy() }
    }
    AndroidView(factory = { view }, modifier = modifier, update = { shown: WebView ->
        if (shown.tag !== page) {
            shown.tag = page
            shown.loadUrl(WIDGET_URL)
        }
    })
    return true
}
