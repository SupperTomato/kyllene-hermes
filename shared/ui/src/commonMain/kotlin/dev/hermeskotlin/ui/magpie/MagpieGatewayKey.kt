package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Boxes
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.History
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.TrendingUp
import com.composables.icons.lucide.UserRound
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.MagpieGatewayAccessReply
import dev.hermeskotlin.core.magpie.MagpieGatewayKey
import dev.hermeskotlin.core.magpie.MagpieGatewayKeyReply
import dev.hermeskotlin.core.magpie.MagpieGatewayModelUse
import dev.hermeskotlin.core.magpie.magpieGatewayTopModels
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

// Hermes's Magpie key as a card: its name and how it's held, its use today, over 7 and 30 days, what it spent,
// what it may use (`/key-access`), its most used models and its tier names. Never a secret: the replies carry none.

@Composable
internal fun MagpieGatewayKeyCard(
    load: MagpieLoad<MagpieGatewayKeyReply>,
    access: MagpieLoad<MagpieGatewayAccessReply>,
    onOpen: (String?) -> Unit,
) {
    val k = load.value?.key
    val link = k?.selfServiceUrl?.takeIf { it.isNotBlank() }
    MagpieCard(
        title = stringResource(Res.string.magpie_gateway_key_title),
        subtitle = stringResource(Res.string.magpie_gateway_key_subtitle),
        trailing = if (link != null) {
            { RoutingLink(stringResource(Res.string.magpie_gateway_key_page), Lucide.ExternalLink) { onOpen(link) } }
        } else {
            null
        },
    ) {
        if (k == null) {
            val problem = load.error ?: load.notes.takeIf { it.isNotEmpty() }?.joinToString(" · ")
            if (problem != null) {
                MagpieNotice(stringResource(Res.string.magpie_gateway_key_failed, problem), MagpieTone.Warn)
            } else {
                Skeleton(Modifier.fillMaxWidth().height(96.dp))
            }
            return@MagpieCard
        }
        GatewayKeyHead(k)
        GatewayKeyStats(k)
        if (k.young) {
            MagpieNotice(stringResource(Res.string.magpie_gateway_young), MagpieTone.Neutral, icon = Lucide.History)
        }
        MagpieColumns(
            wideFrom = 700.dp,
            left = { GatewayAccess(access) },
            right = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoutingLabel(stringResource(Res.string.magpie_gateway_top_title))
                    GatewayTopModels(k.topModels)
                }
                if (k.tiers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RoutingLabel(stringResource(Res.string.magpie_gateway_tiers_title))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            k.tiers.filter { it.tier.isNotBlank() }.forEach { MagpieRoutingAlias(it.tier, it.model) }
                        }
                    }
                }
            },
        )
        if (load.notes.isNotEmpty()) MagpieNotes(load.notes)
    }
}

@Composable
private fun GatewayKeyHead(k: MagpieGatewayKey) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        val mark = RoundedCornerShape(10.dp)
        Box(
            Modifier.size(34.dp).background(MagpieTone.Accent.soft(), mark).border(1.dp, Theme[colors][accent].copy(alpha = 0.28f), mark),
            contentAlignment = Alignment.Center,
        ) {
            UnstyledIcon(Lucide.KeyRound, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    k.name.ifBlank { stringResource(Res.string.magpie_gateway_unnamed) },
                    style = Theme[typography][body].copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                )
                when {
                    k.exact -> MagpiePill(stringResource(Res.string.magpie_gateway_own_key), MagpieTone.Good)
                    k.shared -> MagpiePill(stringResource(Res.string.magpie_gateway_shared_key), MagpieTone.Warn)
                    else -> MagpiePill(stringResource(Res.string.magpie_gateway_not_matched), MagpieTone.Warn)
                }
                if (k.rateLimited == true) MagpiePill(stringResource(Res.string.magpie_gateway_rate_limited), MagpieTone.Bad)
                if (k.readOnly) MagpiePill(stringResource(Res.string.magpie_gateway_read_only))
            }
            if (!k.exact) {
                Text(
                    listOfNotNull(
                        stringResource(Res.string.magpie_gateway_shared_note),
                        k.client.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_gateway_shared_client, it) },
                    ).joinToString(" "),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                )
            }
        }
    }
}

