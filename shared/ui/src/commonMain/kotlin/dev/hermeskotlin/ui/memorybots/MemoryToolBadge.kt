package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldOff
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.memorybots.MemoryToolOutcome
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource

/** Runs `/<name> <arg>` in the open chat; provided by the chat screen, null elsewhere (previews, rooms). */
val LocalMemoryBotsCommand = staticCompositionLocalOf<((String, String) -> Unit)?> { null }

/**
 * Under a memory tool call in a chat: what it came to, after hermes-app's memory tool outcome. Saved (with how full the
 * file is), waiting for you (with Approve, after a yes, which runs `/memory approve <id>` in this chat), memory full,
 * or refused by a guard. Nothing for other tools.
 */
@Composable
fun MemoryToolOutcomeLine(toolName: String, output: String?) {
    if (toolName != "memory" || output.isNullOrBlank()) return
    val outcome = remember(output) {
        val json = runCatching { HermesJson.parseToJsonElement(output.trim()) as? JsonObject }.getOrNull()
        MemoryToolOutcome.of(toolName, json)
    } ?: return
    val run = LocalMemoryBotsCommand.current
    var asking by remember { mutableStateOf(false) }
    var approved by rememberSaveable(output) { mutableStateOf(false) }
    val (icon, words, tint) = when (outcome) {
        is MemoryToolOutcome.Saved -> Triple(Lucide.Brain, outcome.usage?.let { stringResource(Res.string.mbots_tool_saved_usage, it) } ?: stringResource(Res.string.mbots_tool_saved), Theme[colors][success])
        is MemoryToolOutcome.Waiting -> Triple(Lucide.Clock, stringResource(if (approved) Res.string.mbots_tool_approve_sent else Res.string.mbots_tool_waiting), Theme[colors][warning])
        is MemoryToolOutcome.Full -> Triple(Lucide.TriangleAlert, stringResource(Res.string.mbots_tool_full), Theme[colors][danger])
        is MemoryToolOutcome.Blocked -> Triple(Lucide.ShieldOff, stringResource(Res.string.mbots_tool_blocked, outcome.message.take(120)), Theme[colors][textTertiary])
    }
    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        Text(words, style = Theme[typography][caption], color = tint, modifier = Modifier.weight(1f, fill = false))
        if (outcome is MemoryToolOutcome.Waiting && run != null && !approved) {
            Button(stringResource(Res.string.mbots_pending_approve), onClick = { asking = true }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
        }
    }
    if (outcome is MemoryToolOutcome.Waiting && run != null) {
        Dialog(
            visible = asking,
            onDismissRequest = { asking = false },
            title = stringResource(Res.string.mbots_pending_approve),
            message = stringResource(Res.string.mbots_tool_approve_detail, outcome.pendingId),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { asking = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.mbots_pending_approve), onClick = {
                    asking = false
                    approved = true
                    run("memory", "approve ${outcome.pendingId}")
                }, size = ButtonSize.Small)
            },
        )
    }
}
