package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Spacer
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.foundation.layout.heightIn
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CircleSlash
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowDownUp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsLeft
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileJson
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.Wallet
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.RequestsExportReply
import dev.hermeskotlin.core.magpie.RequestsFacet
import dev.hermeskotlin.core.magpie.RequestsFilter
import dev.hermeskotlin.core.magpie.RequestsReply
import dev.hermeskotlin.core.magpie.RequestsRow
import dev.hermeskotlin.core.magpie.RequestsSort
import dev.hermeskotlin.core.magpie.RequestsStatus
import dev.hermeskotlin.core.magpie.RequestsTrace
import dev.hermeskotlin.core.magpie.RequestsTraceReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.magpie.requestsCsv
import dev.hermeskotlin.core.magpie.requestsHistogram
import dev.hermeskotlin.core.magpie.requestsQuantile
import dev.hermeskotlin.core.magpie.requestsSorted
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MenuAction
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.components.verticalScrollWithBar
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.heading as headingStyle
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.components.fullMessageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.ExperimentalTime

// The Requests tab: Magpie's request log for Hermes, a page at a time: search, model / provider / period / status
// filters, minimum duration and cost (on the page), presets, sort, timings, and each request's detail with the route
// Magpie took. Export: this page as CSV to the clipboard, or the whole log of 7 / 30 / 90 days as a CSV file to share
// (a phone) or save (the desktop). The desktop page's saved presets and column picker are left out: a phone shows a
// request as one card, and the app has no per-tab preferences to keep presets in.

private val PERIODS = listOf(1, 7, 30)
private val PAGE_SIZES = listOf(25, 50, 100)
private val MIN_MS = listOf(0L, 2_000L, 5_000L, 10_000L, 30_000L)
private val MIN_COST = listOf(0.0, 0.01, 0.1, 1.0)
private val EXPORT_DAYS = listOf(7, 30, 90)

/** A built-in filter set the desktop page offers too. */
private class RequestsPreset(val label: org.jetbrains.compose.resources.StringResource, val filter: RequestsFilter)

private val PRESETS = listOf(
    RequestsPreset(Res.string.magpie_requests_preset_failed_today, RequestsFilter(status = RequestsStatus.Failed, days = 1)),
    RequestsPreset(Res.string.magpie_requests_preset_retried_week, RequestsFilter(status = RequestsStatus.Retried, days = 7)),
    RequestsPreset(Res.string.magpie_requests_preset_slow, RequestsFilter(minMs = 30_000)),
    RequestsPreset(Res.string.magpie_requests_preset_costly, RequestsFilter(minCost = 0.1)),
)

@OptIn(FlowPreview::class)
@Composable
internal fun MagpieRequestsTab() {
    var filter by remember { mutableStateOf(RequestsFilter()) }
    var page by remember { mutableIntStateOf(0) }
    var limit by remember { mutableIntStateOf(50) }
    var sort by remember { mutableStateOf(RequestsSort.Newest) }
    var open by remember { mutableStateOf<RequestsRow?>(null) }
    val search = rememberTextFieldState()
    LaunchedEffect(search) {
        snapshotFlow { search.text.toString().trim() }.distinctUntilChanged().debounce(400).collect { q ->
            if (q != filter.q) {
                filter = filter.copy(q = q)
                page = 0
            }
        }
    }
    val load = rememberMagpie("usage-requests", filter.query(page, limit)) { it.decodeMagpie<RequestsReply>() }
    var last by remember { mutableStateOf<RequestsReply?>(null) }
    LaunchedEffect(load.value) { load.value?.let { last = it } }
    val export = rememberRequestsExport()
    val shown = load.value ?: last
    MagpieTabScroll {
        if (shown == null) {
            RequestsSearch(search)
            MagpieLoaded(load) {}
        } else {
            if (load.error != null) MagpieNotice(load.error, MagpieTone.Bad)
            MagpieNotes(load.notes)
            MagpieRequestsView(
                reply = shown,
                search = search,
                filter = filter,
                onFilter = { next ->
                    if (next.q != filter.q) search.clearText()
                    filter = next
                    page = 0
                },
                page = page,
                onPage = { page = it },
                limit = limit,
                onLimit = {
                    limit = it
                    page = 0
                },
                sort = sort,
                onSort = { sort = it },
                loading = load.loading || load.value == null,
                onOpen = { open = it },
                exporting = export.busy,
                message = export.message,
                onExportPage = { rows -> export.copyPage(rows) },
                onExportAll = { days -> export.all(days) },
            )
            MagpieUpdated(load.fetchedAt)
        }
    }
    val row = open
    BottomSheet(visible = row != null, onDismiss = { open = null }) {
        if (row != null) {
            val trace = rememberRequestsTrace(row)
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScrollWithBar().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
            ) {
                MagpieRequestsDetail(row, trace, shown?.dashboardUrl.orEmpty())
            }
        }
    }
}

