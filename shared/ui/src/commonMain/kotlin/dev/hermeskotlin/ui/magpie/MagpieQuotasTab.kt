package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsDownUp
import com.composables.icons.lucide.ChevronsUpDown
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.QUOTAS_CRITICAL
import dev.hermeskotlin.core.magpie.QUOTAS_WARN
import dev.hermeskotlin.core.magpie.QuotasAccount
import dev.hermeskotlin.core.magpie.QuotasCards
import dev.hermeskotlin.core.magpie.QuotasCardsReply
import dev.hermeskotlin.core.magpie.QuotasFilter
import dev.hermeskotlin.core.magpie.QuotasGroup
import dev.hermeskotlin.core.magpie.QuotasHistoryReply
import dev.hermeskotlin.core.magpie.QuotasResets
import dev.hermeskotlin.core.magpie.QuotasSort
import dev.hermeskotlin.core.magpie.QuotasSummary
import dev.hermeskotlin.core.magpie.QuotasUseResetReply
import dev.hermeskotlin.core.magpie.QuotasWindow
import dev.hermeskotlin.core.magpie.QuotasWindowExtra
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.quotasGroups
import dev.hermeskotlin.core.magpie.quotasHorizonDays
import dev.hermeskotlin.core.magpie.quotasMatches
import dev.hermeskotlin.core.magpie.quotasPaired
import dev.hermeskotlin.core.magpie.quotasPct
import dev.hermeskotlin.core.magpie.quotasUpcoming
import dev.hermeskotlin.core.magpie.quotasUseResetBody
import dev.hermeskotlin.core.magpie.quotasWorstUsed
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/** The Quotas tab: every account's usage windows, with pace, forecast, history, next resets and reset cards. */
@OptIn(ExperimentalTime::class)
@Composable
internal fun MagpieQuotasTab() {
    val summary = rememberMagpie("summary", every = 60.seconds) { it.decodeMagpie<QuotasSummary>() }
    val cards = rememberMagpie("cards", every = 60.seconds) { it.decodeMagpie<QuotasCardsReply>() }
    var days by rememberSaveable { mutableStateOf(7) }
    val history = rememberMagpie("quota-history", mapOf("days" to days.toString()), every = 5.minutes) { it.decodeMagpie<QuotasHistoryReply>() }
    val magpie = LocalMagpie.current
    val now by produceState(Clock.System.now().toEpochMilliseconds()) {
        while (true) {
            delay(60_000)
            value = Clock.System.now().toEpochMilliseconds()
        }
    }
    MagpieLoaded(summary) { reply ->
        MagpieQuotasView(
            summary = reply,
            cards = cards.value,
            history = history.value,
            historyDays = days,
            onHistoryDays = { days = it },
            nowMs = now,
            notes = (summary.notes + cards.notes + listOfNotNull(cards.error)).distinct(),
            historyError = history.error,
            fetchedAt = summary.fetchedAt,
            onUseReset = { account, resets, card ->
                val result = magpie?.post("cards/use-reset", quotasUseResetBody(account.id, resets, card))
                val answer = when (result) {
                    is ApiResult.Success -> runCatching { result.value.decodeMagpie<QuotasUseResetReply>() }
                        .getOrElse { QuotasUseResetReply(false, "", it.message.orEmpty()) }
                    null -> QuotasUseResetReply()
                    else -> QuotasUseResetReply(false, "", result.errorMessage.orEmpty())
                }
                // The plugin reads its cards afresh after a reset; the summary is read afresh too.
                magpie?.refresh("cards")
                magpie?.read("summary", mapOf("refresh" to "true"))
                magpie?.refresh("summary")
                answer
            },
        )
    }
}

/** Spends a reset card: the account, its cards, the card picked (null: the one that runs out first). */
internal typealias MagpieQuotasUseReset = suspend (QuotasAccount, QuotasResets, String?) -> QuotasUseResetReply

