package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.components.glass
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleSlash
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.Database
import com.composables.icons.lucide.Coins
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.Sparkle
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Unplug
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.LiveHealthBlock
import dev.hermeskotlin.core.magpie.LiveHealthKind
import dev.hermeskotlin.core.magpie.LiveHealthReply
import dev.hermeskotlin.core.magpie.LiveReply
import dev.hermeskotlin.core.magpie.OVERVIEW_CRITICAL
import dev.hermeskotlin.core.magpie.OVERVIEW_WARN
import dev.hermeskotlin.core.magpie.OverviewAccount
import dev.hermeskotlin.core.magpie.OverviewAlertKind
import dev.hermeskotlin.core.magpie.OverviewAlertTone
import dev.hermeskotlin.core.magpie.OverviewKey
import dev.hermeskotlin.core.magpie.OverviewKeyReply
import dev.hermeskotlin.core.magpie.OverviewKeyUsage
import dev.hermeskotlin.core.magpie.OverviewMetric
import dev.hermeskotlin.core.magpie.OverviewModel
import dev.hermeskotlin.core.magpie.OverviewReply
import dev.hermeskotlin.core.magpie.OverviewTraffic
import dev.hermeskotlin.core.magpie.OverviewWindow
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.liveDrift
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.magpie.overviewActiveCount
import dev.hermeskotlin.core.magpie.overviewAlerts
import dev.hermeskotlin.core.magpie.overviewChange
import dev.hermeskotlin.core.magpie.overviewEpochMs
import dev.hermeskotlin.core.magpie.overviewTopModels
import dev.hermeskotlin.core.magpie.overviewTrend
import dev.hermeskotlin.core.magpie.overviewWatchlist
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The Overview tab: Magpie for Hermes at a glance, read again every minute while shown. */
@Composable
internal fun MagpieOverviewTab() {
    val magpie = LocalMagpie.current
    val summary = rememberMagpie("summary", every = 60.seconds) { it.decodeMagpie<OverviewReply>().copy(errors = it.magpieErrors) }
    // The same reads as the Live tab's, shared through the page's cache.
    val health = rememberMagpie("health", mapOf("days" to "7"), every = 120.seconds) { it.decodeMagpie<LiveHealthReply>() }
    val live = rememberMagpie("live", every = 10.seconds) { it.decodeMagpie<LiveReply>() }
    val key = rememberMagpie("key", every = 300.seconds) { it.decodeMagpie<OverviewKeyReply>() }
    MagpieLoaded(summary, Modifier.fillMaxSize()) { reply ->
        MagpieOverviewView(reply, health.value, live.value, key.value?.key, onTab = { magpie?.select(it) })
    }
}

/**
 * The Overview drawn from a `/summary` [reply], with the 7-day [health], the [live] reading and Hermes's [key] when
 * read. [nowMs] fixes the clock (tests); null runs it.
 */
@Composable
internal fun MagpieOverviewView(
    reply: OverviewReply,
    health: LiveHealthReply? = null,
    live: LiveReply? = null,
    key: OverviewKey? = null,
    nowMs: Long? = null,
    onTab: (MagpieTab) -> Unit = {},
) {
    val now = Instant.fromEpochMilliseconds(nowMs ?: rememberLiveClock(30_000))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 792.dp
        MagpieTabScroll {
            if (live != null) OverviewLiveStrip(live, nowMs ?: rememberLiveClock(1000), onTab)
            OverviewAlerts(reply, live, now, onTab)
            val traffic = reply.hermes
            if (traffic == null) {
                val said = reply.sectionError("requests")
                val scope = reply.scope.label.ifBlank { stringResource(Res.string.magpie_overview_this_view) }
                MagpieNotice(
                    stringResource(Res.string.magpie_overview_no_traffic, scope) +
                        (said?.let { "\n" + stringResource(Res.string.magpie_overview_magpie_said, it) } ?: ""),
                )
            } else {
                OverviewKpis(traffic, wide)
            }
            val trend: @Composable () -> Unit = { if (traffic != null) OverviewTrendCard(traffic, onTab) }
            val watch: @Composable () -> Unit = { OverviewWatchCard(reply, now, onTab) }
            val serving: @Composable () -> Unit = { OverviewServingCard(reply, now) }
            val healthCard: @Composable () -> Unit = { OverviewHealthCard(health, onTab) }
            val models: @Composable () -> Unit = { if (traffic != null) OverviewModelsCard(traffic, onTab) }
            val recent: @Composable () -> Unit = { if (traffic != null) OverviewRecentCard(traffic, now, onTab) }
            val keyCard: @Composable () -> Unit = { OverviewKeyCard(reply, key) }
            val status: @Composable () -> Unit = { OverviewMagpieCard(reply) }
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1.5f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        trend()
                        recent()
                        models()
                        keyCard()
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        watch()
                        serving()
                        healthCard()
                        status()
                    }
                }
            } else {
                trend()
                watch()
                serving()
                healthCard()
                models()
                recent()
                keyCard()
                status()
            }
            MagpieUpdated(reply.fetchedAt)
        }
    }
}

// ── small parts ─────────────────────────────────────────────────────────────────────────────

/** A card's corner link to another tab: "Open Traffic". */
@Composable
private fun OpenLink(tab: MagpieTab, onTab: (MagpieTab) -> Unit, words: String? = null) {
    MagpieLiveLink(words ?: stringResource(Res.string.magpie_overview_open, stringResource(tab.label)), { onTab(tab) })
}