/** Exports: busy with how many days (0 when not), and what came of the last one. */
private class RequestsExport(
    val busy: Int,
    val message: Pair<String, MagpieTone>?,
    val copyPage: (List<RequestsRow>) -> Unit,
    val all: (Int) -> Unit,
)

@Composable
private fun rememberRequestsExport(): RequestsExport {
    val magpie = LocalMagpie.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val actions = rememberMediaActions()
    var busy by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<Pair<String, MagpieTone>?>(null) }
    return RequestsExport(
        busy = busy,
        message = message,
        copyPage = { rows ->
            scope.launch {
                clipboard.setClipEntry(plainTextClipEntry(requestsCsv(rows)))
                message = getPluralString(Res.plurals.magpie_requests_n_copied, rows.size, rows.size) to MagpieTone.Good
            }
        },
        all = all@{ days ->
            if (busy != 0 || magpie == null) return@all
            busy = days
            message = null
            scope.launch {
                try {
                    val result = magpie.read("usage-export", mapOf("days" to days.toString()))
                    val reply = (result as? ApiResult.Success)?.value
                    val export = reply?.let { runCatching { it.decodeMagpie<RequestsExportReply>() }.getOrNull() }
                    if (export == null || export.csv.isBlank()) {
                        val why = reply?.magpieErrors?.joinToString(" · ")?.takeIf { it.isNotBlank() }
                            ?: result.errorMessage
                            ?: getString(Res.string.magpie_requests_export_empty)
                        message = getString(Res.string.magpie_requests_export_failed, why) to MagpieTone.Bad
                        return@launch
                    }
                    val name = "magpie-requests-${days}d.csv"
                    val bytes = export.csv.encodeToByteArray()
                    val problem = if (isDesktop) {
                        actions.saveOutcome(bytes, name)?.takeIf { !it.saved }?.text
                    } else {
                        actions.shareFailure(bytes, name)
                    }
                    message = when {
                        problem != null -> problem to MagpieTone.Bad
                        export.truncated -> getString(Res.string.magpie_requests_export_done_cut, magpieCount(export.rows), magpieCount(export.total), days) to MagpieTone.Good
                        else -> getString(Res.string.magpie_requests_export_done, magpieCount(export.rows), days) to MagpieTone.Good
                    }
                } finally {
                    busy = 0
                }
            }
        },
    )
}

/** One request's trace, read when its detail opens; null without a route id to look it up by. */
@Composable
private fun rememberRequestsTrace(row: RequestsRow): MagpieLoad<RequestsTraceReply>? {
    if (row.route.isBlank()) return null
    val magpie = LocalMagpie.current
    val failed = stringResource(Res.string.magpie_load_failed)
    var attempt by remember(row) { mutableIntStateOf(0) }
    val state by produceState(MagpieLoad<RequestsTraceReply>(loading = true), row, attempt) {
        value = MagpieLoad(loading = true)
        val api = magpie
        if (api == null) {
            value = MagpieLoad(error = failed)
            return@produceState
        }
        value = when (val result = api.read("usage-trace", mapOf("route" to row.route, "t" to row.t))) {
            is ApiResult.Success -> runCatching { result.value.decodeMagpie<RequestsTraceReply>() }.fold(
                { MagpieLoad(value = it, notes = result.value.magpieErrors) },
                { MagpieLoad(error = it.message ?: failed) },
            )
            else -> MagpieLoad(error = result.errorMessage ?: failed)
        }
    }
    return state.copy(retry = { attempt++ })
}

@Composable
private fun RequestsSearch(search: TextFieldState) {
    TextField(
        search,
        placeholder = stringResource(Res.string.magpie_requests_search),
        leadingIcon = Lucide.Search,
        clearable = true,
        modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
    )
}

