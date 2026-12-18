package dev.hermeskotlin.ui.chatextras4

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.LocalReplyLinkRouter
import dev.hermeskotlin.designsystem.components.LocalReplyMarkdownOptions
import dev.hermeskotlin.designsystem.components.ReplyCommandLinks
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/**
 * The open chat's command links (chatextras4): replies link the catalogue's commands ([ReplyCommandLinks]), and a tap
 * goes to [ChatExtras4.tapCommand]; every other in-app link still goes where it went.
 */
@Composable
fun chatextras4ReplyLocals(chat: ChatExtras4Chat): Array<ProvidedValue<*>> {
    val extras = chat.extras ?: return emptyArray()
    val catalog by extras.commands.collectAsStateWithLifecycle()
    val options = LocalReplyMarkdownOptions.current
    val names = remember(catalog) { catalog?.let(::commandNamesOf).orEmpty() }
    val parent = LocalReplyLinkRouter.current
    val router: (String) -> Unit = remember(parent, extras) {
        { uri -> ReplyCommandLinks.commandOf(uri)?.let(extras::tapCommand) ?: parent?.invoke(uri) }
    }
    return arrayOf(
        LocalReplyMarkdownOptions provides if (names.isEmpty()) options else options.copy(commandNames = names),
        LocalReplyLinkRouter provides router,
    )
}

/** Reads the chat's commands when it connects, and follows a `/restart` through the reconnect. */
@Composable
internal fun ChatExtras4CommandEffects(chat: ChatExtras4Chat) {
    val extras = chat.extras ?: return
    val connected = chat.connected
    LaunchedEffect(extras, connected, chat.storedSessionId) {
        extras.onConnection(connected)
        if (connected && extras.commands.value == null) extras.loadCommands()
    }
    val restart by extras.restart.collectAsStateWithLifecycle()
    LaunchedEffect(restart?.back) {
        if (restart?.back == true) {
            delay(6_000)
            extras.dismissRestart()
        }
    }
}

/** The question a tapped command raised. */
@Composable
internal fun CommandAskDialog(chat: ChatExtras4Chat) {
    val extras = chat.extras ?: return
    val ask by extras.commandAsk.collectAsStateWithLifecycle()
    val shown = ask ?: return
    val (title, body, yes) = when (shown) {
        is CommandAsk.ReplaceDraft -> Triple(
            stringResource(Res.string.cx4_cmd_replace_title),
            stringResource(Res.string.cx4_cmd_replace_body, shown.line),
            stringResource(Res.string.cx4_cmd_replace_yes),
        )
        is CommandAsk.Unavailable -> Triple(shown.line, shown.message, null)
        CommandAsk.Restart -> Triple(
            stringResource(Res.string.cx4_cmd_restart_title),
            stringResource(Res.string.cx4_cmd_restart_body),
            stringResource(Res.string.cx4_cmd_restart_yes),
        )
    }
    Dialog(
        visible = true,
        onDismissRequest = { extras.answerCommand(false) },
        title = title,
        message = body,
        actions = {
            Button(
                stringResource(if (yes == null) Res.string.cx4_cmd_ok else Res.string.common_cancel),
                onClick = { extras.answerCommand(false) },
                variant = if (yes == null) ButtonVariant.Primary else ButtonVariant.Ghost,
            )
            if (yes != null) Button(yes, onClick = { extras.answerCommand(true) })
        },
    )
}

/**
 * The composer's styling with a known leading command marked (accent, bold, on a soft badge): [base] (the Markdown
 * styling, or null) first. Display only; the text is unchanged.
 */
@Composable
fun chatextras4ComposerStyle(base: OutputTransformation?): OutputTransformation? {
    val chat = LocalChatExtras4Chat.current ?: return base
    val extras = chat.extras ?: return base
    val catalog by extras.commands.collectAsStateWithLifecycle()
    val read = catalog ?: return base
    val ink = Theme[colors][accentText]
    val badge = Theme[colors][accentSoft]
    return remember(base, read, ink, badge) { CommandStyle(base, commandNamesOf(read), ink, badge) }
}

internal class CommandStyle(
    private val base: OutputTransformation?,
    private val names: Set<String>,
    private val ink: Color,
    private val badge: Color,
) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        base?.run { transformOutput() }
        val range = commandToken(asCharSequence(), names) ?: return
        addStyle(SpanStyle(color = ink, fontWeight = FontWeight.SemiBold, background = badge), range.first, range.last + 1)
    }
}

/** Where the leading `/name` of [text] is, when [names] or this app knows it; null for prose and paths. */
fun commandToken(text: CharSequence, names: Set<String>): IntRange? {
    if (text.isEmpty() || text[0] != '/') return null
    var end = 1
    while (end < text.length && !text[end].isWhitespace()) end++
    val name = text.substring(1, end)
    if (name.isEmpty() || '/' in name) return null
    if (name.lowercase() !in names && !isKnownCommand(name, null)) return null
    return 0 until end
}
