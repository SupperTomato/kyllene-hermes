package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bold
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.Italic
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.List
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquareCode
import com.composables.icons.lucide.TextQuote
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

// ── Drawing a sent prompt as Markdown ──────────────────────────────────────────────────────────────────────────────

private val LOOKS_LIKE_MARKDOWN = Regex(
    """(\*\*\S|__\S|~~\S|`[^`\n]+`|^\s{0,3}#{1,6}\s|^\s*[-*+]\s+\S|^\s*\d+[.)]\s+\S|^\s*>|\[[^\]\n]+]\([^)\s]+\)|^\s*\|.*\|\s*$|^\s*(```|~~~))""",
    RegexOption.MULTILINE,
)

/** Whether [prompt] has Markdown in it worth drawing; plain words keep the bubble as it was. */
internal fun markdown3LooksLikeMarkdown(prompt: String): Boolean = LOOKS_LIKE_MARKDOWN.containsMatchIn(prompt)

/** Whether the user's prompts are drawn as Markdown (Settings › Chat, Markdown in my messages; off by default). */
@Composable
internal fun markdown3PromptsOn(prompt: String): Boolean =
    LocalAppSettings.current.markdown3.markdownInPrompts && remember(prompt) { markdown3LooksLikeMarkdown(prompt) }

/**
 * A sent prompt drawn as Markdown in [color] on the bubble, folded to [foldLines] lines' height while [folded]; tells
 * [onLong] whether it runs past that. Only the look changes: the prompt sent, copied and edited is what was typed.
 */
@Composable
internal fun Markdown3PromptText(prompt: String, color: Color, folded: Boolean, foldLines: Int, onLong: (Boolean) -> Unit) {
    val style = Theme[typography][body].copy(color = color)
    val density = LocalDensity.current
    val lineHeight = with(density) { (if (style.lineHeight.isSp) style.lineHeight else style.fontSize * 1.4f).toPx() }
    val foldPx = (lineHeight * foldLines).toInt()
    Box(
        Modifier.clipToBounds().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints.copy(maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
            onLong(placeable.height > foldPx)
            val height = if (folded) minOf(placeable.height, foldPx) else placeable.height
            layout(placeable.width, height.coerceAtMost(constraints.maxHeight)) { placeable.place(0, 0) }
        },
    ) {
        MarkdownText(prompt, textStyle = style, linkTint = color)
    }
}

// ── Styling Markdown as it's typed ─────────────────────────────────────────────────────────────────────────────────

/** What a run of the composer's text is, for styling. */
internal enum class Markdown3Mark { Marker, Bold, Italic, Strike, Code, Heading, ListMarker, Quote, Link }

/**
 * The Markdown in [source] as runs to style: the text itself, every character kept (markers are dimmed, not hidden),
 * so offsets map one to one and nothing about what is sent changes. Fenced code first, then code spans, so the inline
 * rules skip their insides.
 */