@Composable
private fun Faint(words: String, modifier: Modifier = Modifier, maxLines: Int = 2) {
    Text(words, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A price per million tokens with two decimals: "$4.00"; a tiny one with up to four: "$0.0025". */
private fun dollarsPerMillion(v: Double?): String = when {
    v == null || v.isNaN() -> "—"
    v > 0 && v < 0.01 -> "$" + magpieFixed(v, 4).trimEnd('0')
    else -> "$" + magpieFixed(v, 2)
}

/** A change as the desktop page writes it: "12%", "3×". */
private fun changeWords(c: Double): String {
    val a = abs(c)
    return if (a >= 10) "${a.roundToLong()}×" else "${(a * 100).roundToLong()}%"
}

/** A metric's value as its headline shows it. */
private fun metricValue(metric: OverviewMetric, v: Double?): String = when (metric) {
    OverviewMetric.Cost -> magpieUsd(v)
    OverviewMetric.Cache -> magpiePercent(v, 1)
    OverviewMetric.FirstToken -> liveSeconds(v)
    OverviewMetric.Speed -> v?.let { "${it.roundToLong()} tok/s" } ?: "—"
    else -> v?.let { magpieCount(it.roundToLong()) } ?: "—"
}

@Composable
private fun metricName(metric: OverviewMetric): String = stringResource(
    when (metric) {
        OverviewMetric.Requests -> Res.string.magpie_overview_kpi_requests
        OverviewMetric.Tokens -> Res.string.magpie_overview_kpi_tokens
        OverviewMetric.Cost -> Res.string.magpie_overview_kpi_cost
        OverviewMetric.Cache -> Res.string.magpie_overview_kpi_cache
        OverviewMetric.FirstToken -> Res.string.magpie_overview_kpi_ttft
        OverviewMetric.Speed -> Res.string.magpie_overview_kpi_speed
        OverviewMetric.Errors -> Res.string.magpie_overview_kpi_errors
        OverviewMetric.Output -> Res.string.magpie_overview_kpi_output
    },
)

// ── live strip and alerts ───────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewLiveStrip(live: LiveReply, nowMs: Long, onTab: (MagpieTab) -> Unit) {
    val count = live.hermes.count
    val looping = live.loops.now
    val limited = live.limit.limited
    val waiting = live.gateway.waiting ?: 0
    if (count == 0 && !looping && !limited && waiting == 0) return
    val drift = liveDrift(overviewEpochMs(live.fetchedAt), nowMs)
    val items = live.hermes.inflight
    val longest = items.maxOfOrNull { it.elapsedMs + drift } ?: 0
    val fastest = items.maxOfOrNull { if (it.speed?.live == true) it.speed!!.now else 0.0 } ?: 0.0
    val tone = when {
        looping -> MagpieTone.Bad
        limited || waiting > 0 -> MagpieTone.Warn
        else -> MagpieTone.Good
    }
    val facts = livePhaseSummary(items) +
        listOfNotNull(
            if (count > 0) stringResource(Res.string.magpie_overview_longest, liveElapsed(longest)) else null,
            if (fastest > 0) stringResource(Res.string.magpie_overview_fastest, liveTps(fastest)) else null,
        )
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier
            .fillMaxWidth()
            .glass(shape)
            .then(if (tone == MagpieTone.Good) Modifier else Modifier.border(1.dp, tone.color().copy(alpha = 0.45f), shape))
            .clickable(role = Role.Button, onClick = { onTab(MagpieTab.Live) })
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (count > 0 && !looping) MoonOrb(22.dp, MoonOrbState.Thinking) else UnstyledIcon(if (looping) Lucide.Repeat else Lucide.Timer, contentDescription = null, tint = tone.color(), modifier = Modifier.size(16.dp))
                    Text(
                        if (count > 0) pluralStringResource(Res.plurals.magpie_live_requests_in_flight, count, count) else stringResource(Res.string.magpie_overview_nothing_in_flight),
                        style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                        color = Theme[colors][text],
                    )
                }
                if (looping) MagpiePill(stringResource(Res.string.magpie_overview_looping), MagpieTone.Bad)
                if (limited) MagpiePill(stringResource(Res.string.magpie_overview_rate_limited), MagpieTone.Warn)
                if (waiting > 0) MagpiePill(stringResource(Res.string.magpie_overview_queued, waiting), MagpieTone.Warn)
            }
            Text(stringResource(Res.string.magpie_tab_live), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
        }
        if (facts.isNotEmpty()) Faint(facts.joinToString(" · "))
    }
}

/** One alert as the card lists it. */
private class AlertLine(val id: String, val tone: OverviewAlertTone, val icon: ImageVector, val headline: String, val detail: String, val tab: MagpieTab?)

