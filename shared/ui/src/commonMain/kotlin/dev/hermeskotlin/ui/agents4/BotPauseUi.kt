package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Square
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.agents4.BotPause
import dev.hermeskotlin.core.agents4.BotPausePlan
import dev.hermeskotlin.core.agents4.BotPauseRecord
import dev.hermeskotlin.core.agents4.BotPauseReport
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The app's [BotPause], or null without Koin (previews, the roster's own tests). */
@Composable
internal fun rememberBotPause(): BotPause? = remember {
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<BotPause>() }.getOrNull()
}

/** The ids the app knows for [bot]'s chats: its Bot Chat and its newest chat, stored and resolved. */
internal fun botPauseChatIds(bot: Bot): Set<String> = listOfNotNull(
    bot.canonicalSession?.id,
    bot.canonicalSession?.openId,
    bot.lastSession?.id,
    bot.lastSession?.openId,
).filterTo(LinkedHashSet()) { it.isNotBlank() }

/**
 * "Pause bot" (or "Resume bot" once it's paused) in a bot's long-press menu (BotsRoster.kt): asks first, listing what it
 * stops and switches off. A pause the app was closed in the middle of is finished when the menu is next drawn.
 */
@Composable
internal fun rememberBotPauseMenuItem(bot: Bot): RowMenuItem? {
    val pause = rememberBotPause() ?: return null
    val paused by pause.paused.collectAsState()
    LaunchedEffect(pause) { pause.load() }
    val record = remember(paused, bot.name) { pause.recordOf(bot.name) }
    LaunchedEffect(record?.pending) { if (record?.pending?.isNotEmpty() == true) pause.finishInterrupted(bot.name) }
    val label = stringResource(if (record != null) Res.string.ag4_resume_bot else Res.string.ag4_pause_bot)
    return RowMenuItem(label, if (record != null) Lucide.Play else Lucide.Pause) {
        Agents4Pages.open(Agents4Page.PauseBot(bot.name, bot.label, botPauseChatIds(bot), resume = record != null))
    }
}

private sealed interface PauseStep {
    data object Reading : PauseStep
    data class Asking(val plan: BotPausePlan?, val record: BotPauseRecord?) : PauseStep
    data object Working : PauseStep
    data class Done(val report: BotPauseReport) : PauseStep
}

/** The question before a pause or resume, then what it did. */
@Composable
internal fun BotPauseDialog(ask: Agents4Page.PauseBot, visible: Boolean, onClose: () -> Unit) {
    val pause = rememberBotPause()
    var step by remember(ask) { mutableStateOf<PauseStep>(PauseStep.Reading) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(ask, pause) {
        if (pause == null) return@LaunchedEffect
        pause.load()
        step = if (ask.resume) PauseStep.Asking(null, pause.recordOf(ask.bot)) else PauseStep.Asking(pause.plan(ask.bot, ask.chatIds), null)
    }
    val title = when {
        step is PauseStep.Done && ask.resume -> stringResource(Res.string.ag4_resumed_title, ask.label)
        step is PauseStep.Done -> stringResource(Res.string.ag4_paused_title, ask.label)
        ask.resume -> stringResource(Res.string.ag4_resume_title, ask.label)
        else -> stringResource(Res.string.ag4_pause_title, ask.label)
    }
    val message = when (step) {
        is PauseStep.Done -> null
        else -> stringResource(if (ask.resume) Res.string.ag4_resume_detail else Res.string.ag4_pause_detail)
    }
    BotPauseDialogView(
        visible = visible,
        title = title,
        message = message,
        step = step,
        resume = ask.resume,
        onDismiss = onClose,
        onConfirm = {
            val current = step as? PauseStep.Asking ?: return@BotPauseDialogView
            val bot = pause ?: return@BotPauseDialogView
            step = PauseStep.Working
            scope.launch {
                val report = if (ask.resume) bot.resume(ask.bot) else bot.pause(ask.bot, current.plan ?: BotPausePlan(emptyList(), emptyList()))
                step = PauseStep.Done(report)
            }
        },
    )
}

@Composable
private fun BotPauseDialogView(
    visible: Boolean,
    title: String,
    message: String?,
    step: PauseStep,
    resume: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    /** Drawn in place (snapshots) rather than as a window. */
    inPlace: Boolean = false,
) {
    val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        when (step) {
            is PauseStep.Done -> Button(stringResource(Res.string.ag4_done), onClick = onDismiss, variant = ButtonVariant.Primary, size = ButtonSize.Small)
            else -> {
                val unreachable = (step as? PauseStep.Asking)?.plan?.unreachable == true
                Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = step !is PauseStep.Working)
                Button(
                    stringResource(if (resume) Res.string.ag4_resume else Res.string.ag4_pause),
                    onClick = onConfirm,
                    variant = ButtonVariant.Primary,
                    size = ButtonSize.Small,
                    loading = step is PauseStep.Working,
                    enabled = step is PauseStep.Asking && !unreachable,
                )
            }
        }
    }
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (step) {
                PauseStep.Reading -> Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) { Spinner(Modifier.size(18.dp)) }
                PauseStep.Working -> Unit
                is PauseStep.Asking -> if (resume) ResumeList(step.record) else PauseList(step.plan)
                is PauseStep.Done -> DoneLines(step.report, resume)
            }
        }
    }
    if (inPlace) {
        DialogCard(title, message, actions = actions, content = content)
    } else {
        Dialog(
            visible = visible,
            onDismissRequest = { if (step !is PauseStep.Working) onDismiss() },
            title = title,
            message = message,
            actions = actions,
            content = content,
        )
    }
}