/** The tab drawn from [reply]: filters, numbers, the page of requests and its pager. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieRequestsView(
    reply: RequestsReply,
    search: TextFieldState = rememberTextFieldState(),
    filter: RequestsFilter = RequestsFilter(),
    onFilter: (RequestsFilter) -> Unit = {},
    page: Int = 0,
    onPage: (Int) -> Unit = {},
    limit: Int = 50,
    onLimit: (Int) -> Unit = {},
    sort: RequestsSort = RequestsSort.Newest,
    onSort: (RequestsSort) -> Unit = {},
    loading: Boolean = false,
    onOpen: (RequestsRow) -> Unit = {},
    exporting: Int = 0,
    message: Pair<String, MagpieTone>? = null,
    onExportPage: (List<RequestsRow>) -> Unit = {},
    onExportAll: (Int) -> Unit = {},
) {
    val passing = remember(reply.rows, filter) { reply.rows.filter(filter::passes) }
    val sorted = remember(passing, sort) { requestsSorted(passing, sort) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RequestsSearch(search)
        RequestsFilters(reply, filter, onFilter)
        message?.let { (text, tone) -> MagpieNotice(text, tone) }
        MagpieColumns(
            left = { RequestsStats(reply, filter, passing) },
            right = { RequestsTimings(passing) },
        )
        RequestsList(reply, sorted, page, onPage, limit, onLimit, sort, onSort, loading, onOpen, exporting, onExportPage, onExportAll, filter)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestsFilters(reply: RequestsReply, filter: RequestsFilter, onFilter: (RequestsFilter) -> Unit) {
    val allModels = stringResource(Res.string.magpie_requests_all_models)
    val allProviders = stringResource(Res.string.magpie_requests_all_providers)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Two pairs that wrap as pairs: what answered, and how slow or dear.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RequestsFacetPick(reply.facets.models, filter.model, allModels, Lucide.Cpu) { onFilter(filter.copy(model = it)) }
            RequestsFacetPick(reply.facets.providers, filter.provider, allProviders, Lucide.Server) { onFilter(filter.copy(provider = it)) }
            RequestsPick(MIN_MS, filter.minMs, { onFilter(filter.copy(minMs = it)) }, { requestsMinMsLabel(it) }, Lucide.Timer)
            RequestsPick(MIN_COST, filter.minCost, { onFilter(filter.copy(minCost = it)) }, { requestsMinCostLabel(it) }, Lucide.Wallet)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MagpieChoices(PERIODS, filter.days, { onFilter(filter.copy(days = it)) }, { requestsPeriodLabel(it) })
            MagpieChoices(RequestsStatus.entries, filter.status, { onFilter(filter.copy(status = it)) }, { requestsStatusLabel(it) })
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            PRESETS.forEach { preset ->
                val on = filter == preset.filter
                Chip(stringResource(preset.label), selected = on, onClick = { onFilter(if (on) RequestsFilter() else preset.filter) })
            }
            if (!filter.isDefault) {
                Button(
                    stringResource(Res.string.magpie_requests_clear),
                    onClick = { onFilter(RequestsFilter()) },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
        }
    }
}

@Composable
private fun requestsPeriodLabel(days: Int): String = when (days) {
    1 -> stringResource(Res.string.magpie_chats_period_today)
    7 -> stringResource(Res.string.magpie_chats_period_7)
    else -> stringResource(Res.string.magpie_chats_period_30)
}

@Composable
private fun requestsStatusLabel(status: RequestsStatus): String = stringResource(
    when (status) {
        RequestsStatus.All -> Res.string.magpie_requests_status_all
        RequestsStatus.Ok -> Res.string.magpie_requests_status_ok
        RequestsStatus.Failed -> Res.string.magpie_requests_status_failed
        RequestsStatus.Retried -> Res.string.magpie_requests_status_retried
    },
)

@Composable
private fun requestsMinMsLabel(ms: Long): String =
    if (ms <= 0) stringResource(Res.string.magpie_requests_any_duration) else stringResource(Res.string.magpie_requests_over, "${ms / 1000} s")

@Composable
private fun requestsMinCostLabel(cost: Double): String =
    if (cost <= 0) stringResource(Res.string.magpie_requests_any_cost) else stringResource(Res.string.magpie_requests_over, magpieUsd(cost))

@Composable
private fun requestsSortLabel(sort: RequestsSort): String = stringResource(
    when (sort) {
        RequestsSort.Newest -> Res.string.magpie_requests_sort_newest
        RequestsSort.Oldest -> Res.string.magpie_requests_sort_oldest
        RequestsSort.Cost -> Res.string.magpie_requests_sort_cost
        RequestsSort.Duration -> Res.string.magpie_requests_sort_duration
        RequestsSort.FirstToken -> Res.string.magpie_requests_sort_ttft
        RequestsSort.Prompt -> Res.string.magpie_requests_sort_prompt
        RequestsSort.Output -> Res.string.magpie_requests_sort_output
    },
)

/** A small button naming the choice made, opening a menu of [options]. */
@Composable
private fun <T> RequestsPick(options: List<T>, selected: T, onSelect: (T) -> Unit, label: @Composable (T) -> String, icon: ImageVector) {
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            options.forEach { option ->
                MenuChoice(label(option), icon, selected = option == selected, onClick = {
                    open = false
                    onSelect(option)
                })
            }
        },
    ) {
        Button(label(selected), onClick = { open = true }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = icon, trailingIcon = Lucide.ChevronDown)
    }
}

