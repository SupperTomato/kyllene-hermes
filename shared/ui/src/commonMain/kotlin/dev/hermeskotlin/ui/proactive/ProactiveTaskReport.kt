package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.SquareCheckBig
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.inbox.InboxStore
import dev.hermeskotlin.core.inbox.keepLineBreaks
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.proactive.ProactiveReportPart
import dev.hermeskotlin.core.proactive.ProactiveStore
import dev.hermeskotlin.core.proactive.ProactiveTickOutcome
import dev.hermeskotlin.core.proactive.proactiveReportFile
import dev.hermeskotlin.core.proactive.proactiveReportParts
import dev.hermeskotlin.core.proactive.proactiveTickInNote
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * An Inbox report with its `- [ ]` lines as checkboxes. A tick is kept with the report on this device; when the
 * report names its note and the line is in that note exactly once, the note on the gateway is ticked too (Settings ›
 * Chat, on by default), and otherwise it says why it wasn't. A report without task lines is drawn by [plain] as before.
 */
@Composable
fun ProactiveInboxReport(run: InboxRun, plain: @Composable () -> Unit) {
    val parts = remember(run.text) { proactiveReportParts(run.text) }
    if (parts.none { it is ProactiveReportPart.Task }) return plain()
    val store = remember { proactiveKoin<ProactiveStore>() }
    val media = remember { proactiveKoin<MediaApi>() }
    val inbox = remember { proactiveKoin<InboxStore>() }
    val settings = rememberProactiveSettingsStore()?.settings?.collectAsState()?.value
    val writeBack = settings?.proactive?.tasksWriteBack ?: true
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var ticks by remember(run.key) { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    var said by remember(run.key) { mutableStateOf<StringResource?>(null) }
    val file = remember(run.text) { proactiveReportFile(run.text) }
    LaunchedEffect(run.key) { ticks = store?.ticks(run.key).orEmpty() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (part in parts) when (part) {
            is ProactiveReportPart.Text -> MarkdownText(remember(part.markdown) { keepLineBreaks(part.markdown) })
            is ProactiveReportPart.Task -> {
                val done = ticks[part.index] ?: part.done
                TaskLine(part, done) {
                    val next = !done
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    ticks = ticks + (part.index to next)
                    scope.launch {
                        store?.putTicks(run.key, ticks)
                        said = when {
                            !writeBack -> null
                            file == null -> Res.string.proactive_tasks_here_only
                            else -> {
                                val gateway = inbox?.bound?.let(GatewayUrl::parseOrNull)
                                val profile = run.bot.takeUnless { it == "default" }
                                if (gateway == null || media == null) Res.string.proactive_tasks_failed
                                else tickWords(
                                    proactiveTickInNote(
                                        file, part.text, next,
                                        read = { media.readText(gateway, it, profile) },
                                        write = { path, text -> media.writeText(gateway, path, text, profile) },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
        said?.let { words ->
            Text(
                if (words == Res.string.proactive_tasks_written) stringResource(words, file.orEmpty()) else stringResource(words),
                style = Theme[typography][caption],
                color = Theme[colors][if (words == Res.string.proactive_tasks_written) textTertiary else warning],
            )
        }
    }
}

@Composable
private fun TaskLine(task: ProactiveReportPart.Task, done: Boolean, onToggle: () -> Unit) {
    Row(Modifier.padding(start = (task.indent * 16).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(
            if (done) Lucide.SquareCheckBig else Lucide.Square,
            contentDescription = task.text,
            onClick = onToggle,
            iconSize = 18.dp,
            tint = Theme[colors][if (done) accentText else textSecondary],
        )
        Column(Modifier.weight(1f)) {
            MarkdownText(task.text)
        }
    }
}

private fun tickWords(outcome: ProactiveTickOutcome): StringResource = when (outcome) {
    ProactiveTickOutcome.Written -> Res.string.proactive_tasks_written
    ProactiveTickOutcome.NoFile -> Res.string.proactive_tasks_here_only
    ProactiveTickOutcome.NotFound -> Res.string.proactive_tasks_not_found
    ProactiveTickOutcome.Ambiguous -> Res.string.proactive_tasks_ambiguous
    ProactiveTickOutcome.Conflict -> Res.string.proactive_tasks_conflict
    is ProactiveTickOutcome.Failed -> Res.string.proactive_tasks_failed
}