/** The Quotas tab drawn from its replies; [cards] and [history] may still be on their way (null). */
@Composable
internal fun MagpieQuotasView(
    summary: QuotasSummary,
    cards: QuotasCardsReply?,
    history: QuotasHistoryReply?,
    historyDays: Int,
    onHistoryDays: (Int) -> Unit,
    nowMs: Long,
    notes: List<String> = emptyList(),
    historyError: String? = null,
    fetchedAt: String? = null,
    onUseReset: MagpieQuotasUseReset? = null,
) {
    val accounts = summary.accounts
    val extras = remember(cards) { cards?.accounts.orEmpty().associateBy { it.id } }
    var filter by rememberSaveable { mutableStateOf(QuotasFilter.All) }
    var sort by rememberSaveable { mutableStateOf(QuotasSort.Usage) }
    val search = rememberTextFieldState()
    val needle = search.text.toString().trim()
    val opened = remember { mutableStateMapOf<String, Boolean>() }
    val shown = accounts.filter { filter.test(it) && it.quotasMatches(needle) }
    val groups = remember(shown, sort, nowMs) { quotasGroups(shown, sort, nowMs, ::quotasMs) }
    fun isOpen(g: QuotasGroup) = opened[g.name]
        ?: (needle.isNotEmpty() || filter != QuotasFilter.All || groups.size <= 6 || g.hermes || g.serving || (g.worst ?: 0.0) >= QUOTAS_WARN || g.problems > 0)

    MagpieTabScroll {
        QuotasHeadline(summary)
        QuotasTiles(accounts, cards, nowMs)
        MagpieNotes(notes)
        MagpieColumns(
            left = { QuotasHistoryCard(history, historyError, historyDays, onHistoryDays, accounts, nowMs) },
            right = { QuotasNextResets(accounts, nowMs) },
        )
        MagpieSectionTitle(stringResource(Res.string.magpie_quotas_accounts_title)) {
            IconButton(Lucide.ChevronsUpDown, stringResource(Res.string.magpie_quotas_expand_all), onClick = { groups.forEach { opened[it.name] = true } })
            IconButton(Lucide.ChevronsDownUp, stringResource(Res.string.magpie_quotas_collapse_all), onClick = { groups.forEach { opened[it.name] = false } })
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            MagpieChoices(
                options = QuotasFilter.entries,
                selected = filter,
                onSelect = { filter = it },
                label = { f -> "${quotasFilterLabel(f)} · ${accounts.count { f.test(it) }}" },
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextField(
                state = search,
                modifier = Modifier.weight(1f),
                placeholder = stringResource(Res.string.magpie_quotas_search),
                leadingIcon = Lucide.Search,
                clearable = true,
            )
            QuotasSortMenu(sort) { sort = it }
        }
        if (groups.isEmpty()) {
            MagpieCard {
                MagpieEmpty(stringResource(if (accounts.isEmpty()) Res.string.magpie_quotas_no_data else Res.string.magpie_quotas_no_match))
            }
        }
        groups.forEach { g ->
            QuotasGroupCard(g, isOpen(g), { opened[g.name] = !isOpen(g) }, extras, history, nowMs, onUseReset)
        }
        Text(stringResource(Res.string.magpie_quotas_foot), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        MagpieUpdated(fetchedAt)
    }
}

// ── head ──

@Composable
private fun QuotasHeadline(summary: QuotasSummary) {
    val inv = summary.inventory
    val serving = summary.accounts.count { it.serving }
    val parts = listOfNotNull(
        pluralStringResource(Res.plurals.magpie_quotas_accounts_report, summary.accounts.size, summary.accounts.size),
        inv?.takeIf { it.total > 0 }?.let { stringResource(Res.string.magpie_quotas_connected, it.total, it.providers.size) },
        serving.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_quotas_serving_count, it) },
    )
    Text(parts.joinToString(" · "), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

@Composable
private fun QuotasTiles(accounts: List<QuotasAccount>, cards: QuotasCardsReply?, nowMs: Long) {
    val serving = accounts.firstOrNull { it.serving }
    val soon = quotasUpcoming(accounts, nowMs, ::quotasMs).firstOrNull()
    val hot = accounts.count { (it.quotasWorstUsed() ?: 0.0) >= QUOTAS_WARN }
    val totals = cards?.totals
    val servingWorst = serving?.quotasWorstUsed()
    val usedWords = servingWorst?.let { stringResource(Res.string.magpie_quotas_used, quotasPct(it)) }
    val soonWords = soon?.let { "${it.account.name} · ${it.window.name} · " + stringResource(Res.string.magpie_quotas_used, quotasPct(it.window.used ?: 0.0)) }
    MagpieStatGrid(
        listOf(
            MagpieStat(
                serving?.name ?: "—",
                stringResource(Res.string.magpie_quotas_tile_serving),
                serving?.let { listOfNotNull(it.plan.ifBlank { null }, it.userTag.ifBlank { null }, usedWords).joinToString(" · ") }
                    ?: stringResource(Res.string.magpie_quotas_tile_serving_none),
                if (serving != null) MagpieTone.Good else MagpieTone.Neutral,
            ),
            MagpieStat(
                soon?.let { magpieDuration((it.at - nowMs).toDouble()) } ?: "—",
                stringResource(Res.string.magpie_quotas_tile_next_reset),
                soonWords ?: stringResource(Res.string.magpie_quotas_tile_next_reset_none),
            ),
            MagpieStat(
                totals?.runsOut?.toString() ?: "—",
                stringResource(Res.string.magpie_quotas_tile_runs_out),
                when {
                    totals == null -> stringResource(Res.string.magpie_quotas_tile_pace_unread)
                    totals.runsOut > 0 -> stringResource(Res.string.magpie_quotas_tile_runs_out_detail, totals.overPace)
                    totals.overPace > 0 -> stringResource(Res.string.magpie_quotas_tile_ahead, totals.overPace)
                    else -> stringResource(Res.string.magpie_quotas_tile_on_pace)
                },
                if ((totals?.runsOut ?: 0) > 0) MagpieTone.Bad else MagpieTone.Neutral,
            ),
            MagpieStat(
                hot.toString(),
                stringResource(Res.string.magpie_quotas_tile_hot, quotasPct(QUOTAS_WARN)),
                stringResource(Res.string.magpie_quotas_tile_hot_detail, accounts.size),
                if (hot > 0) MagpieTone.Warn else MagpieTone.Neutral,
            ),
        ),
    )
}

@Composable
private fun quotasFilterLabel(f: QuotasFilter): String = stringResource(
    when (f) {
        QuotasFilter.All -> Res.string.magpie_quotas_filter_all
        QuotasFilter.Subscriptions -> Res.string.magpie_quotas_filter_subs
        QuotasFilter.Balances -> Res.string.magpie_quotas_filter_balances
        QuotasFilter.Attention -> Res.string.magpie_quotas_filter_attention
    },
)

@Composable
private fun quotasSortLabel(s: QuotasSort): String = stringResource(
    when (s) {
        QuotasSort.Usage -> Res.string.magpie_quotas_sort_usage
        QuotasSort.Reset -> Res.string.magpie_quotas_sort_reset
        QuotasSort.Served -> Res.string.magpie_quotas_sort_served
        QuotasSort.Name -> Res.string.magpie_quotas_sort_name
    },
)

@Composable
private fun QuotasSortMenu(sort: QuotasSort, onSort: (QuotasSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        items = {
            QuotasSort.entries.forEach { s ->
                MenuChoice(quotasSortLabel(s), Lucide.ArrowUpDown, selected = s == sort, onClick = { onSort(s); open = false })
            }
        },
        anchor = {
            IconButton(Lucide.ArrowUpDown, stringResource(Res.string.magpie_quotas_sort, quotasSortLabel(sort)), onClick = { open = true })
        },
    )
}

// ── groups and accounts ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuotasGroupCard(
    g: QuotasGroup,
    open: Boolean,
    onToggle: () -> Unit,
    extras: Map<String, QuotasCards>,
    history: QuotasHistoryReply?,
    nowMs: Long,
    onUseReset: MagpieQuotasUseReset?,
) {
    val cardsCount = g.accounts.sumOf { extras[it.id]?.resets?.count ?: 0 }
    val fullest = g.accounts.flatMap { it.windows }.filter { it.counted }.maxByOrNull { it.used!! }
    val single = g.accounts.singleOrNull()
    val now = quotasInstant(nowMs)
    MagpieCard(padding = 0.dp) {
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(
                    Lucide.ChevronRight,
                    contentDescription = null,
                    tint = Theme[colors][textTertiary],
                    modifier = Modifier.size(16.dp).rotate(if (open) 90f else 0f),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            g.name,
                            style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                            color = Theme[colors][text],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            if (single == null) pluralStringResource(Res.plurals.magpie_quotas_accounts, g.accounts.size, g.accounts.size) else single.plan.ifBlank { single.kind },
                            style = Theme[typography][caption],
                            color = Theme[colors][textTertiary],
                            maxLines = 1,
                        )
                        if (g.serving) MagpieDot(MagpieTone.Good, size = 7.dp)
                    }
                    if (g.hermes || g.problems > 0 || cardsCount > 0) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            QuotasFlags(hermes = g.hermes, serving = false, errors = g.problems, stale = false)
                            if (cardsCount > 0) MagpiePill(pluralStringResource(Res.plurals.magpie_quotas_reset_cards, cardsCount, cardsCount), MagpieTone.Accent)
                        }
                    }
                }
                Column(Modifier.width(64.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val worst = g.worst
                    if (worst != null) Text(
                        "${worst.roundToLong()}%",
                        style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                        color = if (worst != null && worst >= QUOTAS_WARN) quotasTone(worst).color() else Theme[colors][textSecondary],
                    )
                    if (worst != null) MagpieMeter(worst / 100, tone = quotasTone(worst), height = 5.dp)
                }
            }
            val info = listOfNotNull(
                fullest?.let { w ->
                    stringResource(Res.string.magpie_quotas_fullest, w.name) +
                        (w.resetsAt?.let { ", " + stringResource(Res.string.magpie_quotas_resets, magpieUntil(it, now)) } ?: "")
                },
                g.lastServed?.let { stringResource(Res.string.magpie_quotas_served, magpieAgo(it.toString(), now)) },
            )
            if (info.isNotEmpty()) {
                Text(
                    info.joinToString(" · "),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 24.dp),
                )
            }
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                g.accounts.forEach { a ->
                    MagpieDivider()
                    QuotasAccountBlock(a, extras[a.id], history, nowMs, onUseReset)
                }
            }
        }
    }
}

