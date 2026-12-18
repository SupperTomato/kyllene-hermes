package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.GitMerge
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Puzzle
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.RoutingGroup
import dev.hermeskotlin.core.magpie.RoutingGroupsReply
import dev.hermeskotlin.core.magpie.RoutingMember
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

// One routing group as a card: its state, model id, how it routes, what Hermes and every app sent it, which member
// answered, its members and, opened, the rest of its members and its details.

private const val MEMBERS_SHOWN = 4

private val OTHER: Color
    @Composable get() = Theme[colors][textTertiary]

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MagpieRoutingGroupCard(
    group: RoutingGroup,
    reply: RoutingGroupsReply,
    open: Boolean,
    onToggle: () -> Unit,
    flash: Boolean,
    requester: BringIntoViewRequester,
    onOpenDash: (String) -> Unit,
) {
    val mode = reply.modeOf(group)
    val stay = reply.stayOf(group)
    val h = group.hermes
    val u = group.gateway
    val total = h?.calls ?: 0
    val used = group.usedMembers
    val former = h?.otherMembers.orEmpty()
    val colorOf = used.mapIndexed { i, m -> m.id to magpieSeriesColor(i) }.toMap()
    val shown = if (open) group.members else group.members.take(MEMBERS_SHOWN)
    val hidden = group.memberCount - shown.size
    val viewLabel = if (reply.scope.isHermes) stringResource(Res.string.magpie_routing_stat_hermes) else stringResource(Res.string.magpie_routing_stat_view)
    val details = buildList {
        if (group.context > 0) add(stringResource(Res.string.magpie_routing_detail_context) to stringResource(Res.string.magpie_routing_context_tokens, magpieCount(group.context)))
        if (group.levels.isNotEmpty()) add(stringResource(Res.string.magpie_routing_detail_levels) to group.levels.joinToString(" · "))
        if (group.patterns > 0) add(stringResource(Res.string.magpie_routing_detail_patterns) to pluralStringResource(Res.plurals.magpie_routing_patterns, group.patterns, group.patterns))
        if (group.former.isNotEmpty()) add(stringResource(Res.string.magpie_routing_detail_former) to group.former.joinToString(", "))
    }
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val ring = when {
        flash -> Theme[colors][accent]
        group.down -> Theme[colors][danger].copy(alpha = 0.5f)
        group.namedByHermes -> Theme[colors][accent].copy(alpha = 0.5f)
        else -> Theme[colors][stroke]
    }
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            .glass(shape)
            .border(if (flash) 2.dp else 1.dp, ring, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Head: state, name, badges, model id.
        val ready = group.readyMembers
        val stateWords = if (group.down) {
            stringResource(Res.string.magpie_routing_down_desc)
        } else {
            stringResource(Res.string.magpie_routing_members_ready, ready, group.members.size)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            MagpieDot(
                when {
                    group.down -> MagpieTone.Bad
                    ready < group.members.size -> MagpieTone.Warn
                    else -> MagpieTone.Good
                },
                Modifier.padding(top = 6.dp).semantics { contentDescription = stateWords },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(
                        group.name.ifBlank { group.id },
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                        color = Theme[colors][text],
                    )
                    when {
                        group.namedByHermes -> MagpiePill(stringResource(Res.string.magpie_routing_badge_hermes), MagpieTone.Accent)
                        h != null -> MagpiePill(stringResource(Res.string.magpie_routing_badge_lately))
                    }
                    if (group.hidden) MagpiePill(stringResource(Res.string.magpie_routing_badge_hidden))
                    if (group.auto) MagpiePill(stringResource(Res.string.magpie_routing_badge_found))
                }
                RoutingCopyRef(group.modelRef)
            }
        }
        // How it routes.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                RoutingModePill(mode.label.ifBlank { group.routing }, if (mode.plugin) RoutingModeIcon.Plugin else if (group.ordered) RoutingModeIcon.Ordered else RoutingModeIcon.Merge)
                if (stay.label.isNotBlank()) MagpiePill(stringResource(Res.string.magpie_routing_stays, stay.label))
                if (group.firstTokenS > 0) MagpiePill(stringResource(Res.string.magpie_routing_next_after, magpieFixed(group.firstTokenS, if (group.firstTokenS % 1.0 == 0.0) 0 else 1)))
                if (group.rules > 0) MagpiePill(pluralStringResource(Res.plurals.magpie_routing_rules, group.rules, group.rules))
                if (u.saved >= 0.01) MagpiePill(stringResource(Res.string.magpie_routing_saved_pill, magpieUsd(u.saved)), MagpieTone.Good)
            }
            if (open && mode.line.isNotBlank()) {
                Text(mode.line, style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
        }
        // Use: Hermes (this view), every app, tokens over 14 days.
        MagpieDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoutingMiniStat(
                viewLabel,
                magpieCount(total),
                if (total > 0) {
                    listOfNotNull(
                        magpieUsd(h?.cost ?: 0.0),
                        h?.errors?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_routing_errors, it.toInt(), it.toInt()) },
                    ).joinToString(" · ")
                } else {
                    stringResource(Res.string.magpie_routing_no_requests)
                },
                Modifier.weight(1f),
                quiet = total == 0L,
            )
            RoutingMiniStat(
                stringResource(Res.string.magpie_routing_stat_all_apps),
                magpieCount(u.calls),
                if (u.calls > 0) magpieUsd(u.cost) else stringResource(Res.string.magpie_routing_no_requests),
                Modifier.weight(1f),
                quiet = u.calls == 0L,
            )
            val tokens = u.tokensDays.takeIf { it.isNotEmpty() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                RoutingLabel(stringResource(Res.string.magpie_routing_stat_14d))
                MagpieSparkline(
                    (tokens ?: listOf(0L, 0L)).map { it.toDouble() },
                    height = 20.dp,
                    color = if (h != null) Theme[colors][accent] else Theme[colors][textTertiary],
                )
                Text(
                    if (tokens != null) stringResource(Res.string.magpie_routing_tokens_n, gatewayCount(tokens.sum())) else stringResource(Res.string.magpie_routing_no_tokens),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                )
            }
        }
        MagpieDivider()
        // Which member answered.
        if (used.size + former.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MagpieShareBar(
                    used.map { (it.used?.calls ?: 0).toDouble() } + former.map { it.calls.toDouble() },
                    used.map { colorOf[it.id] ?: Theme[colors][accent] } + former.map { OTHER },
                    height = 8.dp,
                )
                if (former.isNotEmpty() && total > 0) {
                    Text(
                        stringResource(Res.string.magpie_routing_former_share, magpiePercent(former.sumOf { it.calls }.toDouble() / total)),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { i, m ->
                RoutingMemberRow(m, i, reply.providerName(m.providerId), colorOf[m.id], total, group.ordered)
            }
            if (open && group.membersTotal > group.members.size && reply.dashboardUrl.isNotBlank()) {
                RoutingLink(stringResource(Res.string.magpie_routing_more_in_magpie, group.membersTotal - group.members.size), Lucide.ExternalLink) { onOpenDash("groups") }
            }
            if (hidden > 0 || open) {
                RoutingMoreButton(
                    when {
                        open -> stringResource(Res.string.magpie_routing_less)
                        details.isNotEmpty() -> stringResource(Res.string.magpie_routing_and_details, pluralStringResource(Res.plurals.magpie_routing_more_members, hidden, hidden))
                        else -> pluralStringResource(Res.plurals.magpie_routing_more_members, hidden, hidden)
                    },
                    open = open,
                    onClick = onToggle,
                )
            } else if (details.isNotEmpty()) {
                RoutingMoreButton(stringResource(Res.string.magpie_routing_details), open = false, onClick = onToggle)
            }
        }
        if (open && details.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().background(Theme[colors][well], RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                details.forEach { (k, v) -> MagpieKeyValue(k, v) }
            }
        }
    }
}

