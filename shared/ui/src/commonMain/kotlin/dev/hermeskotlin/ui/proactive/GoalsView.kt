package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Circle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.proactive.ProactiveGoal
import dev.hermeskotlin.core.proactive.ProactiveGoalsApi
import dev.hermeskotlin.core.proactive.ProactiveGoalsResult
import dev.hermeskotlin.core.proactive.ProactiveMilestone
import dev.hermeskotlin.core.proactive.proactiveMeasure
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Goals tracked across chats, from the kyllene-proactive gateway plugin: the user's own and the ones the agent set
 * itself, each with the agent's one-line status, a measure or milestones, and the bot that leads it. They can be
 * added, edited (milestones ticked) and deleted here; Discuss opens a chat about one. Without the plugin the page says
 * what's missing.
 */
@Composable
internal fun GoalsView(gateway: GatewayUrl, opener: ProactiveOpener) {
    val api = remember { proactiveKoin<ProactiveGoalsApi>() } ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val scope = rememberCoroutineScope()
    var result by remember(gateway) { mutableStateOf<ProactiveGoalsResult?>(null) }
    var loads by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<ProactiveGoal?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(gateway, loads) { result = api.list(gateway) }

    fun save(goal: ProactiveGoal) = scope.launch {
        val done = if (goal.id.isBlank()) api.create(gateway, goal) else api.update(gateway, goal)
        problem = if (done is ApiResult.Success) null else (done as? ApiResult.Failed)?.message ?: done.toString()
        loads++
    }
    Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        when (val r = result) {
            null -> Spinner()
            ProactiveGoalsResult.NoPlugin -> ProactiveNote(stringResource(Res.string.proactive_goals_no_plugin), stringResource(Res.string.proactive_goals_no_plugin_detail))
            is ProactiveGoalsResult.Failed -> ProactiveNote(stringResource(Res.string.proactive_offline)) {
                Button(stringResource(Res.string.proactive_retry), onClick = { loads++ }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
            }
            is ProactiveGoalsResult.Loaded -> {
                Button(stringResource(Res.string.proactive_goals_add), onClick = { editing = ProactiveGoal(title = "") }, size = ButtonSize.Small, leadingIcon = Lucide.Plus)
                val (agent, mine) = r.goals.filter { it.state == "active" }.partition { it.byAgent }
                ProactiveCard(stringResource(Res.string.proactive_goals_mine)) {
                    if (mine.isEmpty()) Text(stringResource(Res.string.proactive_goals_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    mine.forEach { GoalRow(it, onEdit = { editing = it }, onSave = { save(it) }, onDiscuss = { discuss(opener, it) }) }
                }
                ProactiveCard(stringResource(Res.string.proactive_goals_tracking)) {
                    if (agent.isEmpty()) Text(stringResource(Res.string.proactive_goals_none_agent), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    agent.forEach { GoalRow(it, onEdit = { editing = it }, onSave = { save(it) }, onDiscuss = { discuss(opener, it) }) }
                }
                val closed = r.goals.filter { it.state != "active" }
                if (closed.isNotEmpty()) ProactiveCard(stringResource(Res.string.proactive_goals_closed)) {
                    closed.forEach { Text(it.title, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary]) }
                }
            }
        }
    }
    editing?.let { goal ->
        GoalEditor(goal, onDismiss = { editing = null }, onSave = { save(it); editing = null }, onDelete = {
            editing = null
            scope.launch {
                api.delete(gateway, goal.id)
                loads++
            }
        })
    }
}

private fun discuss(opener: ProactiveOpener, goal: ProactiveGoal) {
    val text = buildString {
        append("About my goal \"").append(goal.title).append("\"")
        goal.status?.let { append(" (now: ").append(it).append(')') }
        append(": ")
    }
    opener.open(goal.lead, null, goal.title, ComposeDraft(text, start = DraftStart.Typing))
}

@Composable
private fun GoalRow(goal: ProactiveGoal, onEdit: () -> Unit, onSave: (ProactiveGoal) -> Unit, onDiscuss: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(goal.title, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
            IconButton(Lucide.MessageSquare, contentDescription = stringResource(Res.string.proactive_discuss), onClick = onDiscuss, iconSize = 16.dp)
            IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.proactive_edit), onClick = onEdit, iconSize = 16.dp)
        }
        goal.status?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
        goal.progress?.let { fraction ->
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Theme[colors][well])) {
                Box(Modifier.fillMaxWidth(fraction.toFloat()).height(6.dp).background(Theme[colors][accent]))
            }
        }
        val facts = listOfNotNull(proactiveMeasure(goal), goal.due, goal.lead?.let { stringResource(Res.string.proactive_goals_lead, it) })
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        goal.milestones.forEachIndexed { i, milestone ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    if (milestone.done) Lucide.Check else Lucide.Circle,
                    contentDescription = milestone.title,
                    onClick = { onSave(goal.copy(milestones = goal.milestones.mapIndexed { j, m -> if (j == i) m.copy(done = !m.done) else m })) },
                    iconSize = 14.dp,
                    tint = Theme[colors][if (milestone.done) success else textTertiary],
                )
                Text(milestone.title, style = Theme[typography][bodySmall], color = Theme[colors][if (milestone.done) textTertiary else text])
            }
        }
    }
}