@Composable
private fun OverviewAlerts(reply: OverviewReply, live: LiveReply?, now: Instant, onTab: (MagpieTab) -> Unit) {
    val lines = mutableListOf<AlertLine>()
    if (live != null && live.loops.now && live.loops.chats.isNotEmpty()) {
        val chats = live.loops.chats
        val first = chats.first()
        val n = chats.sumOf { it.loops + it.caught }
        val name = liveChatName(first.title, first.chat)
        lines += AlertLine(
            "live-loop",
            OverviewAlertTone.Bad,
            Lucide.Repeat,
            if (chats.size > 1) stringResource(Res.string.magpie_overview_alert_looping_more, name, chats.size - 1) else stringResource(Res.string.magpie_overview_alert_looping, name),
            pluralStringResource(Res.plurals.magpie_overview_alert_looping_detail, n, n, live.loops.windowMin),
            MagpieTab.Live,
        )
    }
    if (live != null && live.limit.limited) {
        lines += AlertLine(
            "live-limited",
            OverviewAlertTone.Warn,
            Lucide.Timer,
            stringResource(Res.string.magpie_overview_alert_limited),
            stringResource(Res.string.magpie_overview_alert_limited_detail),
            MagpieTab.Live,
        )
    }
    for (a in overviewAlerts(reply)) {
        val tab = when (a.tab) {
            "quotas" -> MagpieTab.Quotas
            "requests" -> MagpieTab.Requests
            else -> null
        }
        val line = when (a.kind) {
            OverviewAlertKind.Offline -> AlertLine("offline", a.tone, Lucide.Unplug, stringResource(Res.string.magpie_overview_alert_offline), "", tab)
            OverviewAlertKind.Partial -> AlertLine("partial", a.tone, Lucide.TriangleAlert, stringResource(Res.string.magpie_overview_alert_partial), a.detail, tab)
            OverviewAlertKind.Quota, OverviewAlertKind.QuotaFull -> {
                val acct = a.account!!
                val w = a.window!!
                val who = listOf(acct.name, acct.plan).filter { it.isNotBlank() }.joinToString(" ") + (if (acct.user.isNotBlank()) " (${acct.user})" else "")
                val full = a.kind == OverviewAlertKind.QuotaFull
                val headline = if (full) {
                    stringResource(Res.string.magpie_overview_alert_quota_full, who, w.name)
                } else {
                    stringResource(Res.string.magpie_overview_alert_quota, who, w.name, "${(w.used ?: 0.0).roundToLong()}%")
                }
                val detail = listOfNotNull(
                    when {
                        acct.hermes -> stringResource(Res.string.magpie_overview_alert_serving_this)
                        acct.serving -> stringResource(Res.string.magpie_overview_alert_serving_now)
                        full -> stringResource(Res.string.magpie_overview_alert_routed_around)
                        else -> null
                    },
                    w.resetsAt?.let { stringResource(Res.string.magpie_overview_resets, magpieUntil(it, now)) },
                ).joinToString(" · ")
                AlertLine("q-${acct.id}-${w.name}", a.tone, if (full) Lucide.CircleSlash else Lucide.Flame, headline, detail, tab)
            }
            OverviewAlertKind.QuotaMore -> AlertLine(
                "q-more",
                a.tone,
                Lucide.Layers,
                pluralStringResource(Res.plurals.magpie_overview_alert_quota_more, a.count.toInt(), a.count.toInt(), "${OVERVIEW_WARN.roundToLong()}%"),
                "",
                tab,
            )
            OverviewAlertKind.AccountErrors -> AlertLine(
                "q-errors",
                a.tone,
                Lucide.CircleAlert,
                pluralStringResource(Res.plurals.magpie_overview_alert_account_errors, a.count.toInt(), a.count.toInt()),
                stringResource(Res.string.magpie_overview_alert_account_errors_detail),
                tab,
            )
            OverviewAlertKind.FailingToday -> AlertLine(
                "err-today",
                a.tone,
                Lucide.Bug,
                stringResource(Res.string.magpie_overview_alert_failing_today, magpiePercent(a.count.toDouble() / a.total.coerceAtLeast(1)), a.count, a.total),
                "",
                tab,
            )
            OverviewAlertKind.Stale -> AlertLine(
                "stale",
                a.tone,
                Lucide.History,
                pluralStringResource(Res.plurals.magpie_overview_alert_stale, a.count.toInt(), a.count.toInt()),
                "",
                tab,
            )
        }
        lines += line
    }
    val dismissed = remember { mutableStateListOf<String>() }
    var all by remember { mutableStateOf(false) }
    val visible = lines.filter { "${it.id}|${it.headline}" !in dismissed }.sortedBy { it.tone.ordinal }
    if (visible.isEmpty()) return
    val shown = if (all) visible else visible.take(3)
    // Each alert is its own tinted panel straight on the page, worst first: no card around them.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        run {
            shown.forEach { line ->
                val tone = when (line.tone) {
                    OverviewAlertTone.Bad -> MagpieTone.Bad
                    OverviewAlertTone.Warn -> MagpieTone.Warn
                    OverviewAlertTone.Info -> MagpieTone.Accent
                }
                val openWords = line.tab?.let { stringResource(Res.string.magpie_overview_open, stringResource(it.label)) }
                val dismiss = stringResource(Res.string.magpie_overview_dismiss)
                MagpieLiveProblemRow(
                    line.icon,
                    tone,
                    line.headline,
                    line.detail.ifBlank { null },
                    extra = if (line.tab != null && openWords != null) {
                        { MagpieLiveLink(openWords, { onTab(line.tab) }) }
                    } else null,
                    trailing = {
                        IconButton(Lucide.X, contentDescription = dismiss, onClick = { dismissed += "${line.id}|${line.headline}" }, tint = Theme[colors][textTertiary], iconSize = 16.dp)
                    },
                )
            }
            if (visible.size > 3) {
                MagpieLiveLink(
                    if (all) stringResource(Res.string.magpie_overview_alerts_fewer) else pluralStringResource(Res.plurals.magpie_overview_alerts_more, visible.size - 3, visible.size - 3),
                    { all = !all },
                )
            }
        }
    }
}

// ── headline numbers ────────────────────────────────────────────────────────────────────────

private class Kpi(
    val metric: OverviewMetric,
    val value: String,
    val sub: String,
    val delta: Double?,
    val spark: List<Double>?,
    val tone: MagpieTone,
)

