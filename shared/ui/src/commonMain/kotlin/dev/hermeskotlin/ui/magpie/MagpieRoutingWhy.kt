package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.RoutingCandidate
import dev.hermeskotlin.core.magpie.RoutingDecision
import dev.hermeskotlin.core.magpie.RoutingDecisionsReply
import dev.hermeskotlin.core.magpie.routingReasonGroups
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

// "Why this account": how Magpie chose the account for each of Hermes's requests today (`/routing`), in its own
// words: today's counts, the latest decision with its candidates, the reasons grouped, and every recent request.

private const val SOME = 8

private enum class RoutingListState { Closed, Some, All }

@Composable
internal fun RoutingWhyCard(load: MagpieLoad<RoutingDecisionsReply>, expanded: Boolean = false) {
    val r = load.value
    val counts = r?.counts
    val exact = r?.filter?.exact == true
    MagpieCard(
        title = stringResource(Res.string.magpie_routing_why_title),
        subtitle = when {
            r?.filter == null -> stringResource(Res.string.magpie_routing_why_subtitle)
            exact -> stringResource(Res.string.magpie_routing_why_today_own)
            else -> stringResource(Res.string.magpie_routing_why_today_shared)
        },
    ) {
        if (r == null || counts == null) {
            when {
                load.error != null -> MagpieNotice(stringResource(Res.string.magpie_routing_why_failed, load.error), MagpieTone.Warn)
                load.notes.isNotEmpty() -> MagpieNotice(stringResource(Res.string.magpie_routing_why_failed, load.notes.joinToString(" · ")), MagpieTone.Warn)
                r != null -> MagpieEmpty(stringResource(Res.string.magpie_routing_why_none))
                else -> Skeleton(Modifier.fillMaxWidth().height(72.dp))
            }
            return@MagpieCard
        }
        val decisions = r.decisions
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RoutingWhyChip(counts.requests, stringResource(Res.string.magpie_routing_c_requests))
            RoutingWhyChip(counts.choices, stringResource(Res.string.magpie_routing_c_choices))
            RoutingWhyChip(counts.rerouted, stringResource(Res.string.magpie_routing_c_rerouted), MagpieTone.Warn)
            RoutingWhyChip(counts.retries, stringResource(Res.string.magpie_routing_c_retries))
            RoutingWhyChip(counts.errors, stringResource(Res.string.magpie_routing_c_errors), MagpieTone.Bad)
            if (counts.canceled > 0) RoutingWhyChip(counts.canceled, stringResource(Res.string.magpie_routing_c_canceled))
        }
        val latest = decisions.firstOrNull()
        if (latest == null) {
            MagpieEmpty(stringResource(Res.string.magpie_routing_why_none))
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Theme[colors][accent].copy(alpha = 0.05f), RoundedCornerShape(12.dp))
                    .border(1.dp, Theme[colors][accent].copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoutingLabel(stringResource(Res.string.magpie_routing_latest, magpieAgo(latest.time), latest.target))
                Text(latest.reason, style = Theme[typography][body], color = Theme[colors][text])
                if (latest.candidates.size > 1) RoutingCandidates(latest.candidates)
            }
        }
        val groups = remember(decisions) { routingReasonGroups(decisions) }
        if (groups.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RoutingLabel(stringResource(Res.string.magpie_routing_reasons, decisions.size))
                groups.take(5).forEach { g ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${g.decisions.size}×", style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                        Text(g.reason, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
                    }
                }
            }
        } else if (latest != null && decisions.size > 1) {
            Text(stringResource(Res.string.magpie_routing_same_reason, decisions.size), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (r.accounts.size > 1) {
            Text(
                stringResource(Res.string.magpie_routing_picked_first, r.accounts.joinToString(" · ") { "${it.who} ${magpieCount(it.requests)}×" }),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
        }
        val foot = listOfNotNull(
            r.filter?.how?.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_routing_counted_from, it) },
            if (r.truncated) stringResource(Res.string.magpie_routing_truncated, magpieCount(r.gatewayRows)) else null,
        ) + load.notes
        if (foot.isNotEmpty()) Text(foot.joinToString(". "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        if (decisions.isNotEmpty()) RoutingRecent(decisions, expanded)
    }
}

@Composable
private fun RoutingWhyChip(count: Long, label: String, tone: MagpieTone = MagpieTone.Neutral) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.background(Theme[colors][well], shape).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (tone != MagpieTone.Neutral) {
            Box(Modifier.size(8.dp).background(if (count > 0) tone.color() else Theme[colors][textTertiary].copy(alpha = 0.4f), CircleShape))
        }
        Text(magpieCount(count), style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
    }
}

