package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsDownUp
import com.composables.icons.lucide.ChevronsUpDown
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.JsonTree
import dev.hermeskotlin.core.replycards.JsonTreeNode
import dev.hermeskotlin.core.replycards.JsonTreeRow
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/**
 * The action a reply's code blocks get in their header (designsystem LocalCodeBlockAction): "Open as tree" on a JSON
 * block, when [jsonTree] is on, ahead of [next] (another feature's action, such as Run in Termux), which still draws.
 * Null when there is nothing to add, so code blocks stay as they were.
 */
@Composable
internal fun replies4CodeBlockAction(jsonTree: Boolean, next: (@Composable (String, String?) -> Unit)?): (@Composable (String, String?) -> Unit)? =
    remember(jsonTree, next) {
        if (!jsonTree) next else { code: String, language: String? ->
            JsonTreeButton(code, language)
            if (next != null) next(code, language)
        }
    }

/** "Open as tree" in a JSON block's header: shown once the block reads as JSON (read off the main thread). */
@Composable
private fun JsonTreeButton(code: String, language: String?) {
    if (!JsonTree.looksLikeJson(language, code)) return
    val tree by produceState<JsonTreeNode?>(null, code) {
        value = withContext(Dispatchers.Default) { runCatching { JsonTree.parse(code) }.getOrNull() }
    }
    val root = tree ?: return
    var open by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.replies4_json_open)
    IconButton(Lucide.ListTree, contentDescription = label, onClick = { open = true }, modifier = Modifier.size(32.dp), tint = Theme[colors][textTertiary], iconSize = 14.dp)
    // Composed only once opened: every JSON block of every reply has this button.
    if (open) JsonTreeSheet(root, onDismiss = { open = false })
}

@Composable
private fun JsonTreeSheet(root: JsonTreeNode, onDismiss: () -> Unit) {
    var visible by remember { mutableStateOf(true) }
    BottomSheet(visible = visible, onDismiss = { visible = false; onDismiss() }) {
        val (values, levels) = remember(root) { JsonTree.size(root) }
        SheetHeader(stringResource(Res.string.replies4_json_title), stringResource(Res.string.replies4_json_summary, values, levels))
        JsonTreeView(root, Modifier.padding(horizontal = 12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            Button(stringResource(Res.string.replies4_close), onClick = { visible = false }, variant = ButtonVariant.Ghost)
        }
    }
}

/** The tree itself: objects and arrays fold and unfold on a tap; a value copies on a tap. */
@Composable
internal fun JsonTreeView(root: JsonTreeNode, modifier: Modifier = Modifier, maxHeight: androidx.compose.ui.unit.Dp = 460.dp) {
    var open by remember(root) { mutableStateOf(JsonTree.initiallyOpen(root)) }
    var showAll by remember(root) { mutableStateOf(emptySet<String>()) }
    var copied by remember(root) { mutableStateOf<String?>(null) }
    val rows = remember(root, open, showAll) { JsonTree.rows(root, open, showAll) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val ink = rememberJsonInk()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                copied?.let { stringResource(Res.string.replies4_json_copied, it) } ?: stringResource(Res.string.replies4_json_copy_hint),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(Lucide.ChevronsUpDown, contentDescription = stringResource(Res.string.replies4_json_expand_all), onClick = { open = JsonTree.containers(root).toSet() },
                modifier = Modifier.size(32.dp), tint = Theme[colors][textTertiary], iconSize = 14.dp)
            IconButton(Lucide.ChevronsDownUp, contentDescription = stringResource(Res.string.replies4_json_collapse_all), onClick = { open = setOf(root.path) },
                modifier = Modifier.size(32.dp), tint = Theme[colors][textTertiary], iconSize = 14.dp)
        }
        val shape = RoundedCornerShape(Theme[radii][radiusMedium])
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(shape).background(Theme[colors][well]).padding(vertical = 6.dp),
        ) {
            items(rows, key = { row -> if (row is JsonTreeRow.Node) row.node.path else "more:" + (row as JsonTreeRow.More).parentPath }) { row ->
                when (row) {
                    is JsonTreeRow.Node -> JsonRow(row, ink, onTap = {
                        val node = row.node
                        if (node.container) {
                            open = if (row.open) open - node.path else open + node.path
                        } else {
                            val value = node.plain
                            scope.launch { clipboard.setClipEntry(plainTextClipEntry(value)) }
                            copied = node.key ?: node.path
                        }
                    })
                    is JsonTreeRow.More -> MoreRow(row) { showAll = showAll + row.parentPath }
                }
            }
        }
    }
}

/** The colours of keys and of each kind of value, from the design system's category tints. */
private class JsonInk(val key: Color, val text: Color, val number: Color, val literal: Color, val muted: Color)

@Composable
private fun rememberJsonInk(): JsonInk {
    val night = Theme[colors][background].luminance() < 0.5f
    val ink = Theme[colors][text]
    val paper = Theme[colors][surface2]
    val glyph = { tint: Color -> tintedIconColors(tint, night, ink, paper).second }
    return JsonInk(
        key = Theme[colors][accentText],
        text = glyph(Theme[colors][tintMint]),
        number = glyph(Theme[colors][tintSky]),
        literal = glyph(Theme[colors][tintLilac]),
        muted = Theme[colors][textTertiary],
    )
}

@Composable
private fun JsonRow(row: JsonTreeRow.Node, ink: JsonInk, onTap: () -> Unit) {
    val node = row.node
    val words = LocalReplyMarkdownWords.current
    val codeStyle = Theme[typography][code]
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 30.dp)
            .handCursor()
            .clickable(role = Role.Button, onClick = onTap)
            .then(if (node.container) Modifier.semantics { stateDescription = if (row.open) words.expanded else words.collapsed } else Modifier)
            .padding(start = 8.dp + (14 * node.depth).dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(16.dp).padding(top = 2.dp), contentAlignment = Alignment.Center) {
            if (node.container) {
                UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = ink.muted, modifier = Modifier.size(12.dp).rotate(if (row.open) 90f else 0f))
            }
        }
        Spacer(Modifier.width(2.dp))
        val line = buildAnnotatedString {
            node.key?.let { k ->
                val shownKey = if (node.depth > 0 && k.all { it.isDigit() }) k else "\"$k\""
                withStyle(SpanStyle(color = ink.key)) { append(shownKey) }
                withStyle(SpanStyle(color = ink.muted)) { append(": ") }
            }
            when (node.kind) {
                JsonTreeNode.Kind.Object -> withStyle(SpanStyle(color = ink.muted)) { append(if (row.open) "{" else "{ ${node.children.size} }") }
                JsonTreeNode.Kind.Array -> withStyle(SpanStyle(color = ink.muted)) { append(if (row.open) "[" else "[ ${node.children.size} ]") }
                JsonTreeNode.Kind.Text -> withStyle(SpanStyle(color = ink.text)) { append(node.value) }
                JsonTreeNode.Kind.Number -> withStyle(SpanStyle(color = ink.number)) { append(node.value) }
                JsonTreeNode.Kind.Boolean, JsonTreeNode.Kind.Null -> withStyle(SpanStyle(color = ink.literal)) { append(node.value) }
            }
        }
        BasicText(line, style = codeStyle.copy(color = Theme[colors][text]), maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MoreRow(row: JsonTreeRow.More, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 30.dp).handCursor().clickable(role = Role.Button, onClick = onTap)
            .padding(start = 26.dp + (14 * row.depth).dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Text(stringResource(Res.string.replies4_json_more, row.hidden), style = Theme[typography][caption], color = Theme[colors][accentText])
    }
}
