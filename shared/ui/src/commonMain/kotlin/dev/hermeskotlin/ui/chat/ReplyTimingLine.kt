package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.MESSAGE_AGENT_TOOL
import dev.hermeskotlin.core.chat.elapsedLabel
import dev.hermeskotlin.core.chat.tokenRate
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What a finished reply's turn took, as Hermes Desktop says it under a reply: its steps, the wait for the first token,
 * the speed it wrote at and how long it worked ("3 steps · First token 1.2s · 42.1 tok/s · Worked 14.5s"). Each part
 * shows only when known: a reply read back from the transcript has its length, one watched here has them all.
 * Follows Settings › Show token usage.
 */
@Composable
internal fun ReplyTimingLine(message: ChatMessage.Assistant, modifier: Modifier = Modifier) {
    if (message.streaming || !LocalAppSettings.current.showUsage) return
    val steps = message.tools.count { it.name != MESSAGE_AGENT_TOOL }
    val parts = listOfNotNull(
        if (steps > 0) pluralStringResource(Res.plurals.chat_reply_steps, steps, steps) else null,
        elapsedLabel(message.firstTokenSeconds)?.let { stringResource(Res.string.chat_reply_first_token, it) },
        message.usage?.let { tokenRate(it.output, message.generationSeconds) },
        elapsedLabel(message.seconds?.takeIf { it > 0 })?.let { stringResource(Res.string.chat_reply_worked, it) },
    )
    // Steps alone repeat what the tools' own line says.
    if (parts.isEmpty() || (parts.size == 1 && steps > 0)) return
    Text(
        parts.joinToString(" · "),
        style = Theme[typography][caption].copy(fontFamily = Theme[typography][code].fontFamily),
        color = Theme[colors][textMuted],
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth(),
    )
}
