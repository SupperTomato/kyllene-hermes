package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.files.editable
import dev.hermeskotlin.core.files.saveGatewayText
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.media.GatewayFile
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import dev.hermeskotlin.designsystem.text as textColor

/** Writes an edited text file back to the gateway; where a viewer has none, its files are read-only. */
fun interface FileSaver {
    suspend fun save(file: GatewayFile, baseline: String, draft: String, force: Boolean): FileSaveOutcome
}

/**
 * Saves through the dashboard's `POST /api/fs/write-text`, reading the file again first through the same
 * [profile] as it was opened with, so a change made since (by the agent, say) isn't overwritten unasked.
 */
internal fun MediaApi.fileSaver(gateway: GatewayUrl, profile: String?): FileSaver = FileSaver { file, baseline, draft, force ->
    saveGatewayText(
        baseline,
        draft,
        force,
        reread = { readText(gateway, file.path, profile) },
        write = { writeText(gateway, file.path, it, profile) },
    )
}

/** A chat's files save through the chat's own gateway and profile; null when it has neither. */
@Composable
internal fun rememberChatFileSaver(owner: ChatTarget?): FileSaver? {
    val media = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<MediaApi>() }.getOrNull() }
    val gateway = owner?.gateway?.gatewayUrl
    val profile = owner?.profile
    return remember(media, gateway, profile) { if (media != null && gateway != null) media.fileSaver(gateway, profile) else null }
}

/** What the editor is asking before it goes on. */
internal sealed interface FileEditAsk {
    /** Saving writes over the file on the gateway. */
    data object Save : FileEditAsk

    /** The file changed on the gateway since it was opened. */
    data object Conflict : FileEditAsk

    /** Leaving drops the unsaved edits; [then] is where to go. */
    class Discard(val then: () -> Unit) : FileEditAsk
}

/**
 * Editing one file in the viewer: the text it was opened with, the draft, and the question it is asking.
 * [saved] is what the file holds after a save, shown in place of what was first read.
 */
internal class FileEditor(
    private val file: GatewayFile,
    private val saver: FileSaver?,
    private val scope: CoroutineScope,
    private val onNotice: (String, Boolean) -> Unit,
) {
    val draft = TextFieldState()
    var baseline by mutableStateOf<FileText?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var ask by mutableStateOf<FileEditAsk?>(null)
    var saved by mutableStateOf<FileText?>(null)
        private set

    val editing: Boolean get() = baseline != null
    val dirty: Boolean get() = baseline?.let { draft.text.toString() != it.text } == true

    fun canEdit(shown: FileText?): Boolean = saver != null && shown?.editable() == true && !editing

    fun start(shown: FileText) {
        if (!canEdit(shown)) return
        draft.setTextAndPlaceCursorAtEnd(shown.text)
        baseline = shown
    }

    /** Saving asks first, since it writes over the gateway's file; with nothing changed it just stops editing. */
    fun requestSave() {
        if (saving || !editing) return
        if (dirty) ask = FileEditAsk.Save else baseline = null
    }

    /** Stops editing, asking first when there are edits to lose; then goes [then]. */
    fun leave(then: () -> Unit = {}) {
        if (saving) return
        if (dirty) {
            ask = FileEditAsk.Discard(then)
        } else {
            baseline = null
            then()
        }
    }

    fun discard() {
        val going = ask as? FileEditAsk.Discard
        ask = null
        baseline = null
        going?.then?.invoke()
    }

    fun save(force: Boolean) {
        ask = null
        val opened = baseline ?: return
        val saver = saver ?: return
        if (saving) return
        saving = true
        scope.launch {
            try {
                val written = draft.text.toString()
                when (val outcome = saver.save(file, opened.text, written, force)) {
                    is FileSaveOutcome.Saved -> {
                        saved = opened.copy(text = written, byteSize = outcome.byteSize, truncated = false)
                        baseline = null
                        onNotice(getString(Res.string.af2_edit_saved, file.name), false)
                    }
                    FileSaveOutcome.Unchanged -> baseline = null
                    FileSaveOutcome.Conflict -> ask = FileEditAsk.Conflict
                    FileSaveOutcome.TooLarge -> onNotice(getString(Res.string.af2_edit_too_large), true)
                    is FileSaveOutcome.Failed -> onNotice(getString(Res.string.af2_edit_failed, file.name, saveProblemWords(outcome.result)), true)
                }
            } finally {
                saving = false
            }
        }
    }
}