@Composable
private fun OverviewKpis(traffic: OverviewTraffic, wide: Boolean) {
    val t = traffic.totals
    val series = traffic.series
    val span = series.takeLast(14)
    val trends = overviewActiveCount(span.map { it.calls.toDouble() }) >= 5
    val last = series.takeLast(7)
    val prev = series.dropLast(7).takeLast(7)
    val compare = prev.any { it.calls > 0 }
    val first = series.indexOfFirst { it.calls > 0 }
    val since = if (first > 6) series[first].label.takeIf { it.isNotBlank() } else null
    val activeDays = overviewActiveCount(series.map { it.calls.toDouble() })
    val today = series.lastOrNull()
    val subs = mapOf(
        OverviewMetric.Requests to if (today != null && today.calls > 0) {
            stringResource(Res.string.magpie_overview_today, magpieCount(today.calls))
        } else {
            pluralStringResource(Res.plurals.magpie_overview_active_days, activeDays, activeDays)
        },
        OverviewMetric.Tokens to stringResource(Res.string.magpie_overview_tokens_sub, magpieCount(t.output), magpieCount(t.reasoning)),
        OverviewMetric.Cost to if (t.calls > 0) stringResource(Res.string.magpie_overview_cost_sub, magpieUsd(t.perRequest)) else stringResource(Res.string.magpie_overview_cost_sub_none),
        OverviewMetric.Cache to stringResource(Res.string.magpie_overview_cache_sub, magpieCount(t.cacheRead)),
        OverviewMetric.FirstToken to stringResource(Res.string.magpie_overview_ttft_sub),
        OverviewMetric.Speed to stringResource(Res.string.magpie_overview_speed_sub),
        OverviewMetric.Errors to stringResource(Res.string.magpie_overview_errors_sub, magpieCount(t.errors), magpieCount(t.retried)),
        OverviewMetric.Output to stringResource(Res.string.magpie_overview_output_sub, magpieCount(t.reasoning)),
    )
    val kpis = OverviewMetric.entries.map { m ->
        val value = when (m) {
            OverviewMetric.Requests -> magpieCount(t.calls)
            OverviewMetric.Tokens -> magpieCount(t.allTokens)
            OverviewMetric.Cost -> magpieUsd(t.cost)
            OverviewMetric.Cache -> magpiePercent(t.cacheShare, 1)
            OverviewMetric.FirstToken -> liveSeconds(t.ttftMs)
            OverviewMetric.Speed -> t.tps?.let { "${it.roundToLong()} tok/s" } ?: "—"
            OverviewMetric.Errors -> livePercent(t.failShare)
            OverviewMetric.Output -> magpieCount(t.output)
        }
        Kpi(
            m,
            value,
            subs.getValue(m),
            if (compare) overviewChange(m.aggregate(last), m.aggregate(prev)) else null,
            if (trends) span.map { m.of(it) }.let { v -> if (m.additive) v.map { it ?: 0.0 } else v.filterNotNull() } else null,
            if (m == OverviewMetric.Errors && (t.failShare ?: 0.0) >= 0.05) MagpieTone.Bad else MagpieTone.Neutral,
        )
    }
    MagpieSectionTitle(if (since != null) stringResource(Res.string.magpie_overview_since, since) else stringResource(Res.string.magpie_overview_last_30))
    val note = when {
        compare -> stringResource(Res.string.magpie_overview_change_note)
        since != null -> pluralStringResource(Res.plurals.magpie_overview_active_days_so_far, activeDays, activeDays)
        else -> null
    }
    if (note != null) {
        Text(note, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(start = 12.dp, end = 12.dp))
    }
    val palette = magpieSeries()
    MagpieLiveGrid(kpis, if (wide) 4 else 2, gap = 10.dp, equalHeight = true) { kpi, modifier ->
        KpiTile(kpi, palette[KPI_SERIES.getValue(kpi.metric)], modifier)
    }
}

/** Each headline's icon, in a circle of its sparkline's colour. */
private val KPI_ICONS = mapOf(
    OverviewMetric.Requests to Lucide.Activity, OverviewMetric.Tokens to Lucide.Layers, OverviewMetric.Cost to Lucide.Coins,
    OverviewMetric.Cache to Lucide.Database, OverviewMetric.FirstToken to Lucide.Timer, OverviewMetric.Speed to Lucide.Zap,
    OverviewMetric.Errors to Lucide.TriangleAlert, OverviewMetric.Output to Lucide.Sparkles,
)

/** Each headline's sparkline colour, by its place in the Luna palette. */
private val KPI_SERIES = mapOf(
    OverviewMetric.Requests to 0, OverviewMetric.Tokens to 1, OverviewMetric.Cost to 2, OverviewMetric.Cache to 6,
    OverviewMetric.FirstToken to 4, OverviewMetric.Speed to 5, OverviewMetric.Errors to 3, OverviewMetric.Output to 1,
)

/** A headline as a glass tile: its name, the number large in Sora with its 7-day change, what it counts, its trend. */
@Composable
private fun KpiTile(kpi: Kpi, color: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        modifier.glass(shape).padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TintedIcon(KPI_ICONS.getValue(kpi.metric), color, size = TintedIconSize.Small)
            Text(
                metricName(kpi.metric),
                style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicText(
            kpi.value,
            style = Theme[typography][title].copy(fontSize = 26.sp, lineHeight = 31.sp, color = kpi.tone.textColor()),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = 26.sp),
        )
        kpi.delta?.let { DeltaChip(it, kpi.metric.invert) }
        Text(
            kpi.sub,
            style = Theme[typography][caption],
            color = Theme[colors][textSecondary],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        kpi.spark?.takeIf { it.size > 1 }?.let {
            MagpieSparkline(it, Modifier.padding(top = 6.dp), color = if (kpi.tone == MagpieTone.Bad) kpi.tone.color() else color, height = 28.dp, fill = true)
        }
    }
}

