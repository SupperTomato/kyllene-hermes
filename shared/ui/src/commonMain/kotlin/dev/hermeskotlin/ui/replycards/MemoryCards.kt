package dev.hermeskotlin.ui.replycards

import dev.hermeskotlin.designsystem.fade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.replycards.MemoryRecall
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.designsystem.components.LocalFileLinks
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A user's prompt with the `<memory-context>` an external memory provider put in it (and `[Image attached: …]`
 * markers) lifted out, while Settings › Chat › Fold recalled memory is on; null when there's nothing to lift.
 * Only what's shown changes: the stored row and what was sent stay as they are.
 */
@Composable
internal fun rememberMemoryLift(message: ChatMessage.User): MemoryRecall.Lifted? {
    val on = LocalAppSettings.current.replyCards.foldMemoryContext
    return remember(message.text, on) { if (on) runCatching { MemoryRecall.lift(message.text) }.getOrNull() else null }
}

/** Under the user's bubble: the recalled memory, folded ("Recalled memory · 4"), and the pictures it said were attached. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryContextNotice(lift: MemoryRecall.Lifted?, key: String) {
    if (lift == null) return
    val files = LocalFileLinks.current
    if (lift.attachedImages.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lift.attachedImages.forEach { path ->
                Row(
                    Modifier.heightIn(min = 26.dp).background(Theme[colors][surface2], CircleShape)
                        .then(if (files != null) Modifier.handCursor().clickable(role = Role.Button) { files(path) } else Modifier)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    UnstyledIcon(Lucide.Image, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
                    Text(path.substringAfterLast('/'), style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.widthIn(max = 200.dp))
                }
            }
        }
    }
    val memory = lift.memory ?: return
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Column(Modifier.fillMaxWidth(0.88f).clip(shape).background(Theme[colors][surface2].fade(0.6f)).animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp).handCursor().clickable(role = Role.Button) { open = !open }.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            UnstyledIcon(Lucide.Brain, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
            Text(
                if (lift.memoryItems > 0) pluralStringResource(Res.plurals.rcards_memory_notice, lift.memoryItems, lift.memoryItems) else stringResource(Res.string.rcards_memory_notice_plain),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
                modifier = Modifier.weight(1f),
            )
            UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp).rotate(if (open) 90f else 0f))
        }
        if (open) {
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) { MarkdownText(memory, textStyle = Theme[typography][caption]) }
        }
    }
}

/**
 * How much memory [message] drew on: what the gateway said during its turn, else (read back later) the recalled
 * block in the prompt it answered. Null when neither says.
 */
@Composable
internal fun rememberReplyMemoryRecall(message: ChatMessage.Assistant): MemoryRecall.Note? {
    val live = message.memoryRecall
    val host = LocalReplyCardsHost.current
    val messages = host?.messages
    return remember(live, message.key, messages) {
        live ?: messages?.let { all ->
            val at = all.indexOfFirst { it.key == message.key }
            if (at <= 0) return@let null
            val prompt = (at - 1 downTo 0).asSequence().map { all[it] }.firstOrNull { it is ChatMessage.User } as? ChatMessage.User ?: return@let null
            runCatching { MemoryRecall.lift(prompt.text) }.getOrNull()?.takeIf { it.memory != null }?.let { MemoryRecall.Note(it.memoryItems.takeIf { n -> n > 0 }, emptyList()) }
        }
    }
}

/** The chip's words for a recall: "Recalled 12 memories", or "Recalled memory". */
@Composable
internal fun memoryRecallWords(note: MemoryRecall.Note): String {
    val count = note.count
    return if (count != null && count > 0) pluralStringResource(Res.plurals.rcards_recalled, count, count) else stringResource(Res.string.rcards_recalled_plain)
}
