package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.FilePen
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.User
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Workflow
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.replycards.TaskFlow
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.chat.LocalOpenToolDetails
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** Under the newest reply that ran two or more tools: "Task flow", which opens the task as a graph. */
@Composable
internal fun TaskFlowButton(message: ChatMessage.Assistant, last: Boolean) {
    if (!last || message.tools.size < 2) return
    var open by remember { mutableStateOf(false) }
    // A suggestion chip from the reply's edge, as the mockup's under a reply.
    dev.hermeskotlin.designsystem.components.SuggestionChip(stringResource(Res.string.rcards_flow), onClick = { open = true }, icon = Lucide.Workflow)
    if (open) TaskFlowSheet(message, onDismiss = { open = false })
}

/**
 * The current or latest task as a vertical graph: a node per step (prompt, thinking, each tool by kind, the answer)
 * with its state, joined by a line (dashed to steps not reached yet). Follow keeps the running step in view; a tap on a
 * tool's node opens that call in the tool details.
 */
@Composable
internal fun TaskFlowSheet(message: ChatMessage.Assistant, onDismiss: () -> Unit) {
    val host = LocalReplyCardsHost.current
    val openDetails = LocalOpenToolDetails.current
    val prompt = remember(host?.messages, message.key) {
        host?.messages?.let { all ->
            val at = all.indexOfFirst { it.key == message.key }
            (at - 1 downTo 0).asSequence().map { all[it] }.firstOrNull { it is ChatMessage.User } as? ChatMessage.User
        }
    }
    val steps = remember(prompt, message, host?.questionOpen) { runCatching { TaskFlow.steps(prompt, message, host?.questionOpen == true) }.getOrDefault(emptyList()) }
    val current = TaskFlow.current(steps)
    var follow by remember { mutableStateOf(message.streaming) }
    val list = rememberLazyListState()
    LaunchedEffect(follow, current, steps.size) { if (follow && current >= 0) list.animateScrollToItem(current) }
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.rcards_flow), stringResource(Res.string.rcards_flow_steps, steps.size))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
            Button(
                stringResource(if (follow) Res.string.rcards_flow_following else Res.string.rcards_flow_follow),
                onClick = { follow = !follow },
                size = ButtonSize.Small,
                variant = if (follow) ButtonVariant.Secondary else ButtonVariant.Ghost,
                leadingIcon = Lucide.Crosshair,
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), state = list) {
            itemsIndexed(steps) { i, step ->
                FlowRowItem(step, first = i == 0, last = i == steps.lastIndex, next = steps.getOrNull(i + 1), onTap = step.toolId?.let { id -> openDetails?.let { open -> { onDismiss(); open(message.key, id) } } })
            }
        }
    }
}

@Composable
private fun FlowRowItem(step: TaskFlow.Step, first: Boolean, last: Boolean, next: TaskFlow.Step?, onTap: (() -> Unit)?) {
    val (tint, stateWord) = when (step.state) {
        TaskFlow.State.Running -> Theme[colors][accent] to stringResource(Res.string.rcards_flow_running)
        TaskFlow.State.Waiting -> Theme[colors][warning] to stringResource(Res.string.rcards_flow_waiting)
        TaskFlow.State.Queued -> Theme[colors][textTertiary] to stringResource(Res.string.rcards_flow_queued)
        TaskFlow.State.Done -> Theme[colors][success] to stringResource(Res.string.rcards_flow_done)
        TaskFlow.State.Failed -> Theme[colors][danger] to stringResource(Res.string.rcards_flow_failed)
        TaskFlow.State.Stopped -> Theme[colors][textTertiary] to stringResource(Res.string.rcards_flow_stopped)
    }
    val line = Theme[colors][stroke]
    val ahead = next?.state == TaskFlow.State.Queued
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onTap != null) Modifier.handCursor().clickable(role = Role.Button, onClick = onTap) else Modifier)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(32.dp).fillMaxHeight().heightIn(min = 56.dp), contentAlignment = Alignment.TopCenter) {
            // The edges in and out of this node.
            Canvas(Modifier.width(32.dp).height(56.dp)) {
                val x = size.width / 2
                if (!first) drawLine(line, Offset(x, 0f), Offset(x, 10.dp.toPx()), 2f)
                if (!last) drawLine(line, Offset(x, 42.dp.toPx()), Offset(x, size.height), 2f, pathEffect = if (ahead) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null)
            }
            Box(Modifier.padding(top = 10.dp).size(32.dp).background(tint.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                if (step.state == TaskFlow.State.Running) Spinner(Modifier.size(16.dp))
                else UnstyledIcon(iconOf(step.kind), contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            }
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(kindWord(step), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(stateWord, style = Theme[typography][caption], color = tint)
            }
            if (step.detail.isNotEmpty()) Text(step.detail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun iconOf(kind: TaskFlow.Kind): ImageVector = when (kind) {
    TaskFlow.Kind.Prompt -> Lucide.User
    TaskFlow.Kind.Thinking -> Lucide.Lightbulb
    TaskFlow.Kind.Browser -> Lucide.Globe
    TaskFlow.Kind.Search -> Lucide.Search
    TaskFlow.Kind.ReadFile -> Lucide.FileText
    TaskFlow.Kind.WriteFile -> Lucide.FilePen
    TaskFlow.Kind.Code -> Lucide.Code
    TaskFlow.Kind.Terminal -> Lucide.SquareTerminal
    TaskFlow.Kind.Question -> Lucide.MessageCircleQuestion
    TaskFlow.Kind.Delegate -> Lucide.Users
    TaskFlow.Kind.Memory -> Lucide.Brain
    TaskFlow.Kind.Tool -> Lucide.Wrench
    TaskFlow.Kind.Reply -> Lucide.MessageSquare
}

@Composable
private fun kindWord(step: TaskFlow.Step): String = when (step.kind) {
    TaskFlow.Kind.Prompt -> step.label.ifEmpty { stringResource(Res.string.rcards_flow_prompt) }
    TaskFlow.Kind.Thinking -> stringResource(Res.string.rcards_flow_thinking)
    TaskFlow.Kind.Reply -> stringResource(Res.string.rcards_flow_reply)
    else -> step.label
}