/** A facet's menu: every one with how many requests it has, or all; [selected] is its id, blank for all. */
@Composable
private fun RequestsFacetPick(facets: List<RequestsFacet>, selected: String, all: String, icon: ImageVector, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = if (selected.isBlank()) all else facets.firstOrNull { it.id == selected }?.name ?: selected
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        maxHeight = 420.dp,
        items = {
            MenuChoice(all, icon, selected = selected.isBlank(), onClick = {
                open = false
                onSelect("")
            })
            facets.forEach { facet ->
                MenuChoice(
                    facet.name.ifBlank { facet.id },
                    icon,
                    selected = facet.id == selected,
                    count = facet.calls.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    onClick = {
                        open = false
                        onSelect(facet.id)
                    },
                )
            }
        },
    ) {
        Button(name, onClick = { open = true }, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = icon, trailingIcon = Lucide.ChevronDown)
    }
}

@Composable
private fun RequestsStats(reply: RequestsReply, filter: RequestsFilter, passing: List<RequestsRow>) {
    val totals = reply.totals
    val ttfts = passing.map { it.ttftMs.toDouble() }.filter { it > 0 }
    val durations = passing.map { it.ms.toDouble() }.filter { it > 0 }
    MagpieStatGrid(
        listOf(
            MagpieStat(
                magpieCount(reply.total),
                stringResource(Res.string.magpie_requests_stat_matching),
                if (filter.pageSide) {
                    stringResource(Res.string.magpie_requests_stat_matching_pass, magpieCount(passing.size), magpieCount(reply.rows.size))
                } else {
                    stringResource(Res.string.magpie_requests_stat_matching_page, magpieCount(reply.rows.size))
                },
            ),
            MagpieStat(
                magpieCount(totals.errors),
                stringResource(Res.string.magpie_requests_stat_failed),
                if (totals.calls > 0) stringResource(Res.string.magpie_requests_stat_failed_share, magpiePercent(totals.errors.toDouble() / totals.calls, 1), magpieCount(totals.calls)) else null,
                if (totals.errors > 0) MagpieTone.Bad else MagpieTone.Neutral,
            ),
            MagpieStat(
                magpieCount(totals.retried),
                stringResource(Res.string.magpie_requests_stat_retried),
                stringResource(Res.string.magpie_requests_stat_cancelled, magpieCount(totals.canceled)),
                if (totals.retried > 0) MagpieTone.Warn else MagpieTone.Neutral,
            ),
            MagpieStat(
                magpieDuration(requestsQuantile(ttfts, 0.5)),
                stringResource(Res.string.magpie_requests_stat_ttft),
                stringResource(Res.string.magpie_requests_stat_median, magpieDuration(requestsQuantile(ttfts, 0.9))),
            ),
            MagpieStat(
                magpieDuration(requestsQuantile(durations, 0.5)),
                stringResource(Res.string.magpie_requests_stat_duration),
                stringResource(Res.string.magpie_requests_stat_median, magpieDuration(requestsQuantile(durations, 0.9))),
            ),
            MagpieStat(
                magpiePercent(totals.cacheHit, 1),
                stringResource(Res.string.magpie_requests_stat_cache),
                stringResource(Res.string.magpie_requests_stat_cache_detail, magpieUsd(totals.cost)),
                MagpieTone.Accent,
            ),
        ),
    )
}

