package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.BadgeCheck
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.GitMerge
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.RoutingDecisionsReply
import dev.hermeskotlin.core.magpie.RoutingFilter
import dev.hermeskotlin.core.magpie.RoutingGroup
import dev.hermeskotlin.core.magpie.RoutingGroupsReply
import dev.hermeskotlin.core.magpie.RoutingSort
import dev.hermeskotlin.core.magpie.RoutingSpeed
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.magpieGatewayDashLink
import dev.hermeskotlin.core.magpie.routingFilterCounts
import dev.hermeskotlin.core.magpie.routingGroupList
import dev.hermeskotlin.core.magpie.routingHermesGroups
import dev.hermeskotlin.core.magpie.routingRenamed
import dev.hermeskotlin.core.magpie.routingRoleSummary
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds

// The Routing tab: what routing saved, the groups Hermes uses, why Magpie picked the account it did today, every
// group with its members and how it picks between them, member speeds and renames. Read-only: changes are made in
// Magpie, which "Open in Magpie" opens.

private val PERIODS = listOf("7d", "30d", "all")
private const val PAGE = 12
private const val MINE_SHOWN = 6

/** The Routing tab. */
@Composable
internal fun MagpieRoutingTab() {
    var period by rememberSaveable { mutableStateOf("30d") }
    val query = remember(period) { mapOf("period" to period) }
    val groups = rememberMagpie("groups", query, every = 60.seconds) { it.decodeMagpie<RoutingGroupsReply>() }
    val decisions = rememberMagpie("routing", every = 30.seconds) { it.decodeMagpie<RoutingDecisionsReply>() }
    MagpieLoaded(groups) { reply ->
        MagpieRoutingView(reply, decisions, period = period, onPeriod = { period = it }, notes = groups.notes)
    }
}

