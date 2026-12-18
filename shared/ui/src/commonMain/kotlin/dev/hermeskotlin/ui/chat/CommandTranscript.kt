package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.designsystem.components.glass
import dev.hermeskotlin.designsystem.tintMint
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareTerminal
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.CommandEntry
import dev.hermeskotlin.core.chat.CommandLog
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong

/**
 * Under a finished reply that ran commands, a marker, "4 commands · 6.1 s · 1 failed", opening a terminal-style sheet of
 * every command it ran, in order, with output, exit code and time, failures marked; filtered to commands or all tools.
 */
@Composable
internal fun CommandRunMarker(reply: ChatMessage.Assistant) {
    val summary = remember(reply.tools) { CommandLog.summary(reply) } ?: return
    var open by rememberSaveable(reply.key) { mutableStateOf(false) }
    // Each part with whether it reports a failure, drawn in the danger colour.
    val parts = listOfNotNull(
        pluralStringResource(Res.plurals.port2_commands_count, summary.commands, summary.commands) to false,
        (stringResource(Res.string.port2_commands_seconds, tenths(summary.seconds)) to false).takeIf { summary.seconds > 0 },
        summary.failed.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.port2_commands_failed, it, it) to true },
    )
    Row(
        Modifier.heightIn(min = 28.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])).handCursor()
            .clickable(role = Role.Button) { open = true }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(Lucide.SquareTerminal, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
        parts.forEachIndexed { index, (part, failure) ->
            if (index > 0) Text("·", style = Theme[typography][caption], color = Theme[colors][textMuted])
            Text(part, style = Theme[typography][caption], color = if (failure) Theme[colors][danger] else Theme[colors][textTertiary])
        }
    }
    CommandTranscriptSheet(open, reply, onDismiss = { open = false })
}

private enum class CommandFilter { Commands, All }

@Composable
internal fun CommandTranscriptSheet(visible: Boolean, reply: ChatMessage.Assistant, onDismiss: () -> Unit) {
    var filter by remember { mutableStateOf(CommandFilter.Commands) }
    val commandsLabel = stringResource(Res.string.port2_commands_filter_commands)
    val allLabel = stringResource(Res.string.port2_commands_filter_all)
    LunaChatSheet(visible = visible, onDismiss = onDismiss) {
        val entries = remember(reply.tools, filter) { CommandLog.entries(reply, commandsOnly = filter == CommandFilter.Commands) }
        LunaSheetTitle(
            stringResource(Res.string.port2_commands_title),
            leading = { TintedIcon(Lucide.SquareTerminal, Theme[colors][tintMint], size = TintedIconSize.Medium) },
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = LunaSheetCardEdge), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SegmentedControl(
                options = CommandFilter.entries,
                selected = filter,
                onSelect = { filter = it },
                optionLabel = { if (it == CommandFilter.Commands) commandsLabel else allLabel },
            )
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { CommandEntryCard(it) }
            }
        }
    }
}

@Composable
private fun CommandEntryCard(entry: CommandEntry) {
    // A glass card per command; a failed one wears the danger colour on its edge.
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier
            .fillMaxWidth()
            .glass(shape)
            .then(if (entry.failed) Modifier.border(1.dp, Theme[colors][danger], shape) else Modifier)
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                (if (entry.isCommand) "$ " else "${entry.tool}: ") + (entry.command ?: entry.tool),
                Modifier.weight(1f),
                style = Theme[typography][code],
                color = Theme[colors][text],
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            CopyButton(stripAnsi(entry.command.orEmpty()))
        }
        val status = when {
            entry.running -> stringResource(Res.string.port2_commands_running)
            entry.exitCode != null -> stringResource(Res.string.port2_commands_exit, entry.exitCode!!)
            entry.failed -> stringResource(Res.string.port2_commands_failed_plain)
            else -> null
        }
        val meta = listOfNotNull(status, entry.durationSeconds?.let { stringResource(Res.string.port2_commands_seconds, tenths(it)) })
        if (meta.isNotEmpty()) {
            Text(
                meta.joinToString(" · "),
                style = Theme[typography][caption],
                color = if (entry.failed) Theme[colors][danger] else Theme[colors][textTertiary],
            )
        }
        entry.output?.let { output ->
            // The output in the code well, as Luna draws code.
            BasicText(
                rememberAnsiText(output.takeLast(OUTPUT_SHOWN)),
                Modifier
                    .padding(end = 8.dp)
                    .fillMaxWidth()
                    .background(Theme[colors][well], RoundedCornerShape(Theme[radii][radiusMedium]))
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp),
                style = Theme[typography][code].copy(color = Theme[colors][textSecondary]),
            )
        }
    }
}

/** Seconds to one decimal, "6.1". */
private fun tenths(seconds: Double): String {
    val t = (seconds * 10).roundToLong()
    return "${t / 10}.${t % 10}"
}

private const val OUTPUT_SHOWN = 6_000