@Composable
private fun usageLine(u: MagpieGatewayModelUse?): String = when {
    u == null -> "—"
    u.calls <= 0 -> stringResource(Res.string.magpie_gateway_no_requests)
    else -> listOfNotNull(
        stringResource(Res.string.magpie_gateway_tokens_n, gatewayCount(u.tokens)),
        magpieUsd(u.cost),
        if (u.errors > 0) pluralStringResource(Res.plurals.magpie_gateway_errors, u.errors.toInt(), u.errors.toInt()) else null,
    ).joinToString(" · ")
}

@Composable
private fun GatewayKeyStats(k: MagpieGatewayKey) {
    val u = k.usage
    val s = k.spend
    val stats = buildList {
        add(MagpieStat(magpieCount(u.today?.calls ?: 0), stringResource(Res.string.magpie_gateway_req_today), usageLine(u.today)))
        if (!k.weekSameAsOthers) add(MagpieStat(magpieCount(u.week?.calls ?: 0), stringResource(Res.string.magpie_gateway_req_7d), usageLine(u.week)))
        add(MagpieStat(magpieCount(u.month?.calls ?: 0), stringResource(Res.string.magpie_gateway_req_30d), usageLine(u.month)))
        s.month?.let { add(MagpieStat(magpieUsd(it.cost), stringResource(Res.string.magpie_gateway_spent_month), stringResource(Res.string.magpie_gateway_spent_month_sub, magpieCount(it.calls)), MagpieTone.Accent)) }
        s.total?.let { add(MagpieStat(magpieUsd(it.cost), stringResource(Res.string.magpie_gateway_spent_total), stringResource(Res.string.magpie_gateway_spent_total_sub, magpieCount(it.calls)))) }
    }
    MagpieStatGrid(stats, minTileWidth = 150.dp)
}

// ── what the key may use ────────────────────────────────────────────────────────────────────

private data class GatewayAccessRow(val icon: ImageVector, val label: String, val value: String, val sub: String, val open: Boolean)

@Composable
private fun accessRows(a: MagpieGatewayAccessReply): List<GatewayAccessRow> {
    val m = a.models
    val ac = a.accounts
    val mc = a.mcp
    val limits = a.limits.map { l ->
        val amount = listOfNotNull(
            l.cost?.let { magpieUsd(it) },
            l.tokens?.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_gateway_limit_tokens, magpieCount(it)) },
        ).joinToString(" + ")
        val days = l.days ?: 0
        val hours = l.hours ?: 0
        val per = when {
            days > 0 -> pluralStringResource(Res.plurals.magpie_gateway_per_days, days, days)
            hours > 0 -> stringResource(Res.string.magpie_gateway_per_hours, hours)
            else -> l.period
        }
        stringResource(Res.string.magpie_gateway_limit_per, amount.ifBlank { "—" }, per)
    }
    val limitSub = listOfNotNull(
        a.concurrency?.let { stringResource(Res.string.magpie_gateway_at_a_time, it) },
        a.sessions?.let { stringResource(Res.string.magpie_gateway_sessions, it) },
        a.expires.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_gateway_expires, it.take(10)) },
        if (a.readOnly) stringResource(Res.string.magpie_gateway_read_only) else null,
    ).joinToString(" · ").ifBlank { stringResource(Res.string.magpie_gateway_limits_none_sub) }
    return listOf(
        GatewayAccessRow(
            Lucide.Boxes,
            stringResource(Res.string.magpie_gateway_acc_models),
            when (m.mode) {
                "none" -> stringResource(Res.string.magpie_gateway_models_none)
                "some" -> pluralStringResource(Res.plurals.magpie_gateway_models_some, m.picked.size, m.picked.size)
                else -> stringResource(Res.string.magpie_gateway_models_all, magpieCount(m.reachable))
            },
            if (m.mode == "some") m.picked.take(6).joinToString(", ") else stringResource(Res.string.magpie_gateway_models_sub, magpieCount(m.groups), magpieCount(m.providers)),
            open = m.mode == "all" || m.mode.isBlank(),
        ),
        GatewayAccessRow(
            Lucide.UserRound,
            stringResource(Res.string.magpie_gateway_acc_accounts),
            if (ac.mode == "some") stringResource(Res.string.magpie_gateway_accounts_held, ac.held.joinToString(", ")) else stringResource(Res.string.magpie_gateway_accounts_any, magpieCount(ac.total)),
            listOfNotNull(
                if (ac.mode != "some") pluralStringResource(Res.plurals.magpie_gateway_accounts_across, ac.providers, ac.providers) else null,
                ac.keptOut.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.magpie_gateway_kept_out, it.joinToString(", ")) },
            ).joinToString(" · "),
            open = ac.mode != "some" && ac.keptOut.isEmpty(),
        ),
        GatewayAccessRow(
            Lucide.Plug,
            stringResource(Res.string.magpie_gateway_acc_mcp),
            when (mc.mode) {
                "none" -> stringResource(Res.string.magpie_gateway_mcp_none)
                "some" -> mc.picked.joinToString(", ")
                else -> stringResource(Res.string.magpie_gateway_mcp_all, magpieCount(mc.servers))
            },
            if (mc.mode == "some" || mc.mode == "none") "" else stringResource(Res.string.magpie_gateway_mcp_tools, magpieCount(mc.tools)),
            open = mc.mode != "some" && mc.mode != "none",
        ),
        GatewayAccessRow(
            Lucide.List,
            stringResource(Res.string.magpie_gateway_acc_list),
            if (a.kinds == "all") stringResource(Res.string.magpie_gateway_kinds_all) else stringResource(Res.string.magpie_gateway_kinds_chat),
            if (a.kinds == "all") "" else stringResource(Res.string.magpie_gateway_kinds_chat_sub),
            open = false,
        ),
        GatewayAccessRow(
            Lucide.TrendingUp,
            stringResource(Res.string.magpie_gateway_acc_quotas),
            if (a.quotas) stringResource(Res.string.magpie_gateway_quotas_told) else stringResource(Res.string.magpie_gateway_quotas_not),
            if (a.quotas) stringResource(Res.string.magpie_gateway_quotas_told_sub) else stringResource(Res.string.magpie_gateway_quotas_not_sub),
            open = false,
        ),
        GatewayAccessRow(
            Lucide.Gauge,
            stringResource(Res.string.magpie_gateway_acc_limits),
            limits.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_gateway_limits_none) },
            limitSub,
            open = a.unlimited,
        ),
    )
}