@Composable
private fun RequestsTimings(passing: List<RequestsRow>) {
    val ttfts = passing.map { it.ttftMs.toDouble() }.filter { it > 0 }
    MagpieCard(title = stringResource(Res.string.magpie_requests_hist_title), subtitle = stringResource(Res.string.magpie_requests_hist_hint)) {
        if (ttfts.size <= 2) {
            MagpieEmpty(stringResource(Res.string.magpie_requests_hist_empty))
            return@MagpieCard
        }
        val bins = requestsHistogram(ttfts, 16)
        MagpieBars(bins.map { it.toDouble() }, height = 84.dp, color = magpieSeriesColor(0))
        Row(Modifier.fillMaxWidth()) {
            Text(magpieDuration(ttfts.min()), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
            Text(magpieDuration(ttfts.max()), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestsList(
    reply: RequestsReply,
    sorted: List<RequestsRow>,
    page: Int,
    onPage: (Int) -> Unit,
    limit: Int,
    onLimit: (Int) -> Unit,
    sort: RequestsSort,
    onSort: (RequestsSort) -> Unit,
    loading: Boolean,
    onOpen: (RequestsRow) -> Unit,
    exporting: Int,
    onExportPage: (List<RequestsRow>) -> Unit,
    onExportAll: (Int) -> Unit,
    filter: RequestsFilter,
) {
    val total = reply.total
    val pages = ((total + limit - 1) / limit).coerceAtLeast(1)
    val from = page.toLong() * limit + 1
    val to = minOf(total, page.toLong() * limit + reply.rows.size)
    MagpieCard(
        title = stringResource(Res.string.magpie_requests_list_title),
        subtitle = if (total > 0) stringResource(Res.string.magpie_requests_range, magpieCount(from), magpieCount(to), magpieCount(total)) else null,
        trailing = if (loading) ({ Spinner() }) else null,
    ) {
        // The list's own controls under its title, so a narrow card keeps the title whole.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RequestsPick(RequestsSort.entries, sort, onSort, { requestsSortLabel(it) }, Lucide.ArrowDownUp)
            Spacer(Modifier.weight(1f))
            RequestsExportMenu(sorted, exporting, onExportPage, onExportAll)
        }
        if (sorted.isEmpty()) {
            MagpieEmpty(
                stringResource(
                    when {
                        loading -> Res.string.magpie_requests_loading
                        !filter.isDefault -> Res.string.magpie_requests_empty_filtered
                        else -> Res.string.magpie_requests_empty
                    },
                ),
            )
        } else {
            Column {
                sorted.forEachIndexed { index, row ->
                    if (index > 0) MagpieDivider()
                    RequestsRowView(row) { onOpen(row) }
                }
            }
        }
        if (total > 0) {
            MagpieDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Lucide.ChevronsLeft, contentDescription = stringResource(Res.string.magpie_requests_newest), onClick = { onPage(0) }, enabled = page > 0)
                IconButton(Lucide.ChevronLeft, contentDescription = stringResource(Res.string.magpie_requests_newer), onClick = { onPage((page - 1).coerceAtLeast(0)) }, enabled = page > 0)
                Text(
                    stringResource(Res.string.magpie_requests_page, magpieCount(page + 1), magpieCount(pages)),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(Lucide.ChevronRight, contentDescription = stringResource(Res.string.magpie_requests_older), onClick = { onPage(page + 1) }, enabled = page + 1 < pages)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MagpieChoices(PAGE_SIZES, limit, onLimit, { stringResource(Res.string.magpie_requests_per_page, it) })
            }
        }
    }
}

@Composable
private fun RequestsExportMenu(rows: List<RequestsRow>, exporting: Int, onExportPage: (List<RequestsRow>) -> Unit, onExportAll: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            MenuAction(stringResource(Res.string.magpie_requests_export_page), Lucide.Copy) {
                open = false
                onExportPage(rows)
            }
            EXPORT_DAYS.forEach { days ->
                MenuAction(stringResource(Res.string.magpie_requests_export_all, days), Lucide.Download) {
                    open = false
                    onExportAll(days)
                }
            }
        },
    ) {
        Button(
            if (exporting > 0) stringResource(Res.string.magpie_requests_exporting, exporting) else stringResource(Res.string.magpie_requests_export),
            onClick = { open = true },
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            loading = exporting > 0,
            leadingIcon = Lucide.Download,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestsRowView(row: RequestsRow, onClick: () -> Unit) {
    val failed = row.failed
    // A round status mark leads each row: fine in mint, a failure in rose, a canceled one in silver.
    val (mark, tint) = when {
        row.isCanceled -> Lucide.CircleSlash to Theme[colors][tintSilver]
        failed -> Lucide.X to Theme[colors][tintRose]
        else -> Lucide.Check to Theme[colors][tintMint]
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TintedIcon(mark, tint, size = TintedIconSize.Small)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    row.displayModel.ifBlank { "—" },
                    style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.effort.isNotBlank()) Text(row.effort, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                if (failed || row.isCanceled) RequestsStatusPill(row.statusText, row.isCanceled)
            }
            Text(
                listOf(magpieAgo(row.t), listOf(row.servedBy, row.access).filter { it.isNotBlank() }.joinToString(" · ")).filter { it.isNotBlank() }.joinToString(" · "),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(Res.string.magpie_requests_row_tokens, magpieCount(row.prompt), magpiePercent(row.cachedShare), magpieCount(row.output)),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
                maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(magpieUsd(row.cost), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
            Text(
                if (row.ms > 0) magpieDuration(row.ms.toDouble()) else "—",
                style = Theme[typography][caption],
                color = if (row.ms >= 30_000) Theme[colors][warning] else Theme[colors][textTertiary],
                maxLines = 1,
            )
        }
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun RequestsStatusPill(status: String, canceled: Boolean = false) {
    val code = status.trim().toIntOrNull()
    val tone = when {
        canceled || code == 499 -> MagpieTone.Neutral
        code != null && code in 200..299 -> MagpieTone.Good
        code == 429 -> MagpieTone.Warn
        else -> MagpieTone.Bad
    }
    MagpiePill(if (canceled && (code == null || code in 200..299)) "499" else status.ifBlank { "—" }, tone)
}

/** One request in full: what it was, what it cost and took, and the route Magpie took ([trace], null without a route id). */
@OptIn(ExperimentalLayoutApi::class, ExperimentalTime::class)
@Composable
internal fun MagpieRequestsDetail(row: RequestsRow, trace: MagpieLoad<RequestsTraceReply>?, dashboardUrl: String) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    var copied by remember(row) { mutableStateOf<String?>(null) }
    val use24 = uses24HourClock()
    val at = magpieInstant(row.t)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    row.displayModel.ifBlank { "—" },
                    style = Theme[typography][headingStyle],
                    color = Theme[colors][text],
                    modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                )
                RequestsStatusPill(row.statusText, row.isCanceled)
            }
            Text(
                at?.let { fullMessageTime(it.toEpochMilliseconds() / 1000.0, use24) } ?: row.t,
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
            )
        }
        if (row.err.isNotBlank()) {
            MagpieNotice(listOf(row.errType.replace('_', ' '), row.err).filter { it.isNotBlank() }.joinToString(": "), MagpieTone.Bad)
        }
        Column {
            val noPrice = stringResource(Res.string.magpie_requests_no_price)
            val tokensWord = stringResource(Res.string.magpie_requests_tokens_unit)
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_requested), row.requested.ifBlank { "—" })
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_served), row.served.ifBlank { row.model }.ifBlank { "—" })
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_served_by), row.servedBy.ifBlank { "—" } + if (row.access.isNotBlank()) " (${row.access})" else "")
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_client), listOf(row.agent, row.keyName).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" })
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_input), "${magpieCount(row.input)} $tokensWord")
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_cache), "${magpieCount(row.cacheRead)} / ${magpieCount(row.cacheWrite)}")
            MagpieKeyValue(
                stringResource(Res.string.magpie_requests_kv_output),
                "${magpieCount(row.output)} $tokensWord" + if (row.reasoning > 0) " · " + stringResource(Res.string.magpie_requests_thinking, magpieCount(row.reasoning)) else "",
            )
            MagpieKeyValue(
                stringResource(Res.string.magpie_requests_kv_timing),
                "${magpieDuration(row.ttftMs.toDouble().takeIf { it > 0 })} · ${magpieDuration(row.ms.toDouble().takeIf { it > 0 })}",
            )
            MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_cost), magpieUsd(row.cost) + if (!row.priced) " ($noPrice)" else "")
            MagpieKeyValue(
                stringResource(Res.string.magpie_requests_kv_status),
                row.statusText.ifBlank { "—" } + if (row.isCanceled) " · " + stringResource(Res.string.magpie_requests_cancelled_by_client) else "",
            )
            if (row.endpoint.isNotBlank()) MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_endpoint), row.endpoint)
            if (row.requestId.isNotBlank()) MagpieKeyValue(stringResource(Res.string.magpie_requests_kv_id), row.requestId)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            val copiedId = stringResource(Res.string.magpie_requests_copied_id)
            val copiedJson = stringResource(Res.string.magpie_requests_copied_json)
            Button(
                stringResource(Res.string.magpie_requests_copy_id),
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(plainTextClipEntry(row.requestId))
                        copied = copiedId
                    }
                },
                enabled = row.requestId.isNotBlank(),
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Copy,
            )
            Button(
                stringResource(Res.string.magpie_requests_copy_json),
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(plainTextClipEntry(RequestsJson.encodeToString(RequestsRow.serializer(), row)))
                        copied = copiedJson
                    }
                },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = Lucide.FileJson,
            )
            copied?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][success]) }
        }
        MagpieDivider()
        MagpieSectionTitle(stringResource(Res.string.magpie_requests_route_title))
        RequestsTraceView(row, trace, dashboardUrl)
    }
}

