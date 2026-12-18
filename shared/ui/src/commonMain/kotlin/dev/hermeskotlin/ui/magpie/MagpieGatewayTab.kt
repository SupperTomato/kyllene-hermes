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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Ban
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.MagpieGatewayAccessReply
import dev.hermeskotlin.core.magpie.MagpieGatewayCheck
import dev.hermeskotlin.core.magpie.MagpieGatewayKeyReply
import dev.hermeskotlin.core.magpie.MagpieGatewayStatusReply
import dev.hermeskotlin.core.magpie.MagpieGatewayTotalsReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.magpieGatewayDashLink
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

// The Gateway tab: Hermes's Magpie key (its card: use, spend, what it may use, most used models, tiers), the health
// checks around Magpie with their fixes, the Magpie server (version, update, load, today, hub, status pages), its
// addresses and settings, and the whole gateway's month. Read-only; changes are made in Magpie.

/** The Gateway tab. */
@Composable
internal fun MagpieGatewayTab() {
    val status = rememberMagpie("gateway-status", every = 60.seconds) { it.decodeMagpie<MagpieGatewayStatusReply>() }
    val totals = rememberMagpie("gateway", every = 5.minutes) { it.decodeMagpie<MagpieGatewayTotalsReply>() }
    val key = rememberMagpie("key", every = 5.minutes) { it.decodeMagpie<MagpieGatewayKeyReply>() }
    val access = rememberMagpie("key-access") { it.decodeMagpie<MagpieGatewayAccessReply>() }
    val magpie = LocalMagpie.current
    MagpieGatewayView(
        status = status,
        totals = totals,
        key = key,
        access = access,
        onOpenAgents = { magpie?.select(MagpieTab.Agents) },
    )
}

/** The tab drawn from its four reads, each shown (or waited for) on its own. */
@Composable
internal fun MagpieGatewayView(
    status: MagpieLoad<MagpieGatewayStatusReply>,
    totals: MagpieLoad<MagpieGatewayTotalsReply>,
    key: MagpieLoad<MagpieGatewayKeyReply>,
    access: MagpieLoad<MagpieGatewayAccessReply>,
    onOpenAgents: () -> Unit = {},
) {
    val uri = LocalUriHandler.current
    val open: (String?) -> Unit = { url -> if (!url.isNullOrBlank()) runCatching { uri.openUri(url) } }
    MagpieTabScroll {
        MagpieGatewayKeyCard(key, access, onOpen = open)
        val s = status.value?.takeIf { it.hasStatus }
        when {
            s != null -> {
                GatewayChecksCard(s, open)
                MagpieColumns(
                    left = { GatewayServerCard(s, status.fetchedAt, status.loading, status.retry, open) },
                    right = { GatewayDetailsCard(s, open) },
                )
            }
            status.error != null || status.notes.isNotEmpty() -> MagpieCard(title = stringResource(Res.string.magpie_gateway_server_title)) {
                MagpieNotice(stringResource(Res.string.magpie_gateway_server_failed, status.error ?: status.notes.joinToString(" · ")), MagpieTone.Warn)
            }
            else -> MagpieColumns(
                left = { Skeleton(Modifier.fillMaxWidth().height(220.dp)) },
                right = { Skeleton(Modifier.fillMaxWidth().height(220.dp)) },
            )
        }
        GatewayWholeCard(totals, onOpenAgents)
    }
}

/** A count, compact, with billions as "B" (token totals run that high). */
internal fun gatewayCount(n: Long): String = if (n >= 1_000_000_000L) magpieFixed(n / 1e9, 1) + "B" else magpieCount(n)

/** A share where small ones matter: "<0.1%" rather than "0.0%". */
internal fun gatewayShare(fraction: Double?, digits: Int = 1): String = when {
    fraction == null -> "—"
    fraction > 0 && fraction < 0.001 -> "<0.1%"
    else -> magpiePercent(fraction, digits)
}

// ── health checks ───────────────────────────────────────────────────────────────────────────

private fun checkTone(tone: String): MagpieTone = when (tone) {
    "bad" -> MagpieTone.Bad
    "warn" -> MagpieTone.Warn
    "info" -> MagpieTone.Accent
    "good" -> MagpieTone.Good
    else -> MagpieTone.Neutral
}

private fun checkIcon(tone: String): ImageVector = when (tone) {
    "bad" -> Lucide.CircleX
    "warn" -> Lucide.TriangleAlert
    "good" -> Lucide.CircleCheck
    else -> Lucide.Info
}

