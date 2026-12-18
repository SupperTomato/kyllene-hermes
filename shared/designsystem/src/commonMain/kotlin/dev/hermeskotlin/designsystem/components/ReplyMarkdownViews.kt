package dev.hermeskotlin.designsystem.components

import dev.hermeskotlin.designsystem.fade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareWarning
import com.composables.icons.lucide.OctagonAlert
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import com.mikepenz.markdown.compose.LocalMarkdownTypography
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.elements.MarkdownAlert
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.model.MarkdownAlertType
import com.mikepenz.markdown.utils.findAlertType
import dev.hermeskotlin.designsystem.*
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import kotlinx.coroutines.launch

/** The words the reply renderer says itself; the app provides them in its language, English until then. */
@Immutable
data class ReplyMarkdownWords(
    val note: String = "Note",
    val tip: String = "Tip",
    val important: String = "Important",
    val warning: String = "Warning",
    val caution: String = "Caution",
    val source: String = "Source",
    val sources: String = "Sources",
    val linkAskTitle: String = "Open this address?",
    val linkAskDetail: String = "It isn’t a web page, so it may open another app.",
    val open: String = "Open",
    val cancel: String = "Cancel",
    val copyAddress: String = "Copy address",
    val copyTable: String = "Copy table",
    val copyTableTsv: String = "Copy as TSV",
    val expanded: String = "Expanded",
    val collapsed: String = "Collapsed",
)

val LocalReplyMarkdownWords = staticCompositionLocalOf { ReplyMarkdownWords() }

/**
 * Opens the links the reply passes make for the app itself: `obsidian:` notes and `@session` chats
 * ([ReplyMarkdown.SESSION]). Null (the default) leaves them inert; it never sees web links.
 */
val LocalReplyLinkRouter = staticCompositionLocalOf<((String) -> Unit)?> { null }

// ── Chips in the text ──────────────────────────────────────────────────────────────────────────────────────────────

/** How a chip in the text looks, and the word for a source not yet known. */
@Immutable
internal class ReplyChipLook(val span: SpanStyle, val sourceWord: String)

@Composable
internal fun rememberReplyChipLook(): ReplyChipLook {
    val tint = Theme[colors][accent]
    val ink = Theme[colors][accentText]
    val sourceWord = LocalReplyMarkdownWords.current.source
    return remember(tint, ink, sourceWord) {
        ReplyChipLook(
            SpanStyle(
                color = ink,
                background = tint.copy(alpha = 0.13f),
                fontSize = 0.86.em,
                fontWeight = FontWeight.Medium,
                textDecoration = TextDecoration.None,
            ),
            sourceWord,
        )
    }
}

/**
 * A link the passes made into a chip (a footnote's sources, a `Sources:` pill, a chat, an Obsidian note) appended as
 * one: a tinted, tappable run naming it. Returns false for any other node, which the renderer draws as usual.
 */
internal fun AnnotatedString.Builder.appendReplyChip(content: String, child: ASTNode, look: ReplyChipLook): Boolean {
    val (destination, label) = when (child.type) {
        MarkdownElementTypes.INLINE_LINK -> {
            val destination = child.findChild(MarkdownElementTypes.LINK_DESTINATION)?.getTextInNode(content)?.toString() ?: return false
            val text = child.findChild(MarkdownElementTypes.LINK_TEXT)?.getTextInNode(content)?.toString()?.removePrefix("[")?.removeSuffix("]").orEmpty()
            destination to ReplyMarkdown.unescapeLinkText(text)
        }
        MarkdownElementTypes.AUTOLINK -> {
            val destination = child.getTextInNode(content).toString().removePrefix("<").removeSuffix(">")
            destination to destination
        }
        else -> return false
    }
    val prefix = when {
        destination.startsWith(ReplyMarkdown.CITE) || destination.startsWith(ReplyMarkdown.PILL) -> ""
        destination.startsWith(ReplyMarkdown.SESSION) -> "💬 "
        destination.startsWith(ReplyMarkdown.OBSIDIAN, ignoreCase = true) -> "📝 "
        else -> return false
    }
    val shown = when {
        destination.startsWith(ReplyMarkdown.OBSIDIAN, ignoreCase = true) && (label.isBlank() || label == destination) ->
            ReplyMarkdown.obsidianLabel(destination)
        else -> label.replace(ReplyMarkdown.SOURCE_PLACEHOLDER, look.sourceWord)
    }
    // Kept on one line: a chip split across two reads as two.
    val unbroken = (prefix + shown.take(MAX_CHIP_CHARACTERS)).replace(' ', '\u00A0')
    withLink(LinkAnnotation.Url(destination, TextLinkStyles(style = look.span))) {
        append("\u2009$unbroken\u2009")
    }
    return true
}