/** The tab drawn from [reply] (`/groups`) and [decisions] (`/routing`, read on its own). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MagpieRoutingView(
    reply: RoutingGroupsReply,
    decisions: MagpieLoad<RoutingDecisionsReply>,
    period: String = reply.period,
    onPeriod: (String) -> Unit = {},
    notes: List<String> = emptyList(),
    /** Groups shown opened at first, and the recent decisions listed with the latest open (for previews). */
    openGroups: Set<String> = emptySet(),
    expandDecisions: Boolean = false,
) {
    val uri = LocalUriHandler.current
    val openDash: (String) -> Unit = { view -> magpieGatewayDashLink(reply.dashboardUrl, view)?.let { runCatching { uri.openUri(it) } } }
    var filter by rememberSaveable { mutableStateOf(RoutingFilter.Used) }
    var sort by rememberSaveable { mutableStateOf(RoutingSort.Hermes) }
    val search = rememberTextFieldState()
    var shownCount by rememberSaveable { mutableIntStateOf(PAGE) }
    var openIds by remember { mutableStateOf(openGroups) }
    var flash by remember { mutableStateOf<String?>(null) }
    val requesters = remember { mutableMapOf<String, BringIntoViewRequester>() }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(search) { snapshotFlow { search.text.toString() }.collect { query = it; shownCount = PAGE } }

    val counts = remember(reply.groups) { routingFilterCounts(reply.groups) }
    val list = remember(reply.groups, filter, sort, query) { routingGroupList(reply.groups, filter, sort, query, reply.names) }
    val visible = list.take(shownCount)

    LaunchedEffect(flash) {
        val id = flash ?: return@LaunchedEffect
        delay(80)
        runCatching { requesters[id]?.bringIntoView() }
        delay(1800)
        if (flash == id) flash = null
    }
    val jump: (String) -> Unit = { id ->
        var index = list.indexOfFirst { it.id == id }
        if (index < 0) {
            filter = RoutingFilter.Hermes
            index = routingGroupList(reply.groups, RoutingFilter.Hermes, sort, "", reply.names).indexOfFirst { it.id == id }
            search.edit { replace(0, length, "") }
        }
        if (index >= shownCount) shownCount = index + 1
        flash = id
    }

    MagpieTabScroll {
        val dash = reply.dashboardUrl.isNotBlank()
        if (dash) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                RoutingLink(stringResource(Res.string.magpie_routing_open_magpie), Lucide.ExternalLink) { openDash("groups") }
            }
        }
        if (reply.groups.isEmpty() && notes.isNotEmpty()) {
            MagpieNotice(stringResource(Res.string.magpie_routing_unreadable, notes.joinToString(" · ")), MagpieTone.Warn)
            RoutingWhyCard(decisions, expandDecisions)
            return@MagpieTabScroll
        }
        if (notes.isNotEmpty()) MagpieNotice(stringResource(Res.string.magpie_routing_part_missing, notes.joinToString(" · ")), MagpieTone.Accent)

        MagpieColumns(
            left = { RoutingSavingsCard(reply, period, onPeriod) },
            right = { RoutingHermesCard(reply, onJump = jump) },
        )
        RoutingWhyCard(decisions, expandDecisions)
        RoutingModeChips(reply)

        MagpieSectionTitle(stringResource(Res.string.magpie_routing_section_groups))
        RoutingToolbar(
            filter = filter,
            counts = counts,
            onFilter = { filter = it; shownCount = PAGE },
            sort = sort,
            onSort = { sort = it },
            searchField = {
                TextField(
                    search,
                    placeholder = stringResource(Res.string.magpie_routing_search),
                    leadingIcon = Lucide.Search,
                    clearable = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        )
        if (visible.isEmpty()) {
            MagpieCard {
                MagpieEmpty(
                    when {
                        query.isNotBlank() -> stringResource(Res.string.magpie_routing_empty_search, query.trim())
                        filter == RoutingFilter.Attention -> stringResource(Res.string.magpie_routing_empty_attention)
                        filter == RoutingFilter.Hermes -> stringResource(Res.string.magpie_routing_empty_hermes)
                        else -> stringResource(Res.string.magpie_routing_empty_used)
                    },
                )
            }
        } else {
            RoutingGroupGrid(visible) { group ->
                val requester = requesters.getOrPut(group.id) { BringIntoViewRequester() }
                MagpieRoutingGroupCard(
                    group,
                    reply,
                    open = group.id in openIds,
                    onToggle = { openIds = if (group.id in openIds) openIds - group.id else openIds + group.id },
                    flash = flash == group.id,
                    requester = requester,
                    onOpenDash = openDash,
                )
            }
        }
        val left = list.size - visible.size
        if (left > 0) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                RoutingMoreButton(
                    if (left > PAGE * 2) {
                        stringResource(Res.string.magpie_routing_show_more, PAGE * 2, magpieCount(left))
                    } else {
                        stringResource(Res.string.magpie_routing_show_last, magpieCount(left))
                    },
                    open = false,
                ) { shownCount += PAGE * 2 }
            }
        }

        RoutingSpeedsCard(reply)
        RoutingChangesCard(reply, onOpenDash = openDash)
    }
}

// ── what routing saved ──────────────────────────────────────────────────────────────────────

