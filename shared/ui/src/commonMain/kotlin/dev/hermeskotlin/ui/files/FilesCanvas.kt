package dev.hermeskotlin.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as WindowDialog
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquarePen
import com.composables.icons.lucide.Table
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.fullScreenDialogProperties
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** A table being edited: a grid of cells, the first row its header. */
internal class FilesTableState(rows: List<List<String>>) {
    val rows = mutableStateListOf<MutableList<TextFieldState>>().apply {
        val width = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        (rows.ifEmpty { listOf(listOf("")) }).forEach { r -> add((r + List(width - r.size) { "" }).map { TextFieldState(it) }.toMutableList()) }
    }
    val columns: Int get() = rows.firstOrNull()?.size ?: 0

    fun addRow() {
        rows.add(MutableList(columns.coerceAtLeast(1)) { TextFieldState() })
    }

    fun addColumn() {
        val copy = rows.map { (it + TextFieldState()).toMutableList() }
        rows.clear()
        rows.addAll(copy)
    }

    fun removeRow() {
        if (rows.size > 1) rows.removeAt(rows.lastIndex)
    }

    fun removeColumn() {
        if (columns <= 1) return
        val copy = rows.map { it.dropLast(1).toMutableList() }
        rows.clear()
        rows.addAll(copy)
    }

    fun markdown(): String = filesTableMarkdown(rows.map { r -> r.map { it.text.toString() } })
}

/**
 * A reply's Open in canvas: straight to the editor when the reply is only text, else a chooser of its code blocks,
 * tables and the whole reply. Send back puts the result in the composer, after a draft already there.
 */
@Composable
internal fun filesCanvasItems(message: dev.hermeskotlin.core.chat.ChatMessage.Assistant, text: String): List<dev.hermeskotlin.ui.sessions.RowMenuItem> {
    val chat = LocalFilesChat.current ?: return emptyList()
    if (message.streaming || text.isBlank()) return emptyList()
    var choosing by remember { mutableStateOf<List<FilesCanvasBlock>?>(null) }
    var editing by remember { mutableStateOf<FilesCanvasBlock?>(null) }
    choosing?.let { blocks ->
        FilesCanvasChooser(blocks, onPick = { editing = it; choosing = null }, onDismiss = { choosing = null })
    }
    editing?.let { block ->
        FilesCanvasEditor(
            block,
            onSendBack = { result ->
                filesPutInComposer(chat.chat, result)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    return listOf(
        dev.hermeskotlin.ui.sessions.RowMenuItem(stringResource(Res.string.files3_canvas_open), Lucide.SquarePen) {
            val blocks = filesCanvasBlocks(text)
            if (blocks.size == 1) editing = blocks.single() else choosing = blocks
        },
    )
}

/** The label of [block] in the canvas's chooser. */
@Composable
private fun filesBlockLabel(block: FilesCanvasBlock): String = when (block) {
    is FilesCanvasBlock.Code -> stringResource(Res.string.files3_canvas_code, block.language.ifBlank { "text" }, block.code.lines().size)
    is FilesCanvasBlock.Table -> stringResource(Res.string.files3_canvas_table, block.rows.size, block.rows.firstOrNull()?.size ?: 0)
    is FilesCanvasBlock.Document -> stringResource(Res.string.files3_canvas_document)
}

/** Which part of a reply to open, when it has code or tables besides its text. */
@Composable
internal fun FilesCanvasChooser(blocks: List<FilesCanvasBlock>, onPick: (FilesCanvasBlock) -> Unit, onDismiss: () -> Unit) {
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.files3_canvas_open), stringResource(Res.string.files3_canvas_choose))
        blocks.forEach { block ->
            val icon = when (block) {
                is FilesCanvasBlock.Code -> Lucide.Code
                is FilesCanvasBlock.Table -> Lucide.Table
                is FilesCanvasBlock.Document -> Lucide.FileText
            }
            SheetAction(filesBlockLabel(block), icon, onClick = { onPick(block) })
        }
    }
}

