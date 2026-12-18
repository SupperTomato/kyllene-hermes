package dev.hermeskotlin.ui.botscreen

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What the viewer page tells the app about the stream it was opened for (Giton22/kyllene PR #319, MIT). */
sealed interface BotScreenViewerEvent {
    /** The screen shows. */
    data object Connected : BotScreenViewerEvent

    /** It couldn't be opened or it dropped; [reason] is the page's code (`refused`, `closed`, `too-old`...). */
    data class Failed(val reason: String?) : BotScreenViewerEvent

    /** The stream closed cleanly. */
    data object Closed : BotScreenViewerEvent

    /** A pinch zoomed the view: [factor] is how much bigger the screen is than the page (1 = all of it). */
    data class Zoomed(val factor: Float) : BotScreenViewerEvent
}

/** What the app can ask of the viewer page it opened (`window.lunaBotScreen`). */
interface BotScreenViewerHandle {
    /** Whether the user may drive the screen. The gateway has the last word; this keeps the page honest. */
    fun viewOnly(value: Boolean)

    /** A key on the bot's screen, down or up. */
    fun key(keysym: Int, down: Boolean)

    /** Puts [text] on the bot's clipboard and presses Ctrl+V there. */
    fun paste(text: String)

    /** How much of the screen to look at: 1 is all of it, 8 eight times closer. */
    fun setZoom(factor: Float)

    /** Closes the stream cleanly (the gateway then hands back a screen this viewer held). */
    fun disconnect()
}

/** Where the page asks the app how the stream is doing. */
internal const val BOT_SCREEN_ADDRESS = "luna-screen://bot"

/** The page's file name, in the Android assets and the desktop's resources (vendor/bot-screen-viewer/dist). */
internal const val BOT_SCREEN_PAGE = "bot-screen-viewer.html"

/**
 * What a `luna-screen://bot?...` address says, or null for anything else. The page may only say how the stream is
 * doing: a state and, with a failure, one of a few codes, so nothing has to be decoded beyond a number.
 */
fun botScreenEvent(url: String): BotScreenViewerEvent? {
    if (!url.startsWith(BOT_SCREEN_ADDRESS)) return null
    val parts = url.substringAfter('?', "").split('&').mapNotNull { part ->
        part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
    }.toMap()
    return when (parts["state"]) {
        "connected" -> BotScreenViewerEvent.Connected
        "closed" -> BotScreenViewerEvent.Closed
        "failed" -> BotScreenViewerEvent.Failed(parts["reason"]?.takeIf { code -> code.all { it.isLetterOrDigit() || it == '-' } })
        "zoom" -> parts["zoom"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.let { BotScreenViewerEvent.Zoomed(it) }
        else -> null
    }
}

/** The event, if it is about the stream in hand: a viewer that was replaced says nothing about this one. */
fun botScreenEventAbout(stream: String, current: String, event: BotScreenViewerEvent): BotScreenViewerEvent? =
    if (stream == current) event else null

/** The page's address after its file: the stream and whether the user may drive it, in the fragment. */
internal fun botScreenFragment(streamUrl: String, viewOnly: Boolean, encode: (String) -> String): String =
    "#ws=" + encode(streamUrl) + "&viewOnly=" + if (viewOnly) "1" else "0"

/** The JavaScript that asks the page for one thing; the arguments are numbers, booleans or a quoted string. */
internal fun botScreenScript(call: String): String = "window.lunaBotScreen && window.lunaBotScreen.$call"

/** [text] as a JavaScript string literal, safe inside a script: quotes, backslashes, line breaks and `<` escaped. */
internal fun botScreenJsString(text: String): String = buildString {
    append('"')
    for (ch in text) when {
        ch == '"' -> append("\\\"")
        ch == '\\' -> append("\\\\")
        ch == '\n' -> append("\\n")
        ch == '\r' -> append("\\r")
        ch == '<' || ch == '>' || ch == '&' || ch == '\u2028' || ch == '\u2029' || ch.code < 0x20 ->
            append("\\u").append(ch.code.toString(16).padStart(4, '0'))
        else -> append(ch)
    }
    append('"')
}

/** A [BotScreenViewerHandle] that runs each request as a script in the page through [run]. */
internal class BotScreenScriptHandle(private val run: (String) -> Unit) : BotScreenViewerHandle {
    override fun viewOnly(value: Boolean) = run(botScreenScript("setViewOnly($value)"))
    override fun key(keysym: Int, down: Boolean) = run(botScreenScript("sendKey($keysym, $down)"))
    override fun paste(text: String) = run(botScreenScript("paste(${botScreenJsString(text)})"))
    override fun setZoom(factor: Float) = run(botScreenScript("setZoom($factor)"))
    override fun disconnect() = run(botScreenScript("disconnect()"))
}

/**
 * The bot's screen, drawn by a browser: the app's own page (vendor/bot-screen-viewer) from a `file:` address, so it has
 * no web origin, which is what the gateway accepts for a display stream. The page opens the stream itself; the app
 * hands it the address with the single-use ticket and nothing else. On Android a WebView, on the desktop the app's
 * Chromium. Kept apart from the pane so another host (a docked browser workspace) can draw it too.
 */
@Composable
expect fun BotScreenViewer(
    streamUrl: String,
    viewOnly: Boolean,
    onHandle: (BotScreenViewerHandle) -> Unit,
    onEvent: (BotScreenViewerEvent) -> Unit,
    modifier: Modifier = Modifier,
)
