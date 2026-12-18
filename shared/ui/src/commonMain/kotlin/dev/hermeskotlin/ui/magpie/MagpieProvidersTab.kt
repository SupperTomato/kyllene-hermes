package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Filter
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.ProvidersIcon
import dev.hermeskotlin.core.magpie.ProvidersIconsReply
import dev.hermeskotlin.core.magpie.ProvidersItem
import dev.hermeskotlin.core.magpie.ProvidersKind
import dev.hermeskotlin.core.magpie.ProvidersProvider
import dev.hermeskotlin.core.magpie.ProvidersReply
import dev.hermeskotlin.core.magpie.ProvidersSort
import dev.hermeskotlin.core.magpie.ProvidersState
import dev.hermeskotlin.core.magpie.ProvidersStatus
import dev.hermeskotlin.core.magpie.ProvidersTotals
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.providersFailPct
import dev.hermeskotlin.core.magpie.providersFiltered
import dev.hermeskotlin.core.magpie.providersItem
import dev.hermeskotlin.core.magpie.providersShare
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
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
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.seconds

private const val PROVIDERS_PAGE = 24

/** The Providers tab: every provider and account Magpie can route to, their state, use and quota. */
@Composable
internal fun MagpieProvidersTab() {
    val providers = rememberMagpie("providers", every = 60.seconds) { it.decodeMagpie<ProvidersReply>() }
    val icons = rememberMagpie("providers/icons") { it.decodeMagpie<ProvidersIconsReply>() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val magpie = LocalMagpie.current
    MagpieLoaded(providers) { reply ->
        MagpieProvidersView(
            reply = reply,
            icons = icons.value?.icons.orEmpty(),
            notes = providers.notes,
            fetchedAt = providers.fetchedAt,
            onOpen = { open = it },
            onTab = { magpie?.select(it) },
        )
        val p = reply.providers.firstOrNull { it.id == open }
        MagpieProvidersSheet(p, icons.value?.icons.orEmpty(), reply.dashboardUrl, onDismiss = { open = null })
    }
}

/** The Providers tab drawn from its reply; [onOpen] opens a provider's details. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieProvidersView(
    reply: ProvidersReply,
    icons: Map<String, ProvidersIcon> = emptyMap(),
    notes: List<String> = emptyList(),
    fetchedAt: String? = null,
    onOpen: (String) -> Unit = {},
    onTab: (MagpieTab) -> Unit = {},
) {
    val quotaWords = providersQuotaWords()
    val list = remember(reply, quotaWords) { reply.providers.map { it.providersItem(quotaWords) } }
    var kind by rememberSaveable { mutableStateOf(ProvidersKind.All) }
    var status by rememberSaveable { mutableStateOf(ProvidersStatus.All) }
    var sort by rememberSaveable { mutableStateOf(ProvidersSort.Hermes) }
    var shown by rememberSaveable { mutableIntStateOf(PROVIDERS_PAGE) }
    val search = rememberTextFieldState()
    val needle = search.text.toString()
    val filtered = remember(list, kind, status, sort, needle) { list.providersFiltered(kind, status, sort, needle) }
    val t = reply.totals
    val uri = LocalUriHandler.current
    val dashboard = reply.dashboardUrl.trimEnd('/')
    val filtering = kind != ProvidersKind.All || status != ProvidersStatus.All || needle.isNotBlank()

    MagpieTabScroll {
        Text(stringResource(Res.string.magpie_providers_detail_head), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        if (reply.vendors.isNotEmpty() || dashboard.isNotBlank()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                reply.vendors.forEach { v ->
                    val ok = v.level == "ok"
                    Row(
                        Modifier.border(1.dp, Theme[colors][stroke], RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MagpieDot(if (ok) MagpieTone.Good else MagpieTone.Warn, size = 7.dp)
                        Text(
                            "${v.name} " + if (ok) stringResource(Res.string.magpie_providers_operational) else v.level,
                            style = Theme[typography][caption],
                            color = Theme[colors][textSecondary],
                        )
                    }
                }
                if (dashboard.isNotBlank()) {
                    Button(
                        stringResource(Res.string.magpie_providers_open_magpie),
                        onClick = { runCatching { uri.openUri("$dashboard/?view=providers") } },
                        variant = ButtonVariant.Outline,
                        size = ButtonSize.Small,
                        leadingIcon = Lucide.ExternalLink,
                    )
                }
            }
        }
        MagpieNotes(notes)
        val down = reply.vendors.filter { it.down }
        if (down.isNotEmpty()) MagpieNotice(stringResource(Res.string.magpie_providers_vendor_down, down.joinToString(", ") { it.name }))
        if (reply.providers.isEmpty()) {
            MagpieCard {
                MagpieEmpty(stringResource(if (notes.isNotEmpty()) Res.string.magpie_providers_unreadable else Res.string.magpie_providers_none))
            }
            MagpieUpdated(fetchedAt)
            return@MagpieTabScroll
        }
        ProvidersTiles(t, list, status) { status = if (status == it) ProvidersStatus.All else it }
        MagpieColumns(
            left = { ProvidersUseCard(reply, hermes = true, onOpen) },
            right = { ProvidersUseCard(reply, hermes = false, onOpen) },
        )

        MagpieSectionTitle(
            stringResource(Res.string.magpie_providers_all) + " · " + if (filtering) "${filtered.size}/${list.size}" else "${list.size}",
        )
        TextField(state = search, placeholder = stringResource(Res.string.magpie_providers_search), leadingIcon = Lucide.Search, clearable = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProvidersMenu(
                label = providersStatusLabel(status) + " · " + list.count { it.matches(status) },
                icon = Lucide.Filter,
                options = ProvidersStatus.entries,
                selected = status,
                optionLabel = { providersStatusLabel(it) },
                count = { s -> list.count { it.matches(s) } },
                onSelect = { status = it },
            )
            ProvidersMenu(
                label = stringResource(Res.string.magpie_providers_sort, providersSortLabel(sort)),
                icon = Lucide.ArrowUpDown,
                options = ProvidersSort.entries,
                selected = sort,
                optionLabel = { providersSortLabel(it) },
                count = { null },
                onSelect = { sort = it },
            )
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            MagpieChoices(
                ProvidersKind.entries,
                kind,
                { kind = it },
                label = { k -> providersKindLabel(k) + " · " + if (k == ProvidersKind.All) list.size else list.count { it.p.kind == k.id } },
            )
        }
        if (filtered.isEmpty()) {
            MagpieCard {
                MagpieEmpty(
                    if (needle.isNotBlank()) stringResource(Res.string.magpie_providers_no_match, needle.trim())
                    else stringResource(Res.string.magpie_providers_no_fit),
                )
                if (filtering) {
                    Button(
                        stringResource(Res.string.magpie_providers_clear),
                        onClick = {
                            kind = ProvidersKind.All
                            status = ProvidersStatus.All
                            search.edit { replace(0, length, "") }
                        },
                        variant = ButtonVariant.Ghost,
                        size = ButtonSize.Small,
                    )
                }
            }
        } else {
            ProvidersGrid(filtered.take(shown), icons, onOpen)
        }
        if (filtered.size > shown) {
            Button(
                stringResource(Res.string.magpie_providers_show_more, minOf(PROVIDERS_PAGE, filtered.size - shown)),
                onClick = { shown += PROVIDERS_PAGE },
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
            )
        }
        Text(
            stringResource(Res.string.magpie_providers_shown, minOf(shown, filtered.size), filtered.size, t.models, t.media),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProvidersLink(stringResource(Res.string.magpie_providers_see_quotas)) { onTab(MagpieTab.Quotas) }
            ProvidersLink(stringResource(Res.string.magpie_providers_see_routing)) { onTab(MagpieTab.Routing) }
        }
        if (reply.available.isNotEmpty()) ProvidersAvailableCard(reply, icons)
        MagpieUpdated(fetchedAt)
    }
}

@Composable
private fun ProvidersLink(label: String, onClick: () -> Unit) {
    Row(Modifier.clickable(onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][accent])
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(12.dp))
    }
}

/** The words for a provider's fullest window when it's nearly used up, as a problem line. */
@Composable
private fun providersQuotaWords(): (dev.hermeskotlin.core.magpie.ProvidersWorst) -> String {
    val quota = stringResource(Res.string.magpie_providers_quota)
    val template = stringResource(Res.string.magpie_providers_quota_used, "\u0001", "\u0002")
    return remember(quota, template) {
        { w ->
            val name = w.name.ifBlank { quota } + (w.account?.takeIf { it.isNotBlank() }?.let { " (${it.removeSuffix("…")}…)" } ?: "")
            template.replace("\u0001", name).replace("\u0002", "${(w.used ?: 0.0).roundToLong()}%")
        }
    }
}

@Composable
internal fun providersKindLabel(k: ProvidersKind, one: Boolean = false): String = stringResource(
    when (k) {
        ProvidersKind.All -> Res.string.magpie_providers_kind_all
        ProvidersKind.Subscription -> if (one) Res.string.magpie_providers_kind_subscription else Res.string.magpie_providers_kind_subscriptions
        ProvidersKind.Key -> if (one) Res.string.magpie_providers_kind_key else Res.string.magpie_providers_kind_keys
        ProvidersKind.Local -> Res.string.magpie_providers_kind_local
        ProvidersKind.Free -> Res.string.magpie_providers_kind_free
    },
)

@Composable
private fun providersKindShort(k: ProvidersKind): String = stringResource(
    when (k) {
        ProvidersKind.Subscription -> Res.string.magpie_providers_short_plans
        ProvidersKind.Key -> Res.string.magpie_providers_short_keys
        ProvidersKind.Local -> Res.string.magpie_providers_short_local
        else -> Res.string.magpie_providers_short_free
    },
)

@Composable
private fun providersStatusLabel(s: ProvidersStatus): String = stringResource(
    when (s) {
        ProvidersStatus.All -> Res.string.magpie_providers_status_all
        ProvidersStatus.Attention -> Res.string.magpie_providers_status_attention
        ProvidersStatus.Serving -> Res.string.magpie_providers_status_serving
        ProvidersStatus.Hermes -> Res.string.magpie_providers_status_hermes
        ProvidersStatus.Off -> Res.string.magpie_providers_status_off
    },
)

@Composable
private fun providersSortLabel(s: ProvidersSort): String = stringResource(
    when (s) {
        ProvidersSort.Hermes -> Res.string.magpie_providers_sort_hermes
        ProvidersSort.Gateway -> Res.string.magpie_providers_sort_gateway
        ProvidersSort.Name -> Res.string.magpie_providers_sort_name
        ProvidersSort.Models -> Res.string.magpie_providers_sort_models
        ProvidersSort.Problems -> Res.string.magpie_providers_sort_problems
    },
)

@Composable
private fun <T> ProvidersMenu(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    count: (T) -> Int?,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        alignment = com.composeunstyled.AnchorAlignment.Start,
        items = { options.forEach { o -> MenuChoice(optionLabel(o), icon, selected = o == selected, onClick = { onSelect(o); open = false }, count = count(o)) } },
        anchor = { Button(label, onClick = { open = true }, variant = ButtonVariant.Outline, size = ButtonSize.Small, leadingIcon = icon, trailingIcon = Lucide.ChevronDown) },
    )
}

