package dev.hermeskotlin.desktop.web

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.ui.botscreen.BotScreenScriptHandleFactory
import dev.hermeskotlin.ui.botscreen.BotScreenViewerEvent
import dev.hermeskotlin.ui.botscreen.BotScreenViewerHandle
import dev.hermeskotlin.ui.botscreen.DesktopBotScreenWeb
import dev.hermeskotlin.ui.botscreen.botScreenEvent
import dev.hermeskotlin.ui.botscreen.botScreenEventAbout
import dev.hermeskotlin.ui.botscreen.botScreenPageAddress
import dev.hermeskotlin.ui.botscreen.botScreenViewerPage
import org.cef.CefApp
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.network.CefRequest
import java.io.File

/**
 * A bot's screen in the Chromium JetBrains Runtime carries (Giton22/kyllene PR #319's desktop viewer, MIT). The page is
 * written to a temporary file, since the gateway takes a display stream only from a page without a web origin and a
 * `file:` address is the one Chromium gives; the file goes when the viewer does. It reaches the gateway as every
 * other page here does: only gateways saved when Chromium started.
 */
internal class JcefBotScreenWeb(private val gateways: GatewayRepository) : DesktopBotScreenWeb {

    private sealed interface Browser {
        data object Starting : Browser
        data class Ready(val app: CefApp) : Browser
        data object Failed : Browser
    }

    @Composable
    override fun BotScreenPage(
        streamUrl: String,
        viewOnly: Boolean,
        onHandle: (BotScreenViewerHandle) -> Unit,
        onEvent: (BotScreenViewerEvent) -> Unit,
        modifier: Modifier,
    ) {
        val event by rememberUpdatedState(onEvent)
        val handle by rememberUpdatedState(onHandle)
        // Chromium takes a moment to start; still starting isn't a failure.
        val browser by produceState<Browser>(Browser.Starting) {
            val saved = gateways.all().gateways.map { it.url }
            val app = Jcef.app { saved }
            value = if (app == null) Browser.Failed else Browser.Ready(app)
        }
        val state = browser
        if (state == Browser.Failed) LaunchedEffect(Unit) { event(BotScreenViewerEvent.Failed("no-browser")) }
        if (state !is Browser.Ready) {
            Box(modifier)
            return
        }
        val current = rememberUpdatedState(streamUrl)
        val client = remember(state.app, streamUrl) {
            state.app.createClient().apply {
                addRequestHandler(object : CefRequestHandlerAdapter() {
                    override fun onBeforeBrowse(browser: CefBrowser, frame: CefFrame, request: CefRequest, userGesture: Boolean, isRedirect: Boolean): Boolean {
                        val url = request.url.orEmpty()
                        botScreenEvent(url)?.let { answer ->
                            botScreenEventAbout(streamUrl, current.value, answer)?.let { event(it) }
                            return true
                        }
                        // The page goes nowhere else.
                        return !url.startsWith("file:")
                    }
                })
            }
        }
        val file = remember(streamUrl) {
            val text = botScreenViewerPage()
            if (text == null) null else File.createTempFile("luna-bot-screen", ".html").apply {
                deleteOnExit()
                writeText(text)
            }
        }
        if (file == null) {
            LaunchedEffect(Unit) { event(BotScreenViewerEvent.Failed("no-page")) }
            Box(modifier)
            return
        }
        DisposableEffect(client, file) {
            onDispose {
                client.dispose()
                file.delete()
            }
        }
        val page = remember(client, file) { OffscreenBrowser(client, botScreenPageAddress(file, streamUrl, viewOnly), transparent = false) }
        LaunchedEffect(page) {
            handle(BotScreenScriptHandleFactory.of { script -> page.browser.executeJavaScript(script, page.browser.url ?: "", 0) })
        }
        BrowserSurface(page, modifier)
    }
}
