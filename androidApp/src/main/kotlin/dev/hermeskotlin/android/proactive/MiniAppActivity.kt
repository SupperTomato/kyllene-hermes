package dev.hermeskotlin.android.proactive

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.proactive.MINI_APP_MAX_TEXT
import dev.hermeskotlin.core.proactive.MINI_APP_MAX_VIBRATE_MS
import dev.hermeskotlin.core.proactive.ProactiveMiniApp
import dev.hermeskotlin.core.proactive.ProactiveMiniAppStore
import dev.hermeskotlin.core.proactive.ProactiveModel
import dev.hermeskotlin.core.proactive.ProactiveWriter
import dev.hermeskotlin.ui.voice.VoiceController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import org.koin.android.ext.android.getKoin
import java.io.ByteArrayInputStream

/**
 * A saved mini-app, full screen, in a WebView locked down for code the agent wrote: no file or content access, no
 * cookies across sites, no navigation away, its own origin (so its storage is its own), and no network at all unless
 * the user allowed it for this app; even then the saved gateways' hosts are refused. The page never gets the app's
 * sign-in, cookies, gateway address or files. Its script may only ask the bot (confirmed the first time per app, each
 * question a paid model turn), speak, show a toast and vibrate, through [MiniAppBridge].
 */
class MiniAppActivity : ComponentActivity() {
    private var web: WebView? = null
    private lateinit var app: ProactiveMiniApp
    private var blockedHosts: Set<String> = emptySet()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_ID)
        val koin = getKoin()
        val store = koin.getOrNull<ProactiveMiniAppStore>()
        if (id == null || store == null) return finish()
        lifecycleScope.launch {
            val found = store.get(id)
            val html = found?.let { store.html(it) }
            if (found == null || html == null) {
                Toast.makeText(this@MiniAppActivity, R.string.proactive_app_missing, Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            app = found
            title = found.title
            blockedHosts = runCatching { koin.get<GatewayRepository>().all().gateways.mapNotNull { hostOf(it.url) } }.getOrDefault(emptyList()).toSet()
            show(html)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun show(html: String) {
        val view = WebView(this)
        web = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            blockNetworkLoads = !app.network
            cacheMode = if (app.network) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_CACHE_ONLY
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        view.webViewClient = object : WebViewClient() {
            // Nothing navigates the app away: a link to elsewhere is the agent's page leaving its box.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.toString().startsWith(baseUrl())) return null
                val refused = !app.network || url.scheme !in setOf("http", "https") || url.host?.lowercase() in blockedHosts
                return if (refused) REFUSED() else null
            }
        }
        view.addJavascriptInterface(MiniAppBridge(this), BRIDGE)
        view.loadDataWithBaseURL(baseUrl(), withShim(html), "text/html", "utf-8", null)
        setContentView(view)
    }

    /** Each app's own origin, so what it keeps in its storage is its own and nothing of the app's matches it. */
    private fun baseUrl() = "https://${app.id}.$ORIGIN_SUFFIX/"

    override fun onDestroy() {
        web?.apply {
            removeJavascriptInterface(BRIDGE)
            destroy()
        }
        web = null
        speaker?.stopReading()
        super.onDestroy()
    }

    /** Hands [id]'s answer (or failure) back to the page's promise. */
    internal fun reply(id: Int, text: String?) = runOnUiThread {
        val value = text?.let { JsonPrimitive(it).toString() } ?: "null"
        web?.evaluateJavascript("window.__lunaReply && window.__lunaReply($id, $value)", null)
    }

    /** The app asking the bot [prompt]: allowed once per app, then each question is one hidden, paid turn. */
    internal fun ask(id: Int, prompt: String) {
        lifecycleScope.launch {
            if (!app.askAllowed && !confirmAsk()) return@launch reply(id, null)
            val store = getKoin().getOrNull<ProactiveMiniAppStore>()
            if (!app.askAllowed) store?.update(app.id) { it.copy(askAllowed = true) }?.let { app = it }
            val writer = getKoin().getOrNull<ProactiveWriter>() ?: return@launch reply(id, null)
            reply(id, writer.write(app.profile, prompt.take(MINI_APP_MAX_TEXT), ProactiveModel(null, null)))
        }
    }

    private suspend fun confirmAsk(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.proactive_app_ask_title, app.title))
            .setMessage(R.string.proactive_app_ask_detail)
            .setPositiveButton(R.string.proactive_app_ask_allow) { _, _ -> answer.complete(true) }
            .setNegativeButton(R.string.proactive_app_ask_deny) { _, _ -> answer.complete(false) }
            .setOnCancelListener { answer.complete(false) }
            .show()
        return answer.await()
    }

    private var speaker: VoiceController? = null

    /** Reads [text] aloud through the app's read-aloud path, with the gateway the app is connected to. */
    internal fun speak(text: String) = runOnUiThread {
        val koin = getKoin()
        val connected = koin.getOrNull<GatewayConnection>()?.state?.value as? ConnectionState.Connected
        if (connected == null) {
            Toast.makeText(this, text.take(MINI_APP_MAX_TEXT), Toast.LENGTH_LONG).show()
            return@runOnUiThread
        }
        val voice = speaker ?: runCatching {
            VoiceController(koin.get(), koin.get(), koin.get(), lifecycleScope, koin.get<CoroutineScope>(), deviceDictation = koin.getOrNull())
        }.getOrNull()?.also { speaker = it }
        voice?.readAloud("mini-app:${app.id}", text.take(MINI_APP_MAX_TEXT), connected.gateway, app.profile)
    }

    internal fun toast(text: String) = runOnUiThread { Toast.makeText(this, text.take(200), Toast.LENGTH_SHORT).show() }

    internal fun vibrate(ms: Long) = runOnUiThread {
        val length = ms.coerceIn(1, MINI_APP_MAX_VIBRATE_MS)
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(length, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    companion object {
        const val EXTRA_ID = "dev.hermeskotlin.miniapp.ID"
        private const val BRIDGE = "LunaBridge"
        private const val ORIGIN_SUFFIX = "miniapp.invalid"

        @Suppress("FunctionName")
        private fun REFUSED() = WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

        fun intent(context: Context, id: String): Intent = Intent(context, MiniAppActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            // One recents entry per app: documents are told apart by their data, not their extras.
            .setData(android.net.Uri.parse("luna-miniapp:$id"))
            .putExtra(EXTRA_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)

        private fun hostOf(url: String): String? = runCatching { android.net.Uri.parse(url).host?.lowercase() }.getOrNull()

        /**
         * The page's side of the bridge, first in the document: `Luna.ask(prompt)` (a promise of the answer, or
         * null), `Luna.speak(text)`, `Luna.toast(text)` and `Luna.vibrate(ms)`; nothing else is reachable. The
         * same object is also `window.Kyllene`, the name pages written for the app before Luna use.
         */
        internal val SHIM = """
<script>(function(){var b=window.$BRIDGE;if(!b)return;var n=0,w={};
window.__lunaReply=function(i,v){var r=w[i];delete w[i];if(r)r(v);};
var api={ask:function(p){return new Promise(function(r){var i=++n;w[i]=r;b.ask(i,String(p));});},
speak:function(t){b.speak(String(t));},toast:function(t){b.toast(String(t));},vibrate:function(ms){b.vibrate(Number(ms)||0);}};
Object.freeze(api);Object.defineProperty(window,'Luna',{value:api,writable:false});Object.defineProperty(window,'Kyllene',{value:api,writable:false});})();</script>
""".trim()

        /** [html] with the bridge's page side placed before anything else runs in it. */
        internal fun withShim(html: String): String {
            val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
            if (head != null) return html.substring(0, head.range.last + 1) + SHIM + html.substring(head.range.last + 1)
            val tag = Regex("<html[^>]*>", RegexOption.IGNORE_CASE).find(html)
            if (tag != null) return html.substring(0, tag.range.last + 1) + SHIM + html.substring(tag.range.last + 1)
            return SHIM + html
        }
    }
}

/** What the page's script may call; every argument is checked and cut to size here, on the way in. */
internal class MiniAppBridge(private val activity: MiniAppActivity) {
    @JavascriptInterface
    fun ask(id: Int, prompt: String?) = activity.ask(id, prompt.orEmpty())

    @JavascriptInterface
    fun speak(text: String?) {
        text?.takeIf { it.isNotBlank() }?.let(activity::speak)
    }

    @JavascriptInterface
    fun toast(text: String?) {
        text?.takeIf { it.isNotBlank() }?.let(activity::toast)
    }

    @JavascriptInterface
    fun vibrate(ms: Double) = activity.vibrate(ms.toLong())
}