internal fun markdown3Marks(source: String): List<Pair<Markdown3Mark, IntRange>> {
    if (source.isEmpty()) return emptyList()
    val marks = ArrayList<Pair<Markdown3Mark, IntRange>>()
    val masked = source.toCharArray()
    fun mask(range: IntRange) = range.forEach { masked[it] = ' ' }
    Regex("""(?ms)^[ \t]*(`{3,}|~{3,})[^\n]*\n.*?(?:^[ \t]*\1[ \t]*$|\z)""").findAll(source).forEach { m ->
        marks += Markdown3Mark.Code to m.range
        mask(m.range)
    }
    Regex("""`[^`\n]+`""").findAll(masked.concatToString()).forEach { m ->
        marks += Markdown3Mark.Code to m.range
        marks += Markdown3Mark.Marker to m.range.first..m.range.first
        marks += Markdown3Mark.Marker to m.range.last..m.range.last
        mask(m.range)
    }
    val text = masked.concatToString()
    var offset = 0
    for (line in text.split('\n')) {
        Regex("""^(#{1,6})\s""").find(line)?.let { h ->
            if (line.isNotBlank()) marks += Markdown3Mark.Heading to (offset until offset + line.length)
            marks += Markdown3Mark.Marker to (offset until offset + h.value.length)
        }
        Regex("""^\s*(?:[-*+]|\d+[.)])\s(?:\[[ xX]]\s)?""").find(line)?.let { l ->
            marks += Markdown3Mark.ListMarker to (offset + l.range.first until offset + l.range.last + 1)
        }
        if (line.trimStart().startsWith(">")) marks += Markdown3Mark.Quote to (offset until offset + line.length)
        offset += line.length + 1
    }
    val inline = listOf(
        Markdown3Mark.Bold to Regex("""(\*\*|__)(?=\S)(.+?)(?<=\S)\1"""),
        Markdown3Mark.Italic to Regex("""(?<![\w*])(\*)(?=[^\s*])(.+?)(?<=[^\s*])\*(?![\w*])"""),
        Markdown3Mark.Italic to Regex("""(?<![\w_])(_)(?=[^\s_])(.+?)(?<=[^\s_])_(?![\w_])"""),
        Markdown3Mark.Strike to Regex("""(~~)(?=\S)(.+?)(?<=\S)~~"""),
    )
    for ((kind, pattern) in inline) {
        pattern.findAll(text).forEach { m ->
            val inner = m.groups[2]!!.range
            marks += kind to inner
            marks += Markdown3Mark.Marker to (m.range.first until inner.first)
            marks += Markdown3Mark.Marker to inner.last + 1..m.range.last
        }
    }
    Regex("""\[([^\]\n]+)]\(([^)\s]+)\)""").findAll(text).forEach { m ->
        val label = m.groups[1]!!.range
        marks += Markdown3Mark.Link to label
        marks += Markdown3Mark.Marker to m.range.first..m.range.first
        marks += Markdown3Mark.Marker to label.last + 1..m.range.last
    }
    return marks.filter { !it.second.isEmpty() && it.second.first >= 0 && it.second.last < source.length }
}

/** The colours the composer's Markdown takes. */
@Immutable
internal class Markdown3ComposerLook(val dim: Color, val accent: Color, val codeBackground: Color)

/** Styles the composer's Markdown as it is typed; display only (an [OutputTransformation] never changes the text). */
internal class Markdown3ComposerStyle(private val look: Markdown3ComposerLook) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val marks = markdown3Marks(asCharSequence().toString())
        // Markers last, so they dim over the run they belong to.
        for ((kind, range) in marks.sortedBy { if (it.first == Markdown3Mark.Marker) 1 else 0 }) {
            addStyle(styleOf(kind), range.first, range.last + 1)
        }
    }

    private fun styleOf(kind: Markdown3Mark): SpanStyle = when (kind) {
        Markdown3Mark.Marker -> SpanStyle(color = look.dim)
        Markdown3Mark.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
        Markdown3Mark.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
        Markdown3Mark.Strike -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        Markdown3Mark.Code -> SpanStyle(fontFamily = FontFamily.Monospace, background = look.codeBackground)
        Markdown3Mark.Heading -> SpanStyle(fontWeight = FontWeight.Bold)
        Markdown3Mark.ListMarker -> SpanStyle(color = look.accent, fontWeight = FontWeight.SemiBold)
        Markdown3Mark.Quote -> SpanStyle(fontStyle = FontStyle.Italic, color = look.dim)
        Markdown3Mark.Link -> SpanStyle(color = look.accent, textDecoration = TextDecoration.Underline)
    }
}

/** The composer's styling while Markdown in my messages is on, else null (the composer as it was). */
@Composable
internal fun markdown3ComposerStyle(): OutputTransformation? {
    if (!LocalAppSettings.current.markdown3.markdownInPrompts) return null
    val look = Markdown3ComposerLook(
        dim = Theme[colors][textTertiary],
        accent = Theme[colors][accentText],
        codeBackground = Theme[colors][text].copy(alpha = 0.07f),
    )
    return remember(look.dim, look.accent, look.codeBackground) { Markdown3ComposerStyle(look) }
}

// ── The format bar ─────────────────────────────────────────────────────────────────────────────────────────────────

/** [marker] around the selection (or an empty pair with the cursor between), taken off again when it's already there. */
internal fun TextFieldBuffer.markdown3Wrap(marker: String, closing: String = marker) {
    val start = selection.min
    val end = selection.max
    val chars = asCharSequence()
    val wrapped = start >= marker.length && end + closing.length <= chars.length &&
        chars.substring(start - marker.length, start) == marker && chars.substring(end, end + closing.length) == closing
    if (wrapped) {
        replace(end, end + closing.length, "")
        replace(start - marker.length, start, "")
        selection = TextRange(start - marker.length, end - marker.length)
        return
    }
    replace(end, end, closing)
    replace(start, start, marker)
    selection = TextRange(start + marker.length, end + marker.length)
}