/** A 7-day change: up or down and by how much, green when it went the good way. */
@Composable
private fun DeltaChip(change: Double, invert: Boolean) {
    val flat = abs(change) < 0.02
    val good = invert == (change < 0)
    val tone = if (flat) MagpieTone.Neutral else if (good) MagpieTone.Good else MagpieTone.Bad
    MagpiePill((if (flat) "± " else if (change > 0) "↑ " else "↓ ") + if (flat) "0%" else changeWords(change), tone)
}

// ── traffic trend ───────────────────────────────────────────────────────────────────────────

private val TREND = listOf(OverviewMetric.Requests, OverviewMetric.Tokens, OverviewMetric.Cost)

@Composable
private fun OverviewTrendCard(traffic: OverviewTraffic, onTab: (MagpieTab) -> Unit) {
    var metric by rememberSaveable { mutableStateOf(OverviewMetric.Requests) }
    val trend = overviewTrend(traffic, metric, 14)
    val activeLabels = trend.labels.filterIndexed { i, _ -> trend.totals.getOrElse(i) { 0.0 } > 0 }
    val split = trend.activeDays in 1..2 && trend.keys.isNotEmpty()
    val name = metricName(metric)
    val versus = when {
        split -> if (activeLabels.size == 1) {
            stringResource(Res.string.magpie_overview_trend_all_on, activeLabels[0])
        } else {
            stringResource(Res.string.magpie_overview_trend_on_two, activeLabels[0], activeLabels[1])
        }
        trend.change != null -> {
            val c = trend.change!!
            if (abs(c) >= 3) {
                stringResource(if (c > 0) Res.string.magpie_overview_trend_up_from else Res.string.magpie_overview_trend_down_from, metricValue(metric, trend.before))
            } else {
                stringResource(Res.string.magpie_overview_trend_against, (if (c > 0) "+" else if (c < 0) "−" else "") + changeWords(c))
            }
        }
        (trend.before ?: 0.0) == 0.0 && (trend.now ?: 0.0) > 0 -> stringResource(Res.string.magpie_overview_trend_nothing_before)
        else -> null
    }
    val other = Theme[colors][textTertiary].copy(alpha = 0.5f)
    val partColors = trend.keys.mapIndexed { i, k -> if (k.other) other else magpieSeriesColor(i) }
    MagpieCard(
        title = if (split) stringResource(Res.string.magpie_overview_trend_by_model, name) else stringResource(Res.string.magpie_overview_trend_title, name),
        trailing = { OpenLink(MagpieTab.Traffic, onTab) },
    ) {
        MagpieChoices(TREND, metric, { metric = it }, { metricName(it) })
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(metricValue(metric, trend.now), style = Theme[typography][title].copy(fontSize = 30.sp, lineHeight = 35.sp), color = Theme[colors][text])
            Text(
                listOfNotNull(stringResource(Res.string.magpie_overview_in_14_days), versus).joinToString(" · "),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
            )
        }
        when {
            trend.activeDays == 0 -> MagpieEmpty(stringResource(Res.string.magpie_overview_trend_empty, name.lowercase()))
            split -> {
                val parts = trend.split()
                val colorOf = { id: String -> trend.keys.indexOfFirst { it.id == id }.let { i -> partColors.getOrElse(i) { other } } }
                MagpieShareBar(parts.map { it.second }, parts.map { colorOf(it.first.id) })
                val total = parts.sumOf { it.second }.coerceAtLeast(1e-9)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    parts.forEach { (k, v) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MagpieLegend(colorOf(k.id), k.name.ifBlank { if (k.other) stringResource(Res.string.magpie_overview_other) else k.id }, Modifier.weight(1f))
                            Text(metricValue(metric, v), style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                            Text(magpiePercent(v / total), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                        }
                    }
                }
            }
            else -> {
                if (trend.parts.isNotEmpty()) {
                    MagpieStackedBars(trend.parts, partColors, height = 150.dp, description = name)
                } else {
                    MagpieBars(trend.totals, height = 150.dp, description = name)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Faint(trend.labels.firstOrNull().orEmpty())
                    Faint(trend.labels.lastOrNull().orEmpty())
                }
                if (trend.keys.isNotEmpty()) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        trend.keys.forEachIndexed { i, k ->
                            MagpieLegend(partColors[i], k.name.ifBlank { if (k.other) stringResource(Res.string.magpie_overview_other) else k.id })
                        }
                    }
                }
            }
        }
    }
}

// ── quota windows ───────────────────────────────────────────────────────────────────────────

/** One window: its name, how full (a bar and the share) and when it resets. */
@Composable
private fun WindowRow(name: String, w: OverviewWindow, now: Instant, sub: String? = null, tags: (@Composable RowScope.() -> Unit)? = null) {
    val used = w.used
    val tone = if (used != null && used >= OVERVIEW_WARN) magpieUsedTone(used / 100, OVERVIEW_WARN / 100, OVERVIEW_CRITICAL / 100) else MagpieTone.Neutral
    val share = when {
        w.unlimited -> "∞"
        used != null -> "${used.roundToLong()}%"
        else -> "—"
    }
    val resets = when {
        w.resetsAt != null -> stringResource(Res.string.magpie_overview_resets, magpieUntil(w.resetsAt, now))
        w.runsOutAt != null -> stringResource(Res.string.magpie_overview_ends, magpieUntil(w.runsOutAt, now))
        w.stale -> stringResource(Res.string.magpie_overview_not_read_lately)
        else -> null
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                tags?.invoke(this)
            }
            Text(share, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color())
        }
        MagpieMeter(used?.let { it / 100 }, tone = if (used != null && used >= OVERVIEW_WARN) tone else MagpieTone.Accent)
        if (sub != null || resets != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Faint(sub.orEmpty(), Modifier.weight(1f), maxLines = 1)
                if (resets != null) Faint(resets, maxLines = 1)
            }
        }
    }
}

