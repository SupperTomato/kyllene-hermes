package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.ShieldQuestion
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.ReplyMarkdown
import dev.hermeskotlin.designsystem.components.ReplySource
import dev.hermeskotlin.designsystem.components.ReplySourcesSheet
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** How sure a reply sounds. */
internal enum class Markdown3Confidence { High, Medium, Low }

/** Where a finished reply came from: the links it gave, how sure it sounds, the tools it ran, whether it used memory. */
internal data class Markdown3Provenance(
    val sources: List<ReplySource> = emptyList(),
    val confidence: Markdown3Confidence? = null,
    val tools: List<String> = emptyList(),
    val fromMemory: Boolean = false,
) {
    val isEmpty: Boolean get() = sources.isEmpty() && confidence == null && tools.isEmpty() && !fromMemory
}

/** A line the reply ends or starts with saying how sure it is: `Confidence: high`, `**Confidence** – low`. */
private val CONFIDENCE_LINE = Regex(
    """^\s*(?:[-*>]\s*)?[*_]*confidence(?:\s+level)?[*_]*\s*[:\-–—]\s*[*_]*\s*(high|medium|moderate|low)\b""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
)

/** Words that say the reply isn't sure of itself. */
private val HEDGING = Regex(
    """\b(I'?m not (?:sure|certain)|I am not (?:sure|certain)|I (?:couldn'?t|could not|can'?t|cannot) (?:verify|confirm)|unverified|""" +
        """may be (?:wrong|outdated|inaccurate)|might be (?:wrong|outdated)|I don'?t have (?:live|current|real-time) """ +
        """|as of my (?:last|knowledge)|not (?:fully )?confirmed)""",
    RegexOption.IGNORE_CASE,
)

private val FENCED = Regex("""(?ms)^\s*(`{3,}|~{3,}).*?(?:^\s*\1\s*$|\z)""")
private val INLINE_LINK = Regex("""(?<!!)\[([^\]\n]*)]\((https?://[^)\s]+)\)""")
private val BARE_LINK = Regex("""(?<![(<\[])\bhttps?://[^\s<>()\[\]`]+""")

/** Tool names that look things up on the web. */
private fun isWebTool(name: String): Boolean {
    val n = name.lowercase()
    return n.startsWith("web_") || n.startsWith("browser") || n == "fetch" || n == "search" || "web_search" in n || "web_extract" in n
}

/**
 * Where [reply] (its Markdown) came from, given the [tools] its turn ran: its sources (footnotes first, then links,
 * each address once), an explicit confidence line, else hedging words (low), else two or more sources or a web lookup
 * (high); and whether a memory tool ran. Read from the reply alone: nothing is fetched.
 */
internal fun markdown3Provenance(reply: String, tools: List<String>): Markdown3Provenance {
    if (reply.isBlank()) return Markdown3Provenance()
    val sources = ArrayList<ReplySource>()
    val seen = HashSet<String>()
    ReplyMarkdown.scanFootnotes(reply).values.forEach { source ->
        val url = source.url ?: return@forEach
        if (seen.add(url)) sources += source
    }
    val prose = FENCED.replace(reply, "")
    INLINE_LINK.findAll(prose).forEach { m ->
        val url = m.groupValues[2]
        if (seen.add(url) && ReplyMarkdown.isWebUrl(url)) sources += ReplySource((sources.size + 1).toString(), m.groupValues[1].trim(), url)
    }
    BARE_LINK.findAll(prose).forEach { m ->
        val url = ReplyMarkdown.trimUrl(m.value)
        if (seen.add(url) && ReplyMarkdown.isWebUrl(url)) sources += ReplySource((sources.size + 1).toString(), "", url)
    }
    val ran = tools.filter { it.isNotBlank() }.distinct()
    val explicit = CONFIDENCE_LINE.find(prose)?.groupValues?.get(1)?.lowercase()
    val confidence = when {
        explicit == "high" -> Markdown3Confidence.High
        explicit == "low" -> Markdown3Confidence.Low
        explicit != null -> Markdown3Confidence.Medium
        HEDGING.containsMatchIn(prose) -> Markdown3Confidence.Low
        sources.size >= 2 || ran.any(::isWebTool) -> Markdown3Confidence.High
        else -> null
    }
    return Markdown3Provenance(
        sources = sources,
        confidence = confidence,
        tools = ran,
        fromMemory = ran.any { "memory" in it.lowercase() },
    )
}

/**
 * Under a finished reply (Settings › Chat, Reply chips; off by default): how sure it sounds, `N sources` (a tap lists
 * them), `From memory`, and the tools that ran. Nothing shows for a reply with none of these.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Markdown3ReplyChips(message: ChatMessage.Assistant, text: String) {
    if (message.streaming || !LocalAppSettings.current.markdown3.replyChips) return
    val toolNames = remember(message.tools) { message.tools.map { it.name } }
    val provenance = remember(text, toolNames) { markdown3Provenance(text, toolNames) }
    // How much memory the turn recalled, kept on the reply (replycards/MemoryCards.kt).
    val recall = dev.hermeskotlin.ui.replycards.rememberReplyMemoryRecall(message)
    if (provenance.isEmpty && recall == null) return
    var listing by remember { mutableStateOf(false) }
    val uris = LocalUriHandler.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        provenance.confidence?.let { level ->
            val (icon, words, tint) = when (level) {
                Markdown3Confidence.High -> Triple(Lucide.ShieldCheck, stringResource(Res.string.markdown3_confidence_high), Theme[colors][success])
                Markdown3Confidence.Medium -> Triple(Lucide.ShieldQuestion, stringResource(Res.string.markdown3_confidence_medium), Theme[colors][warning])
                Markdown3Confidence.Low -> Triple(Lucide.ShieldAlert, stringResource(Res.string.markdown3_confidence_low), Theme[colors][danger])
            }
            Markdown3Chip(icon, words, tint)
        }
        if (provenance.sources.isNotEmpty()) {
            val count = provenance.sources.size
            Markdown3Chip(Lucide.Globe, pluralStringResource(Res.plurals.markdown3_sources_count, count, count), onClick = { listing = true })
        }
        if (recall != null) Markdown3Chip(Lucide.Brain, dev.hermeskotlin.ui.replycards.memoryRecallWords(recall))
        else if (provenance.fromMemory) Markdown3Chip(Lucide.Brain, stringResource(Res.string.markdown3_from_memory))
        if (provenance.tools.isNotEmpty()) {
            val shown = provenance.tools.take(3).joinToString(", ") + if (provenance.tools.size > 3) " +${provenance.tools.size - 3}" else ""
            Markdown3Chip(Lucide.Wrench, shown)
        }
    }
    ReplySourcesSheet(
        visible = listing,
        sources = provenance.sources,
        onDismiss = { listing = false },
        onOpen = { url ->
            listing = false
            if (ReplyMarkdown.isWebUrl(url)) runCatching { uris.openUri(url) }
        },
    )
}

@Composable
private fun Markdown3Chip(icon: ImageVector, words: String, tint: Color? = null, onClick: (() -> Unit)? = null) {
    val ink = Theme[colors][textSecondary]
    Row(
        Modifier
            .heightIn(min = 26.dp)
            .background(Theme[colors][surface2], CircleShape)
            .then(if (onClick != null) Modifier.handCursor().clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = tint ?: Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
        Text(words, style = Theme[typography][caption], color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
