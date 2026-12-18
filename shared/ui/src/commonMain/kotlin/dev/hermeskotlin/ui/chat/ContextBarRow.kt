package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ContextBar
import dev.hermeskotlin.core.chat.contextBarOf
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.core.chat.ContextLevel
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The context bar under the chat's top bar, while Settings › Context bar is on and the chat has begun. */
@Composable
internal fun ChatContextBar(state: ChatState, onOpenUsage: () -> Unit) {
    if (!LocalAppSettings.current.showContextBar || state.messages.isEmpty()) return
    val bar = remember(state.usage, state.model, state.reasoningEffort, state.fast, state.yolo, state.todos, state.subagents) {
        contextBarOf(state)
    }
    ContextBarRow(bar, onClick = onOpenUsage)
}

/**
 * The strip above the conversation that answers "how full is this chat?" without asking: the context window as a
 * bar with its figures, and under it the model, how it is set, and what the agent is doing. A tap opens the usage
 * sheet for the cost and the split of what fills the window. Shows what the chat holds; nothing is fetched.
 */
@Composable
internal fun ContextBarRow(bar: ContextBar, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val details = contextBarDetails(bar)
    // Nothing known yet (a chat's first turn, a gateway that doesn't say): nothing to show, rather than an empty track
    // and a dash under the top bar.
    val known = bar.percent != null || bar.contextText != null
    // The model alone is already under the chat's title.
    if (!known) return
    val window = bar.contextText?.let { stringResource(Res.string.chat_context_bar_spoken, it) }
        ?: stringResource(Res.string.chat_context_bar_unknown)
    val spoken = (listOf(window) + details).joinToString(" ")
    val openLabel = stringResource(Res.string.chat_context_bar_open)
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClickLabel = openLabel, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Theme[colors][surface3])) {
                val fraction = ((bar.percent ?: 0) / 100f).coerceIn(0f, 1f)
                if (bar.percent != null) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(levelColor(bar.level)))
            }
            Text(
                bar.contextText ?: "—",
                style = Theme[typography][code].copy(fontSize = 11.sp),
                color = if (bar.level == ContextLevel.Hot) Theme[colors][danger] else Theme[colors][textSecondary],
                maxLines = 1,
            )
        }
        if (details.isNotEmpty()) {
            Text(
                details.joinToString(" · "),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun levelColor(level: ContextLevel): Color = when (level) {
    ContextLevel.Hot -> Theme[colors][danger]
    ContextLevel.Warm -> Theme[colors][warning]
    else -> Theme[colors][accent]
}

/** The small print under the bar, in the order it matters; empty when there is nothing to add. */
@Composable
private fun contextBarDetails(bar: ContextBar): List<String> = listOfNotNull(
    bar.model,
    bar.effort?.takeIf { it != "none" },
    if (bar.fast) stringResource(Res.string.chat_context_bar_fast) else null,
    "YOLO".takeIf { bar.yolo },
    bar.cacheHitPercent?.let { stringResource(Res.string.chat_context_bar_cache, "$it%") },
    bar.calls?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.chat_context_bar_calls, it.toInt(), it.toInt()) },
    bar.stepsDone?.let { done -> bar.stepsTotal?.let { total -> stringResource(Res.string.chat_context_bar_steps, done, total) } },
    bar.agentsRunning.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.chat_context_bar_agents, it, it) },
)