@Composable
private fun OverviewWatchCard(reply: OverviewReply, now: Instant, onTab: (MagpieTab) -> Unit) {
    val list = overviewWatchlist(reply.accounts)
    MagpieCard(
        title = stringResource(Res.string.magpie_overview_watchlist),
        subtitle = if (list.inUse > 0) {
            pluralStringResource(Res.plurals.magpie_overview_windows_in_use, list.inUse, list.inUse) + " · " +
                if (list.over > 0) {
                    stringResource(Res.string.magpie_overview_over, list.over, "${OVERVIEW_WARN.roundToLong()}%")
                } else {
                    stringResource(Res.string.magpie_overview_none_over, "${OVERVIEW_WARN.roundToLong()}%")
                }
        } else null,
        trailing = { OpenLink(MagpieTab.Quotas, onTab, stringResource(Res.string.magpie_overview_all_quotas)) },
    ) {
        if (list.rows.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_overview_watch_empty))
        } else {
            val servingWord = stringResource(Res.string.magpie_overview_serving)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                list.rows.forEach { row ->
                    WindowRow(row.account.title, row.window, now, sub = row.window.name) {
                        MagpieLiveTag(row.account.user)
                        if (row.account.hermes) MagpiePill(servingWord, MagpieTone.Accent)
                    }
                }
            }
        }
    }
}

// ── serving account ─────────────────────────────────────────────────────────────────────────

@Composable
private fun OverviewServingCard(reply: OverviewReply, now: Instant) {
    val account: OverviewAccount? = reply.servingAccount
    val windows = account?.mainWindows.orEmpty()
    val newest = reply.hermes?.recent?.firstOrNull()
    val routed = windows.mapNotNull { it.routedCalls }.maxOrNull() ?: 0L
    val scope = reply.scope.label.ifBlank { stringResource(Res.string.magpie_live_hermes) }
    MagpieCard(
        title = stringResource(Res.string.magpie_overview_serving_now),
        subtitle = if (account != null) stringResource(Res.string.magpie_overview_serving_detail, scope) else null,
        trailing = if (account?.serving == true) {
            { MagpiePill(stringResource(Res.string.magpie_overview_live), MagpieTone.Good) }
        } else null,
    ) {
        if (account == null) {
            MagpieEmpty(stringResource(Res.string.magpie_overview_serving_unknown))
        } else {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(account.name, style = Theme[typography][body].copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                if (account.plan.isNotBlank()) MagpiePill(account.plan)
                MagpieLiveTag(account.user)
            }
            if (windows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { windows.forEach { WindowRow(it.name, it, now) } }
            } else {
                Faint(stringResource(if (account.balance.isNotBlank()) Res.string.magpie_overview_no_windows_balance else Res.string.magpie_overview_no_windows))
            }
            val facts = listOfNotNull(
                account.lastServedAt?.let { stringResource(Res.string.magpie_overview_last_served) to magpieAgo(it, now) },
                account.readAt?.let { stringResource(Res.string.magpie_overview_quota_read) to magpieAgo(it, now) },
                newest?.servedBy?.takeIf { it.isNotBlank() }?.let {
                    stringResource(Res.string.magpie_overview_served_via) to (if (newest.access.isNotBlank()) "$it · ${newest.access}" else it)
                },
                if (routed > 0) stringResource(Res.string.magpie_overview_routed_here) to pluralStringResource(Res.plurals.magpie_overview_routed_count, routed.toInt(), magpieCount(routed)) else null,
                account.balance.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_overview_balance) to it },
            )
            if (facts.isNotEmpty()) {
                MagpieDivider()
                Column { facts.forEach { (k, v) -> MagpieKeyValue(k, v) } }
            }
        }
        val model = reply.model
        if (model != null) {
            MagpieDivider()
            ModelBlock(model)
        } else if (reply.settings.model.isNotBlank()) {
            MagpieDivider()
            MagpieKeyValue(stringResource(Res.string.magpie_overview_model), reply.settings.model)
        }
    }
}