@Composable
private fun GoalEditor(goal: ProactiveGoal, onDismiss: () -> Unit, onSave: (ProactiveGoal) -> Unit, onDelete: () -> Unit) {
    val title = remember(goal) { TextFieldState(goal.title) }
    val detail = remember(goal) { TextFieldState(goal.detail.orEmpty()) }
    val current = remember(goal) { TextFieldState(goal.current?.let(::number).orEmpty()) }
    val target = remember(goal) { TextFieldState(goal.target?.let(::number).orEmpty()) }
    val unit = remember(goal) { TextFieldState(goal.unit.orEmpty()) }
    val milestones = remember(goal) { TextFieldState(goal.milestones.joinToString("\n") { it.title }) }
    var owner by remember(goal) { mutableStateOf(goal.owner) }
    var state by remember(goal) { mutableStateOf(goal.state) }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(if (goal.id.isBlank()) Res.string.proactive_goals_add else Res.string.proactive_goals_edit),
        actions = {
            if (goal.id.isNotBlank()) IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.proactive_delete), onClick = onDelete, tint = Theme[colors][danger])
            Button(stringResource(Res.string.proactive_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.proactive_save), enabled = title.text.isNotBlank(), onClick = {
                val done = goal.milestones.associate { it.title to it.done }
                onSave(
                    goal.copy(
                        title = title.text.toString().trim(),
                        detail = detail.text.toString().trim().ifBlank { null },
                        current = current.text.toString().toDoubleOrNull(),
                        target = target.text.toString().toDoubleOrNull(),
                        unit = unit.text.toString().trim().ifBlank { null },
                        milestones = milestones.text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { ProactiveMilestone(it, done[it] ?: false) },
                        owner = owner,
                        state = state,
                    ),
                )
            })
        },
    ) {
        TextField(title, label = stringResource(Res.string.proactive_goals_title_label), autofocus = true)
        TextField(detail, label = stringResource(Res.string.proactive_goals_detail_label), singleLine = false, maxLines = 4)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(current, label = stringResource(Res.string.proactive_goals_current), modifier = Modifier.weight(1f))
            TextField(target, label = stringResource(Res.string.proactive_goals_target), modifier = Modifier.weight(1f))
            TextField(unit, label = stringResource(Res.string.proactive_goals_unit), modifier = Modifier.weight(1f))
        }
        TextField(milestones, label = stringResource(Res.string.proactive_goals_milestones), singleLine = false, maxLines = 6)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(Res.string.proactive_goals_mine), selected = owner == "user", onClick = { owner = "user" })
            Chip(stringResource(Res.string.proactive_goals_tracking), selected = owner == "agent", onClick = { owner = "agent" })
            Chip(stringResource(Res.string.proactive_goals_state_active), selected = state == "active", onClick = { state = "active" })
            Chip(stringResource(Res.string.proactive_goals_state_done), selected = state == "done", onClick = { state = "done" })
            Chip(stringResource(Res.string.proactive_goals_state_dropped), selected = state == "dropped", onClick = { state = "dropped" })
        }
    }
}

private fun number(v: Double): String = if (v == kotlin.math.floor(v)) v.toLong().toString() else v.toString()