@Composable
private fun QuotasFlags(hermes: Boolean, serving: Boolean, errors: Int, stale: Boolean) {
    if (hermes) MagpiePill(stringResource(Res.string.magpie_quotas_flag_hermes), MagpieTone.Accent)
    if (serving) MagpiePill(stringResource(Res.string.magpie_quotas_flag_serving), MagpieTone.Good)
    if (errors > 0) {
        MagpiePill(
            if (errors > 1) stringResource(Res.string.magpie_quotas_flag_errors, errors) else stringResource(Res.string.magpie_quotas_flag_error),
            MagpieTone.Bad,
        )
    }
    if (stale) MagpiePill(stringResource(Res.string.magpie_quotas_flag_stale), MagpieTone.Warn)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuotasAccountBlock(a: QuotasAccount, extra: QuotasCards?, history: QuotasHistoryReply?, nowMs: Long, onUseReset: MagpieQuotasUseReset?) {
    val hist = history?.accounts?.firstOrNull { it.id == a.id }
    val now = quotasInstant(nowMs)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (a.plan.isNotBlank()) MagpiePill(a.plan)
            if (a.userTag.isNotBlank()) Text(a.userTag + "…", style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1)
            QuotasFlags(hermes = a.hermes, serving = a.serving, errors = if (a.error.isNullOrBlank()) 0 else 1, stale = a.windows.any { it.stale })
        }
        a.error?.takeIf { it.isNotBlank() }?.let { Text(it, style = Theme[typography][caption], color = MagpieTone.Bad.color()) }
        a.balance?.takeIf { it.isNotBlank() }?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
        val wins = a.quotasPaired(extra)
        if (wins.isEmpty() && a.balance.isNullOrBlank() && a.error.isNullOrBlank()) {
            Text(stringResource(Res.string.magpie_quotas_no_windows), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        wins.forEach { (w, x) ->
            QuotasWindowRow(w, x, hist?.windows?.firstOrNull { it.name == w.name }?.readings?.map { it.second }, nowMs)
        }
        val resets = extra?.resets
        if (resets != null && resets.count > 0) QuotasResetRow(a, resets, nowMs, onUseReset)
        val total = a.resets
        val foot = listOfNotNull(
            a.lastServedAt?.let { stringResource(Res.string.magpie_quotas_served, magpieAgo(it, now)) },
            a.readAt?.let { stringResource(Res.string.magpie_quotas_read, magpieAgo(it, now)) },
            quotasMs(a.until)?.let { stringResource(Res.string.magpie_quotas_plan_until, quotasWhen(it, nowMs)) },
            if (resets == null && total != null) stringResource(Res.string.magpie_quotas_resets_left, (total - (a.resetsUsed ?: 0)).coerceAtLeast(0), total) else null,
        )
        if (foot.isNotEmpty()) Text(foot.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuotasWindowRow(w: QuotasWindow, x: QuotasWindowExtra?, hist: List<Double>?, nowMs: Long) {
    val used = w.used
    val now = quotasInstant(nowMs)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                w.name,
                style = Theme[typography][bodySmall],
                color = if (w.aside) Theme[colors][textSecondary] else Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                when {
                    w.text -> w.display
                    w.unlimited -> stringResource(Res.string.magpie_quotas_unlimited)
                    used != null -> quotasPct(used)
                    else -> "—"
                },
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                color = if (!w.text && !w.unlimited && used != null && used >= QUOTAS_WARN) quotasTone(used).color() else Theme[colors][text],
                maxLines = 1,
            )
        }
        if (!w.text && !w.unlimited) QuotasMeter(used, x?.elapsed?.takeIf { !w.aside }, if (w.aside) 4.dp else 6.dp)
        val detail = listOfNotNull(
            w.display.takeIf { !w.text && it.isNotBlank() },
            w.resetsAt?.let { stringResource(Res.string.magpie_quotas_resets, magpieUntil(it, now)) }
                ?: w.runsOutAt?.let { stringResource(Res.string.magpie_quotas_ends, magpieUntil(it, now)) },
            if (w.stale) stringResource(Res.string.magpie_quotas_not_read) else null,
        )
        val pace = x?.pace?.takeIf { !x.aside }
        if (detail.isNotEmpty() || pace != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (pace != null) {
                    val sign = if (pace > 0) "+" else if (pace < 0) "−" else "±"
                    MagpiePill(
                        stringResource(Res.string.magpie_quotas_pace, "$sign${abs(pace)}%"),
                        if (pace > 10) MagpieTone.Warn else if (pace > 0) MagpieTone.Neutral else MagpieTone.Good,
                    )
                }
                if (detail.isNotEmpty()) Text(detail.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
        }
        quotasForecast(w, x, nowMs)?.let { (tone, words) -> Text(words, style = Theme[typography][caption], color = tone.color()) }
        x?.size?.tokens?.let { tokens ->
            val cost = x.size?.takeIf { it.priced }?.cost?.let { " · " + magpieUsd(it) } ?: ""
            Text(
                stringResource(Res.string.magpie_quotas_holds, magpieCount(tokens.roundToLong())) + cost,
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
        x?.routed?.takeIf { it.calls > 0 && it.thisWindow }?.let { r ->
            Text(
                stringResource(Res.string.magpie_quotas_routed, pluralStringResource(Res.plurals.magpie_quotas_requests, r.calls.toInt(), magpieCount(r.calls)), magpieCount(r.tokens)),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
        if (hist != null && hist.size >= 2 && !w.text) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuotasSpark(hist, Modifier.weight(1f))
                Text(stringResource(Res.string.magpie_quotas_trend), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary])
            }
        }
    }
}

/** Words for a window's forecast from `/cards`, with its tone; null when there's none. */
@Composable
private fun quotasForecast(w: QuotasWindow, x: QuotasWindowExtra?, nowMs: Long): Pair<MagpieTone, String>? {
    val f = x?.forecast ?: return null
    if (x.aside) return null
    return when (f.kind) {
        "runs_out" -> {
            val at = quotasMs(f.runsOutAt) ?: return null
            val reset = quotasMs(w.resetsAt) ?: at
            val early = magpieDuration(maxOf(60_000L, reset - at).toDouble())
            MagpieTone.Warn to stringResource(Res.string.magpie_quotas_forecast_runs_out, early, magpieUntil(f.runsOutAt, quotasInstant(nowMs)))
        }
        "lasts" -> MagpieTone.Good to stringResource(Res.string.magpie_quotas_forecast_lasts)
        "used_up" -> MagpieTone.Bad to stringResource(Res.string.magpie_quotas_forecast_used_up)
        else -> null
    }
}

// ── reset cards ──

@Composable
private fun QuotasResetRow(a: QuotasAccount, resets: QuotasResets, nowMs: Long, onUseReset: MagpieQuotasUseReset?) {
    var asking by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val tint = magpieSeriesColor(4)
    val now = quotasInstant(nowMs)
    Column(
        Modifier.fillMaxWidth().background(tint.copy(alpha = 0.08f), shape).border(1.dp, tint.copy(alpha = 0.25f), shape).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UnstyledIcon(Lucide.History, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(15.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    pluralStringResource(Res.plurals.magpie_quotas_reset_cards, resets.count, resets.count),
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                )
                val more = listOfNotNull(
                    resets.until?.let { stringResource(Res.string.magpie_quotas_first_runs_out, magpieUntil(it, now)) }
                        ?: stringResource(Res.string.magpie_quotas_none_run_out),
                    resets.lastUsed?.at?.let { stringResource(Res.string.magpie_quotas_last_used, magpieAgo(it, now), resets.lastUsed?.why.orEmpty()) },
                    resets.where.takeIf { !resets.usable && it.isNotBlank() },
                )
                Text(more.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
        }
        if (resets.usable && onUseReset != null) {
            Button(
                stringResource(Res.string.magpie_quotas_use_reset_button),
                onClick = { asking = true },
                variant = ButtonVariant.Outline,
                size = ButtonSize.Small,
            )
        }
    }
    if (onUseReset != null && resets.usable) {
        QuotasResetDialog(asking, a, resets, nowMs, onDismiss = { asking = false }, onUseReset = onUseReset)
    }
}

/**
 * Asks before spending a reset card, saying plainly what it does and that it can't be undone; lets the user pick a
 * card when there are several, and shows Magpie's answer.
 */
@Composable
internal fun QuotasResetDialog(
    visible: Boolean,
    a: QuotasAccount,
    resets: QuotasResets,
    nowMs: Long,
    onDismiss: () -> Unit,
    onUseReset: MagpieQuotasUseReset,
) {
    val scope = rememberCoroutineScope()
    var card by remember(a.id) { mutableStateOf<String?>(null) }
    var busy by remember(a.id) { mutableStateOf(false) }
    var answer by remember(a.id) { mutableStateOf<QuotasUseResetReply?>(null) }
    val chosen = resets.each.firstOrNull { it.id == card } ?: resets.each.firstOrNull()
    val who = listOfNotNull(a.name.ifBlank { null }, a.plan.ifBlank { null }, a.userTag.ifBlank { null }?.let { "($it…)" }).joinToString(" ")
    val close = {
        if (!busy) {
            onDismiss()
            answer = null
            card = null
        }
    }
    Dialog(
        visible = visible,
        onDismissRequest = close,
        title = stringResource(Res.string.magpie_quotas_use_reset_title),
        message = if (answer == null) {
            stringResource(Res.string.magpie_quotas_use_reset_message, who, pluralStringResource(Res.plurals.magpie_quotas_reset_cards, resets.count, resets.count))
        } else null,
        actions = {
            if (answer != null) {
                Button(stringResource(Res.string.magpie_quotas_close), onClick = close, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            } else {
                Button(stringResource(Res.string.magpie_quotas_cancel), onClick = close, variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = !busy)
                Button(
                    stringResource(Res.string.magpie_quotas_use_reset_confirm),
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                answer = onUseReset(a, resets, card)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    variant = ButtonVariant.Danger,
                    size = ButtonSize.Small,
                    loading = busy,
                )
            }
        },
    ) {
        val done = answer
        if (done != null) {
            MagpieNotice(
                done.message.ifBlank { stringResource(if (done.ok) Res.string.magpie_quotas_use_reset_done else Res.string.magpie_quotas_use_reset_failed) },
                if (done.ok) MagpieTone.Good else MagpieTone.Bad,
            )
        } else {
            if (resets.each.size > 1) {
                Text(stringResource(Res.string.magpie_quotas_pick_card), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    resets.each.forEachIndexed { i, c ->
                        val on = c.id == chosen?.id
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (on) Theme[colors][well] else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable(enabled = !busy) { card = c.id }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(16.dp)) {
                                if (on) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(16.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(quotasCardName(c.n, c.until, nowMs), style = Theme[typography][bodySmall], color = Theme[colors][text])
                                if (i == 0) Text(stringResource(Res.string.magpie_quotas_card_default), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                            }
                        }
                    }
                }
            }
            val first = resets.each.firstOrNull()
            val chosenAt = quotasMs(chosen?.until)
            val firstAt = quotasMs(first?.until)
            Text(
                when {
                    chosen == null -> stringResource(Res.string.magpie_quotas_card_first)
                    chosenAt == null -> stringResource(Res.string.magpie_quotas_card_never)
                    chosen.n > 1 && firstAt != null -> stringResource(Res.string.magpie_quotas_card_kept, quotasWhen(chosenAt, nowMs), quotasWhen(firstAt, nowMs))
                    else -> stringResource(Res.string.magpie_quotas_card_used, quotasWhen(chosenAt, nowMs))
                },
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
            if (a.windows.none { (it.used ?: 0.0) > 0 }) MagpieNotice(stringResource(Res.string.magpie_quotas_nothing_used), MagpieTone.Warn)
        }
    }
}

@Composable
private fun quotasCardName(n: Int, until: String?, nowMs: Long): String {
    val at = quotasMs(until)
    return if (at != null) {
        stringResource(Res.string.magpie_quotas_card_runs_out, n, quotasWhen(at, nowMs))
    } else {
        stringResource(Res.string.magpie_quotas_card_never_runs_out, n)
    }
}

// ── next resets ──

@Composable
private fun QuotasNextResets(accounts: List<QuotasAccount>, nowMs: Long) {
    val rows = quotasUpcoming(accounts, nowMs, ::quotasMs)
    val horizon = quotasHorizonDays(rows, nowMs)
    val soon = rows.filter { it.at - nowMs <= horizon * QUOTAS_DAY_MS }
    val shown = soon.take(8)
    MagpieCard(
        title = stringResource(Res.string.magpie_quotas_next_resets),
        subtitle = stringResource(Res.string.magpie_quotas_next_resets_hint),
        trailing = { Text(stringResource(Res.string.magpie_quotas_next_days, horizon), style = Theme[typography][caption], color = Theme[colors][textTertiary]) },
    ) {
        if (shown.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_quotas_next_none))
        } else {
            QuotasResetTimeline(shown, horizon, nowMs)
            val more = listOfNotNull(
                (soon.size - shown.size).takeIf { it > 0 }?.let { stringResource(Res.string.magpie_quotas_next_more, it) },
                (rows.size - soon.size).takeIf { it > 0 }?.let { stringResource(Res.string.magpie_quotas_next_later, it, horizon) },
            )
            if (more.isNotEmpty()) Text(more.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

@Composable
internal fun quotasTone(used: Double): MagpieTone = magpieUsedTone(used / 100, QUOTAS_WARN / 100, QUOTAS_CRITICAL / 100)

internal const val QUOTAS_DAY_MS = 86_400_000L