private const val MAX_CHIP_CHARACTERS = 48

private fun ASTNode.findChild(type: org.intellij.markdown.IElementType): ASTNode? = children.firstOrNull { it.type == type }

// ── Links the reply opens itself ───────────────────────────────────────────────────────────────────────────────────

/** What a reply's taps opened that it shows itself: the sources of a footnote chip, or an address to confirm. */
@Stable
internal class ReplyLinks {
    var citing by mutableStateOf<List<String>?>(null)
    var confirming by mutableStateOf<String?>(null)

    /**
     * Takes the links that open here, and returns what's left to open as a link: a pill's web address, or [uri] as it
     * was. Null: done here (a chip's sources, an address to confirm, a chat or note given to [router]).
     */
    fun route(uri: String, router: ((String) -> Unit)?): String? = when {
        uri.startsWith(ReplyMarkdown.CITE) -> {
            citing = uri.removePrefix(ReplyMarkdown.CITE).split(',').map(ReplyMarkdown::percentDecode).filter { it.isNotEmpty() }
            null
        }
        uri.startsWith(ReplyMarkdown.PILL) -> uri.removePrefix(ReplyMarkdown.PILL)
        uri.startsWith(ReplyMarkdown.CONFIRM) -> {
            confirming = ReplyMarkdown.percentDecode(uri.removePrefix(ReplyMarkdown.CONFIRM))
            null
        }
        uri.startsWith(ReplyMarkdown.SESSION) || uri.startsWith(ReplyMarkdown.OBSIDIAN, ignoreCase = true) ||
            uri.startsWith(ReplyCommandLinks.SCHEME) -> {
            router?.invoke(uri)
            null
        }
        else -> uri
    }
}

/**
 * The sheet a footnote chip opens and the question an unusual address in code asks, for a reply whose Markdown
 * source is [source]. [web] opens web links (only those); [device] opens a confirmed address as the device does.
 */
@Composable
internal fun ReplyLinkOverlays(links: ReplyLinks, source: String, web: UriHandler, device: UriHandler) {
    // Composed only once a tap opened one: every paragraph of every reply has these, so they must cost nothing idle.
    if (links.citing == null && links.confirming == null) return
    val labels = links.citing
    val sources = remember(source, labels) {
        if (labels == null) emptyList() else {
            val known = ReplyMarkdown.scanFootnotes(source)
            labels.map { known[it] ?: ReplySource(it, "", null) }
        }
    }
    ReplySourcesSheet(labels != null, sources, onDismiss = { links.citing = null }, onOpen = { url -> links.citing = null; web.openUri(url) })
    val address = links.confirming
    val words = LocalReplyMarkdownWords.current
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Dialog(
        visible = address != null,
        onDismissRequest = { links.confirming = null },
        title = words.linkAskTitle,
        message = words.linkAskDetail,
        actions = {
            Button(words.cancel, onClick = { links.confirming = null }, variant = ButtonVariant.Ghost)
            Button(words.copyAddress, onClick = {
                val copied = address.orEmpty()
                links.confirming = null
                scope.launch { clipboard.setClipEntry(plainTextClipEntry(copied)) }
            }, variant = ButtonVariant.Ghost)
            Button(words.open, onClick = {
                val target = address
                links.confirming = null
                if (target != null) runCatching { device.openUri(target) }
            })
        },
    ) {
        // The whole address, so what a tap would open is plain before it does.
        Text(address.orEmpty(), style = Theme[typography][code], color = Theme[colors][textSecondary])
    }
}

/**
 * The sources a reply cites, as a sheet: each one's title, what the footnote says of it (the site), and its host; a
 * tap opens it through [onOpen]. Nothing is fetched to draw it: no favicons, no previews.
 */
