package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.Ops4Budget
import dev.hermeskotlin.core.chat.Ops4Iterations
import dev.hermeskotlin.core.chat.Ops4StepStats
import dev.hermeskotlin.core.chat.Ops4TurnBudgets
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.proactive.LocalProactiveChat
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * While a reply runs, its steps (model calls) against the agent's step budget: "Step 23 / 60", or "23 steps" with
 * no cap (Hermes' default). It shows from the second step on, so a quick answer doesn't flash it. A tap shows the
 * chat's per-reply steps, their average and how often a reply hit the cap. The budget is read once per gateway and
 * profile the first time the meter shows; nothing else is fetched.
 */
@Composable
internal fun Ops4IterationMeter(state: ChatState) {
    if (!LocalAppSettings.current.ops4.iterationMeter) return
    val steps = Ops4Iterations.running(state)?.takeIf { it >= MIN_STEPS } ?: return
    val chat = LocalProactiveChat.current
    val budgets = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Ops4TurnBudgets>() }.getOrNull() }
    var budget by remember(chat?.gateway, chat?.profile) { mutableStateOf(Ops4TurnBudgets.Unknown) }
    LaunchedEffect(chat?.gateway, chat?.profile, budgets) {
        val gateway = chat?.gateway ?: return@LaunchedEffect
        budget = budgets?.of(gateway, chat.profile) ?: Ops4TurnBudgets.Unknown
    }
    var open by remember { mutableStateOf(false) }
    Ops4IterationPill(steps, budget, onClick = { open = true })
    if (open) {
        val stats = remember(state.messages, budget) { runCatching { Ops4Iterations.stats(state.messages, budget.cap) }.getOrNull() }
        Ops4IterationSheet(steps, budget, stats, onDismiss = { open = false })
    }
}

@Composable
internal fun Ops4IterationPill(steps: Long, budget: Ops4Budget, onClick: () -> Unit) {
    val fraction = Ops4Iterations.fraction(steps, budget.cap)
    val near = fraction != null && fraction >= NEAR_CAP
    val words = budget.cap?.let { stringResource(Res.string.ops4_steps_of, steps.toInt(), it) }
        ?: stringResource(Res.string.ops4_steps, steps.toInt())
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .background(Theme[colors][surface], CircleShape)
            .border(1.dp, if (near) Theme[colors][warning].fade(0.6f) else Theme[colors][strokeStrong], CircleShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.ops4_steps_open), onClick = onClick)
            .handCursor()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Activity, contentDescription = null, tint = if (near) Theme[colors][warning] else Theme[colors][accentText], modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][caption], color = Theme[colors][text], maxLines = 1)
        if (fraction != null) {
            // A strong neutral track stays visible beside the filled portion in either theme.
            val fill = if (near) Theme[colors][warning] else Theme[colors][accent]
            Box(Modifier.width(40.dp).height(5.dp).clip(CircleShape).background(Theme[colors][strokeStrong])) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(fill))
            }
        }
    }
}

@Composable
private fun Ops4IterationSheet(steps: Long, budget: Ops4Budget, stats: Ops4StepStats?, onDismiss: () -> Unit) {
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.ops4_steps_title), stringResource(Res.string.ops4_steps_subtitle))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Ops4StatLine(stringResource(Res.string.ops4_steps_now), steps.toString())
            Ops4StatLine(
                stringResource(Res.string.ops4_steps_budget),
                when {
                    budget.cap != null -> budget.cap.toString()
                    budget.known -> stringResource(Res.string.ops4_steps_no_cap)
                    else -> "—"
                },
            )
            if (stats != null && stats.turns > 0) {
                Ops4StatLine(stringResource(Res.string.ops4_steps_replies), stats.turns.toString())
                stats.average?.let { Ops4StatLine(stringResource(Res.string.ops4_steps_average), ((it * 10).toLong() / 10.0).toString()) }
                stats.most?.let { Ops4StatLine(stringResource(Res.string.ops4_steps_most), it.toString()) }
                if (budget.cap != null) Ops4StatLine(stringResource(Res.string.ops4_steps_at_cap), stats.atCeiling.toString())
            }
            Text(stringResource(Res.string.ops4_steps_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
private fun Ops4StatLine(name: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
        Text(value, style = Theme[typography][body], color = Theme[colors][text])
    }
}

private const val MIN_STEPS = 2L
private const val NEAR_CAP = 0.8f
