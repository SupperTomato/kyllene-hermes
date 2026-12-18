package dev.hermeskotlin.ui.chatextras4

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
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp).glass(shape).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            UnstyledIcon(
                if (kind == CutShort.Truncated) Lucide.Scissors else Lucide.Timer,
                contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.size(16.dp),
            )
            Text(
                stringResource(if (kind == CutShort.Truncated) Res.string.cx4_cut_truncated_title else Res.string.cx4_cut_steps_title),
                style = Theme[typography][bodySmall],
                color = Theme[colors][dev.hermeskotlin.designsystem.text],
                modifier = Modifier.weight(1f),
            )
            if (onContinue != null) {
                Button(stringResource(Res.string.cx4_cut_continue), onClick = onContinue, size = ButtonSize.Small, leadingIcon = Lucide.StepForward)
            }
        }
        Text(
            stringResource(if (kind == CutShort.Truncated) Res.string.cx4_cut_truncated_hint else Res.string.cx4_cut_steps_hint),
            style = Theme[typography][caption],
            color = Theme[colors][textSecondary],
        )
    }
}

/** Continue: `continue` as a prompt of its own, leaving the composer alone. */
internal const val CHATEXTRAS4_CONTINUE = CutShorts.CONTINUE_PROMPT