@Composable
fun ReplySourcesSheet(visible: Boolean, sources: List<ReplySource>, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val words = LocalReplyMarkdownWords.current
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(words.sources)
        sources.forEach { source ->
            val url = source.url
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .then(if (url != null) Modifier.handCursor().clickable(role = Role.Button) { onOpen(url) } else Modifier)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(28.dp).background(Theme[colors][surface2], CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(source.label.take(3), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        source.title.ifBlank { source.host.ifBlank { words.source } },
                        style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                        color = Theme[colors][text],
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val line = listOf(source.note, source.host).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    if (line.isNotEmpty()) {
                        Text(line, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (url != null) UnstyledIcon(Lucide.ExternalLink, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            }
        }
    }
}

// ── GitHub alerts ──────────────────────────────────────────────────────────────────────────────────────────────────

/**
 * A GitHub alert (`> [!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`) as a callout: a soft panel in the
 * alert's colour, its icon and title in the app's words, its content as Markdown, as Hermes Desktop draws one.
 */
@Composable
internal fun ReplyAlert(model: MarkdownComponentModel) {
    val type = remember(model.node, model.content) { model.node.findAlertType(model.content) } ?: MarkdownAlertType.NOTE
    val words = LocalReplyMarkdownWords.current
    val dark = Theme[colors][background].luminance() < 0.5f
    // Each kind in its category tint: a soft panel of it, and its title and icon in the tint's glyph colour.
    val (hue, icon, title) = when (type) {
        MarkdownAlertType.NOTE -> Triple(Theme[colors][tintPeriwinkle], Lucide.Info, words.note)
        MarkdownAlertType.TIP -> Triple(Theme[colors][tintMint], Lucide.Lightbulb, words.tip)
        MarkdownAlertType.IMPORTANT -> Triple(Theme[colors][tintLilac], Lucide.MessageSquareWarning, words.important)
        MarkdownAlertType.WARNING -> Triple(Theme[colors][tintAmber], Lucide.TriangleAlert, words.warning)
        MarkdownAlertType.CAUTION -> Triple(Theme[colors][tintRose], Lucide.OctagonAlert, words.caution)
    }
    val tint = tintedIconColors(hue, dark, Theme[colors][text], Theme[colors][surface2]).second
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(hue.copy(alpha = if (dark) 0.10f else 0.14f))
            .border(1.dp, hue.copy(alpha = if (dark) 0.30f else 0.45f), shape),
    ) {
        MarkdownAlert(
            model.content,
            model.node,
            type,
            title = title,
            icon = icon,
            accent = tint,
            style = LocalMarkdownTypography.current.alertTitle.copy(fontWeight = FontWeight.SemiBold, color = tint),
        )
    }
}

// ── Fenced blocks ──────────────────────────────────────────────────────────────────────────────────────────────────

/** One fenced block of a reply: its [code], its [language] (the info string's first word; null without one). */
@Immutable
class ReplyFence(val code: String, val language: String?, val style: TextStyle, val streaming: Boolean)

/**
 * Draws some fenced blocks as something other than code: a block it takes gets its view from [claim], one it leaves
 * gets null and goes to the next renderer, the last of them being the code block. The app (and later features: charts,
 * diagrams) may add renderers ahead of these through [LocalReplyFenceRenderers].
 */
fun interface ReplyFenceRenderer {
    fun claim(fence: ReplyFence): (@Composable () -> Unit)?
}

/** `<details>` sections ([ReplyMarkdown.foldDetails]) as a folded section. */
val DetailsFenceRenderer = ReplyFenceRenderer { fence ->
    val (summary, open) = ReplyMarkdown.detailsOf(fence.language) ?: return@ReplyFenceRenderer null
    { DetailsSection(summary, fence.code, open, fence.streaming) }
}

/** A block that holds a single address and nothing else, as a link: a long one wrapped in a fence opens whole again. */
val UrlFenceRenderer = ReplyFenceRenderer { fence ->
    val language = fence.language?.lowercase().orEmpty()
    if (language !in URL_FENCE_LANGUAGES) return@ReplyFenceRenderer null
    val url = urlOnlyFence(fence.code) ?: return@ReplyFenceRenderer null
    val target = ReplyMarkdown.codeUrlTarget(url) ?: return@ReplyFenceRenderer null
    { UrlBlock(url, target) }
}

private val URL_FENCE_LANGUAGES = setOf("", "text", "txt", "plain", "plaintext", "url", "uri", "link")

/** The single address a fence's [code] holds once its whitespace is taken out (it may wrap mid-address), or null. */
fun urlOnlyFence(code: String): String? {
    val flat = code.trim().filterNot { it.isWhitespace() }
    if (flat.isEmpty() || flat.length > 2048) return null
    if (!Regex("""^[A-Za-z][A-Za-z0-9+.-]*://\S+$""").matches(flat)) return null
    // Several lines that each are an address are a list, not one address cut by the wrap.
    val lines = code.trim().lines().filter { it.isNotBlank() }
    if (lines.size > 1 && lines.drop(1).any { Regex("""^\s*[A-Za-z][A-Za-z0-9+.-]*://""").containsMatchIn(it) }) return null
    return ReplyMarkdown.trimUrl(flat)
}

/** The renderers [MarkdownText] asks, in order, before drawing a fence as code. */
val DefaultReplyFenceRenderers: List<ReplyFenceRenderer> = listOf(DetailsFenceRenderer, UrlFenceRenderer)

val LocalReplyFenceRenderers = staticCompositionLocalOf { DefaultReplyFenceRenderers }

/** Every fenced block of a reply goes through here: the first renderer that claims it draws it, else the code block. */
@Composable
internal fun ReplyFenceBlock(model: MarkdownComponentModel) {
    val renderers = LocalReplyFenceRenderers.current
    val streaming = LocalStreaming.current
    MarkdownCodeFence(model.content, model.node, block = { code, language, style ->
        val fence = remember(code, language, style, streaming) { ReplyFence(code, language, style, streaming) }
        // A renderer whose parser throws on an odd block leaves that block as code, never the reply unreadable.
        val view = remember(fence, renderers) { renderers.firstNotNullOfOrNull { runCatching { it.claim(fence) }.getOrNull() } }
        if (view != null) view() else CodeBlock(code, language, style)
    })
}

/** A `<details>` section: its summary on a row that opens and folds it, its content as Markdown under it. */
@Composable
internal fun DetailsSection(summary: String, content: String, startsOpen: Boolean, streaming: Boolean) {
    var open by rememberSaveable(summary) { mutableStateOf(startsOpen) }
    val words = LocalReplyMarkdownWords.current
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .animateContentSize(),
    ) {
        DisableSelection {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .handCursor()
                    .clickable(role = Role.Button) { open = !open }
                    .semantics { stateDescription = if (open) words.expanded else words.collapsed }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnstyledIcon(
                    Lucide.ChevronRight,
                    contentDescription = null,
                    tint = Theme[colors][textTertiary],
                    modifier = Modifier.size(16.dp).rotate(if (open) 90f else 0f),
                )
                Box(Modifier.weight(1f)) {
                    if (summary.isBlank()) {
                        Text("…", style = Theme[typography][body], color = Theme[colors][textSecondary])
                    } else {
                        MarkdownText(summary, textStyle = Theme[typography][body].copy(fontWeight = FontWeight.Medium))
                    }
                }
            }
        }
        if (open) {
            Box(Modifier.fillMaxWidth().background(Theme[colors][surface2].fade(0.4f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                MarkdownText(content, streaming = streaming)
            }
        }
    }
}

/** A fenced address as a link: tappable, wrapping anywhere, and a Copy. */
@Composable
private fun UrlBlock(url: String, target: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(Theme[colors][well])
            .border(1.dp, Theme[colors][stroke], shape)
            .padding(start = 12.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Link, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
        val linkStyle = Theme[typography][code].copy(color = Theme[colors][accentText], textDecoration = TextDecoration.Underline)
        BasicText(
            buildAnnotatedLink(url, target, linkStyle.toSpanStyle()),
            style = Theme[typography][code].copy(color = Theme[colors][accentText]),
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
        )
        // The link goes through the reply's own handler, which shows an unusual address before it opens.
        DisableSelection { CopyButton(url) }
    }
}

private fun buildAnnotatedLink(shown: String, target: String, style: SpanStyle): AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        // Zero-width spaces after the separators let a long address wrap at them instead of anywhere.
        withLink(LinkAnnotation.Url(target, TextLinkStyles(style = style))) { append(shown.replace(Regex("([/?&=#])"), "$1\u200B")) }
    }

// ── Tables ─────────────────────────────────────────────────────────────────────────────────────────────────────────

/** A table's rows as Markdown or as tab-separated text, from its cells as the reply wrote them. */
internal object ReplyTableText {
    private val ISOLATES = Regex("[\u2066-\u2069]")
    private val MATH_LINK = Regex("""!\[math]\((luna-math:[^)]*)\)""")
    private val CHIP_LINK = Regex("""\[((?:\\.|[^\]\\])*)]\((?:luna-[a-z]+:|obsidian:)[^)]*\)""")
    private val MD_LINK = Regex("""\[((?:\\.|[^\]\\])*)]\([^)]*\)""")

    /** A cell's text as written: the renderer's own marks (direction isolates, typeset formulas, chips) undone. */
    fun cellSource(raw: String): String = raw.trim()
        .replace(ISOLATES, "")
        .replace(MATH_LINK) { m -> MathMarkup.formula(m.groupValues[1])?.let { if (it.display) "$$${it.latex}$$" else "$${it.latex}$" } ?: m.value }
        .replace(CHIP_LINK) { m -> ReplyMarkdown.unescapeLinkText(m.groupValues[1]).replace(ReplyMarkdown.SOURCE_PLACEHOLDER, "") }

    /** [rows] (the first is the header) as a Markdown table, with each column's alignment from [alignments]. */
    fun markdown(rows: List<List<String>>, alignments: List<String> = emptyList()): String {
        if (rows.isEmpty()) return ""
        val columns = rows.maxOf { it.size }
        fun line(cells: List<String>) = (0 until columns).joinToString(" | ", "| ", " |") { cells.getOrElse(it) { "" }.replace("\n", " ") }
        val rule = (0 until columns).joinToString(" | ", "| ", " |") { alignments.getOrElse(it) { "---" }.ifBlank { "---" } }
        return buildString {
            append(line(rows.first())).append('\n').append(rule)
            rows.drop(1).forEach { append('\n').append(line(it)) }
        }
    }

    /** [rows] as tab-separated text, ready to paste into a spreadsheet: inline Markdown taken off. */
    fun tsv(rows: List<List<String>>): String = rows.joinToString("\n") { cells ->
        cells.joinToString("\t") { cell ->
            cell.replace(MD_LINK) { ReplyMarkdown.unescapeLinkText(it.groupValues[1]) }
                .replace("\\|", "|")
                .replace(Regex("""(\*\*|__|~~|`)"""), "")
                .replace('\t', ' ').replace('\n', ' ')
                .trim()
        }
    }

    /** A separator row's cells (`:---`, `:---:`, `---:`) as the column alignments a copy keeps. */
    fun alignments(separator: String): List<String> = separator.trim().trim('|').split('|').map { cell ->
        val c = cell.trim()
        val left = c.startsWith(':')
        val right = c.endsWith(':')
        when {
            left && right -> ":---:"
            right -> "---:"
            left -> ":---"
            else -> "---"
        }
    }
}

/**
 * A table's Copy pills, over its end: Markdown, and on a desktop tab-separated text for a spreadsheet too. [leading]
 * goes just before them (a sorted table's "Sorted by" chip).
 */
@Composable
internal fun TableCopyRow(markdown: String, tsv: String, leading: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    val words = LocalReplyMarkdownWords.current
    DisableSelection {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            val desktop = LocalDesktopLayout.current
            LabelledCopyPill(markdown, words.copyTable, atEnd = !desktop)
            if (desktop) LabelledCopyPill(tsv, words.copyTableTsv, atEnd = true)
        }
    }
}

@Composable
private fun LabelledCopyPill(value: String, label: String, atEnd: Boolean) {
    val (copied, copy) = rememberCopy(value)
    val tint = Theme[colors][textTertiary]
    val words = LocalDesignWords.current
    com.composeunstyled.UnstyledButton(
        onClick = copy,
        modifier = Modifier.heightIn(min = 32.dp).handCursor().clip(RoundedCornerShape(Theme[radii][radiusSmall])),
        indication = rememberHoverIndication(tint),
        contentPadding = PaddingValues(start = 4.dp, end = if (atEnd) 0.dp else 4.dp),
    ) {
        Row(
            Modifier.background(Theme[colors][surface3], CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(if (copied) Lucide.Check else Lucide.Copy, contentDescription = null, tint = tint, modifier = Modifier.size(11.dp))
            Text(if (copied) words.copied else label, style = Theme[typography][caption], color = tint)
        }
    }
}
