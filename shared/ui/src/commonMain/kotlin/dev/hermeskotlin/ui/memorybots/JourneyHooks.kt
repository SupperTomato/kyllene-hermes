package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.PinOff
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.journey.JourneyNode
import dev.hermeskotlin.core.memorybots.DocKind
import dev.hermeskotlin.core.memorybots.DocRef
import dev.hermeskotlin.core.memorybots.MemoryGuardApi
import dev.hermeskotlin.core.memorybots.MemoryGuardStatus
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.journey.JourneyEditOutcome
import dev.hermeskotlin.ui.journey.JourneyEdits
import dev.hermeskotlin.ui.journey.JourneyNodeEditing
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The document a journey node is, for its versions: a skill by name, a memory by its place in its file. */
internal fun journeyDocRef(node: JourneyNode, edits: JourneyEdits): DocRef? {
    val (gateway, profile) = edits.versionScope ?: return null
    return DocRef(gateway.value, profile, if (node.isMemory) DocKind.Memory else DocKind.Skill, node.id, label = node.title)
}

/** The save flow for a memory or skill's editor: review, refuse when changed since read, keep what it replaces. */
@Composable
internal fun rememberJourneySaveFlow(node: JourneyNode, edits: JourneyEdits, onSaved: (String?) -> Unit): DocSaveFlow {
    val saved by rememberUpdatedState(onSaved)
    return rememberDocSaveFlow(
        doc = { journeyDocRef(node, edits) },
        reread = { edits.current(node) },
        write = { text ->
            when (val outcome = edits.save(node, text)) {
                is JourneyEditOutcome.Done -> {
                    saved(outcome.message)
                    null
                }
                is JourneyEditOutcome.Failed -> outcome.message
            }
        },
    )
}

/** The node's History button and sheet; a restored version goes into the editor for a normal review and save. */
@Composable
internal fun JourneyNodeHistory(node: JourneyNode, editing: JourneyNodeEditing, content: String, edits: JourneyEdits) {
    val doc = remember(node.id, edits.versionScope) { journeyDocRef(node, edits) } ?: return
    if (!editing.editing) DocHistoryButton(onClick = { editing.history = true }, enabled = !editing.busy)
    DocHistorySheet(
        visible = editing.history,
        doc = doc,
        current = content,
        onRestore = { text ->
            if (!editing.editing) editing.start(content)
            editing.draft.setTextAndPlaceCursorAtEnd(text)
            editing.history = false
        },
        onDismiss = { editing.history = false },
    )
}

private fun guardApi(): MemoryGuardApi? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<MemoryGuardApi>() }.getOrNull()

/**
 * Under a memory's title: a pin, which the memory guard plugin holds against the agent's replace and remove, and
 * which chat saved it and when. Without the plugin it says what's missing.
 */
@Composable
internal fun JourneyMemoryMarks(node: JourneyNode, content: String, edits: JourneyEdits) {
    val api = remember { guardApi() } ?: return
    val (gateway, profile) = edits.versionScope ?: return
    var status by remember(node.id) { mutableStateOf<ApiResult<MemoryGuardStatus>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(gateway, profile, reload) { status = api.status(gateway, profile) }
    val target = if (node.memorySource?.substringAfterLast('/') == "USER.md") "user" else "memory"
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (val s = status) {
            null -> Unit
            is ApiResult.Success -> {
                val pin = s.value.pinFor(content)
                val from = s.value.provenanceFor(content)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    UnstyledIcon(Lucide.MessageSquare, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                    Text(
                        when {
                            from == null -> stringResource(Res.string.mbots_marks_from_unknown)
                            from.sessionTitle.isNullOrBlank() -> stringResource(Res.string.mbots_marks_from_chat, versionTime((from.at * 1000).toLong()))
                            else -> stringResource(Res.string.mbots_marks_from_titled, from.sessionTitle.orEmpty(), versionTime((from.at * 1000).toLong()))
                        },
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        stringResource(if (pin != null) Res.string.mbots_marks_unpin else Res.string.mbots_marks_pin),
                        onClick = {
                            busy = true
                            problem = null
                            scope.launch {
                                val result = if (pin != null) api.unpin(gateway, profile, pin.id) else api.pin(gateway, profile, content.trim(), target)
                                busy = false
                                if (result is ApiResult.Success) reload++ else problem = result.errorMessage
                            }
                        },
                        size = ButtonSize.Small,
                        variant = ButtonVariant.Ghost,
                        leadingIcon = if (pin != null) Lucide.PinOff else Lucide.Pin,
                        loading = busy,
                    )
                }
                if (pin != null) Text(stringResource(Res.string.mbots_marks_pinned, s.value.markDays), style = Theme[typography][caption], color = Theme[colors][accentText])
            }
            else -> if (MemoryGuardApi.missing(s)) {
                Text(stringResource(Res.string.mbots_marks_no_plugin, MemoryGuardApi.PLUGIN), style = Theme[typography][caption], color = Theme[colors][textMuted])
            }
        }
        problem?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][danger]) }
    }
}