@Composable
private fun RoutingMiniStat(label: String, value: String, detail: String, modifier: Modifier = Modifier, quiet: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        RoutingLabel(label)
        Text(
            value,
            style = Theme[typography][body].copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            color = if (quiet) Theme[colors][textTertiary] else Theme[colors][text],
            maxLines = 1,
        )
        Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private enum class RoutingModeIcon { Plugin, Ordered, Merge }

@Composable
private fun RoutingModePill(label: String, icon: RoutingModeIcon) {
    val tint = Theme[colors][accent]
    Row(
        Modifier.background(MagpieTone.Accent.soft(), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        UnstyledIcon(
            when (icon) {
                RoutingModeIcon.Plugin -> Lucide.Puzzle
                RoutingModeIcon.Ordered -> Lucide.ListOrdered
                RoutingModeIcon.Merge -> Lucide.GitMerge
            },
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(11.dp),
        )
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = tint, maxLines = 1)
    }
}

/** The model id an app sends for the group; a tap copies it. */
@Composable
private fun RoutingCopyRef(ref: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    val copyWords = stringResource(Res.string.magpie_routing_copy_ref)
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable {
                scope.launch {
                    runCatching { clipboard.setClipEntry(plainTextClipEntry(ref)) }
                    copied = true
                    delay(1500)
                    copied = false
                }
            }
            .semantics { contentDescription = "$copyWords: $ref" }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(ref, style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        UnstyledIcon(if (copied) Lucide.Check else Lucide.Copy, contentDescription = null, tint = if (copied) Theme[colors][success] else Theme[colors][textTertiary], modifier = Modifier.size(11.dp))
        if (copied) Text(stringResource(Res.string.magpie_routing_copied), style = Theme[typography][caption], color = Theme[colors][success])
    }
}

@Composable
private fun RoutingMemberRow(m: RoutingMember, index: Int, provider: String, color: Color?, total: Long, ordered: Boolean) {
    val use = m.used?.takeIf { it.calls > 0 }
    val off = m.off.isNotBlank()
    val name = provider.ifBlank { m.id }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.alpha(if (off) 0.6f else 1f)) {
            RoutingRank(if (ordered) "${index + 1}" else name.take(1).uppercase(), fill = if (use != null && color != null) color.copy(alpha = 0.25f) else null)
        }
        Column(Modifier.weight(1f).alpha(if (off) 0.6f else 1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(name, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                if (off) MagpiePill(m.off, MagpieTone.Warn)
                if (!off && m.accounts > 1) RoutingTag(stringResource(Res.string.magpie_routing_accounts_n, m.accounts))
                if (!off && m.billing.isNotBlank() && m.billing != "plan") {
                    RoutingTag(if (m.payAsYouGo) stringResource(Res.string.magpie_routing_payg) else m.billing)
                }
            }
            Text(m.modelName, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 44.dp)) {
            if (use != null) {
                Text(magpiePercent(if (total > 0) use.calls.toDouble() / total else null), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                Text(
                    listOfNotNull(magpieCount(use.calls), use.cost.takeIf { it > 0 }?.let { magpieUsd(it) }).joinToString(" · "),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 1,
                )
            } else if (total > 0) {
                Text("0%", style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
    }
}

@Composable
private fun RoutingTag(label: String) {
    Text(
        label,
        style = Theme[typography][caption].copy(fontSize = 12.sp),
        color = Theme[colors][textSecondary],
        maxLines = 1,
        modifier = Modifier.border(1.dp, Theme[colors][stroke], RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