/** Each line the selection touches starts with [prefix] (numbered from 1 when [numbered]), or stops when all did. */
internal fun TextFieldBuffer.markdown3LinePrefix(prefix: String, numbered: Boolean = false) {
    val chars = asCharSequence().toString()
    val from = if (selection.min == 0) 0 else chars.lastIndexOf('\n', selection.min - 1) + 1
    val toBreak = chars.indexOf('\n', selection.max)
    val to = if (toBreak < 0) chars.length else toBreak
    val lines = chars.substring(from, to).split('\n')
    val pattern = if (numbered) Regex("""^\d+\.\s""") else Regex("^" + Regex.escape(prefix))
    val all = lines.all { pattern.containsMatchIn(it) }
    val changed = lines.mapIndexed { i, line ->
        when {
            all -> pattern.replaceFirst(line, "")
            numbered -> "${i + 1}. $line"
            else -> prefix + line
        }
    }.joinToString("\n")
    replace(from, to, changed)
    selection = TextRange(from + changed.length)
}

/** The selection (or an empty line) inside a fenced code block. */
internal fun TextFieldBuffer.markdown3CodeBlock() {
    val start = selection.min
    val end = selection.max
    val chars = asCharSequence()
    val before = if (start > 0 && chars[start - 1] != '\n') "\n" else ""
    replace(end, end, "\n```" + if (end < chars.length && chars[end] != '\n') "\n" else "")
    replace(start, start, "$before```\n")
    selection = TextRange(start + before.length + 4, end + before.length + 4)
}

/** The selection as a link's words, the cursor where its address goes. */
internal fun TextFieldBuffer.markdown3Link() {
    val start = selection.min
    val end = selection.max
    replace(end, end, "]()")
    replace(start, start, "[")
    selection = TextRange(end + 3)
}

/**
 * Bold, italic, code, lists, a checklist, a quote, a code block and a link for the composer's text, while Markdown in my
 * messages is on and the composer is in use. Each one edits the text as typing would: what's sent is what's there.
 */
@Composable
internal fun Markdown3FormatBar(state: TextFieldState, shown: Boolean) {
    if (!LocalAppSettings.current.markdown3.markdownInPrompts || !shown) return
    val tint = Theme[colors][textTertiary]
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        FormatButton(Lucide.Bold, stringResource(Res.string.markdown3_format_bold), tint) { state.edit { markdown3Wrap("**") } }
        FormatButton(Lucide.Italic, stringResource(Res.string.markdown3_format_italic), tint) { state.edit { markdown3Wrap("_") } }
        FormatButton(Lucide.Code, stringResource(Res.string.markdown3_format_code), tint) { state.edit { markdown3Wrap("`") } }
        FormatButton(Lucide.List, stringResource(Res.string.markdown3_format_list), tint) { state.edit { markdown3LinePrefix("- ") } }
        FormatButton(Lucide.ListOrdered, stringResource(Res.string.markdown3_format_numbered), tint) { state.edit { markdown3LinePrefix("", numbered = true) } }
        FormatButton(Lucide.ListChecks, stringResource(Res.string.markdown3_format_checklist), tint) { state.edit { markdown3LinePrefix("- [ ] ") } }
        FormatButton(Lucide.TextQuote, stringResource(Res.string.markdown3_format_quote), tint) { state.edit { markdown3LinePrefix("> ") } }
        FormatButton(Lucide.SquareCode, stringResource(Res.string.markdown3_format_code_block), tint) { state.edit { markdown3CodeBlock() } }
        FormatButton(Lucide.Link, stringResource(Res.string.markdown3_format_link), tint) { state.edit { markdown3Link() } }
    }
}

@Composable
private fun FormatButton(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    // Smaller than a full touch target so nine fit a phone's width; the row scrolls when they don't.
    IconButton(icon = icon, contentDescription = label, onClick = onClick, tint = tint, iconSize = 16.dp, modifier = Modifier.size(36.dp))
}
