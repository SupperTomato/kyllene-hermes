package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Shuffle
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.AnsweringModel
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.activeModelFallback
import dev.hermeskotlin.core.chat.answeringModels
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Which models answered the open chat: the ones the gateway named for each reply watched on this device, and a
 * fallback serving the chat now ([fallbackNow], with its model when the gateway's line named it, else "").
 */
data class UsageAnswering(val models: List<AnsweringModel> = emptyList(), val fallbackNow: String? = null)

internal fun usageAnswering(chat: ChatSession?): UsageAnswering {
    val state = chat?.state?.value ?: return UsageAnswering()
    return UsageAnswering(state.answeringModels(), state.activeModelFallback?.let { it.model.orEmpty() })
}

/** The usage sheet's "Answered by" rows; nothing when no reply here was watched live. */
@Composable
internal fun UsageAnsweredBy(answering: UsageAnswering) {
    if (answering.models.isEmpty() && answering.fallbackNow == null) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(Res.string.models_usage_answered_by),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            modifier = Modifier.semantics { heading() },
        )
        answering.fallbackNow?.let { model ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                UnstyledIcon(Lucide.Shuffle, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.size(14.dp))
                Text(
                    if (model.isEmpty()) stringResource(Res.string.models_usage_fallback_now_unnamed)
                    else stringResource(Res.string.models_usage_fallback_now, model),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][warning],
                )
            }
        }
        for (row in answering.models) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    row.model,
                    style = Theme[typography][code],
                    color = if (row.fallback) Theme[colors][warning] else Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (row.fallback) {
                    Text(stringResource(Res.string.models_usage_fallback_tag), style = Theme[typography][caption], color = Theme[colors][warning])
                }
                Text(
                    pluralStringResource(Res.plurals.models_usage_replies, row.replies, row.replies),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                )
            }
        }
    }
}
