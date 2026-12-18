package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Hash
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Slack
import com.composables.icons.lucide.Smartphone
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.EvidenceCard
import dev.hermeskotlin.core.replycards.EvidenceCards
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Evidence cards (round 4, replies4): a ```source-card block as citation cards and a ```quote-… block as the quoted
 * message, in the same frame as the other drawn blocks (its source a tap away). Only a web address opens, on a tap,
 * through the reply's own link handler; nothing is fetched to draw them.
 */
internal val EvidenceFenceRenderer = ReplyFenceRenderer { fence ->
    if (fence.streaming) return@ReplyFenceRenderer null
    val card = EvidenceCards.parse(fence.language, fence.code) ?: return@ReplyFenceRenderer null
    { EvidenceCardFence(card, fence) }
}

@Composable
internal fun EvidenceCardFence(card: EvidenceCard, fence: ReplyFence) {
    when (card) {
        is EvidenceCard.Sources -> {
            val heading = if (card.sources.size == 1) stringResource(Res.string.replies4_source) else stringResource(Res.string.replies4_sources, card.sources.size)
            FenceCardFrame(heading, Lucide.BookOpen, fence.code, fence.language, fence.style) { SourcesView(card) }
        }
        is EvidenceCard.Quote -> {
            val (heading, icon) = quoteHeading(card.kind)
            FenceCardFrame(heading, icon, fence.code, fence.language, fence.style) { QuoteView(card) }
        }
    }
}

@Composable
private fun quoteHeading(kind: EvidenceCard.Kind): Pair<String, ImageVector> = when (kind) {
    EvidenceCard.Kind.WhatsApp -> stringResource(Res.string.replies4_quote_whatsapp) to Lucide.MessageCircle
    EvidenceCard.Kind.Discord -> stringResource(Res.string.replies4_quote_discord) to Lucide.Hash
    EvidenceCard.Kind.Telegram -> stringResource(Res.string.replies4_quote_telegram) to Lucide.Send
    EvidenceCard.Kind.Slack -> stringResource(Res.string.replies4_quote_slack) to Lucide.Slack
    EvidenceCard.Kind.Sms -> stringResource(Res.string.replies4_quote_sms) to Lucide.Smartphone
    EvidenceCard.Kind.Signal -> stringResource(Res.string.replies4_quote_signal) to Lucide.MessageCircle
    EvidenceCard.Kind.Message -> stringResource(Res.string.replies4_quote_message) to Lucide.MessageSquare
    EvidenceCard.Kind.Email -> stringResource(Res.string.replies4_quote_email) to Lucide.Mail
    EvidenceCard.Kind.File -> stringResource(Res.string.replies4_quote_file) to Lucide.FileText
}

// ── Sources ──────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun SourcesView(card: EvidenceCard.Sources) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        card.sources.forEachIndexed { i, source ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
            SourceView(source, number = if (card.sources.size > 1) i + 1 else null)
        }
    }
}

@Composable
private fun SourceView(source: EvidenceCard.Source, number: Int?) {
    val uris = LocalUriHandler.current
    val url = source.url
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Who published it and when: the publisher (else the site), then the date.
        val byline = listOf(source.publisher.ifEmpty { source.host }, source.date).filter { it.isNotBlank() }.joinToString(" · ")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (number != null) {
                Box(Modifier.size(18.dp).background(Theme[colors][surface2], CircleShape), contentAlignment = Alignment.Center) {
                    Text("$number", style = Theme[typography][caption], color = Theme[colors][textSecondary])
                }
            }
            if (byline.isNotEmpty()) {
                Text(byline, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
        val heading = source.title.ifEmpty { source.host }
        val opens = if (url != null) Modifier.handCursor().clickable(role = Role.Button) { runCatching { uris.openUri(url) } } else Modifier
        Row(opens, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                heading,
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                color = if (url != null) Theme[colors][accentText] else Theme[colors][text],
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (url != null) UnstyledIcon(Lucide.ExternalLink, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.padding(top = 3.dp).size(12.dp))
        }
        if (source.quote.isNotEmpty()) QuotedWords(source.quote)
        if (source.note.isNotEmpty()) {
            Text(source.note, style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
        if (url != null && source.title.isNotEmpty() && source.publisher.isNotEmpty() && source.host.isNotEmpty()) {
            Text(source.host, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The words a source is quoted for: a thin accent rule beside them, in italics. */
@Composable
private fun QuotedWords(words: String) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(Theme[colors][accent].fade(0.7f), CircleShape))
        Text(
            "“$words”",
            style = Theme[typography][bodySmall].copy(fontStyle = FontStyle.Italic),
            color = Theme[colors][textSecondary],
            modifier = Modifier.weight(1f).padding(vertical = 1.dp),
        )
    }
}

// ── Quotes ───────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun QuoteView(quote: EvidenceCard.Quote) {
    val uris = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (quote.kind != EvidenceCard.Kind.File) {
                val initial = quote.sender.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
                Box(Modifier.size(28.dp).background(Theme[colors][surface2], CircleShape), contentAlignment = Alignment.Center) {
                    Text(initial, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][textSecondary])
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                val who = when (quote.kind) {
                    EvidenceCard.Kind.File -> listOf(quote.place, quote.lines.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.replies4_quote_lines, it) }.orEmpty())
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                    else -> quote.sender
                }
                if (who.isNotEmpty()) {
                    Text(
                        who,
                        style = (if (quote.kind == EvidenceCard.Kind.File) Theme[typography][code] else Theme[typography][bodySmall]).copy(fontWeight = FontWeight.Medium),
                        color = Theme[colors][text],
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val where = when (quote.kind) {
                    EvidenceCard.Kind.File -> listOf(quote.sender, quote.time)
                    else -> listOf(quote.place, quote.time)
                }.filter { it.isNotBlank() }.joinToString(" · ")
                if (where.isNotEmpty()) Text(where, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (quote.subject.isNotEmpty()) {
            Text(quote.subject, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val shape = RoundedCornerShape(Theme[radii][radiusSmall])
        if (quote.kind == EvidenceCard.Kind.File) {
            Box(Modifier.fillMaxWidth().background(Theme[colors][well], shape).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(quote.text, style = Theme[typography][code], color = Theme[colors][text])
            }
        } else {
            // The message as a bubble from its sender.
            Box(Modifier.fillMaxWidth().background(Theme[colors][surface2].fade(0.8f), shape).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(quote.text, style = Theme[typography][bodySmall], color = Theme[colors][text])
            }
        }
        if (quote.kind == EvidenceCard.Kind.Email) {
            // Only what the reply quoted: the original is never fetched to draw the card.
            Text(stringResource(Res.string.replies4_quote_snippet), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        val url = quote.url
        if (url != null) {
            Row(
                Modifier.handCursor().clickable(role = Role.Button) { runCatching { uris.openUri(url) } },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                UnstyledIcon(Lucide.ExternalLink, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(12.dp))
                Text(stringResource(Res.string.replies4_quote_open), style = Theme[typography][caption], color = Theme[colors][accentText])
            }
        }
    }
}