private suspend fun saveProblemWords(result: ApiResult<*>): String =
    if (result is ApiResult.Failed && result.status == 413) {
        getString(Res.string.af2_edit_too_large)
    } else {
        fileProblemWords(fileError(result, whole = true))
    }

/** The viewer's editor for [file], kept while it's open; [onNotice] shows a line under the toolbar. */
@Composable
internal fun rememberFileEditor(file: GatewayFile, saver: FileSaver?, onNotice: (String, Boolean) -> Unit): FileEditor {
    val scope = rememberCoroutineScope()
    val notice by rememberUpdatedState(onNotice)
    val editor = remember(file, saver) { FileEditor(file, saver, scope) { words, error -> notice(words, error) } }
    // System Back while editing stops editing (asking first), rather than closing the file.
    PlatformBackHandler(enabled = editor.editing) { editor.leave() }
    return editor
}

/** The Edit button in the viewer's toolbar, for a text file that can be written back. */
@Composable
internal fun FileEditButton(editor: FileEditor, shown: FileText) {
    if (!editor.canEdit(shown)) return
    IconButton(
        Lucide.Pencil,
        contentDescription = stringResource(Res.string.af2_edit),
        onClick = { editor.start(shown) },
        tint = Theme[colors][textSecondary],
    )
}

/** The toolbar while editing: Cancel and Save. */
@Composable
internal fun RowScope.FileEditToolbar(editor: FileEditor) {
    Spacer(Modifier.weight(1f))
    Button(
        stringResource(Res.string.common_cancel),
        onClick = { editor.leave() },
        variant = ButtonVariant.Ghost,
        size = ButtonSize.Small,
        enabled = !editor.saving,
    )
    Button(
        stringResource(Res.string.af2_edit_save),
        onClick = editor::requestSave,
        size = ButtonSize.Small,
        loading = editor.saving,
    )
}

/**
 * The file's text to edit, set as code. On the desktop Ctrl+S (⌘S) saves and Escape stops editing; it
 * takes the focus as it opens.
 */
@Composable
internal fun FileEditorField(editor: FileEditor, name: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (isDesktop) runCatching { focus.requestFocus() } }
    val label = stringResource(Res.string.af2_edit_field, name)
    BasicTextField(
        state = editor.draft,
        readOnly = editor.saving,
        textStyle = Theme[typography][code].copy(color = Theme[colors][textColor]),
        cursorBrush = SolidColor(Theme[colors][accent]),
        lineLimits = TextFieldLineLimits.MultiLine(),
        // Code and notes, not sentences: no capitals or corrections put in.
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Theme[colors][well])
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .focusRequester(focus)
            .semantics { contentDescription = label }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.S && (event.isCtrlPressed || event.isMetaPressed) -> {
                        editor.requestSave()
                        true
                    }
                    event.key == Key.Escape && isDesktop -> {
                        editor.leave()
                        true
                    }
                    else -> false
                }
            },
    )
}

/** The questions the editor asks: save over the file, overwrite a changed one, drop unsaved edits. */
@Composable
internal fun FileEditDialogs(editor: FileEditor, name: String) {
    val ask = editor.ask
    val dismiss = { editor.ask = null }
    Dialog(
        visible = ask == FileEditAsk.Save,
        onDismissRequest = dismiss,
        title = stringResource(Res.string.af2_edit_save_title, name),
        message = stringResource(Res.string.af2_edit_save_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = dismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.af2_edit_save), onClick = { editor.save(force = false) }, size = ButtonSize.Small)
        },
    )
    Dialog(
        visible = ask == FileEditAsk.Conflict,
        onDismissRequest = dismiss,
        title = stringResource(Res.string.af2_edit_conflict_title, name),
        message = stringResource(Res.string.af2_edit_conflict_detail),
        actions = {
            Button(stringResource(Res.string.af2_edit_keep_editing), onClick = dismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.af2_edit_overwrite), onClick = { editor.save(force = true) }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
    Dialog(
        visible = ask is FileEditAsk.Discard,
        onDismissRequest = dismiss,
        title = stringResource(Res.string.af2_edit_discard_title),
        message = stringResource(Res.string.af2_edit_discard_detail, name),
        actions = {
            Button(stringResource(Res.string.af2_edit_keep_editing), onClick = dismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.af2_edit_discard), onClick = editor::discard, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}