@Composable
private fun GatewayAccess(load: MagpieLoad<MagpieGatewayAccessReply>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RoutingLabel(stringResource(Res.string.magpie_gateway_access_title))
        val a = load.value?.takeIf { it.found }
        when {
            a != null -> Column {
                accessRows(a).forEachIndexed { index, row ->
                    if (index > 0) MagpieDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        UnstyledIcon(
                            row.icon,
                            contentDescription = null,
                            tint = if (row.open) Theme[colors][success] else Theme[colors][textTertiary],
                            modifier = Modifier.size(14.dp).padding(top = 2.dp),
                        )
                        Text(row.label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.width(96.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                            if (row.sub.isNotBlank()) Text(row.sub, style = Theme[typography][caption], color = Theme[colors][textTertiary])
                        }
                    }
                }
            }
            load.error != null || load.notes.isNotEmpty() || load.value != null ->
                MagpieNotice(stringResource(Res.string.magpie_gateway_access_failed, load.error ?: load.notes.joinToString(" · ").ifBlank { "—" }), MagpieTone.Warn)
            else -> Skeleton(Modifier.fillMaxWidth().height(120.dp))
        }
    }
}

// ── most used models ────────────────────────────────────────────────────────────────────────

@Composable
private fun GatewayTopModels(rows: List<MagpieGatewayModelUse>) {
    if (rows.isEmpty()) {
        MagpieEmpty(stringResource(Res.string.magpie_gateway_top_empty))
        return
    }
    val top = magpieGatewayTopModels(rows)
    val total = top.total.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        top.top.forEach { r -> GatewayTopRow(r.id, r.calls, r.cost, total, other = false) }
        if (top.rest.isNotEmpty()) {
            GatewayTopRow(pluralStringResource(Res.plurals.magpie_gateway_other_models, top.rest.size, top.rest.size), top.restCalls, top.restCost, total, other = true)
        }
    }
}

@Composable
private fun GatewayTopRow(name: String, calls: Long, cost: Double, total: Long, other: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            name,
            style = Theme[typography][bodySmall],
            color = if (other) Theme[colors][textTertiary] else Theme[colors][text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.2f),
        )
        MagpieMeter(
            (calls.toDouble() / total).coerceAtLeast(0.02),
            Modifier.weight(1f),
            tone = if (other) MagpieTone.Neutral else MagpieTone.Accent,
            height = 5.dp,
        )
        Text(
            gatewayShare(calls.toDouble() / total, 0),
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
            color = Theme[colors][text],
            modifier = Modifier.widthIn(min = 34.dp),
            maxLines = 1,
        )
        Text(magpieUsd(cost), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.widthIn(min = 50.dp), maxLines = 1)
    }
}
