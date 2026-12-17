package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.phone.tools3.PhoneActionTiles
import dev.hermeskotlin.core.replycards.ReplyChoices
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Whether the newest reply's offered answers show as reply choices: it's finished, nothing ran since, the agent's own
 * question card isn't open, and the reply has no phone-action tiles (those are its buttons then).
 */
internal fun replyChoicesShown(
    on: Boolean,
    last: Boolean,
    streaming: Boolean,
    host: ReplyCardsHost?,
    hasTiles: Boolean,
): Boolean = on && last && !streaming && host != null && host.send != null && !host.questionOpen && !host.running && !hasTiles

/** The reply's offered answers as buttons; a tap sends that button's text as the user's message, once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReplyChoicesRow(message: ChatMessage.Assistant, last: Boolean) {
    val settings = LocalAppSettings.current
    val host = LocalReplyCardsHost.current
    val tilesOn = settings.phoneTools3.actionTiles
    val hasTiles = remember(message.text, tilesOn) { tilesOn && PhoneActionTiles.find(message.text).tiles.isNotEmpty() }
    if (!replyChoicesShown(settings.replyCards.replyChoices, last, message.streaming, host, hasTiles)) return
    val offer = remember(message.text) { runCatching { ReplyChoices.parse(message.text) }.getOrNull() } ?: return
    var sent by rememberSaveable(message.key) { mutableStateOf(false) }
    if (sent) return
    val send = host?.send ?: return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(Res.string.rcards_choices_hint),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            offer.choices.forEach { choice ->
                ReplyChoiceButton(choice.text) {
                    sent = true
                    send(choice.text)
                }
            }
        }
    }
}

/** One choice: the exact words that will be sent, wrapping when long. */
@Composable
private fun ReplyChoiceButton(words: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Row(
        Modifier
            .widthIn(max = 320.dp)
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(Theme[colors][surface2])
            .border(1.dp, Theme[colors][stroke], shape)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.CornerDownRight, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(13.dp))
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