/**
 * The canvas: a reply's code, document or table, full screen, to change and send back. Send back puts the result into
 * the composer ([onSendBack]) for the user to send; nothing goes to the gateway from here.
 */
@Composable
internal fun FilesCanvasEditor(block: FilesCanvasBlock, onSendBack: (String) -> Unit, onDismiss: () -> Unit) {
    val text = remember(block) {
        TextFieldState(
            when (block) {
                is FilesCanvasBlock.Code -> block.code
                is FilesCanvasBlock.Document -> block.text
                is FilesCanvasBlock.Table -> ""
            },
        )
    }
    val table = remember(block) { (block as? FilesCanvasBlock.Table)?.let { FilesTableState(it.rows) } }
    var preview by remember { mutableStateOf(false) }
    fun result(): String = when (block) {
        is FilesCanvasBlock.Code -> filesCodeMarkdown(block.language, text.text.toString())
        is FilesCanvasBlock.Document -> text.text.toString()
        is FilesCanvasBlock.Table -> table?.markdown().orEmpty()
    }
    WindowDialog(onDismissRequest = onDismiss, properties = fullScreenDialogProperties()) {
        PlatformBackHandler(enabled = true, onBack = onDismiss)
        Column(Modifier.fillMaxSize().background(Theme[colors][background]).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.chat_close), onClick = onDismiss)
                Text(filesBlockLabel(block), style = Theme[typography][label], color = Theme[colors][textColor], modifier = Modifier.weight(1f), maxLines = 1)
                Button(stringResource(Res.string.files3_canvas_send), onClick = { onSendBack(result()) }, size = ButtonSize.Small)
            }
            when (block) {
                is FilesCanvasBlock.Code -> FilesCodeField(text, Modifier.weight(1f).fillMaxWidth())
                is FilesCanvasBlock.Document -> {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip(stringResource(Res.string.files3_canvas_edit), selected = !preview, onClick = { preview = false })
                        Chip(stringResource(Res.string.files3_canvas_preview), selected = preview, onClick = { preview = true })
                    }
                    if (preview) {
                        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) { MarkdownText(text.text.toString()) }
                    } else {
                        FilesCodeField(text, Modifier.weight(1f).fillMaxWidth(), code = false)
                    }
                }
                is FilesCanvasBlock.Table -> if (table != null) FilesTableEditor(table, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FilesCodeField(state: TextFieldState, modifier: Modifier, code: Boolean = true) {
    val style = (if (code) Theme[typography][dev.hermeskotlin.designsystem.code] else Theme[typography][body]).copy(color = Theme[colors][textColor])
    BasicTextField(
        state = state,
        textStyle = style,
        cursorBrush = SolidColor(Theme[colors][accent]),
        modifier = modifier.padding(12.dp).border(1.dp, Theme[colors][stroke], RoundedCornerShape(8.dp)).padding(12.dp),
    )
}

@Composable
private fun FilesTableEditor(table: FilesTableState, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.files3_canvas_add_row), onClick = table::addRow, variant = ButtonVariant.Outline, size = ButtonSize.Small)
            Button(stringResource(Res.string.files3_canvas_add_column), onClick = table::addColumn, variant = ButtonVariant.Outline, size = ButtonSize.Small)
            Button(stringResource(Res.string.files3_canvas_remove_row), onClick = table::removeRow, enabled = table.rows.size > 1, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.files3_canvas_remove_column), onClick = table::removeColumn, enabled = table.columns > 1, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
            table.rows.forEachIndexed { r, row ->
                Row {
                    row.forEach { cell ->
                        val style = (if (r == 0) Theme[typography][label] else Theme[typography][bodySmall]).copy(color = Theme[colors][textColor])
                        BasicTextField(
                            state = cell,
                            textStyle = style,
                            cursorBrush = SolidColor(Theme[colors][accent]),
                            modifier = Modifier.width(140.dp).border(0.5.dp, Theme[colors][stroke]).padding(8.dp),
                        )
                    }
                }
            }
        }
    }
}
