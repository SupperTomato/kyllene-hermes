package dev.hermeskotlin.ui.botscreen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import org.koin.compose.getKoin

/**
 * The browser the desktop app lends the bot's screen: the Chromium JetBrains Runtime carries (desktopApp
 * `JcefBotScreenWeb`). Kept apart from `DesktopWeb` so its fakes in tests needn't draw a screen.
 */
interface DesktopBotScreenWeb {
    @Composable
    fun BotScreenPage(
        streamUrl: String,
        viewOnly: Boolean,
        onHandle: (BotScreenViewerHandle) -> Unit,
        onEvent: (BotScreenViewerEvent) -> Unit,
        modifier: Modifier,
    )
}

/** The page's text, from the desktop's resources (vendor/bot-screen-viewer/dist), or null when it isn't packaged. */
fun botScreenViewerPage(): String? =
    DesktopBotScreenWeb::class.java.getResourceAsStream("/$BOT_SCREEN_PAGE")?.use { it.readBytes().decodeToString() }

/** The bot's screen in the app's own browser; without one (another JDK), the pane is told so. */
@Composable
actual fun BotScreenViewer(
    streamUrl: String,
    viewOnly: Boolean,
    onHandle: (BotScreenViewerHandle) -> Unit,
    onEvent: (BotScreenViewerEvent) -> Unit,
    modifier: Modifier,
) {
    val koin = getKoin()
    val web = remember(koin) { koin.getOrNull<DesktopBotScreenWeb>() }
    LaunchedEffect(web) {
        if (web == null) onEvent(BotScreenViewerEvent.Failed(BOT_SCREEN_NO_BROWSER))
    }
    web?.BotScreenPage(streamUrl, viewOnly, onHandle, onEvent, modifier)
}

/** The reason code for a desktop with no browser to draw the screen in. */
internal const val BOT_SCREEN_NO_BROWSER = "no-browser"

/** Hands the desktop's browser a [BotScreenViewerHandle] that runs each request as a script in the page. */
object BotScreenScriptHandleFactory {
    fun of(run: (String) -> Unit): BotScreenViewerHandle = BotScreenScriptHandle(run)
}

/** The page's address in [file], with the stream and whether the user may drive it in the fragment. */
fun botScreenPageAddress(file: java.io.File, streamUrl: String, viewOnly: Boolean): String =
    "file://" + file.absolutePath + botScreenFragment(streamUrl, viewOnly) { java.net.URLEncoder.encode(it, "UTF-8") }