private val RequestsJson = kotlinx.serialization.json.Json(MagpieApi.json) { prettyPrint = true }

@Composable
private fun RequestsOpenDashboard(url: String) {
    if (url.isBlank()) return
    val uri = LocalUriHandler.current
    Button(
        stringResource(Res.string.magpie_requests_open_routing),
        onClick = { runCatching { uri.openUri(url.trimEnd('/') + "/?view=routing") } },
        variant = ButtonVariant.Secondary,
        size = ButtonSize.Small,
        leadingIcon = Lucide.ExternalLink,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestsTraceView(row: RequestsRow, trace: MagpieLoad<RequestsTraceReply>?, dashboardUrl: String) {
    val quiet = Theme[typography][bodySmall]
    val reply = trace?.value
    val link = reply?.dashboardUrl?.ifBlank { null } ?: dashboardUrl
    when {
        trace == null -> {
            Text(stringResource(Res.string.magpie_requests_route_none), style = quiet, color = Theme[colors][textTertiary])
            RequestsOpenDashboard(link)
        }
        reply == null && trace.error != null -> {
            MagpieNotice(trace.error, MagpieTone.Bad)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.magpie_retry), onClick = trace.retry, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                RequestsOpenDashboard(link)
            }
        }
        reply == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spinner()
            Text(stringResource(Res.string.magpie_requests_route_reading), style = quiet, color = Theme[colors][textTertiary])
        }
        !reply.found -> {
            Text(
                reply.reason.ifBlank { trace.notes.joinToString(" · ") }.ifBlank { stringResource(Res.string.magpie_requests_route_missing) },
                style = quiet,
                color = Theme[colors][textTertiary],
            )
            RequestsOpenDashboard(link)
        }
        else -> RequestsTraceFound(row, reply.trace, link)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestsTraceFound(row: RequestsRow, t: RequestsTrace, link: String) {
    val total = (t.ms ?: row.ms).coerceAtLeast(0)
    val ttft = minOf(t.ttftMs ?: row.ttftMs, total)
    val waitColor = Theme[colors][textTertiary].copy(alpha = 0.45f)
    val answerColor = Theme[colors][accent]
    val maskColor = magpieSeriesColor(4)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (total > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RequestsLabel(stringResource(Res.string.magpie_requests_timing))
                val masking = t.maskingMs ?: 0
                // In the order it happens: masking before the request leaves, then the wait, then the answer.
                MagpieShareBar(listOf(masking.toDouble(), ttft.toDouble(), (total - ttft).toDouble()), listOf(maskColor, waitColor, answerColor), height = 10.dp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (masking > 0) MagpieLegend(maskColor, stringResource(Res.string.magpie_requests_timing_mask), value = magpieDuration(masking.toDouble()))
                    MagpieLegend(waitColor, stringResource(Res.string.magpie_requests_timing_wait), value = magpieDuration(ttft.toDouble()))
                    MagpieLegend(answerColor, stringResource(Res.string.magpie_requests_timing_answer), value = magpieDuration((total - ttft).toDouble()))
                }
            }
        }
        RequestsTries(t)
        RequestsCandidates(t)
        if (t.masked.n > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RequestsLabel(stringResource(Res.string.magpie_requests_masked, magpieCount(t.masked.n), magpieCount(t.masked.distinct)))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    t.masked.kinds.entries.sortedByDescending { it.value }.forEach { (kind, n) -> MagpiePill("${kind.lowercase()} ${magpieCount(n)}", MagpieTone.Accent) }
                    t.masked.by.forEach { (how, n) -> MagpiePill(stringResource(Res.string.magpie_requests_masked_by, how, magpieCount(n))) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (t.group.isNotBlank()) MagpiePill(stringResource(Res.string.magpie_requests_group, t.group))
            if (t.served.isNotBlank() && t.model != t.served) MagpiePill(stringResource(Res.string.magpie_requests_asked_served, t.model, t.served))
        }
        RequestsOpenDashboard(link)
    }
}