@Composable
private fun RoutingSavingsCard(reply: RoutingGroupsReply, period: String, onPeriod: (String) -> Unit) {
    val s = reply.savings
    val words = periodWords(period)
    var day by remember(reply) { mutableStateOf<Int?>(null) }
    MagpieCard(
        title = stringResource(Res.string.magpie_routing_saved_title),
        subtitle = stringResource(Res.string.magpie_routing_saved_subtitle),
    ) {
        MagpieChoices(PERIODS, period, onPeriod, label = { periodLabel(it) })
        if (!s.available) {
            MagpieEmpty(stringResource(Res.string.magpie_routing_saved_unknown))
            return@MagpieCard
        }
        val saved = s.saved >= 0.01
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                magpieUsd(s.saved),
                style = Theme[typography][body].copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                color = if (saved) Theme[colors][success] else Theme[colors][text],
            )
            val pct = if (s.pct > 0) magpiePercent(s.pct, 1) else null
            Text(
                if (saved) {
                    (if (pct != null) stringResource(Res.string.magpie_routing_saved_less_pct, pct, words) else stringResource(Res.string.magpie_routing_saved_less, words)) +
                        " " + stringResource(Res.string.magpie_routing_saved_instead, magpieUsd(s.cost), magpieUsd(s.alone))
                } else {
                    stringResource(Res.string.magpie_routing_saved_nothing, words)
                },
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
        if (s.days.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MagpieBars(
                    s.days.map { it.saved },
                    height = 84.dp,
                    color = Theme[colors][success],
                    selected = day,
                    onSelect = { day = it },
                    description = stringResource(Res.string.magpie_routing_saved_per_day),
                )
                val picked = day?.let { s.days.getOrNull(it) }
                if (picked != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(picked.day, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                        MagpieLegend(Theme[colors][success], stringResource(Res.string.magpie_routing_saved_short), value = magpieUsd(picked.saved))
                        Text(
                            stringResource(Res.string.magpie_routing_saved_instead, magpieUsd(picked.cost), magpieUsd(picked.alone)),
                            style = Theme[typography][caption],
                            color = Theme[colors][textTertiary],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(stringResource(Res.string.magpie_routing_saved_per_day), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
            }
        }
        Text(
            listOfNotNull(
                stringResource(Res.string.magpie_routing_saved_calls, magpieCount(s.calls)),
                if (s.unpriced > 0) stringResource(Res.string.magpie_routing_saved_unpriced, magpieCount(s.unpriced)) else null,
            ).joinToString(" · "),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        if (s.top.isNotEmpty()) {
            MagpieDivider()
            RoutingLabel(stringResource(Res.string.magpie_routing_saved_top))
            if (s.top.first().saved > s.saved) {
                Text(stringResource(Res.string.magpie_routing_saved_top_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            val peak = s.top.maxOf { it.saved }.coerceAtLeast(0.01)
            s.top.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        t.name.ifBlank { t.id },
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1.4f),
                    )
                    MagpieMeter((t.saved / peak).coerceAtLeast(0.04), Modifier.weight(1f), tone = MagpieTone.Good)
                    Text(
                        magpieUsd(t.saved),
                        style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End),
                        color = Theme[colors][success],
                        maxLines = 1,
                        modifier = Modifier.width(60.dp),
                    )
                }
            }
        }
        val sub = reply.hermes.subscription
        if (sub.calls > 0) {
            MagpieDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(Lucide.BadgeCheck, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.size(15.dp).padding(top = 1.dp))
                Text(
                    if (reply.scope.capped) {
                        stringResource(Res.string.magpie_routing_subscription_capped, magpieUsd(sub.listCost), magpieCount(sub.calls), magpieCount(reply.scope.rows))
                    } else {
                        stringResource(Res.string.magpie_routing_subscription, magpieUsd(sub.listCost), magpieCount(sub.calls))
                    },
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
            }
        }
    }
}

// ── the groups Hermes uses ──────────────────────────────────────────────────────────────────

@Composable
private fun RoutingHermesCard(reply: RoutingGroupsReply, onJump: (String) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    val scope = reply.scope
    val mine = remember(reply.groups) { routingHermesGroups(reply.groups) }
    val total = mine.sumOf { it.hermesCalls }
    val shown = if (all) mine else mine.take(MINE_SHOWN)
    val who = when {
        scope.kind == "hermes" && scope.exact -> stringResource(Res.string.magpie_routing_who_own)
        scope.kind == "hermes" -> stringResource(Res.string.magpie_routing_who_shared)
        scope.kind == "hermes-before" -> stringResource(Res.string.magpie_routing_who_before)
        else -> stringResource(Res.string.magpie_routing_who_view)
    }
    MagpieCard(
        title = stringResource(Res.string.magpie_routing_hermes_title),
        subtitle = if (scope.capped) {
            stringResource(Res.string.magpie_routing_scope_capped, who, magpieCount(scope.rows), magpieCount(scope.rowsTotal))
        } else {
            stringResource(Res.string.magpie_routing_scope_rows, who, magpieCount(scope.rows))
        },
    ) {
        val missing = reply.hermes.missing.filter { it.group.isNotBlank() }
        if (missing.isNotEmpty()) {
            MagpieNotice(stringResource(Res.string.magpie_routing_missing, missing.joinToString(", ") { "group/${it.group}" }), MagpieTone.Warn)
        }
        if (mine.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_routing_hermes_empty))
        } else {
            Column {
                shown.forEachIndexed { index, group ->
                    if (index > 0) MagpieDivider()
                    RoutingMineRow(group, total, onClick = { onJump(group.id) })
                }
            }
            if (mine.size > MINE_SHOWN) {
                RoutingMoreButton(
                    if (all) {
                        stringResource(Res.string.magpie_routing_fewer_groups)
                    } else {
                        stringResource(Res.string.magpie_routing_more_groups, mine.size - MINE_SHOWN, magpieCount(mine.drop(MINE_SHOWN).sumOf { it.hermesCalls }))
                    },
                    open = all,
                ) { all = !all }
            }
        }
        val tiers = reply.hermes.tiers.filter { it.tier.isNotBlank() }
        if (tiers.isNotEmpty()) {
            MagpieDivider()
            RoutingLabel(stringResource(Res.string.magpie_routing_key_aliases))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tiers.forEach { MagpieRoutingAlias(it.tier, it.model) }
            }
        }
    }
}