// ── tiles and use ──

@Composable
private fun ProvidersTiles(t: ProvidersTotals, list: List<ProvidersItem>, status: ProvidersStatus, onStatus: (ProvidersStatus) -> Unit) {
    val attention = list.count { it.problems.isNotEmpty() && !it.p.off }
    val bad = list.count { !it.p.off && it.state == ProvidersState.Bad }
    val serving = list.filter { it.p.serving && !it.p.off }.sortedByDescending { it.p.live }
    val kinds = ProvidersKind.entries.drop(1)
    val green = MagpieTone.Good.color()
    val tiles = listOf<@Composable (Modifier) -> Unit>(
        { m ->
            ProvidersTile(
                m, stringResource(Res.string.magpie_providers_tile_providers), t.providers.toString(),
                kinds.filter { (t.kinds[it.id] ?: 0) > 0 }.map { "${t.kinds[it.id]} ${providersKindShort(it)}" }.joinToString(" · "),
                parts = kinds.mapIndexed { i, k -> (t.kinds[k.id] ?: 0).toDouble() to magpieSeriesColor(i) },
            )
        },
        { m ->
            ProvidersTile(
                m, stringResource(Res.string.magpie_providers_tile_accounts), t.accountsOn.toString(),
                stringResource(Res.string.magpie_providers_tile_accounts_detail, t.accounts, t.signIns, t.keys),
                parts = listOf(t.accountsOn.toDouble() to green, (t.accounts - t.accountsOn).coerceAtLeast(0).toDouble() to Theme[colors][textTertiary].copy(alpha = 0.4f)),
            )
        },
        { m ->
            ProvidersTile(
                m, stringResource(Res.string.magpie_providers_tile_attention), attention.toString(),
                if (attention == 0) stringResource(Res.string.magpie_providers_tile_attention_none)
                else listOfNotNull(
                    bad.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_providers_failing, it) },
                    (attention - bad).takeIf { it > 0 }?.let { stringResource(Res.string.magpie_providers_to_check, it) },
                ).joinToString(" · "),
                tone = if (bad > 0) MagpieTone.Bad else if (attention > 0) MagpieTone.Warn else MagpieTone.Good,
                parts = listOf(
                    bad.toDouble() to MagpieTone.Bad.color(),
                    (attention - bad).toDouble() to MagpieTone.Warn.color(),
                    (t.on - attention).coerceAtLeast(0).toDouble() to green.copy(alpha = 0.45f),
                ),
                active = status == ProvidersStatus.Attention,
                onClick = if (attention > 0) ({ onStatus(ProvidersStatus.Attention) }) else null,
            )
        },
        { m ->
            ProvidersTile(
                m, stringResource(Res.string.magpie_providers_tile_serving), t.serving.toString(),
                if (t.inFlight > 0) {
                    stringResource(Res.string.magpie_providers_in_flight, t.inFlight) +
                        (if (t.waiting > 0) " · " + stringResource(Res.string.magpie_providers_waiting, t.waiting) else "") +
                        (serving.firstOrNull()?.let { " · " + stringResource(Res.string.magpie_providers_most_on, it.p.name) } ?: "")
                } else stringResource(Res.string.magpie_providers_nothing_in_flight),
                parts = serving.mapIndexed { i, x -> x.p.live.coerceAtLeast(1).toDouble() to green.copy(alpha = (1f - i * 0.22f).coerceAtLeast(0.35f)) },
                active = status == ProvidersStatus.Serving,
                onClick = if (t.serving > 0) ({ onStatus(ProvidersStatus.Serving) }) else null,
            )
        },
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val perRow = if (maxWidth >= 760.dp) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { it(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ProvidersTile(
    modifier: Modifier,
    label: String,
    value: String,
    detail: String,
    tone: MagpieTone = MagpieTone.Neutral,
    parts: List<Pair<Double, Color>> = emptyList(),
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier
            .background(if (active) Theme[colors][accent].copy(alpha = 0.07f) else Theme[colors][surface], shape)
            .border(1.dp, if (active) Theme[colors][accent].copy(alpha = 0.55f) else Theme[colors][stroke], shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value,
            style = Theme[typography][body].copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
            color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            maxLines = 1,
        )
        ProvidersBar(parts)
        Text(detail, style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 16.sp), color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A thin composition bar: each part's share of the whole, in its colour. */
@Composable
private fun ProvidersBar(parts: List<Pair<Double, Color>>) {
    val track = Theme[colors][well]
    Canvas(Modifier.fillMaxWidth().height(5.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        val total = parts.sumOf { it.first }
        if (total <= 0) return@Canvas
        var x = 0f
        val gap = 2f
        parts.filter { it.first > 0 }.forEach { (n, c) ->
            val w = (size.width * (n / total).toFloat())
            drawRoundRect(c, Offset(x, 0f), Size((w - gap).coerceAtLeast(1f), size.height), CornerRadius(size.height / 2))
            x += w
        }
    }
}

/** Where Hermes's requests go ([hermes]), or every app's, per provider over 30 days. */
@Composable
private fun ProvidersUseCard(reply: ProvidersReply, hermes: Boolean, onOpen: (String) -> Unit) {
    val t = reply.totals
    val rows = reply.providers.mapNotNull { p -> (if (hermes) p.hermes else p.gateway)?.let { p to it } }.sortedByDescending { it.second.calls }
    val total = if (hermes) t.hermesCalls else t.gatewayCalls
    val cost = if (hermes) t.hermesCost else t.gatewayCost
    MagpieCard(
        title = stringResource(if (hermes) Res.string.magpie_providers_use_hermes else Res.string.magpie_providers_use_all),
        subtitle = stringResource(Res.string.magpie_providers_use_summary, magpieCount(total), magpieUsd(cost)),
    ) {
        if (rows.isEmpty()) {
            MagpieEmpty(stringResource(if (hermes) Res.string.magpie_providers_use_hermes_none else Res.string.magpie_providers_use_all_none))
        } else {
            val peak = rows.first().second.calls.coerceAtLeast(1)
            val color = if (hermes) Theme[colors][accent] else magpieSeriesColor(1)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.take(7).forEach { (p, u) ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onOpen(p.id) }.padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(p.name, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (!hermes && p.hermes != null) MagpieDot(MagpieTone.Accent, size = 6.dp)
                            Text(magpieCount(u.calls), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                            Text(providersShare(u.calls.toDouble(), total.toDouble()), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                        }
                        ProvidersBar(listOf(u.calls.toDouble() to color, (peak - u.calls).coerceAtLeast(0).toDouble() to Color.Transparent))
                    }
                }
                val rest = rows.drop(7)
                if (rest.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(stringResource(Res.string.magpie_providers_more, rest.size), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
                        Text(magpieCount(rest.sumOf { it.second.calls }), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    }
                }
            }
        }
        MagpieDivider()
        MagpieStatGrid(
            if (hermes) listOf(
                MagpieStat(providersShare(t.hermesCalls.toDouble(), t.gatewayCalls.toDouble()), stringResource(Res.string.magpie_providers_request_share), stringResource(Res.string.magpie_providers_of_gateway)),
                MagpieStat(providersShare(t.hermesCost, t.gatewayCost), stringResource(Res.string.magpie_providers_cost_share), magpieUsd(t.hermesCost)),
                MagpieStat(rows.size.toString(), stringResource(Res.string.magpie_providers_used), stringResource(Res.string.magpie_providers_of_on, t.on)),
            ) else listOf(
                MagpieStat(
                    providersShare(t.gatewayErrors.toDouble(), t.gatewayCalls.toDouble()),
                    stringResource(Res.string.magpie_providers_failed),
                    pluralStringResource(Res.plurals.magpie_providers_requests, t.gatewayErrors.toInt(), magpieCount(t.gatewayErrors)),
                    if (t.gatewayCalls > 0 && t.gatewayErrors.toDouble() / t.gatewayCalls >= 0.05) MagpieTone.Warn else MagpieTone.Neutral,
                ),
                MagpieStat(rows.size.toString(), stringResource(Res.string.magpie_providers_used), stringResource(Res.string.magpie_providers_of_on, t.on)),
                MagpieStat(magpieCount(t.models), stringResource(Res.string.magpie_providers_models), stringResource(Res.string.magpie_providers_models_detail, magpieCount(t.media))),
            ),
            minTileWidth = 110.dp,
        )
    }
}

// ── provider cards ──

@Composable
private fun ProvidersGrid(items: List<ProvidersItem>, icons: Map<String, ProvidersIcon>, onOpen: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = (maxWidth / 330.dp).toInt().coerceIn(1, 3)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.chunked(cols).forEach { row ->
                // Cards side by side take the tallest one's height.
                Row(Modifier.fillMaxWidth().then(if (cols > 1) Modifier.height(IntrinsicSize.Min) else Modifier), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { ProvidersCard(it, icons, Modifier.weight(1f).then(if (cols > 1) Modifier.fillMaxHeight() else Modifier)) { onOpen(it.p.id) } }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun providersStateTone(s: ProvidersState): MagpieTone = when (s) {
    ProvidersState.Bad -> MagpieTone.Bad
    ProvidersState.Warn -> MagpieTone.Warn
    ProvidersState.Serving -> MagpieTone.Good
    else -> MagpieTone.Neutral
}

@Composable
internal fun providersStateLabel(x: ProvidersItem): String {
    val label = stringResource(
        when (x.state) {
            ProvidersState.Bad -> Res.string.magpie_providers_state_bad
            ProvidersState.Warn -> Res.string.magpie_providers_state_warn
            ProvidersState.Serving -> Res.string.magpie_providers_state_serving
            ProvidersState.Ready -> Res.string.magpie_providers_state_ready
            ProvidersState.Idle -> Res.string.magpie_providers_state_idle
            ProvidersState.Off -> Res.string.magpie_providers_state_off
        },
    )
    return if (x.state == ProvidersState.Serving && x.p.live > 0) "$label · ${x.p.live}" else label
}

/** "Subscription · Plan · Pro": the kind, how it bills and the plan. */
@Composable
internal fun providersSub(p: ProvidersProvider): String {
    val kind = ProvidersKind.entries.firstOrNull { it.id == p.kind && it != ProvidersKind.All }?.let { providersKindLabel(it, one = true) }
    val billing = p.billing.takeIf { it.isNotBlank() && !(p.kind == "subscription" && it == "Plan") }
    return listOfNotNull(kind, billing, p.plan.ifBlank { null }).joinToString(" · ")
}

/** Who it's signed in as, or how it's reached. */
@Composable
internal fun providersLine(p: ProvidersProvider): String? {
    val user = p.user.removeSuffix("…").ifBlank { null }?.let { "$it…" }
    return when {
        p.signedOut -> stringResource(Res.string.magpie_providers_signed_out, user ?: stringResource(Res.string.magpie_providers_its_account))
        user != null -> stringResource(Res.string.magpie_providers_signed_in_as, user)
        p.bridge -> stringResource(Res.string.magpie_providers_bridge)
        p.host.isNotBlank() -> p.host
        p.plugin -> stringResource(Res.string.magpie_providers_plugin)
        else -> null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProvidersCard(x: ProvidersItem, icons: Map<String, ProvidersIcon>, modifier: Modifier, onClick: () -> Unit) {
    val p = x.p
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val ring = when (x.state) {
        ProvidersState.Bad -> MagpieTone.Bad.color().copy(alpha = 0.55f)
        ProvidersState.Warn -> MagpieTone.Warn.color().copy(alpha = 0.45f)
        ProvidersState.Serving -> MagpieTone.Good.color().copy(alpha = 0.5f)
        else -> Theme[colors][stroke]
    }
    Column(
        modifier
            .glass(shape)
            .border(1.dp, ring, shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            MagpieProvidersIcon(p.id, p.name, p.icon?.let { icons[it] }, off = p.off)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        p.name,
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                        color = Theme[colors][text].copy(alpha = if (p.off) 0.6f else 1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (p.hermes != null) MagpiePill(stringResource(Res.string.magpie_providers_hermes), MagpieTone.Accent)
                }
                val sub = providersSub(p)
                if (sub.isNotBlank()) Text(sub, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                providersLine(p)?.let {
                    Text(
                        it,
                        style = Theme[typography][caption],
                        color = if (p.signedOut && x.problems.isEmpty()) MagpieTone.Bad.color() else Theme[colors][textTertiary],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            MagpiePill(providersStateLabel(x), providersStateTone(x.state))
        }
        x.problems.firstOrNull()?.let { pr ->
            val bad = pr.tone == "bad"
            Row(
                Modifier.fillMaxWidth()
                    .background(if (bad) MagpieTone.Bad.soft() else Color.Transparent, RoundedCornerShape(8.dp))
                    .padding(horizontal = if (bad) 8.dp else 0.dp, vertical = if (bad) 6.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                UnstyledIcon(
                    if (bad) Lucide.CircleAlert else Lucide.TriangleAlert,
                    contentDescription = null,
                    tint = if (bad) MagpieTone.Bad.color() else MagpieTone.Warn.color(),
                    modifier = Modifier.padding(top = 1.dp).size(13.dp),
                )
                Text(pr.text, style = Theme[typography][caption], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (x.problems.size > 1) Text("+${x.problems.size - 1}", style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
        MagpieDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val g = p.gateway
            ProvidersMiniStat(
                Modifier.weight(1f), stringResource(Res.string.magpie_providers_requests_label), g?.let { magpieCount(it.calls) } ?: "0",
                p.hermes?.let { stringResource(Res.string.magpie_providers_from_hermes, magpieCount(it.calls)) } ?: stringResource(Res.string.magpie_providers_days30),
                detailTone = if (p.hermes != null) MagpieTone.Accent else MagpieTone.Neutral,
            )
            val f = g?.failRate
            ProvidersMiniStat(
                Modifier.weight(1f), stringResource(Res.string.magpie_providers_failed), providersFailPct(g),
                when {
                    g == null -> stringResource(Res.string.magpie_providers_no_requests)
                    g.errors > 0 -> pluralStringResource(Res.plurals.magpie_providers_requests, g.errors.toInt(), magpieCount(g.errors))
                    else -> stringResource(Res.string.magpie_providers_none_failed)
                },
                tone = when {
                    f == null -> MagpieTone.Neutral
                    f >= 0.2 -> MagpieTone.Bad
                    f >= 0.05 -> MagpieTone.Warn
                    else -> MagpieTone.Neutral
                },
            )
            ProvidersMiniStat(
                Modifier.weight(1f), stringResource(Res.string.magpie_providers_models), p.chatModels.toString(),
                stringResource(
                    when {
                        p.chatModels > 0 -> Res.string.magpie_providers_models_chat
                        p.mediaModels.isNotEmpty() -> Res.string.magpie_providers_models_other
                        (p.models["none"] ?: 0) > 0 -> Res.string.magpie_providers_models_usage_only
                        else -> Res.string.magpie_providers_models_none
                    },
                ),
            )
        }
        ProvidersQuotaLine(p)
        val pills = buildList<Pair<String, MagpieTone>> {
            if (p.busy > 0 || p.waiting > 0) {
                add(
                    (stringResource(Res.string.magpie_providers_busy, p.busy) + if (p.waiting > 0) " · " + stringResource(Res.string.magpie_providers_waiting, p.waiting) else "") to MagpieTone.Good,
                )
            }
            p.speed?.ttftMs?.let { ms -> add((magpieDuration(ms) + (p.speed?.tps?.let { " · ${it.roundToLong()} tok/s" } ?: "")) to MagpieTone.Neutral) }
            p.mediaModels.forEach { (k, n) -> add("$n ${providersMediaLabel(k)}" to MagpieTone.Neutral) }
            if (p.sticky) add(stringResource(Res.string.magpie_providers_sticky) to MagpieTone.Neutral)
        }
        if (pills.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val keep = if (pills.size > 3) 2 else 3
                pills.take(keep).forEach { (s, tone) -> MagpiePill(s, tone) }
                if (pills.size > 3) MagpiePill("+${pills.size - keep}")
            }
        }
    }
}

@Composable
internal fun providersMediaLabel(kind: String): String = stringResource(
    when (kind) {
        "image" -> Res.string.magpie_providers_media_image
        "video" -> Res.string.magpie_providers_media_video
        "embedding" -> Res.string.magpie_providers_media_embedding
        "speech" -> Res.string.magpie_providers_media_speech
        else -> Res.string.magpie_providers_media_transcription
    },
)

@Composable
private fun ProvidersMiniStat(
    modifier: Modifier,
    label: String,
    value: String,
    detail: String,
    tone: MagpieTone = MagpieTone.Neutral,
    detailTone: MagpieTone = MagpieTone.Neutral,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
        Text(
            value,
            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
            color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            maxLines = 1,
        )
        Text(
            detail,
            style = Theme[typography][caption].copy(fontSize = 12.sp),
            color = if (detailTone == MagpieTone.Neutral) Theme[colors][textTertiary] else detailTone.color(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The fullest quota window (meter and reset), else the balance, else why there's no quota reading. */
@Composable
private fun ProvidersQuotaLine(p: ProvidersProvider) {
    val w = p.worst
    val used = w?.used
    if (w != null && used != null) {
        val name = w.name.ifBlank { stringResource(Res.string.magpie_providers_quota) } +
            if (p.quotaN > 1) " · " + stringResource(Res.string.magpie_providers_fullest_of, p.quotaN) else ""
        MagpieProvidersWindow(name, w)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val balance = p.balance
        if (!balance.isNullOrBlank()) {
            Text(stringResource(Res.string.magpie_providers_balance), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Text(
                balance + if (p.balanceMore > 0) " · +${p.balanceMore}" else "",
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                stringResource(
                    when (p.kind) {
                        "local" -> Res.string.magpie_providers_quota_local
                        "free" -> Res.string.magpie_providers_quota_free
                        else -> Res.string.magpie_providers_quota_none
                    },
                ),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
    }
}

/** One quota window: its name and share used, a meter, when it resets. */
@Composable
internal fun MagpieProvidersWindow(name: String, w: dev.hermeskotlin.core.magpie.ProvidersWorst, modifier: Modifier = Modifier) {
    val used = w.used
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                if (w.unlimited) stringResource(Res.string.magpie_quotas_unlimited) else used?.let { "${it.roundToLong()}%" } ?: "—",
                style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                color = if (!w.unlimited && used != null && used >= dev.hermeskotlin.core.magpie.QUOTAS_WARN) quotasTone(used).color() else Theme[colors][text],
            )
        }
        MagpieMeter(if (w.unlimited) 0.0 else (used ?: 0.0) / 100, tone = quotasTone(used ?: 0.0), height = 5.dp)
        val reset = w.resetsAt
        Text(
            when {
                w.stale -> stringResource(Res.string.magpie_quotas_not_read)
                reset != null -> stringResource(Res.string.magpie_quotas_resets, magpieUntil(reset))
                else -> " "
            },
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

// ── available plugins ──

@Composable
private fun ProvidersAvailableCard(reply: ProvidersReply, icons: Map<String, ProvidersIcon>) {
    var open by rememberSaveable { mutableStateOf(false) }
    MagpieCard(padding = 0.dp) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UnstyledIcon(
                if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = Theme[colors][textTertiary],
                modifier = Modifier.size(16.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    stringResource(Res.string.magpie_providers_available, reply.available.size),
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                )
                Text(stringResource(Res.string.magpie_providers_available_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            Text(
                stringResource(Res.string.magpie_providers_signed_in_count, reply.available.count { it.signedIn }),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
        if (open) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                val cols = (maxWidth / 220.dp).toInt().coerceIn(1, 4)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    reply.available.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { a ->
                                Row(
                                    Modifier.weight(1f).background(Theme[colors][well].copy(alpha = 0.5f), RoundedCornerShape(9.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                    MagpieProvidersIcon(a.id, a.name, a.icon?.let { icons[it] }, off = !a.signedIn, size = 26.dp)
                                    Column(Modifier.weight(1f)) {
                                        Text(a.name, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            stringResource(if (a.signedIn) Res.string.magpie_providers_is_signed_in else Res.string.magpie_providers_not_signed_in) +
                                                if (a.models > 0) " · " + pluralStringResource(Res.plurals.magpie_providers_model_count, a.models, a.models) else "",
                                            style = Theme[typography][caption],
                                            color = Theme[colors][textTertiary],
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}