@Composable
private fun RequestsLabel(text: String) {
    Text(text, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][textSecondary])
}

@OptIn(ExperimentalTime::class)
@Composable
private fun RequestsTries(t: RequestsTrace) {
    if (t.tries.isEmpty()) return
    val names = t.order.associate { it.provider to it.name }
    val starts = t.tries.map { magpieInstant(it.start)?.toEpochMilliseconds() }
    val t0 = starts.filterNotNull().minOrNull()
    val end = t.tries.mapIndexed { i, x -> (if (starts[i] != null && t0 != null) starts[i]!! - t0 else 0L) + (x.ms ?: 0L) }.maxOrNull()?.coerceAtLeast(1) ?: 1
    val good = Theme[colors][success]
    val bad = Theme[colors][danger]
    val track = Theme[colors][well]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RequestsLabel(stringResource(Res.string.magpie_requests_tries, t.tries.size))
        t.tries.forEachIndexed { i, x ->
            val left = if (starts[i] != null && t0 != null) (starts[i]!! - t0).toFloat() / end else 0f
            val width = ((x.ms ?: 0L).toFloat() / end).coerceIn(0.01f, 1f - left.coerceIn(0f, 0.99f))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        names[x.provider]?.ifBlank { null } ?: x.provider.ifBlank { "—" },
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    RequestsStatusPill(x.statusText)
                    Text(magpieDuration(x.ms?.toDouble()), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                }
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                    drawRoundRect(
                        (if (x.ok) good else bad).copy(alpha = 0.85f),
                        topLeft = Offset(size.width * left.coerceIn(0f, 0.99f), 0f),
                        size = Size((size.width * width).coerceAtLeast(3.dp.toPx()), size.height),
                        cornerRadius = CornerRadius(size.height / 2),
                    )
                }
                val why = listOf(x.fail.takeIf { it != "other" }.orEmpty(), x.error).filter { it.isNotBlank() }.joinToString(" · ")
                if (why.isNotBlank()) Text(why, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
    }
}