@Composable
private fun GatewayChecksCard(s: MagpieGatewayStatusReply, open: (String?) -> Unit) {
    if (s.checks.isEmpty()) return
    val list = s.sortedChecks
    val failing = s.failing
    val fine = list.filter { it.fine }
    MagpieCard(
        title = stringResource(Res.string.magpie_gateway_checks_title),
        subtitle = stringResource(Res.string.magpie_gateway_checks_subtitle),
        trailing = {
            MagpiePill(
                if (failing > 0) pluralStringResource(Res.plurals.magpie_gateway_need_look, failing, failing) else stringResource(Res.string.magpie_gateway_all_fine),
                if (failing > 0) MagpieTone.Warn else MagpieTone.Good,
            )
        },
    ) {
        val notFine = list.filterNot { it.fine }
        notFine.forEachIndexed { index, c ->
            if (index > 0) MagpieDivider()
            GatewayCheckRow(c, s.dashboardUrl, open)
        }
        if (fine.isNotEmpty()) {
            if (notFine.isNotEmpty()) MagpieDivider()
            RoutingLabel(stringResource(Res.string.magpie_gateway_fine))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                fine.forEach { GatewayFlag(it.title, on = true) }
            }
        }
    }
}

@Composable
private fun GatewayCheckRow(c: MagpieGatewayCheck, dashboard: String, open: (String?) -> Unit) {
    val tone = checkTone(c.tone)
    val link = c.url.ifBlank { null } ?: c.view.takeIf { it.isNotBlank() }?.let { magpieGatewayDashLink(dashboard, it) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        UnstyledIcon(checkIcon(c.tone), contentDescription = null, tint = tone.color(), modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(c.title, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
            if (c.detail.isNotBlank()) Text(c.detail, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            if (link != null) {
                RoutingLink(
                    when {
                        c.url.isNotBlank() -> stringResource(Res.string.magpie_gateway_status_page)
                        c.tone == "info" -> stringResource(Res.string.magpie_gateway_open_magpie)
                        else -> stringResource(Res.string.magpie_gateway_fix_magpie)
                    },
                    Lucide.ExternalLink,
                ) { open(link) }
            }
        }
    }
}

/** A setting or a passed check: a tick and green when [on], a struck circle and quiet when not. */
@Composable
private fun GatewayFlag(label: String, on: Boolean) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .background(if (on) MagpieTone.Good.soft() else Color.Transparent, shape)
            .border(1.dp, if (on) MagpieTone.Good.color().copy(alpha = 0.3f) else Theme[colors][stroke], shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(if (on) Lucide.CircleCheck else Lucide.Ban, contentDescription = null, tint = if (on) Theme[colors][success] else Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
        Text(label, style = Theme[typography][caption], color = if (on) Theme[colors][text] else Theme[colors][textTertiary], maxLines = 1)
    }
}

// ── the server ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun GatewayServerCard(s: MagpieGatewayStatusReply, fetchedAt: String?, loading: Boolean, onRefresh: () -> Unit, open: (String?) -> Unit) {
    val load = s.load
    val today = s.today
    val gw = s.gateway
    val srv = s.server
    val hub = s.hub
    val dash = magpieGatewayDashLink(s.dashboardUrl, "settings")
    MagpieCard(
        title = stringResource(Res.string.magpie_gateway_server_title),
        subtitle = stringResource(Res.string.magpie_gateway_server_subtitle),
        trailing = {
            IconButton(
                Lucide.RefreshCw,
                contentDescription = stringResource(Res.string.magpie_gateway_ask_again),
                onClick = onRefresh,
                enabled = !loading,
            )
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val tone = if (s.up) MagpieTone.Good else MagpieTone.Bad
            val mark = RoundedCornerShape(12.dp)
            Box(
                Modifier.size(42.dp).background(tone.soft(), mark).border(1.dp, tone.color().copy(alpha = 0.3f), mark),
                contentAlignment = Alignment.Center,
            ) {
                UnstyledIcon(Lucide.Server, contentDescription = null, tint = tone.color(), modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (s.version.isNotBlank()) stringResource(Res.string.magpie_gateway_magpie_version, s.version) else stringResource(Res.string.magpie_gateway_magpie),
                        style = Theme[typography][body].copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                        color = Theme[colors][text],
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        MagpieDot(tone, size = 7.dp)
                        Text(
                            if (s.up) stringResource(Res.string.magpie_gateway_up, magpieFixed(s.latencyMs, 0)) else stringResource(Res.string.magpie_gateway_down),
                            style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                            color = tone.color(),
                        )
                    }
                }
                val every = s.settings?.updateEveryMin ?: 0
                val line = listOfNotNull(
                    if (gw.mode) stringResource(Res.string.magpie_gateway_over_network) else null,
                    s.update.channel.takeIf { it.isNotBlank() }?.let { channel ->
                        if (every > 0) {
                            stringResource(Res.string.magpie_gateway_updates_every, channel, magpieFixed(every / 60.0, if (every % 60 == 0) 0 else 1))
                        } else {
                            stringResource(Res.string.magpie_gateway_updates, channel)
                        }
                    },
                ).joinToString(" · ")
                if (line.isNotEmpty()) Text(line, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
        val update = s.update
        if (update.available && update.latest.isNotBlank()) {
            MagpieNotice(stringResource(Res.string.magpie_gateway_update_available, update.latest, update.current.ifBlank { s.version }), MagpieTone.Accent, icon = Lucide.CircleAlert)
        }
        MagpieStatGrid(
            listOf(
                MagpieStat(
                    magpieCount(gw.served.takeIf { it > 0 } ?: srv?.models ?: 0),
                    stringResource(Res.string.magpie_gateway_models_ready),
                    if (srv != null && srv.models > 0 && gw.served > 0 && srv.models != gw.served) {
                        stringResource(Res.string.magpie_gateway_in_catalogue, magpieCount(srv.models))
                    } else {
                        stringResource(Res.string.magpie_gateway_across_providers)
                    },
                ),
                MagpieStat(
                    magpieCount(load.inFlight),
                    stringResource(Res.string.magpie_gateway_in_flight),
                    listOfNotNull(
                        if (load.tools > 0) stringResource(Res.string.magpie_gateway_using_tool, magpieCount(load.tools)) else null,
                        stringResource(Res.string.magpie_gateway_queued, magpieCount(load.waiting)),
                    ).joinToString(" · "),
                    if (load.waiting > 0) MagpieTone.Warn else MagpieTone.Neutral,
                ),
                MagpieStat(
                    magpieCount(today.calls),
                    stringResource(Res.string.magpie_gateway_today_all),
                    listOfNotNull(
                        today.cost?.let { magpieUsd(it) },
                        if (today.tokens > 0) stringResource(Res.string.magpie_gateway_tokens_n, gatewayCount(today.tokens)) else null,
                        today.failedShare?.let { stringResource(Res.string.magpie_gateway_failed, gatewayShare(it)) },
                    ).joinToString(" · "),
                    if ((today.failedShare ?: 0.0) > 0.05) MagpieTone.Warn else MagpieTone.Neutral,
                ),
                MagpieStat(
                    when {
                        hub != null -> pluralStringResource(Res.plurals.magpie_gateway_hub_servers, hub.servers, hub.servers)
                        srv?.hub == true -> stringResource(Res.string.magpie_gateway_hub_on)
                        else -> stringResource(Res.string.magpie_gateway_hub_off)
                    },
                    stringResource(Res.string.magpie_gateway_hub),
                    hub?.names?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: stringResource(Res.string.magpie_gateway_hub_sub),
                ),
            ),
            minTileWidth = 200.dp,
        )
        if (s.vendors.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RoutingLabel(stringResource(Res.string.magpie_gateway_status_pages))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.vendors.forEach { v ->
                        val tone = when (v.level) {
                            "ok", "none" -> MagpieTone.Good
                            "partial", "major" -> MagpieTone.Bad
                            "minor", "degraded" -> MagpieTone.Warn
                            else -> MagpieTone.Neutral
                        }
                        val shape = RoundedCornerShape(50)
                        Row(
                            Modifier
                                .clip(shape)
                                .border(1.dp, Theme[colors][stroke], shape)
                                .then(if (v.page.isNotBlank()) Modifier.clickable { open(v.page) } else Modifier)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(8.dp).background(tone.color(), CircleShape))
                            Text(v.name.ifBlank { v.vendor }, style = Theme[typography][caption], color = Theme[colors][text], maxLines = 1)
                            if (v.level.isNotBlank() && tone != MagpieTone.Good) Text(v.level, style = Theme[typography][caption], color = tone.color())
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MagpieUpdated(fetchedAt, Modifier.weight(1f))
            if (dash != null) RoutingLink(stringResource(Res.string.magpie_gateway_open_magpie), Lucide.ExternalLink) { open(dash) }
        }
    }
}

// ── addresses and settings ──────────────────────────────────────────────────────────────────

@Composable
private fun GatewayDetailsCard(s: MagpieGatewayStatusReply, open: (String?) -> Unit) {
    val set = s.settings
    MagpieCard(
        title = stringResource(Res.string.magpie_gateway_details_title),
        subtitle = stringResource(Res.string.magpie_gateway_details_subtitle),
    ) {
        Column {
            GatewayAddressRow(stringResource(Res.string.magpie_gateway_api), s.api?.text ?: "—")
            MagpieDivider()
            GatewayAddressRow(stringResource(Res.string.magpie_gateway_own_computer), s.gateway.address?.text ?: "—")
            MagpieDivider()
            val dashUrl = s.dashboardUrl.takeIf { it.isNotBlank() }
            GatewayAddressRow(stringResource(Res.string.magpie_gateway_dashboard), s.dashboard?.text ?: "—", onClick = dashUrl?.let { url -> { open(url) } })
            MagpieDivider()
            GatewayAddressRow(
                stringResource(Res.string.magpie_gateway_apis),
                s.server?.let { stringResource(Res.string.magpie_gateway_apis_n, magpieCount(it.apis)) } ?: "—",
            )
        }
        if (set != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_masking), set.masking)
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_masking_personal), set.maskingPersonal)
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_masking_model), set.maskingModel)
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_session_reads), set.sessionReads)
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_lan), set.lan)
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_keep_awake), set.keepAwake)
                GatewayFlag(stringResource(Res.string.magpie_gateway_flag_auto_restart), set.autoRestart)
            }
        }
        val agents = s.gateway.agents
        val foot = listOfNotNull(
            set?.currency?.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_gateway_prices_in, it.uppercase()) },
            if (agents > 0) pluralStringResource(Res.plurals.magpie_gateway_agents_found, agents, agents) else null,
            stringResource(Res.string.magpie_gateway_change_in_magpie),
        ).joinToString(" · ")
        Text(foot, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@Composable
private fun GatewayAddressRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
        if (onClick != null) {
            RoutingLink(value, Lucide.ExternalLink, onClick)
        } else {
            Text(value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ── the whole gateway ───────────────────────────────────────────────────────────────────────

@Composable
private fun GatewayWholeCard(load: MagpieLoad<MagpieGatewayTotalsReply>, onOpenAgents: () -> Unit) {
    val g = load.value
    val t = g?.totals
    if (g == null || t == null) {
        if (load.error != null || load.notes.isNotEmpty()) {
            MagpieCard(title = stringResource(Res.string.magpie_gateway_whole_title)) {
                MagpieNotice(stringResource(Res.string.magpie_gateway_whole_failed, load.error ?: load.notes.joinToString(" · ")), MagpieTone.Warn)
            }
        }
        return
    }
    val hermes = g.hermes
    MagpieCard(
        title = stringResource(Res.string.magpie_gateway_whole_title),
        subtitle = stringResource(Res.string.magpie_gateway_whole_subtitle),
    ) {
        val share = if (hermes != null && t.calls > 0) hermes.calls.toDouble() / t.calls else null
        MagpieStatGrid(
            listOf(
                MagpieStat(
                    magpieCount(t.calls),
                    stringResource(Res.string.magpie_gateway_requests),
                    stringResource(Res.string.magpie_gateway_failed, gatewayShare(if (t.calls > 0) t.errors.toDouble() / t.calls else null, 2)),
                ),
                MagpieStat(magpieUsd(t.cost), stringResource(Res.string.magpie_gateway_cost), stringResource(Res.string.magpie_gateway_at_prices)),
                MagpieStat(gatewayCount(t.tokens), stringResource(Res.string.magpie_gateway_tokens), stringResource(Res.string.magpie_gateway_tokens_sub)),
                MagpieStat(
                    gatewayShare(share),
                    stringResource(Res.string.magpie_gateway_hermes_share),
                    if (hermes != null) {
                        stringResource(Res.string.magpie_gateway_share_sub, if (t.cost > 0) magpiePercent(hermes.cost / t.cost, 1) else "—")
                    } else {
                        stringResource(Res.string.magpie_gateway_no_hermes)
                    },
                    MagpieTone.Accent,
                ),
                MagpieStat(
                    stringResource(Res.string.magpie_gateway_apps, magpieCount(t.clients)),
                    stringResource(Res.string.magpie_gateway_in_use),
                    stringResource(Res.string.magpie_gateway_keys_providers, magpieCount(t.keys), magpieCount(t.providers)),
                ),
                MagpieStat(magpieCount(t.models), stringResource(Res.string.magpie_gateway_models), stringResource(Res.string.magpie_gateway_models_used)),
            ),
            // Three to a row on a wide window, two on a phone: six tiles without a gap.
            minTileWidth = 300.dp,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            RoutingLink(stringResource(Res.string.magpie_gateway_to_agents), Lucide.ArrowRight, onOpenAgents)
        }
    }
}
