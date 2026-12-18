package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bus
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Footprints
import com.composables.icons.lucide.IdCard
import com.composables.icons.lucide.LayoutTemplate
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plane
import com.composables.icons.lucide.Sailboat
import com.composables.icons.lucide.Table2
import com.composables.icons.lucide.Ticket
import com.composables.icons.lucide.TrainFront
import com.composables.icons.lucide.TramFront
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replyformats.ReplyFormatCard
import dev.hermeskotlin.core.replyformats.ReplyFormatLayout
import dev.hermeskotlin.core.replyformats.ReplyFormatSpec
import dev.hermeskotlin.core.replyformats.ReplyFormats
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.proactive.LocalProactiveChat
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * A ```luna-format block: drawn as its format's card when the format is one the user approved for this chat's gateway
 * and profile (or a built-in one), its source a tap away; otherwise, or when its data doesn't fit the format, as the
 * code it is. Claimed only when the block names a format; read and checked again when drawn.
 */
internal val ReplyFormatFenceRenderer = ReplyFenceRenderer { fence ->
    if (fence.streaming) return@ReplyFenceRenderer null
    val id = ReplyFormats.formatOf(fence.language, fence.code) ?: return@ReplyFenceRenderer null
    { ReplyFormatFence(id, fence) }
}

/** A ```luna-format-draft block (the agent's answer to "Design a format…"): a preview of the format with Approve. */
internal val ReplyFormatDraftRenderer = ReplyFenceRenderer { fence ->
    if (fence.streaming || fence.language?.lowercase()?.trim() != ReplyFormats.DRAFT_LANGUAGE) return@ReplyFenceRenderer null
    val spec = ReplyFormats.parseDraft(fence.code) ?: return@ReplyFenceRenderer null
    { ReplyFormatDraft(spec, fence) }
}

/** The key formats are kept under for the chat on screen, or null outside a chat. */
@Composable
internal fun replyFormatKey(): String? = LocalProactiveChat.current?.let { ReplyFormats.key(it.gateway.value, it.profile) }

@Composable
private fun ReplyFormatFence(id: String, fence: ReplyFence) {
    val settings = LocalAppSettings.current.replies4
    val key = replyFormatKey()
    val spec = if (settings.replyFormats) {
        ReplyFormats.available(settings.formats, settings.disabledBuiltInFormats, key).firstOrNull { it.id == id }
    } else null
    val card = remember(spec, fence.code) { spec?.let { runCatching { ReplyFormats.card(it, fence.code) }.getOrNull() } }
    if (card == null) {
        ReplyCardsCodeBlock(fence.code, fence.language, fence.style)
        return
    }
    FenceCardFrame(card.title.ifEmpty { card.spec.name }, layoutIcon(card.spec.layout), fence.code, fence.language, fence.style) {
        ReplyFormatCardBody(card)
    }
}

internal fun layoutIcon(layout: ReplyFormatLayout): ImageVector = when (layout) {
    ReplyFormatLayout.Tickets -> Lucide.Ticket
    ReplyFormatLayout.Compare -> Lucide.Table2
    ReplyFormatLayout.Fields -> Lucide.IdCard
}

@Composable
internal fun layoutName(layout: ReplyFormatLayout): String = when (layout) {
    ReplyFormatLayout.Tickets -> stringResource(Res.string.replies4_format_layout_tickets)
    ReplyFormatLayout.Compare -> stringResource(Res.string.replies4_format_layout_compare)
    ReplyFormatLayout.Fields -> stringResource(Res.string.replies4_format_layout_fields)
}

/** A format's card from checked data. */
@Composable
internal fun ReplyFormatCardBody(card: ReplyFormatCard) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (card.summary.isNotEmpty()) Text(card.summary, style = Theme[typography][caption], color = Theme[colors][textSecondary])
        when (card) {
            is ReplyFormatCard.Tickets -> TicketsView(card)
            // The reply's own table: it sorts by a header's tap and keeps its first column while it scrolls.
            is ReplyFormatCard.Compare -> MarkdownText(card.markdownTable())
            is ReplyFormatCard.Fields -> FieldsView(card)
        }
    }
}

// ── Tickets ──────────────────────────────────────────────────────────────────────────────────────────────────────

private fun modeIcon(mode: String): ImageVector = when (mode) {
    "walk", "walking", "foot" -> Lucide.Footprints
    "bus", "coach" -> Lucide.Bus
    "tram", "streetcar", "light rail" -> Lucide.TramFront
    "flight", "plane", "air" -> Lucide.Plane
    "ferry", "boat", "ship" -> Lucide.Sailboat
    else -> Lucide.TrainFront
}

@Composable
private fun TicketsView(card: ReplyFormatCard.Tickets) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        card.legs.forEachIndexed { i, leg ->
            if (leg.mode in setOf("walk", "walking", "foot")) WalkLeg(leg, last = i == card.legs.lastIndex) else TicketLeg(leg)
        }
    }
}