@Composable
private fun RequestsCandidates(t: RequestsTrace) {
    if (t.order.isEmpty()) return
    val winner = t.winner
    val tried = t.tries.associate { it.provider to it.statusText }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RequestsLabel(stringResource(Res.string.magpie_requests_candidates, t.order.size))
        t.order.forEachIndexed { i, o ->
            val won = i == winner
            val shape = RoundedCornerShape(7.dp)
            Row(
                Modifier.fillMaxWidth()
                    .background(if (won) MagpieTone.Good.soft() else Color.Transparent, shape)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(20.dp).background(if (won) MagpieTone.Good.soft() else Theme[colors][well], RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        o.rank.toString(),
                        style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
                        color = if (won) Theme[colors][success] else Theme[colors][textSecondary],
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        listOf(o.name.ifBlank { o.provider }, o.plan).filter { it.isNotBlank() }.joinToString(" · "),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val state = when {
                        won -> stringResource(Res.string.magpie_requests_served_this)
                        tried[o.provider] != null -> stringResource(Res.string.magpie_requests_tried, tried[o.provider].orEmpty())
                        else -> stringResource(Res.string.magpie_requests_not_needed)
                    }
                    Text(listOf(o.kind, state).filter { it.isNotBlank() }.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                }
                val used = o.used
                if (used != null) {
                    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MagpieMeter(
                                used / 100,
                                Modifier.weight(1f),
                                tone = when {
                                    used >= 95 -> MagpieTone.Bad
                                    used >= 80 -> MagpieTone.Warn
                                    else -> MagpieTone.Accent
                                },
                                height = 5.dp,
                            )
                            Text(magpieFixed(used, 0) + "%", style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
                        }
                        o.pace?.let {
                            Text(stringResource(Res.string.magpie_requests_pace, magpieFixed(it, 1)), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
