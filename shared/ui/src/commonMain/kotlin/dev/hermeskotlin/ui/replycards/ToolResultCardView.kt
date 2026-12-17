package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ToolActivity
import dev.hermeskotlin.core.replycards.ToolResultCard
import dev.hermeskotlin.core.replycards.ToolResultCards
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.chat.decodeImageBitmap
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.io.encoding.Base64

/**
 * A tool's result drawn as a card in its expanded row, above the raw output (still there to read or copy): a `ui` part
 * it returned, or an MCP result's text, pictures, resources and structured fields instead of their JSON.
 */
@Composable
internal fun ToolResultCardView(tool: ToolActivity) {
    if (tool.running) return
    val card = remember(tool.name, tool.output) { runCatching { ToolResultCards.parse(tool.name, tool.output) }.getOrNull() } ?: return
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Column(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, Theme[colors][stroke], shape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (card) {
            is ToolResultCard.Data -> {
                val (title, icon) = dataCardTitle(card.card)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
                    Text(title, style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][textSecondary])
                }
                DataCardBody(card.card)
            }
            is ToolResultCard.Table -> {
                if (card.title.isNotEmpty()) Text(card.title, style = Theme[typography][caption], color = Theme[colors][textSecondary])
                // The reply renderer's own table: fitted, scrolled, with its Copy.
                MarkdownText(remember(card) { markdownTable(card.headers, card.rows) })
            }
            is ToolResultCard.Options -> {
                if (card.title.isNotEmpty()) Text(card.title, style = Theme[typography][bodySmall], color = Theme[colors][text])
                card.options.forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        UnstyledIcon(Lucide.CornerDownRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
                        Text(option, style = Theme[typography][bodySmall], color = Theme[colors][text])
                    }
                }
            }
            is ToolResultCard.Link -> LinkLine(card.title, card.url)
            is ToolResultCard.Mcp -> McpResult(card)
        }
    }
}

@Composable
private fun LinkLine(title: String, url: String) {
    val uris = LocalUriHandler.current
    Row(
        Modifier.handCursor().clickable(role = Role.Button) { runCatching { uris.openUri(url) } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(Lucide.ExternalLink, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(12.dp))
        Text(title, style = Theme[typography][bodySmall], color = Theme[colors][accentText], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun McpResult(card: ToolResultCard.Mcp) {
    if (card.error) Text(stringResource(Res.string.rcards_tool_error), style = Theme[typography][caption], color = Theme[colors][danger])
    card.texts.forEach { MarkdownText(it) }
    card.images.forEach { image ->
        val bitmap = remember(image.base64) { runCatching { decodeImageBitmap(Base64.decode(image.base64), 1024) }.getOrNull() }
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.widthIn(max = 360.dp).heightIn(max = 360.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])))
        }
    }
    card.resources.forEach { r ->
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            UnstyledIcon(Lucide.FileText, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.padding(top = 2.dp).size(12.dp))
            Column {
                if (r.uri.isNotEmpty()) Text(r.uri, style = Theme[typography][code], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r.text.isNotEmpty()) Text(r.text, style = Theme[typography][caption], color = Theme[colors][text], maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (card.facts.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            card.facts.forEach { (k, v) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(k, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.widthIn(max = 150.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(v, style = Theme[typography][caption], color = Theme[colors][text], modifier = Modifier.weight(1f), maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Rows as a Markdown table, `|` in cells escaped. */
internal fun markdownTable(headers: List<String>, rows: List<List<String>>): String {
    val columns = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return ""
    fun cell(s: String) = s.replace("|", "\\|").replace("\n", " ")
    val head = (0 until columns).map { headers.getOrElse(it) { "" } }
    return buildString {
        append(head.joinToString(" | ", "| ", " |") { cell(it) }).append('\n')
        append((0 until columns).joinToString(" | ", "| ", " |") { "---" })
        rows.forEach { r -> append('\n').append((0 until columns).joinToString(" | ", "| ", " |") { cell(r.getOrElse(it) { "" }) }) }
    }
}