@Composable
private fun ModelBlock(model: OverviewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            UnstyledIcon(Lucide.Sparkle, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(14.dp))
            Text(model.name.ifBlank { model.id }, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val sizes = listOfNotNull(
            model.context?.let { stringResource(Res.string.magpie_overview_context, magpieCount(it)) },
            model.maxOutput?.let { stringResource(Res.string.magpie_overview_max_out, magpieCount(it)) },
        )
        if (sizes.isNotEmpty()) Faint(sizes.joinToString(" · "))
        model.price?.let { p ->
            val parts = listOfNotNull(
                stringResource(Res.string.magpie_overview_price_in, dollarsPerMillion(p.prompt)),
                stringResource(Res.string.magpie_overview_price_out, dollarsPerMillion(p.completion)),
                p.cacheRead?.let { stringResource(Res.string.magpie_overview_price_cache_read, dollarsPerMillion(it)) },
                p.cacheWrite?.let { stringResource(Res.string.magpie_overview_price_cache_write, dollarsPerMillion(it)) },
            )
            Text(stringResource(Res.string.magpie_overview_per_million, parts.joinToString(" · ")), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
    }
}

// ── health ──────────────────────────────────────────────────────────────────────────────────

@Composable
private fun OverviewHealthCard(health: LiveHealthReply?, onTab: (MagpieTab) -> Unit) {
    val me: LiveHealthBlock? = health?.hermes
    val gw = health?.gateway
    val days = health?.days ?: 7
    val healthy = me != null && me.healthy
    MagpieCard(
        title = if (days == 1) stringResource(Res.string.magpie_overview_health_24h) else stringResource(Res.string.magpie_overview_health_days, days),
        trailing = { OpenLink(MagpieTab.Live, onTab, stringResource(Res.string.magpie_overview_details)) },
    ) {
        when {
            health == null -> Faint(stringResource(Res.string.magpie_overview_health_reading))
            me == null -> MagpieEmpty(stringResource(Res.string.magpie_live_health_none_data))
            healthy -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(34.dp).background(MagpieTone.Good.soft(), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                        UnstyledIcon(Lucide.CircleCheck, contentDescription = null, tint = MagpieTone.Good.color(), modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(stringResource(Res.string.magpie_overview_all_healthy), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                        Faint(
                            if (me.calls > 0) {
                                pluralStringResource(Res.plurals.magpie_overview_healthy_in, me.calls.toInt(), magpieCount(me.calls))
                            } else {
                                stringResource(Res.string.magpie_overview_healthy)
                            },
                            maxLines = 3,
                        )
                    }
                }
                if (me.series.size > 1) {
                    MagpieBars(me.series.map { it.calls.toDouble() }, height = 32.dp, color = MagpieTone.Good.color())
                    Faint(stringResource(if (days == 1) Res.string.magpie_overview_requests_per_hour else Res.string.magpie_overview_requests_per_day))
                }
            }
            else -> {
                val failTone = when {
                    (me.rate(LiveHealthKind.Errors) ?: 0.0) >= 0.05 -> MagpieTone.Bad
                    (me.rate(LiveHealthKind.Errors) ?: 0.0) >= 0.01 -> MagpieTone.Warn
                    else -> MagpieTone.Neutral
                }
                val cells = listOf<@Composable (Modifier) -> Unit>(
                    {
                        MagpieLiveMini(
                            stringResource(Res.string.magpie_live_health_failed),
                            livePercent(me.rate(LiveHealthKind.Errors)),
                            it,
                            sub = pluralStringResource(Res.plurals.magpie_live_requests, me.errors.toInt(), magpieCount(me.errors)),
                            tone = failTone,
                        )
                    },
                    {
                        MagpieLiveMini(
                            stringResource(Res.string.magpie_live_health_retried),
                            magpieCount(me.retried),
                            it,
                            sub = stringResource(Res.string.magpie_overview_answered_later, livePercent(me.rate(LiveHealthKind.Retried))),
                        )
                    },
                    { MagpieLiveMini(stringResource(Res.string.magpie_live_health_canceled), magpieCount(me.canceled), it, sub = livePercent(me.rate(LiveHealthKind.Canceled))) },
                    {
                        MagpieLiveMini(
                            stringResource(Res.string.magpie_live_health_loops),
                            magpieCount(me.loops),
                            it,
                            sub = stringResource(if (me.loops > 0) Res.string.magpie_overview_stopped_by_magpie else Res.string.magpie_overview_none),
                            tone = if (me.loops > 0) MagpieTone.Bad else MagpieTone.Neutral,
                        )
                    },
                )
                MagpieLiveGrid(cells, 2) { cell, modifier -> cell(modifier) }
                val problems = me.series.map { it.problems.toDouble() }
                if (overviewActiveCount(problems) > 1) {
                    MagpieBars(problems, height = 32.dp, color = Theme[colors][warning])
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Faint(me.series.first().label)
                        Faint(stringResource(if (days == 1) Res.string.magpie_overview_problems_per_hour else Res.string.magpie_overview_problems_per_day))
                        Faint(me.series.last().label)
                    }
                }
            }
        }
        if (gw != null) {
            MagpieDivider()
            Faint(
                stringResource(Res.string.magpie_overview_whole_gateway_line, livePercent(gw.rate(LiveHealthKind.Errors)), magpieCount(gw.retried), magpieCount(gw.loops), magpieCount(gw.calls)),
                maxLines = 3,
            )
        }
    }
}

// ── top models ──────────────────────────────────────────────────────────────────────────────

@Composable
private fun OverviewModelsCard(traffic: OverviewTraffic, onTab: (MagpieTab) -> Unit) {
    val (models, total) = overviewTopModels(traffic)
    val used = traffic.byModel.count { it.calls > 0 }
    MagpieCard(
        title = stringResource(Res.string.magpie_overview_top_models),
        subtitle = if (used > 0) {
            pluralStringResource(Res.plurals.magpie_overview_models_count, used, used) + " · " +
                pluralStringResource(Res.plurals.magpie_live_requests, total.toInt(), magpieCount(total))
        } else null,
        trailing = { OpenLink(MagpieTab.Models, onTab, stringResource(Res.string.magpie_overview_details)) },
    ) {
        if (models.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_overview_models_empty))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                models.forEachIndexed { i, m ->
                    val color = magpieSeriesColor(i)
                    val share = m.calls.toDouble() / total.coerceAtLeast(1)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(8.dp).background(color, RoundedCornerShape(2.dp)))
                            Text(
                                m.modelName,
                                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                                color = Theme[colors][text],
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(if (share > 0 && share < 0.005) "<1%" else magpiePercent(share), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                        }
                        ShareMeter(share, color)
                        Faint(stringResource(Res.string.magpie_overview_model_line, magpieCount(m.calls), magpieUsd(m.cost), magpieCount(m.allTokens)), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A thin bar filled to [fraction] in [color]. */
@Composable
private fun ShareMeter(fraction: Double, color: Color) {
    Box(Modifier.fillMaxWidth().height(5.dp).background(Theme[colors][stroke], RoundedCornerShape(50))) {
        Box(Modifier.fillMaxWidth(fraction.toFloat().coerceIn(0.01f, 1f)).height(5.dp).background(color, RoundedCornerShape(50)))
    }
}

// ── latest requests ─────────────────────────────────────────────────────────────────────────

@Composable
private fun OverviewRecentCard(traffic: OverviewTraffic, now: Instant, onTab: (MagpieTab) -> Unit) {
    val rows = traffic.recent.take(6)
    MagpieCard(
        title = stringResource(Res.string.magpie_overview_latest),
        trailing = { OpenLink(MagpieTab.Requests, onTab, stringResource(Res.string.magpie_overview_request_log)) },
    ) {
        if (rows.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_overview_latest_empty))
        } else {
            Column {
                rows.forEachIndexed { i, r ->
                    if (i > 0) MagpieDivider()
                    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(r.name, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (r.effort.isNotBlank()) MagpiePill(r.effort)
                            }
                            Faint(
                                listOf(
                                    r.servedBy.ifBlank { r.provider }.ifBlank { "—" },
                                    "${magpieCount(r.prompt)} → ${magpieCount(r.out)}",
                                    liveSeconds(r.ms),
                                    magpieUsd(r.cost),
                                ).joinToString(" · "),
                                maxLines = 1,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (r.ok) {
                                Text("✓ ${r.status}", style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = MagpieTone.Good.color())
                            } else {
                                MagpiePill(r.status?.toString() ?: "—", MagpieTone.Bad)
                            }
                            r.t?.let { Faint(magpieAgo(it, now), maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

// ── Hermes's key and Magpie ─────────────────────────────────────────────────────────────────

@Composable
private fun OverviewKeyCard(reply: OverviewReply, key: OverviewKey?) {
    val id = reply.identity
    val name = key?.name?.ifBlank { null } ?: id.keyName.ifBlank { stringResource(Res.string.magpie_overview_unnamed_key) }
    val exact = key?.exact ?: id.exact
    val shared = key?.shared ?: id.shared
    MagpieCard(title = stringResource(Res.string.magpie_overview_key), subtitle = stringResource(Res.string.magpie_overview_key_detail)) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(name, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            MagpiePill(
                stringResource(
                    when {
                        exact -> Res.string.magpie_overview_key_own
                        shared -> Res.string.magpie_overview_key_shared
                        else -> Res.string.magpie_overview_key_unmatched
                    },
                ),
                if (exact) MagpieTone.Good else MagpieTone.Warn,
            )
            if (key?.rateLimited == true) MagpiePill(stringResource(Res.string.magpie_overview_key_limited), MagpieTone.Bad)
        }
        if (key != null) {
            val today = key.usage["today"]
            val month = key.usage["30d"]
            MagpieLiveGrid(listOf(true, false), 2) { isToday, modifier ->
                val u = if (isToday) today else month
                MagpieLiveMini(
                    stringResource(if (isToday) (if (exact) Res.string.magpie_overview_key_today else Res.string.magpie_overview_key_today_whole) else Res.string.magpie_overview_key_30d),
                    u?.let { magpieCount(it.calls) } ?: "—",
                    modifier,
                    sub = usageLine(u),
                )
            }
            if (key.tiers.isNotEmpty()) {
                MagpieDivider()
                Text(stringResource(Res.string.magpie_overview_routing), style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][textTertiary])
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    key.tiers.forEach { tier ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.widthIn(min = 64.dp)) { MagpiePill(tier.tier.ifBlank { "—" }, MagpieTone.Accent) }
                            Text(
                                listOf(tier.model, tier.provider).filter { it.isNotBlank() }.joinToString(" · "),
                                style = Theme[typography][caption],
                                color = Theme[colors][textSecondary],
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        if (reply.settings.model.isNotBlank()) MagpieKeyValue(stringResource(Res.string.magpie_overview_hermes_model), reply.settings.model)
    }
}

@Composable
private fun usageLine(u: OverviewKeyUsage?): String = when {
    u == null -> "—"
    u.calls == 0L -> stringResource(Res.string.magpie_overview_no_requests)
    else -> listOfNotNull(
        stringResource(Res.string.magpie_overview_n_tokens, magpieCount(u.tokens)),
        u.cost?.let { magpieUsd(it) },
        u.errors.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_overview_errors_count, it.toInt(), magpieCount(it)) },
    ).joinToString(" · ")
}

@Composable
private fun OverviewMagpieCard(reply: OverviewReply) {
    val m = reply.magpie
    MagpieCard(
        title = stringResource(Res.string.magpie_overview_magpie),
        trailing = {
            MagpiePill(
                stringResource(if (m.answering) Res.string.magpie_overview_online else Res.string.magpie_overview_offline),
                if (m.answering) MagpieTone.Good else MagpieTone.Bad,
            )
        },
    ) {
        Column {
            if (m.version.isNotBlank()) MagpieKeyValue(stringResource(Res.string.magpie_overview_version), m.version)
            // Zero here means Magpie didn't say.
            if (m.models > 0) MagpieKeyValue(stringResource(Res.string.magpie_overview_models), magpieCount(m.models))
            if (m.apis > 0) MagpieKeyValue(stringResource(Res.string.magpie_overview_apis), magpieCount(m.apis))
            if (m.mcpServers.isNotEmpty()) MagpieKeyValue(stringResource(Res.string.magpie_overview_mcp), magpieCount(m.mcpServers.size))
            if (reply.inventory.total > 0) {
                MagpieKeyValue(stringResource(Res.string.magpie_overview_accounts), stringResource(Res.string.magpie_overview_accounts_on, reply.inventory.on, reply.inventory.total))
            }
        }
    }
}
