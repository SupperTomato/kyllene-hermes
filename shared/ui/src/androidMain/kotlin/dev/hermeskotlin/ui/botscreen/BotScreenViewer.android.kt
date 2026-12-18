package dev.hermeskotlin.ui.botscreen

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The bot's screen in a WebView (Giton22/kyllene PR #319, MIT). The page comes from the app's assets, so it has no web
 * origin of its own: the gateway accepts a display stream to such a page and refuses one from any other site. The page
 * opens the stream and reports by asking for a `luna-screen://` address, which is caught here and goes nowhere. The
 * WebView keeps no history, no cache of the stream and no form data: nothing of the screen is kept.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun BotScreenViewer(
    streamUrl: String,
    viewOnly: Boolean,
    onHandle: (BotScreenViewerHandle) -> Unit,
    onEvent: (BotScreenViewerEvent) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val event by rememberUpdatedState(onEvent)
    val handle by rememberUpdatedState(onHandle)
    val current = rememberUpdatedState(streamUrl)
    // A viewer per stream: what one stream's page says is about that stream.
    val webView = remember(streamUrl) {
        BotScreenWebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            // The page is the app's own file; it needs no other file, no content and no storage.
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            @Suppress("DEPRECATION")
            settings.saveFormData = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            // A drag moves the picture: the browser may not take the swipe for itself.
            overScrollMode = View.OVER_SCROLL_NEVER
            // The page is transparent: the pane's surface shows around the picture.
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    Log.i(TAG, "${message.message()} (${message.lineNumber()})")
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url.toString()
                    val answer = botScreenEvent(url)
                    if (answer != null) {
                        botScreenEventAbout(streamUrl, current.value, answer)?.let { event(it) }
                        return true
                    }
                    // The page goes nowhere else: no link on the bot's screen opens in here.
                    return !url.startsWith("file:///android_asset/$BOT_SCREEN_PAGE")
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    // No history: the browser would take a swipe across the screen for Back.
                    view.clearHistory()
                }

                override fun onPageFinished(view: WebView, url: String) {
                    view.clearHistory()
                }
            }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            // A clean close first, so the gateway knows this viewer left; then the WebView goes.
            webView.evaluateJavascript(botScreenScript("disconnect()"), null)
            webView.stopLoading()
            webView.clearCache(false)
            webView.destroy()
        }
    }
    // The lease isn't in the address: the page is told as it changes, and loading again would spend the ticket twice.
    val address = remember(streamUrl) { "file:///android_asset/$BOT_SCREEN_PAGE" + botScreenFragment(streamUrl, viewOnly, Uri::encode) }
    LaunchedEffect(address) { webView.loadUrl(address) }
    LaunchedEffect(webView) {
        handle(BotScreenScriptHandle { script -> webView.post { webView.evaluateJavascript(script, null) } })
    }
    AndroidView(factory = { webView }, modifier = modifier)
}

private const val TAG = "BotScreen"

/** A WebView that keeps the finger: a drag across the screen is the picture's, and no parent may take it. */
private class BotScreenWebView(context: Context) : WebView(context) {
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        requestDisallowInterceptTouchEvent(true)
        return super.onTouchEvent(event)
    }
}
