package dev.hermeskotlin.ui.chatextras4

import dev.hermeskotlin.designsystem.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Scissors
import com.composables.icons.lucide.StepForward
import com.composables.icons.lucide.Timer
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chatextras4.CutShort
import dev.hermeskotlin.core.chatextras4.CutShorts
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Under the newest reply, when its turn was cut short (the reply hit its length limit, or the agent ran out of steps):
 * what happened, a hint at the setting that would give it room, and Continue, which sends `continue` in this chat on a
 * tap. Nothing shows for any other reply. [onContinue] null hides the button (not connected).
 */
@Composable
fun ChatExtras4CutShortCard(message: ChatMessage.Assistant, last: Boolean, onContinue: (() -> Unit)?) {
    if (!last) return
    val kind = remember(message.key, message.failureCode, message.error, message.outcome, message.streaming) {
        runCatching { CutShorts.of(message) }.getOrNull()
    } ?: return
    CutShortCardView(kind, onContinue)
}

@Composable
internal fun CutShortCardView(kind: CutShort, onContinue: (() -> Unit)?) {
    val shape = RoundedCornerShape(CX4_CARD_RADIUS)
    // As the receipt cards: the icon by the first line, the words (and Continue under them) on one inset.
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).glass(shape).padding(start = CX4_CARD_START, end = 12.dp, top = 10.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(CX4_ICON_GAP),
    ) {
        Cx4CardIcon(if (kind == CutShort.Truncated) Lucide.Scissors else Lucide.Timer, Theme[colors][warning])
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(if (kind == CutShort.Truncated) Res.string.cx4_cut_truncated_title else Res.string.cx4_cut_steps_title),
                style = Theme[typography][bodySmall],
                color = Theme[colors][dev.hermeskotlin.designsystem.text],
            )
            Text(
                stringResource(if (kind == CutShort.Truncated) Res.string.cx4_cut_truncated_hint else Res.string.cx4_cut_steps_hint),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
            if (onContinue != null) {
                // Tonal, not the glowing primary: a way on, beside the reply rather than over it.
                Button(
                    stringResource(Res.string.cx4_cut_continue), onClick = onContinue,
                    variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.StepForward,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Continue: `continue` as a prompt of its own, leaving the composer alone. */
internal const val CHATEXTRAS4_CONTINUE = CutShorts.CONTINUE_PROMPT