@Composable
private fun ColumnScope.PauseList(plan: BotPausePlan?) {
    plan ?: return
    if (plan.unreachable) {
        Line(stringResource(Res.string.ag4_pause_unreachable), Theme[colors][danger])
        return
    }
    if (plan.turns.isEmpty() && plan.routines.isEmpty()) {
        Line(stringResource(Res.string.ag4_pause_nothing), Theme[colors][textSecondary])
        return
    }
    if (plan.turns.isNotEmpty()) {
        Label(stringResource(Res.string.ag4_pause_stops))
        plan.turns.forEach { Item(Lucide.Square, it.title) }
    }
    if (plan.routines.isNotEmpty()) {
        Label(stringResource(Res.string.ag4_pause_switches_off))
        plan.routines.forEach { Item(Lucide.CalendarClock, it.name.ifBlank { it.id }) }
    }
}

@Composable
private fun ColumnScope.ResumeList(record: BotPauseRecord?) {
    val routines = record?.let { it.routines + it.pending }.orEmpty()
    if (routines.isEmpty()) {
        Line(stringResource(Res.string.ag4_resume_nothing), Theme[colors][textSecondary])
        return
    }
    Label(stringResource(Res.string.ag4_resume_switches_on))
    routines.forEach { Item(Lucide.CalendarClock, it.name.ifBlank { it.id }) }
    Line(stringResource(Res.string.ag4_resume_left_alone), Theme[colors][textTertiary])
}

@Composable
private fun ColumnScope.DoneLines(report: BotPauseReport, resume: Boolean) {
    if (report.unreachable) {
        Line(stringResource(Res.string.ag4_pause_unreachable), Theme[colors][danger])
        return
    }
    if (resume) {
        Line(stringResource(Res.string.ag4_resumed_routines, report.routinesResumed), Theme[colors][textSecondary])
    } else {
        Line(stringResource(Res.string.ag4_paused_turns, report.turnsStopped), Theme[colors][textSecondary])
        Line(stringResource(Res.string.ag4_paused_routines, report.routinesPaused), Theme[colors][textSecondary])
        Line(stringResource(Res.string.ag4_paused_how_back), Theme[colors][textTertiary])
    }
    if (report.failed.isNotEmpty()) {
        Line(stringResource(Res.string.ag4_pause_failed, report.failed.joinToString(", ")), Theme[colors][danger])
    }
}

@Composable
private fun Label(words: String) {
    Text(words, style = Theme[typography][label], color = Theme[colors][textTertiary])
}

@Composable
private fun Line(words: String, color: androidx.compose.ui.graphics.Color) {
    Text(words, style = Theme[typography][bodySmall], color = color)
}

@Composable
private fun Item(icon: ImageVector, words: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The dialog as it looks at each step, for the snapshot tests. */
@Composable
internal fun BotPauseDialogPreview(label: String, plan: BotPausePlan?, record: BotPauseRecord?, report: BotPauseReport?, resume: Boolean) {
    val step = when {
        report != null -> PauseStep.Done(report)
        else -> PauseStep.Asking(plan, record)
    }
    val title = when {
        report != null && resume -> stringResource(Res.string.ag4_resumed_title, label)
        report != null -> stringResource(Res.string.ag4_paused_title, label)
        resume -> stringResource(Res.string.ag4_resume_title, label)
        else -> stringResource(Res.string.ag4_pause_title, label)
    }
    val message = if (report != null) null else stringResource(if (resume) Res.string.ag4_resume_detail else Res.string.ag4_pause_detail)
    BotPauseDialogView(true, title, message, step, resume, onDismiss = {}, onConfirm = {}, inPlace = true)
}
