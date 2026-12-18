package dev.hermeskotlin.ui.replycards

import dev.hermeskotlin.designsystem.fade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.replycards.CliDelegation
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.CopyButton
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * A terminal call that ran `claude -p …` or `codex exec …`, as a "delegated to Claude Code / Codex" card in its tool
 * row: the prompt it was given and the CLI's own final answer (its JSON result parsed), folded to a few lines. The raw
 * terminal output stays in the row's details. Not the gateway's background-process cards (live process output).
 */
@Composable
internal fun CliDelegationCard(tool: ToolActivity) {
    if (!CliDelegation.isTerminalTool(tool.name)) return
    val run = remember(tool.input) { runCatching { CliDelegation.classify(tool.input) }.getOrNull() } ?: return
    val outcome = remember(run.cli, tool.output) { if (tool.running) null else runCatching { CliDelegation.outcome(run.cli, tool.output) }.getOrNull() }
    var open by rememberSaveable(tool.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    val name = stringResource(if (run.cli == CliDelegation.Cli.ClaudeCode) Res.string.rcards_cli_claude else Res.string.rcards_cli_codex)
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp).clip(shape).border(1.dp, Theme[colors][stroke], shape)
            .background(Theme[colors][surface2].fade(0.4f))
            .handCursor().clickable(role = Role.Button) { open = !open }
            .padding(10.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (tool.running) Spinner(Modifier.size(12.dp))
            else UnstyledIcon(Lucide.Bot, contentDescription = null, tint = if (outcome?.error == true || tool.failed) Theme[colors][danger] else Theme[colors][accentText], modifier = Modifier.size(14.dp))
            Text(
                stringResource(Res.string.rcards_cli_delegated, name) + (run.model?.let { " · $it" } ?: ""),
                style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][textSecondary],
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val facts = listOfNotNull(
                outcome?.turns?.let { stringResource(Res.string.rcards_cli_turns, it) },
                outcome?.seconds?.let { dev.hermeskotlin.ui.chat.formatDuration(it) },
                outcome?.costUsd?.let { "$" + trimNumber(it, 2) },
            )
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (run.prompt.isNotEmpty()) {
            Text(stringResource(Res.string.rcards_cli_prompt), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Text(run.prompt, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = if (open) 40 else 3, overflow = TextOverflow.Ellipsis)
        }
        when {
            tool.running -> Text(stringResource(Res.string.rcards_cli_running, name), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            outcome != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (outcome.error || tool.failed) Res.string.rcards_cli_failed else Res.string.rcards_cli_answer), style = Theme[typography][caption], color = if (outcome.error || tool.failed) Theme[colors][danger] else Theme[colors][textTertiary], modifier = Modifier.weight(1f))
                    CopyButton(outcome.answer)
                }
                if (open) MarkdownText(outcome.answer)
                else Text(outcome.answer, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
