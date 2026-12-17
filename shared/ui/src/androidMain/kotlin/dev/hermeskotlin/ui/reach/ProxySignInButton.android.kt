package dev.hermeskotlin.ui.reach

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.reach.ReachProxySignIn
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** How long the proxy's login page may stay open before the app closes it. */
private const val PROXY_SIGN_IN_MILLIS = 5 * 60_000L

@Composable
internal actual fun ReachProxySignInButton(gateway: String, onDone: () -> Unit) {
    val signIn = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ReachProxySignIn>() }.getOrNull() } ?: return
    var open by remember { mutableStateOf(false) }
    Button(
        stringResource(Res.string.reach_proxy_sign_in),
        onClick = { open = true },
        variant = ButtonVariant.Secondary,
        size = ButtonSize.Small,
        leadingIcon = Lucide.KeyRound,
    )
    if (open) {
        ProxySignInDialog(gateway, signIn, onClose = { open = false }, onSignedIn = {
            open = false
            onDone()
        })
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ProxySignInDialog(gateway: String, signIn: ReachProxySignIn, onClose: () -> Unit, onSignedIn: () -> Unit) {
    var where by remember { mutableStateOf(gateway.substringAfter("://").substringBefore('/')) }
    val scope = rememberCoroutineScope()
    // Time-limited: a page left open is closed, not left signed in to nothing.
    LaunchedEffect(Unit) {
        delay(PROXY_SIGN_IN_MILLIS)
        onClose()
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Theme[colors][background]).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The page's own host, always in sight: the user sees where they are typing their password.
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.reach_proxy_sign_in), style = Theme[typography][body], color = Theme[colors][text])
                    Text(where, style = Theme[typography][caption], color = Theme[colors][textSecondary])
                }
                Button(stringResource(Res.string.reach_close), onClick = onClose, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        CookieManager.getInstance().setAcceptCookie(true)
                        webViewClient = object : WebViewClient() {
                            // Web pages only: no intents, files or other schemes from the login page.
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val scheme = request.url.scheme?.lowercase()
                                return scheme != "https" && scheme != "http"
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                url?.let { where = it.substringAfter("://").substringBefore('/') }
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                if (url == null || !signIn.isGateway(gateway, url)) return
                                val cookies = CookieManager.getInstance().getCookie(url)
                                if (cookies.isNullOrBlank()) return
                                CookieManager.getInstance().flush()
                                scope.launch {
                                    if (signIn.keep(gateway, cookies) > 0) onSignedIn()
                                }
                            }
                        }
                        loadUrl(gateway)
                    }
                },
                onRelease = { it.destroy() },
            )
        }
    }
}
