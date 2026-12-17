package dev.hermeskotlin.ui.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.journey.JourneyNode
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import dev.hermeskotlin.designsystem.text as textColor

/** How a change to a journey node went: done (with the gateway's words, if any), or refused with its reason. */
sealed interface JourneyEditOutcome {
    data class Done(val message: String?) : JourneyEditOutcome

    data class Failed(val message: String) : JourneyEditOutcome
}

/** Rewriting or deleting what the agent learned: a memory chunk, or a skill's SKILL.md (archived, not deleted). */
interface JourneyEdits {
    suspend fun save(node: JourneyNode, content: String): JourneyEditOutcome

    suspend fun delete(node: JourneyNode): JourneyEditOutcome

    /** The node's text on the gateway now, so a save over a change made meanwhile is refused; null when unknown. */
    suspend fun current(node: JourneyNode): String? = null

    /** The gateway and profile the list was read from, which versions of its nodes are kept under; null keeps none. */
    val versionScope: Pair<dev.hermeskotlin.core.gateway.GatewayUrl, String?>? get() = null
}

/** What a node's page is asking before it changes the gateway. */
internal enum class JourneyAsk { Save, Delete }

/**
 * A node's Edit and Delete, and the editor they open, below its title on its page. Both ask first: saving
 * rewrites the memory or SKILL.md on the gateway, and deleting removes a memory for good (a skill is archived,
 * so `hermes curator restore` brings it back). After either, [onChanged] takes the page back to the list,
 * which reads the graph again: a memory's id is its place in its file, so the others' ids move.
 */
internal class JourneyNodeEditing(private val node: JourneyNode) {
    val draft = TextFieldState()
    var editing by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var ask by mutableStateOf<JourneyAsk?>(null)
    var opened: String = ""
        private set

    fun start(content: String) {
        opened = content
        draft.setTextAndPlaceCursorAtEnd(content)
        error = null
        editing = true
    }

    val dirty: Boolean get() = editing && draft.text.toString() != opened

    /** The node's earlier versions are shown (memorybots/DocReview.kt). */
    var history by mutableStateOf(false)
}

/** The Edit and Delete buttons by a node's title; shown once its text has come. */
@Composable
internal fun JourneyNodeActions(node: JourneyNode, editing: JourneyNodeEditing, content: String?, edits: JourneyEdits? = null) {
    // Earlier versions kept on this device, restored into the editor (memorybots/JourneyHooks.kt).
    if (content != null && edits != null) dev.hermeskotlin.ui.memorybots.JourneyNodeHistory(node, editing, content, edits)
    if (content == null || editing.editing) return
    IconButton(
        Lucide.Pencil,
        contentDescription = stringResource(Res.string.af2_journey_edit),
        onClick = { editing.start(content) },
        enabled = !editing.busy,
    )
    IconButton(
        Lucide.Trash2,
        contentDescription = stringResource(if (node.isMemory) Res.string.af2_journey_delete else Res.string.af2_journey_archive),
        onClick = { editing.ask = JourneyAsk.Delete },
        enabled = !editing.busy,
    )
}

/**
 * The node's text to rewrite, with Cancel and Save under it; on the desktop Ctrl+S (⌘S) saves too. A save or
 * delete that's refused says why here.
 */
@Composable
internal fun JourneyNodeEditor(node: JourneyNode, editing: JourneyNodeEditing, edits: JourneyEdits, onChanged: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    val emptyMemory = stringResource(Res.string.af2_journey_empty_memory)
    // Save goes through a review of the line diff, refused when the node changed since it was read; what it
    // replaces is kept on this device (memorybots/JourneyHooks.kt).
    var savedWords by remember { mutableStateOf<String?>(null) }
    val review = dev.hermeskotlin.ui.memorybots.rememberJourneySaveFlow(node, edits) { savedWords = it }
    androidx.compose.runtime.LaunchedEffect(review.error) { review.error?.let { editing.error = it } }
    fun requestSave() {
        if (editing.busy) return
        when {
            !editing.dirty -> editing.editing = false
            node.isMemory && editing.draft.text.isBlank() -> editing.error = emptyMemory
            !review.request(editing.opened, editing.draft.text.toString()) -> editing.editing = false
        }
    }

    fun perform(change: suspend () -> JourneyEditOutcome) {
        editing.ask = null
        editing.busy = true
        editing.error = null
        scope.launch {
            try {
                when (val outcome = change()) {
                    is JourneyEditOutcome.Done -> {
                        editing.editing = false
                        onChanged(outcome.message)
                    }
                    is JourneyEditOutcome.Failed -> editing.error = outcome.message
                }
            } finally {
                editing.busy = false
            }
        }
    }

    if (editing.editing) {
        val shape = RoundedCornerShape(Theme[radii][radiusMedium])
        val label = stringResource(Res.string.af2_journey_editor_label, node.title)
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicTextField(
                state = editing.draft,
                readOnly = editing.busy,
                textStyle = Theme[typography][if (node.isMemory) body else code].copy(color = Theme[colors][textColor]),
                cursorBrush = SolidColor(Theme[colors][accent]),
                lineLimits = TextFieldLineLimits.MultiLine(),
                keyboardOptions = KeyboardOptions(capitalization = if (node.isMemory) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 420.dp)
                    .clip(shape)
                    .background(Theme[colors][well])
                    .border(1.dp, Theme[colors][stroke], shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics { contentDescription = label }
                    .onPreviewKeyEvent { event ->
                        val save = event.type == KeyEventType.KeyDown && event.key == Key.S && (event.isCtrlPressed || event.isMetaPressed)
                        if (save) requestSave()
                        save
                    },
            )
            editing.error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Button(
                    stringResource(Res.string.common_cancel),
                    onClick = {
                        editing.editing = false
                        editing.error = null
                    },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    enabled = !editing.busy,
                )
                Button(stringResource(Res.string.af2_journey_save), onClick = ::requestSave, size = ButtonSize.Small, loading = editing.busy)
            }
        }
    } else {
        editing.error?.let {
            Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
    }

    val dismiss = { editing.ask = null }
    dev.hermeskotlin.ui.memorybots.DocReviewDialog(review, node.title) {
        editing.editing = false
        editing.error = null
        onChanged(savedWords)
    }
    val source = node.memorySource?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "MEMORY.md"
    Dialog(
        visible = editing.ask == JourneyAsk.Delete,
        onDismissRequest = dismiss,
        title = if (node.isMemory) stringResource(Res.string.af2_journey_delete_memory_title) else stringResource(Res.string.af2_journey_archive_skill_title, node.title),
        message = if (node.isMemory) stringResource(Res.string.af2_journey_delete_memory_detail, source) else stringResource(Res.string.af2_journey_archive_skill_detail, node.id),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = dismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                stringResource(if (node.isMemory) Res.string.af2_journey_delete else Res.string.af2_journey_archive),
                onClick = { perform { edits.delete(node) } },
                variant = ButtonVariant.Danger,
                size = ButtonSize.Small,
            )
        },
    )
}