@Composable
private fun WalkLeg(leg: ReplyFormatCard.Leg, last: Boolean) {
    // Lined up with the tickets: the icon over their stubs' icons, the words with their text.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.width(58.dp).height(26.dp), contentAlignment = Alignment.Center) {
            UnstyledIcon(Lucide.Footprints, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
        }
        val words = listOfNotNull(
            stringResource(Res.string.replies4_leg_walk_to, leg.to.ifEmpty { leg.from }),
            leg.duration.takeIf { it.isNotEmpty() },
        ).joinToString(" · ")
        Text(words, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TicketLeg(leg: ReplyFormatCard.Leg) {
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Row(
        // Sized by its content, never by intrinsics: a wrapped row of stops measured that way came out too short on a
        // narrow screen and cut the arrival off.
        Modifier.fillMaxWidth()
            .background(Theme[colors][surface2].fade(0.6f), shape)
            .border(1.dp, Theme[colors][stroke], shape),
    ) {
        // The ticket's stub: the mode and the line.
        Column(
            Modifier.width(58.dp).padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(28.dp).background(Theme[colors][accent].fade(0.18f), CircleShape), contentAlignment = Alignment.Center) {
                UnstyledIcon(modeIcon(leg.mode), contentDescription = leg.mode.ifEmpty { null }, tint = Theme[colors][accentText], modifier = Modifier.size(15.dp))
            }
            if (leg.line.isNotEmpty()) {
                Text(
                    leg.line,
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        // The perforation between stub and ticket, drawn along the ticket's start whatever its height.
        val perforation = Theme[colors][stroke]
        Column(
            Modifier.weight(1f)
                .drawBehind { drawRect(perforation, Offset(0f, 6.dp.toPx()), Size(1.dp.toPx(), (size.height - 12.dp.toPx()).coerceAtLeast(0f))) }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StopLine(leg.depart, leg.from, strong = true)
            if (leg.stops.isNotEmpty()) {
                FlowRow(Modifier.padding(start = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val shown = if (leg.stops.size > 6) leg.stops.take(5) else leg.stops
                    shown.forEach { stop ->
                        Text(
                            listOf(stop.time, stop.name).filter { it.isNotEmpty() }.joinToString(" "),
                            style = Theme[typography][caption],
                            color = Theme[colors][textSecondary],
                            modifier = Modifier.background(Theme[colors][surface3], CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                    if (shown.size < leg.stops.size) {
                        Text(stringResource(Res.string.replies4_leg_more_stops, leg.stops.size - shown.size), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    }
                }
            }
            StopLine(leg.arrive, leg.to, strong = true)
            val facts = listOfNotNull(
                leg.platform.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.replies4_leg_platform, it) },
                leg.duration.takeIf { it.isNotEmpty() },
            ) + leg.extras.map { (label, value) -> "$label: $value" }
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            if (leg.note.isNotEmpty()) Text(leg.note, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
private fun StopLine(time: String, place: String, strong: Boolean) {
    if (time.isEmpty() && place.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            time.ifEmpty { "—" },
            style = Theme[typography][code].copy(fontWeight = FontWeight.SemiBold),
            color = if (time.isEmpty()) Theme[colors][textTertiary] else Theme[colors][text],
            modifier = Modifier.width(48.dp),
            maxLines = 1,
        )
        Text(
            place,
            style = Theme[typography][bodySmall].copy(fontWeight = if (strong) FontWeight.Medium else FontWeight.Normal),
            color = Theme[colors][text],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

// ── Fields ───────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun FieldsView(card: ReplyFormatCard.Fields) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        card.rows.forEach { (label, value) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(label, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.width(96.dp).padding(top = 2.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(value, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
            }
        }
    }
}

// ── Drafts ───────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun ReplyFormatDraft(spec: ReplyFormatSpec, fence: ReplyFence) {
    val settings = LocalAppSettings.current.replies4
    val key = replyFormatKey()
    val keeper = rememberReplyFormatKeeper()
    val scope = rememberCoroutineScope()
    var status by remember(spec) { mutableStateOf<String?>(null) }
    val kept = key?.let { k -> settings.formats.firstOrNull { it.key == k && it.id == spec.id } }
    val same = kept != null && kept.copy(key = "", enabled = true) == spec.copy(key = "", enabled = true)
    FenceCardFrame(stringResource(Res.string.replies4_format_draft_title, spec.name), Lucide.LayoutTemplate, fence.code, fence.language, fence.style) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (spec.description.isNotEmpty()) Text(spec.description, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            val fieldsLine = spec.fields.joinToString(", ") { it.label }
            Text(
                listOf(layoutName(spec.layout), fieldsLine.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.replies4_format_fields, it) })
                    .filterNotNull().joinToString(" · "),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
            val preview = remember(spec) { if (spec.sample.isEmpty()) null else runCatching { ReplyFormats.card(spec, spec.sample) }.getOrNull() }
            if (preview != null) {
                Box(
                    Modifier.fillMaxWidth()
                        .border(1.dp, Theme[colors][stroke].fade(0.8f), RoundedCornerShape(Theme[radii][radiusSmall]))
                        .padding(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (preview.title.isNotEmpty()) Text(preview.title, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                        ReplyFormatCardBody(preview)
                    }
                }
            } else {
                Text(stringResource(Res.string.replies4_format_no_sample), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            when {
                !settings.replyFormats -> Text(stringResource(Res.string.replies4_format_off), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                key == null -> Text(stringResource(Res.string.replies4_format_outside_chat), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                same -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.size(14.dp))
                    Text(stringResource(Res.string.replies4_format_approved), style = Theme[typography][caption], color = Theme[colors][success])
                }
                else -> {
                    val words = rememberReplyFormatSyncWords()
                    val outsideChat = stringResource(Res.string.replies4_format_outside_chat)
                    Button(
                        stringResource(if (kept != null) Res.string.replies4_format_update else Res.string.replies4_format_approve),
                        onClick = {
                            // Without the app's store (a preview) nothing can be kept: it says where to approve.
                            if (keeper != null) keeper.approve(spec.copy(key = key), scope) { status = words.say(it) } else status = outsideChat
                        },
                        variant = ButtonVariant.Primary,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.Check,
                    )
                }
            }
            status?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary]) }
        }
    }
}
