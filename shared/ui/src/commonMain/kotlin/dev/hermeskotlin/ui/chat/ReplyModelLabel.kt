package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Shuffle
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The model that wrote a reply watched live, as the gateway named it when the turn ended (`usage.model`), under the
 * reply; marked when a fallback model wrote it instead of the chat's own. Replies read back from the transcript carry
 * no model, so they show nothing rather than a guess.
 */
@Composable
internal fun ReplyModelLabel(message: ChatMessage.Assistant, modifier: Modifier = Modifier) {
    AnsweredByLine(message, modifier)
    // Another model's answer to the same question, when one was asked for (ReplyModelActions.kt).
    ReplyComparisonCard(message)
}

@Composable
private fun AnsweredByLine(message: ChatMessage.Assistant, modifier: Modifier) {
    val model = message.answeredBy?.takeIf { !message.streaming } ?: return
    val fallback = message.answeredByFallback
    val spoken = stringResource(if (fallback) Res.string.models_usage_reply_fallback else Res.string.models_usage_reply_model, model)
    val tint = if (fallback) Theme[colors][warning] else Theme[colors][textMuted]
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (fallback) UnstyledIcon(Lucide.Shuffle, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        Text(
            if (fallback) spoken else model,
            style = Theme[typography][caption].copy(fontFamily = Theme[typography][code].fontFamily),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