@Composable
private fun RoutingCandidates(list: List<RoutingCandidate>) {
    // Not stretched across a wide window: who and how much used stay within a glance.
    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        list.forEachIndexed { i, c ->
            val first = i == 0
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (first) Theme[colors][accent].copy(alpha = 0.09f) else Color.Transparent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoutingRank("${i + 1}", fill = if (first) Theme[colors][accent].copy(alpha = 0.16f) else Theme[colors][surface], size = 20.dp, strong = first, ring = !first)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(c.who, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(
                        c.model.takeIf { it.isNotBlank() },
                        c.renews.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_routing_renews, magpieUntil(it)) },
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (c.note.isNotBlank()) Text(c.note, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.width(76.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (c.known) {
                        val fraction = (c.used / 100).coerceIn(0.0, 1.0)
                        MagpieMeter(
                            fraction,
                            tone = when {
                                c.resting || c.used >= 98 -> MagpieTone.Bad
                                c.used >= 90 -> MagpieTone.Warn
                                else -> MagpieTone.Accent
                            },
                            height = 5.dp,
                        )
                        Text(magpiePercent(fraction), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                    } else {
                        Text("—", style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutingRecent(decisions: List<RoutingDecision>, expanded: Boolean) {
    var state by rememberSaveable { mutableStateOf(if (expanded) RoutingListState.Some else RoutingListState.Closed) }
    var openId by rememberSaveable { mutableStateOf(if (expanded) decisions.firstOrNull()?.id else null) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        MagpieDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { state = if (state == RoutingListState.Closed) RoutingListState.Some else RoutingListState.Closed }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoutingCaret(state != RoutingListState.Closed)
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.magpie_routing_recent, decisions.size), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                Text(stringResource(Res.string.magpie_routing_recent_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
        val shown = when (state) {
            RoutingListState.Closed -> emptyList()
            RoutingListState.Some -> decisions.take(SOME)
            RoutingListState.All -> decisions
        }
        shown.forEach { d ->
            RoutingDecisionRow(d, open = openId == d.id) { openId = if (openId == d.id) null else d.id }
        }
        if (state != RoutingListState.Closed && decisions.size > SOME) {
            RoutingLink(
                if (state == RoutingListState.All) stringResource(Res.string.magpie_routing_show_fewer) else stringResource(Res.string.magpie_routing_show_all, decisions.size),
            ) { state = if (state == RoutingListState.All) RoutingListState.Some else RoutingListState.All }
        }
    }
}

@Composable
private fun RoutingCaret(open: Boolean) {
    UnstyledIcon(
        Lucide.ChevronRight,
        contentDescription = null,
        tint = Theme[colors][textTertiary],
        modifier = Modifier.size(13.dp).rotate(if (open) 90f else 0f),
    )
}

@Composable
private fun RoutingDecisionRow(d: RoutingDecision, open: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        Modifier.fillMaxWidth().border(1.dp, if (open) Theme[colors][stroke] else Color.Transparent, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(shape).clickable(onClick = onToggle).padding(horizontal = 4.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoutingCaret(open)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(d.target, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    magpieAgo(d.time) + " · → " + d.answeredBy.ifBlank { stringResource(Res.string.magpie_routing_nobody) },
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (d.retries > 0) MagpiePill(pluralStringResource(Res.plurals.magpie_routing_retries, d.retries, d.retries), MagpieTone.Warn)
            if (d.rerouted) MagpiePill(stringResource(Res.string.magpie_routing_c_rerouted), MagpieTone.Warn)
            MagpiePill(
                when {
                    d.canceled -> stringResource(Res.string.magpie_routing_c_canceled)
                    d.status > 0 -> d.status.toString()
                    else -> "—"
                },
                when {
                    d.canceled -> MagpieTone.Neutral
                    d.succeeded -> MagpieTone.Good
                    d.status > 0 -> MagpieTone.Bad
                    else -> MagpieTone.Neutral
                },
            )
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(start = 25.dp, end = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(d.reason, style = Theme[typography][bodySmall], color = Theme[colors][text])
                if (d.candidates.isNotEmpty()) RoutingCandidates(d.candidates)
                val facts = listOfNotNull(
                    d.servedModel.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_routing_served, it) },
                    d.ms.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_routing_took, magpieDuration(it)) },
                    d.ttftMs.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_routing_first_token, magpieDuration(it)) },
                    d.routing.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_routing_routing_mode, it) },
                    d.error.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (facts.isNotEmpty()) Text(facts, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
    }
}
