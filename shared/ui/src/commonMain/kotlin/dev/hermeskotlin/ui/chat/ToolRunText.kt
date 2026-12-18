package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.chat.ShellSummary
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.chat.ToolRunCategory
import dev.hermeskotlin.core.chat.ToolRunClause
import dev.hermeskotlin.core.chat.ToolRuns
import dev.hermeskotlin.core.chat.TranscriptEvent
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A reply's finished calls as Hermes Desktop shows them: the calls between edits (and other cards that are the point of
 * the turn: a question, a picture, a delegation) fold into one line each, "Explored 3 files, ran 2 commands", and each
 * card stands on its own, in the order they ran. A silent run or a routine's keeps its one line.
 */
@Composable
internal fun Tools(
    tools: List<ToolActivity>, messageKey: String, inlineDetails: Boolean = false, silent: Boolean = false,
    routine: TranscriptEvent.Routine? = null, reasoning: String? = null,
) {
    val runs = remember(tools) { ToolRuns.split(tools) }
    if (silent || routine != null || runs.size <= 1) {
        // A lone schedule, board or memory call shows its receipt card (chatextras4/ReceiptCards.kt).
        dev.hermeskotlin.ui.chatextras4.ChatExtras4ReceiptOr(if (silent || routine != null) emptyList() else tools) {
            ToolsRun(tools, messageKey, inlineDetails, silent, routine, reasoning)
        }
        return
    }
    runs.forEachIndexed { index, run ->
        key(run.first().id) {
            dev.hermeskotlin.ui.chatextras4.ChatExtras4ReceiptOr(run) {
                ToolsRun(run, messageKey, inlineDetails, reasoning = reasoning.takeIf { index == 0 })
            }
        }
    }
}

/** A run's line: its clauses in Desktop's order, the first capitalised, then how many calls failed. */
@Composable
internal fun toolRunTitle(tools: List<ToolActivity>): String {
    val summary = remember(tools) { ToolRuns.summarize(tools) }
    // Where the verb leads the clause (English, Spanish…), clauses after the first start lower-case, as Desktop's.
    val lower = stringResource(Res.string.port2_run_lowercase_joins) == "yes"
    val parts = summary.clauses.map { clauseText(it) } +
        listOfNotNull(summary.failed.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.port2_run_failed, it, it) })
    if (parts.isEmpty()) return pluralStringResource(Res.plurals.chat_tools_ran, tools.size, tools.size)
    return parts.mapIndexed { index, text -> if (index == 0 || !lower) text else text.replaceFirstChar { it.lowercaseChar() } }
        .joinToString(", ")
}

@Composable
private fun clauseText(clause: ToolRunClause): String = when (clause) {
    is ToolRunClause.Counted -> pluralStringResource(counted(clause.category), clause.count, clause.count)
    is ToolRunClause.Named -> stringResource(named(clause.category), clause.target)
    is ToolRunClause.SkillsLoaded -> clause.target?.let { stringResource(Res.string.port2_run_skill_named, it) }
        ?: pluralStringResource(Res.plurals.port2_run_skills, clause.count, clause.count)
    ToolRunClause.SkillsListed -> stringResource(Res.string.port2_run_skills_listed)
}

private fun counted(category: ToolRunCategory): PluralStringResource = when (category) {
    ToolRunCategory.Edit -> Res.plurals.port2_run_edit
    ToolRunCategory.Explore -> Res.plurals.port2_run_explore
    ToolRunCategory.Search -> Res.plurals.port2_run_search
    ToolRunCategory.Read -> Res.plurals.port2_run_read
    ToolRunCategory.Browse -> Res.plurals.port2_run_browse
    ToolRunCategory.Interact -> Res.plurals.port2_run_interact
    ToolRunCategory.Analyze -> Res.plurals.port2_run_analyze
    ToolRunCategory.Run -> Res.plurals.port2_run_run
    ToolRunCategory.Delegate -> Res.plurals.port2_run_delegate
    ToolRunCategory.Other -> Res.plurals.port2_run_other
}

private fun named(category: ToolRunCategory): StringResource = when (category) {
    ToolRunCategory.Edit -> Res.string.port2_run_edit_named
    ToolRunCategory.Explore -> Res.string.port2_run_explore_named
    ToolRunCategory.Search -> Res.string.port2_run_search_named
    ToolRunCategory.Read -> Res.string.port2_run_read_named
    ToolRunCategory.Browse -> Res.string.port2_run_browse_named
    ToolRunCategory.Interact -> Res.string.port2_run_interact_named
    ToolRunCategory.Analyze -> Res.string.port2_run_analyze_named
    ToolRunCategory.Run -> Res.string.port2_run_run_named
    ToolRunCategory.Delegate -> Res.string.port2_run_delegate_named
    ToolRunCategory.Other -> Res.string.port2_run_other_named
}

/**
 * A call's row title: what it's doing (`context`/`preview`) or its summary, first line. A shell command reads without
 * its plumbing (`cd`, `export`, `| tail`, exit echoes), with how many more commands it chained.
 */
@Composable
internal fun toolRowTitle(tool: ToolActivity): String {
    val plain = (tool.detail?.takeIf(String::isNotBlank) ?: tool.summary)?.lineSequence()?.firstOrNull()?.trim()
        .takeUnless { it.isNullOrEmpty() } ?: tool.name
    if (tool.name != "terminal") return plain
    // Only the command line itself (the call's `context`) is shortened; a summary of what it did reads as it is.
    val command = tool.detail?.takeIf { it.isNotBlank() } ?: return plain
    val shell = remember(command) { ShellSummary.of(command) }
    if (shell.command.isEmpty()) return plain
    return if (shell.more == 0) shell.command else pluralStringResource(Res.plurals.port2_shell_more, shell.more, shell.command, shell.more)
}

/**
 * A reasoning block's heading once it's done, as Desktop words it: "Thought for 12s" ("1:05" past a minute), "Thought
 * briefly" under a second; null while it streams or when it wasn't timed (a reply read back from the transcript).
 */
@Composable
internal fun thoughtLabel(seconds: Double?, streaming: Boolean): String? {
    if (streaming || seconds == null || !seconds.isFinite()) return null
    if (seconds < 1) return stringResource(Res.string.port2_thought_briefly)
    val whole = seconds.toLong()
    val elapsed = if (whole < 60) "${whole}s" else "${whole / 60}:${(whole % 60).toString().padStart(2, '0')}"
    return stringResource(Res.string.port2_thought_for, elapsed)
}