@Composable
private fun RoutingMineRow(group: RoutingGroup, total: Long, onClick: () -> Unit) {
    val h = group.hermes ?: return
    val summary = routingRoleSummary(group.roles)
    val named = group.roles.isNotEmpty()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                group.name.ifBlank { group.id },
                style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                summary.roles.forEach { MagpiePill(it, if (it == "Main model") MagpieTone.Accent else MagpieTone.Neutral) }
                if (summary.helpers > 1) MagpiePill(stringResource(Res.string.magpie_routing_helper_tasks, summary.helpers))
                if (!named) {
                    Text(stringResource(Res.string.magpie_routing_not_in_settings), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
                if (group.down) MagpiePill(stringResource(Res.string.magpie_routing_not_ready), MagpieTone.Bad)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MagpieMeter(
                    if (total > 0 && h.calls > 0) (h.calls.toDouble() / total).coerceAtLeast(0.03) else 0.0,
                    Modifier.width(96.dp),
                    tone = MagpieTone.Accent,
                    height = 5.dp,
                )
                Text(
                    if (total > 0 && h.calls > 0) stringResource(Res.string.magpie_routing_share_of, gatewayShare(h.calls.toDouble() / total, 0)) else stringResource(Res.string.magpie_routing_no_requests_yet),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                magpieCount(h.calls),
                style = Theme[typography][body].copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                color = if (h.calls > 0) Theme[colors][text] else Theme[colors][textTertiary],
            )
            val detail = listOfNotNull(
                if (h.calls > 0) magpieUsd(h.cost) else null,
                if (h.last.isNotBlank()) magpieAgo(h.last) else null,
            ).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            if (h.errors > 0) {
                Text(
                    pluralStringResource(Res.plurals.magpie_routing_errors, h.errors.toInt(), h.errors.toInt()),
                    style = Theme[typography][caption],
                    color = MagpieTone.Warn.color(),
                )
            }
        }
    }
}

// ── modes, toolbar, grid ────────────────────────────────────────────────────────────────────

@Composable
private fun RoutingModeChips(reply: RoutingGroupsReply) {
    val c = reply.counts
    val modes = c.modes.entries.sortedByDescending { it.value }
    if (modes.isEmpty() && c.found == 0 && c.groups <= c.ready) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        modes.forEachIndexed { index, (label, n) -> RoutingCountChip(magpieSeriesColor(index + 1), magpieCount(n), label.lowercase()) }
        if (c.found > 0) RoutingCountChip(Theme[colors][textTertiary], magpieCount(c.found), stringResource(Res.string.magpie_routing_found_by_magpie))
        if (c.groups > c.ready) RoutingCountChip(MagpieTone.Bad.color(), magpieCount(c.groups - c.ready), stringResource(Res.string.magpie_routing_not_ready))
    }
}

@Composable
private fun RoutingCountChip(swatch: Color, count: String, label: String) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.background(Theme[colors][well], shape).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).background(swatch, CircleShape))
        Text(count, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
    }
}

@Composable
private fun RoutingToolbar(
    filter: RoutingFilter,
    counts: Map<RoutingFilter, Int>,
    onFilter: (RoutingFilter) -> Unit,
    sort: RoutingSort,
    onSort: (RoutingSort) -> Unit,
    searchField: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // One chip each, so they wrap on a phone.
            RoutingFilter.entries.forEach { option ->
                MagpieChoices(listOf(option), filter, onFilter, label = { "${filterLabel(it)} · ${counts[it] ?: 0}" })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { searchField() }
            RoutingSortMenu(sort, onSort)
        }
    }
}

@Composable
private fun RoutingSortMenu(sort: RoutingSort, onSort: (RoutingSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        open,
        onExpandedChange = { open = it },
        items = {
            RoutingSort.entries.forEach { option ->
                MenuChoice(sortLabel(option), Lucide.ArrowUpDown, selected = option == sort, onClick = { onSort(option); open = false })
            }
        },
    ) {
        RoutingLink(sortLabel(sort), Lucide.ArrowUpDown) { open = true }
    }
}

/** Cards in row order across as many ~360 dp columns as fit, each column stacked, as the desktop page does. */
@Composable
private fun RoutingGroupGrid(groups: List<RoutingGroup>, card: @Composable (RoutingGroup) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val n = if (isDesktop) ((maxWidth.value + 14) / 374).toInt().coerceIn(1, 3) else 1
        if (n == 1) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { groups.forEach { card(it) } }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(n) { column ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        groups.filterIndexed { index, _ -> index % n == column }.forEach { card(it) }
                    }
                }
            }
        }
    }
}

// ── member speeds ───────────────────────────────────────────────────────────────────────────

@Composable
private fun RoutingSpeedsCard(reply: RoutingGroupsReply) {
    MagpieCard(
        title = stringResource(Res.string.magpie_routing_speeds_title),
        subtitle = stringResource(Res.string.magpie_routing_speeds_subtitle),
        trailing = { UnstyledIcon(Lucide.Gauge, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp)) },
    ) {
        val rows = reply.speeds
        if (rows.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_routing_speeds_empty))
            return@MagpieCard
        }
        val label = remember(reply.groups) { reply.groups.associate { it.id to it.name.ifBlank { it.id } } }
        val max = (rows.maxOf { maxOf(it.p50Ms, it.ttftMs) }.coerceAtLeast(1.0)) * 1.05
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) MagpieDivider()
                RoutingSpeedRow(row, reply.providerName(row.providerId), row.groups.joinToString(", ") { label[it] ?: it }, max)
            }
        }
    }
}

@Composable
private fun RoutingSpeedRow(row: RoutingSpeed, provider: String, groupNames: String, max: Double) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (row.hermes) Box(Modifier.size(6.dp).background(Theme[colors][accent], CircleShape))
            Text(
                listOf(provider.ifBlank { row.member }, row.modelName).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                when {
                    row.rowN > 0 -> stringResource(Res.string.magpie_routing_measured_here, magpieCount(row.rowN))
                    row.n > 0 -> stringResource(Res.string.magpie_routing_measured_all, magpieCount(row.n))
                    else -> "—"
                },
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
            )
        }
        if (groupNames.isNotBlank()) Text(groupNames, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoutingBullet(row.p50Ms, row.ttftMs, max, Modifier.weight(1f))
            val p50 = when {
                row.p50Ms > 0 -> magpieDuration(row.p50Ms)
                row.ttftMs > 0 -> magpieDuration(row.ttftMs)
                else -> "—"
            }
            Text(
                listOfNotNull(
                    stringResource(Res.string.magpie_routing_p50, p50),
                    if (row.p90Ms > 0) stringResource(Res.string.magpie_routing_p90, magpieDuration(row.p90Ms)) else null,
                    row.tokensPerSecond?.let { stringResource(Res.string.magpie_routing_tps, magpieFixed(it, 0)) },
                ).joinToString(" · "),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
                maxLines = 1,
            )
        }
    }
}

/** A bar to [value] with a mark at [target] (Magpie's typical value), both out of [max]. */
@Composable
private fun RoutingBullet(value: Double, target: Double, max: Double, modifier: Modifier = Modifier) {
    val track = Theme[colors][well]
    val fill = Theme[colors][accent]
    val mark = Theme[colors][textSecondary]
    Canvas(modifier.height(12.dp)) {
        val barHeight = 6.dp.toPx()
        val top = (size.height - barHeight) / 2
        val radius = CornerRadius(barHeight / 2)
        drawRoundRect(track, topLeft = Offset(0f, top), size = Size(size.width, barHeight), cornerRadius = radius)
        if (value > 0) {
            val w = (size.width * (value / max).toFloat()).coerceIn(barHeight, size.width)
            drawRoundRect(fill, topLeft = Offset(0f, top), size = Size(w, barHeight), cornerRadius = radius)
        }
        if (target > 0) {
            val x = (size.width * (target / max).toFloat()).coerceIn(1f, size.width - 1f)
            drawCircle(mark, radius = 3.dp.toPx(), center = Offset(x, size.height / 2))
        }
    }
}

// ── renames ─────────────────────────────────────────────────────────────────────────────────

@Composable
private fun RoutingChangesCard(reply: RoutingGroupsReply, onOpenDash: (String) -> Unit) {
    val renamed = remember(reply.groups) { routingRenamed(reply.groups) }
    MagpieCard(
        title = stringResource(Res.string.magpie_routing_changes_title),
        subtitle = stringResource(Res.string.magpie_routing_changes_subtitle),
        trailing = { UnstyledIcon(Lucide.History, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp)) },
    ) {
        if (renamed.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_routing_changes_empty))
        } else {
            renamed.forEach { g ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    UnstyledIcon(Lucide.ArrowRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp).padding(top = 3.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.name.ifBlank { g.id }, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                        Text(stringResource(Res.string.magpie_routing_was, g.former.joinToString(", ")), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    }
                }
            }
        }
        if (reply.dashboardUrl.isNotBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                RoutingLink(stringResource(Res.string.magpie_routing_versions), Lucide.ExternalLink) { onOpenDash("groups") }
                RoutingLink(stringResource(Res.string.magpie_routing_routing_log), Lucide.ExternalLink) { onOpenDash("routing") }
            }
        }
    }
}

// ── small parts the Routing files share ─────────────────────────────────────────────────────

/** A quiet link-like action: words in the accent colour and an icon after them. */
@Composable
internal fun RoutingLink(label: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][accent], maxLines = 1)
        if (icon != null) UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(13.dp))
    }
}

/** "3 more…" / "Less" under a list, with a chevron. */
@Composable
internal fun RoutingMoreButton(label: String, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
        Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textSecondary])
    }
}

/** A small capitalised label inside a card. */
@Composable
internal fun RoutingLabel(label: String) {
    Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
}

/** A key alias as a chip: `tier → model`. */
@Composable
internal fun MagpieRoutingAlias(tier: String, model: String) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.background(Theme[colors][well], shape).padding(horizontal = 9.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tier, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
        Text("→ $model", style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A circle with a rank or initial, filled with [fill] when given. */
@Composable
internal fun RoutingRank(label: String, fill: Color? = null, size: Dp = 22.dp, strong: Boolean = false, ring: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .background(fill ?: Theme[colors][well], CircleShape)
            .then(if (ring) Modifier.border(1.dp, Theme[colors][stroke], CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            color = if (strong) Theme[colors][accent] else if (fill != null) Theme[colors][text] else Theme[colors][textSecondary],
            maxLines = 1,
        )
    }
}

@Composable
private fun periodLabel(period: String): String = when (period) {
    "7d" -> stringResource(Res.string.magpie_routing_period_7d)
    "all" -> stringResource(Res.string.magpie_routing_period_all)
    else -> stringResource(Res.string.magpie_routing_period_30d)
}

@Composable
private fun periodWords(period: String): String = when (period) {
    "7d" -> stringResource(Res.string.magpie_routing_in_7d)
    "all" -> stringResource(Res.string.magpie_routing_in_all)
    else -> stringResource(Res.string.magpie_routing_in_30d)
}

@Composable
private fun filterLabel(filter: RoutingFilter): String = when (filter) {
    RoutingFilter.Hermes -> stringResource(Res.string.magpie_routing_filter_hermes)
    RoutingFilter.Used -> stringResource(Res.string.magpie_routing_filter_used)
    RoutingFilter.Attention -> stringResource(Res.string.magpie_routing_filter_attention)
    RoutingFilter.All -> stringResource(Res.string.magpie_routing_filter_all)
}

@Composable
private fun sortLabel(sort: RoutingSort): String = when (sort) {
    RoutingSort.Hermes -> stringResource(Res.string.magpie_routing_sort_hermes)
    RoutingSort.Gateway -> stringResource(Res.string.magpie_routing_sort_gateway)
    RoutingSort.Saved -> stringResource(Res.string.magpie_routing_sort_saved)
    RoutingSort.Members -> stringResource(Res.string.magpie_routing_sort_members)
    RoutingSort.Name -> stringResource(Res.string.magpie_routing_sort_name)
}
