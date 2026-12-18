package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.AgentsApp
import dev.hermeskotlin.core.magpie.AgentsAppReply
import dev.hermeskotlin.core.magpie.AgentsCodingAgent
import dev.hermeskotlin.core.magpie.AgentsCount
import dev.hermeskotlin.core.magpie.AgentsKey
import dev.hermeskotlin.core.magpie.AgentsKeyOrder
import dev.hermeskotlin.core.magpie.AgentsMetric
import dev.hermeskotlin.core.magpie.AgentsReply
import dev.hermeskotlin.core.magpie.AgentsSession
import dev.hermeskotlin.core.magpie.AgentsSessionSort
import dev.hermeskotlin.core.magpie.AgentsTranscript
import dev.hermeskotlin.core.magpie.activeApps
import dev.hermeskotlin.core.magpie.agentsDuplicateTitles
import dev.hermeskotlin.core.magpie.agentsFilterSessions
import dev.hermeskotlin.core.magpie.agentsModelMix
import dev.hermeskotlin.core.magpie.agentsMonogram
import dev.hermeskotlin.core.magpie.agentsSessionApps
import dev.hermeskotlin.core.magpie.agentsSortKeys
import dev.hermeskotlin.core.magpie.codingAgents
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.hermesApp
import dev.hermeskotlin.core.magpie.hermesShare
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.magpie.metric
import dev.hermeskotlin.core.magpie.rankedApps
import dev.hermeskotlin.core.magpie.requestsOf
import dev.hermeskotlin.core.magpie.updatesAvailable
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.components.verticalScrollWithBar
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds

// The Agents tab: every app calling Magpie (ranked, with details on tap), their captured sessions (the conversation
// read only when asked), the coding agents Magpie manages and every caller key with its spend.

private val AgentsRanges = listOf(1, 7, 30)
private const val AgentsAppsShown = 8
private const val AgentsListShown = 10

/** The Agents tab: the range picker, then the reply for it, read again every minute as the desktop page does. */
@Composable
internal fun MagpieAgentsTab() {
    var days by rememberSaveable { mutableStateOf(7) }
    val load = rememberMagpie("agents", mapOf("days" to days.toString()), every = 60.seconds) { it.decodeMagpie<AgentsReply>() }
    MagpieTabScroll {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MagpieChoices(AgentsRanges, days, { days = it }, label = { agentsRangeLabel(it) }, modifier = Modifier.weight(1f))
            MagpieUpdated(load.fetchedAt)
        }
        MagpieNotes(load.notes)
        MagpieLoaded(load) { reply -> MagpieAgentsView(reply) }
    }
}

/** The tab's body for one reply, with the app and session sheets it opens. */
@Composable
internal fun MagpieAgentsView(reply: AgentsReply) {
    var openApp by remember { mutableStateOf<String?>(null) }
    var openSession by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AgentsSummary(reply)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 760.dp) {
                // Side by side, the two columns about as tall: apps over keys, sessions over the coding agents.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        AgentsAppsCard(reply, onOpen = { openApp = it })
                        AgentsKeysCard(reply)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        AgentsSessionsCard(reply, onOpen = { openSession = it })
                        AgentsCodingCard(reply)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    AgentsAppsCard(reply, onOpen = { openApp = it })
                    AgentsSessionsCard(reply, onOpen = { openSession = it })
                    AgentsCodingCard(reply)
                    AgentsKeysCard(reply)
                }
            }
        }
    }
    val apps = reply.rankedApps(AgentsMetric.Calls)
    val app = reply.apps.firstOrNull { it.id == openApp }
    val appColor = app?.let { agentsAppColor(it, apps.indexOf(it)) } ?: Theme[colors][accent]
    BottomSheet(visible = app != null, onDismiss = { openApp = null }) {
        if (app != null) AgentsAppSheet(app, reply.days, appColor, reply.dashboardUrl)
    }
    val session = reply.sessions.firstOrNull { it.key == openSession }
    BottomSheet(visible = session != null, onDismiss = { openSession = null }) {
        if (session != null) AgentsSessionSheet(session)
    }
}

// ── summary ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun AgentsSummary(reply: AgentsReply) {
    val t = reply.totals
    val hermes = reply.hermesApp
    val share = reply.hermesShare
    val updates = reply.updatesAvailable
    val info = reply.sessionInfo
    MagpieStatGrid(
        listOf(
            MagpieStat(magpieCount(reply.activeApps), stringResource(Res.string.magpie_agents_stat_apps), stringResource(Res.string.magpie_agents_requests_n, magpieCount(t.calls))),
            MagpieStat(
                when {
                    share == null -> "—"
                    share < 0.001 -> "<0.1%"
                    else -> magpiePercent(share, if (share < 0.1) 1 else 0)
                },
                stringResource(Res.string.magpie_agents_stat_hermes),
                if (hermes != null) {
                    stringResource(Res.string.magpie_agents_stat_hermes_detail, magpieCount(hermes.calls), magpieUsd(hermes.cost))
                } else {
                    stringResource(Res.string.magpie_agents_stat_hermes_none)
                },
                MagpieTone.Accent,
            ),
            MagpieStat(magpieUsd(t.cost), stringResource(Res.string.magpie_agents_stat_cost), stringResource(Res.string.magpie_agents_tokens_n, magpieCount(t.tokens))),
            MagpieStat(
                magpieCount(reply.agents.size),
                stringResource(Res.string.magpie_agents_stat_coding),
                if (updates > 0) pluralStringResource(Res.plurals.magpie_agents_updates, updates, updates) else stringResource(Res.string.magpie_agents_up_to_date),
                if (updates > 0) MagpieTone.Warn else MagpieTone.Neutral,
            ),
            MagpieStat(
                magpieCount(info.count),
                stringResource(Res.string.magpie_agents_stat_sessions),
                info.medianTokens?.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_agents_median, magpieCount(it.toLong())) }
                    ?: stringResource(Res.string.magpie_agents_captured),
            ),
            MagpieStat(magpieCount(t.keys), stringResource(Res.string.magpie_agents_stat_keys), stringResource(Res.string.magpie_agents_keys_used, magpieCount(t.keysUsed))),
        ),
        // Three to a row on a wide window, two on a phone: six tiles in even rows either way.
        minTileWidth = 300.dp,
    )
}

// ── apps ───────────────────────────────────────────────────────────────────────────────────

@Composable
private fun AgentsAppsCard(reply: AgentsReply, onOpen: (String) -> Unit) {
    var metric by rememberSaveable { mutableStateOf(AgentsMetric.Calls) }
    var all by rememberSaveable { mutableStateOf(false) }
    val apps = reply.rankedApps(metric)
    val total = apps.sumOf { it.metric(metric) }
    MagpieCard(title = stringResource(Res.string.magpie_agents_apps_title), subtitle = stringResource(Res.string.magpie_agents_apps_subtitle)) {
        MagpieChoices(AgentsMetric.entries, metric, { metric = it }, label = { agentsMetricLabel(it) })
        if (apps.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_agents_apps_empty, agentsRangePhrase(reply.days)))
            return@MagpieCard
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            (if (all) apps else apps.take(AgentsAppsShown)).forEach { app ->
                AgentsAppRow(app, metric, total, agentsAppColor(app, apps.indexOf(app)), onClick = { onOpen(app.id) })
            }
        }
        if (apps.size > AgentsAppsShown) {
            AgentsLink(
                if (all) stringResource(Res.string.magpie_agents_show_top, AgentsAppsShown) else stringResource(Res.string.magpie_agents_show_all_apps, apps.size),
            ) { all = !all }
        }
        if (reply.hermesNote.isNotBlank()) AgentsQuiet(reply.hermesNote, maxLines = 4)
    }
}

@Composable
private fun agentsAppColor(app: AgentsApp, index: Int): Color = if (app.hermes) Theme[colors][accent] else magpieSeriesColor(index + 1)

@Composable
private fun AgentsAppRow(app: AgentsApp, metric: AgentsMetric, total: Double, color: Color, onClick: () -> Unit) {
    val value = app.metric(metric)
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (app.hermes) Theme[colors][accent].copy(alpha = 0.08f) else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AgentsMono(app.displayName, color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            AgentsNameLine(app.displayName) {
                if (app.hermes) {
                    MagpiePill(
                        stringResource(if (app.hermesExact) Res.string.magpie_agents_pill_hermes else Res.string.magpie_agents_pill_hermes_shared),
                        MagpieTone.Accent,
                    )
                }
                if (app.errorRate >= 0.02) MagpiePill(stringResource(Res.string.magpie_agents_errors_pct, magpiePercent(app.errorRate, 1)), MagpieTone.Warn)
            }
            AgentsQuiet(
                listOfNotNull(
                    app.last.takeIf { it.isNotBlank() }?.let { magpieAgo(it) },
                    app.sessions?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_agents_sessions, it, it) },
                    if (metric == AgentsMetric.Calls) stringResource(Res.string.magpie_agents_tokens_n, magpieCount(app.tokens)) else stringResource(Res.string.magpie_agents_requests_n, magpieCount(app.calls)),
                ).joinToString(" · "),
                maxLines = 2,
            )
            MagpieMeter(
                if (total > 0) (value / total).coerceAtLeast(if (value > 0) 0.015 else 0.0) else 0.0,
                tone = if (app.hermes) MagpieTone.Accent else MagpieTone.Neutral,
                height = 4.dp,
            )
        }
        Column(Modifier.widthIn(min = 52.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(agentsMetricValue(metric, value), style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1)
            Text(if (total > 0) agentsShare(value / total) else "—", style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
        }
    }
}

private fun agentsShare(fraction: Double): String = when {
    fraction <= 0 -> "0%"
    fraction < 0.01 -> "<1%"
    else -> magpiePercent(fraction)
}

private fun agentsMetricValue(metric: AgentsMetric, value: Double): String = when (metric) {
    AgentsMetric.Cost -> magpieUsd(value)
    AgentsMetric.Tokens, AgentsMetric.Calls -> magpieCount(value.toLong())
}

// ── one app ────────────────────────────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.AgentsAppSheet(app: AgentsApp, days: Int, color: Color, dashboardUrl: String) {
    val load = rememberMagpie("agents/app", mapOf("id" to app.id, "days" to days.toString())) { it.decodeMagpie<AgentsAppReply>() }
    AgentsSheetBody {
        SheetHeader(app.displayName, agentsRangeLabel(days))
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            MagpieNotes(load.notes)
            MagpieLoaded(load, skeleton = { AgentsSkeleton(4) }) { detail -> MagpieAgentsAppView(app, detail, color, dashboardUrl) }
        }
    }
}

/** One app's details: its daily requests, totals, model mix, keys and providers, costliest sessions. */
@Composable
internal fun MagpieAgentsAppView(app: AgentsApp, detail: AgentsAppReply, color: Color, dashboardUrl: String) {
    var picked by remember(detail) { mutableStateOf<Int?>(null) }
    val otherModels = stringResource(Res.string.magpie_agents_app_other_models)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val t = detail.totals
        if (t != null) {
            val errors = t.errors.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            MagpieStatGrid(
                listOfNotNull(
                    MagpieStat(
                        magpieCount(t.calls),
                        stringResource(Res.string.magpie_agents_stat_requests),
                        if (errors > 0) pluralStringResource(Res.plurals.magpie_agents_errors, errors, errors) else null,
                        if (errors > 0) MagpieTone.Warn else MagpieTone.Neutral,
                    ),
                    MagpieStat(magpieCount(t.tokens), stringResource(Res.string.magpie_agents_stat_tokens)),
                    MagpieStat(magpieUsd(t.cost), stringResource(Res.string.magpie_agents_stat_cost)),
                    t.cacheHit?.let { MagpieStat(magpiePercent(it), stringResource(Res.string.magpie_agents_stat_cache)) },
                ),
                minTileWidth = 150.dp,
            )
        }
        val span = if (detail.days >= 30) 30 else 14
        val series = detail.series.takeLast(span)
        AgentsBlock(stringResource(Res.string.magpie_agents_app_per_day, span)) {
            if (series.isEmpty()) {
                MagpieEmpty(stringResource(Res.string.magpie_agents_app_no_days))
            } else {
                val warn = Theme[colors][warning]
                MagpieBars(
                    series.map { it.calls.toDouble() },
                    height = 110.dp,
                    color = color,
                    barColors = series.map { if (it.errors > 0) warn else color },
                    selected = picked,
                    onSelect = { picked = it },
                    description = stringResource(Res.string.magpie_agents_app_per_day, span),
                )
                val day = picked?.let { series.getOrNull(it) }
                Row(Modifier.fillMaxWidth()) {
                    if (day != null) {
                        AgentsQuiet(
                            listOfNotNull(
                                day.label.ifBlank { day.time.take(10) },
                                stringResource(Res.string.magpie_agents_requests_n, magpieCount(day.calls)),
                                day.errors.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_agents_errors, it.toInt(), it.toInt()) },
                            ).joinToString(" · "),
                            color = Theme[colors][text],
                        )
                    } else {
                        AgentsQuiet(series.first().label.ifBlank { series.first().time.take(10) }, Modifier.weight(1f))
                        AgentsQuiet(stringResource(Res.string.magpie_agents_peak, magpieCount(series.maxOf { it.calls })), Modifier.weight(1f), align = TextAlign.Center)
                        AgentsQuiet(series.last().label.ifBlank { series.last().time.take(10) }, Modifier.weight(1f), align = TextAlign.End)
                    }
                }
                if (series.any { it.errors > 0 }) MagpieLegend(warn, stringResource(Res.string.magpie_agents_error_days))
            }
        }
        AgentsBlock(stringResource(Res.string.magpie_agents_app_model_mix)) {
            val mix = agentsModelMix(detail.models, otherName = otherModels)
            if (mix.isEmpty()) {
                MagpieEmpty(stringResource(Res.string.magpie_agents_app_no_models))
            } else {
                val total = mix.sumOf { it.calls }.toDouble()
                val restColor = Theme[colors][textTertiary]
                val swatches = mix.mapIndexed { i, _ -> if (i >= 5) restColor else magpieSeriesColor(i + 1) }
                MagpieShareBar(mix.map { it.calls.toDouble() }, swatches)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    mix.forEachIndexed { i, m ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MagpieLegend(swatches[i], m.name, Modifier.weight(1f))
                            Text(
                                magpieCount(m.calls) + "  ·  " + agentsShare(m.calls / total),
                                style = Theme[typography][caption],
                                color = Theme[colors][textSecondary],
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (detail.keys.isNotEmpty() || detail.providers.isNotEmpty()) {
            AgentsBlock(stringResource(Res.string.magpie_agents_app_keys_providers)) {
                if (detail.keys.isNotEmpty()) AgentsCountPills(stringResource(Res.string.magpie_agents_app_keys), detail.keys)
                if (detail.providers.isNotEmpty()) AgentsCountPills(stringResource(Res.string.magpie_agents_app_providers), detail.providers)
            }
        }
        val heading = detail.sessionCount?.let { stringResource(Res.string.magpie_agents_app_sessions_count, magpieCount(it)) }
            ?: stringResource(Res.string.magpie_agents_app_sessions)
        AgentsBlock(heading) {
            if (detail.sessions.isEmpty()) {
                MagpieEmpty(stringResource(Res.string.magpie_agents_app_no_sessions))
            } else {
                Column {
                    detail.sessions.forEachIndexed { i, s ->
                        if (i > 0) MagpieDivider()
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                s.title.ifBlank { stringResource(Res.string.magpie_agents_session_untitled, app.displayName, s.short) },
                                style = Theme[typography][bodySmall],
                                color = if (s.title.isBlank()) Theme[colors][textSecondary] else Theme[colors][text],
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            AgentsQuiet(listOfNotNull(s.last.takeIf { it.isNotBlank() }?.let { magpieAgo(it) }, magpieUsd(s.cost)).joinToString(" · "))
                        }
                    }
                }
            }
        }
        AgentsOpenInMagpie(dashboardUrl, "gateway")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentsCountPills(label: String, counts: List<AgentsCount>) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        AgentsQuiet(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            counts.forEach { MagpiePill(it.name + "  " + magpieCount(it.calls)) }
        }
    }
}

// ── sessions ───────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentsSessionsCard(reply: AgentsReply, onOpen: (String) -> Unit) {
    var sort by rememberSaveable { mutableStateOf(AgentsSessionSort.Cost) }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    var more by rememberSaveable { mutableStateOf(false) }
    val search = rememberTextFieldState()
    val info = reply.sessionInfo
    val all = reply.sessions
    val apps = remember(all) { agentsSessionApps(all) }
    val dups = remember(all) { agentsDuplicateTitles(all) }
    val list = agentsFilterSessions(all, app, search.text.toString(), sort)
    MagpieCard(title = stringResource(Res.string.magpie_agents_sessions_title), subtitle = stringResource(Res.string.magpie_agents_sessions_subtitle)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val count = info.count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                Text(
                    pluralStringResource(Res.plurals.magpie_agents_sessions, count, count),
                    style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                    modifier = Modifier.weight(1f),
                )
                if (info.perDay.size > 1) {
                    Column(Modifier.width(96.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        MagpieSparkline(info.perDay.map { it.toDouble() }, height = 20.dp)
                        AgentsQuiet(stringResource(Res.string.magpie_agents_per_day))
                    }
                }
            }
            val facts = listOfNotNull(
                if (all.size < info.count) stringResource(Res.string.magpie_agents_heaviest, all.size) else null,
                info.medianTokens?.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_agents_median, magpieCount(it.toLong())) },
                info.p90Tokens?.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_agents_p90, magpieCount(it.toLong())) },
            )
            if (facts.isNotEmpty()) AgentsQuiet(facts.joinToString(" · "), maxLines = 2)
        }
        if (info.readsOff) MagpieNotice(stringResource(Res.string.magpie_agents_reads_off), MagpieTone.Neutral)
        if (info.indexing) MagpieNotice(stringResource(Res.string.magpie_agents_indexing), MagpieTone.Neutral)
        MagpieChoices(AgentsSessionSort.entries, sort, { sort = it }, label = { agentsSortLabel(it) })
        TextField(search, placeholder = stringResource(Res.string.magpie_agents_search_sessions), leadingIcon = Lucide.Search, clearable = true)
        if (apps.size > 1) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(Res.string.magpie_agents_filter_all), selected = app == null, onClick = { app = null }, count = all.size)
                apps.take(5).forEach { a -> Chip(a.name, selected = app == a.id, onClick = { app = if (app == a.id) null else a.id }, count = a.count) }
            }
        }
        if (list.isEmpty()) {
            MagpieEmpty(if (all.isNotEmpty()) stringResource(Res.string.magpie_agents_no_match) else stringResource(Res.string.magpie_agents_sessions_empty, agentsRangePhrase(reply.days)))
        } else {
            Column {
                (if (more) list else list.take(AgentsListShown)).forEachIndexed { i, s ->
                    if (i > 0) MagpieDivider()
                    AgentsSessionRow(s, dup = s.title in dups, onClick = { onOpen(s.key) })
                }
            }
            if (list.size > AgentsListShown) {
                AgentsLink(
                    if (more) stringResource(Res.string.magpie_agents_show_first, AgentsListShown) else stringResource(Res.string.magpie_agents_show_all_n, list.size),
                ) { more = !more }
            }
        }
    }
}

@Composable
private fun agentsSessionTitle(s: AgentsSession): String =
    s.title.ifBlank { stringResource(Res.string.magpie_agents_session_untitled, s.app.ifBlank { s.agent }, s.short) }

@Composable
private fun AgentsSessionRow(s: AgentsSession, dup: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            AgentsNameLine(agentsSessionTitle(s), quiet = s.title.isBlank(), weight = FontWeight.Normal) {
                if (s.hermesChat) MagpiePill(stringResource(Res.string.magpie_agents_pill_hermes_chat), MagpieTone.Accent)
            }
            AgentsQuiet(
                listOfNotNull(
                    s.app.takeIf { s.title.isNotBlank() && it.isNotBlank() },
                    if (dup) "#${s.short}" else null,
                    s.project.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_agents_in_project, it) },
                    s.last.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_agents_active, magpieAgo(it)) },
                    s.minutes?.let { stringResource(Res.string.magpie_agents_ran, agentsRan(it)) },
                ).joinToString(" · ") { agentsTogether(it) },
                maxLines = 2,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(magpieUsd(s.cost), style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1)
            s.tokens?.let { AgentsQuiet(stringResource(Res.string.magpie_agents_tokens_n, magpieCount(it))) }
        }
    }
}

@Composable
private fun agentsRan(minutes: Double): String =
    if (minutes < 1) stringResource(Res.string.magpie_agents_under_minute) else magpieDuration(minutes * 60_000).replace(Regex(" 0 (s|min|h)$"), "").replace(' ', '\u00A0')

/** A conversation as read for the session sheet: being read, or read (with what went wrong, if anything). */
internal data class MagpieAgentsTalk(
    val loading: Boolean = false,
    val reply: AgentsTranscript? = null,
    val errors: List<String> = emptyList(),
)

@Composable
private fun ColumnScope.AgentsSessionSheet(session: AgentsSession) {
    val magpie = LocalMagpie.current
    val scope = rememberCoroutineScope()
    var talk by remember(session.key) { mutableStateOf<MagpieAgentsTalk?>(null) }
    var shown by remember(session.key) { mutableStateOf(false) }
    val failed = stringResource(Res.string.magpie_load_failed)
    LaunchedEffect(shown, session.key) {
        if (!shown || talk?.reply != null) return@LaunchedEffect
        if (magpie == null) {
            talk = MagpieAgentsTalk(errors = listOf(failed))
            return@LaunchedEffect
        }
        talk = MagpieAgentsTalk(loading = true)
        talk = when (val result = magpie.read("agents/session", mapOf("key" to session.key))) {
            is ApiResult.Success -> MagpieAgentsTalk(
                reply = runCatching { result.value.decodeMagpie<AgentsTranscript>() }.getOrNull() ?: AgentsTranscript(),
                errors = result.value.magpieErrors,
            )
            else -> MagpieAgentsTalk(errors = listOf(result.errorMessage ?: failed))
        }
    }
    val clipboard = LocalClipboard.current
    AgentsSheetBody {
        SheetHeader(
            agentsSessionTitle(session),
            listOfNotNull(session.app.takeIf { it.isNotBlank() }, session.project.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { null },
        )
        MagpieAgentsSessionView(
            session,
            talk = if (shown) talk ?: MagpieAgentsTalk(loading = true) else null,
            onToggleTalk = { shown = !shown },
            onCopy = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(session.key)) } },
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }
}

/** One session's details: when it ran, its requests and models, and its conversation once asked for ([talk]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieAgentsSessionView(
    session: AgentsSession,
    talk: MagpieAgentsTalk?,
    onToggleTalk: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            MagpieKeyValue(stringResource(Res.string.magpie_agents_started), session.start.takeIf { it.isNotBlank() }?.let { magpieAgo(it) } ?: "—")
            session.minutes?.let { MagpieKeyValue(stringResource(Res.string.magpie_agents_duration), agentsRan(it)) }
            MagpieKeyValue(
                stringResource(Res.string.magpie_agents_requests_through),
                session.calls?.let { calls ->
                    magpieCount(calls) + (session.errors?.takeIf { it > 0 }?.let { " · " + pluralStringResource(Res.plurals.magpie_agents_errors, it.toInt(), it.toInt()) } ?: "")
                } ?: stringResource(Res.string.magpie_agents_not_counted),
                tone = if ((session.errors ?: 0) > 0) MagpieTone.Warn else MagpieTone.Neutral,
            )
            session.tokens?.let { MagpieKeyValue(stringResource(Res.string.magpie_agents_stat_tokens), magpieCount(it)) }
            MagpieKeyValue(stringResource(Res.string.magpie_agents_stat_cost), magpieUsd(session.cost))
            MagpieKeyValue(
                stringResource(Res.string.magpie_agents_cost_per_request),
                session.calls?.takeIf { it > 0 }?.let { magpieUsd(session.cost / it) } ?: "—",
            )
        }
        if (session.models.isNotEmpty()) {
            AgentsBlock(stringResource(Res.string.magpie_agents_models)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    session.models.forEach { MagpiePill(it.model + "  " + magpieUsd(it.cost)) }
                }
            }
        }
        if (session.via.isNotEmpty()) {
            AgentsQuiet(
                stringResource(
                    Res.string.magpie_agents_served_via,
                    session.via.joinToString(" · ") { v -> v.provider + (if (v.effort.isNotBlank()) " (${v.effort})" else "") + " ${magpieCount(v.calls)}×" },
                ),
                maxLines = 3,
                color = Theme[colors][textSecondary],
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (session.transcript) {
                Button(
                    stringResource(if (talk != null) Res.string.magpie_agents_hide_talk else Res.string.magpie_agents_read_talk),
                    onClick = onToggleTalk,
                    variant = if (talk != null) ButtonVariant.Ghost else ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = if (talk != null) Lucide.EyeOff else Lucide.MessageSquare,
                )
            }
            Button(stringResource(Res.string.magpie_agents_copy_id), onClick = onCopy, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Copy)
        }
        if (!session.transcript) AgentsQuiet(stringResource(Res.string.magpie_agents_no_text), maxLines = 2)
        if (talk != null) AgentsTalkView(talk)
    }
}

@Composable
private fun AgentsTalkView(talk: MagpieAgentsTalk) {
    val reply = talk.reply
    when {
        talk.loading -> AgentsSkeleton(3)
        reply == null || reply.parts.isEmpty() -> MagpieNotice(
            talk.errors.joinToString(" · ").ifBlank { reply?.empty?.ifBlank { null } ?: stringResource(Res.string.magpie_agents_talk_empty) },
            if (talk.errors.isNotEmpty()) MagpieTone.Warn else MagpieTone.Neutral,
        )
        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            reply.parts.forEach { part -> AgentsBubble(part.role, part.text, part.fromUser, part.clipped) }
            val foot = listOfNotNull(reply.note.ifBlank { null }, if (reply.cut) stringResource(Res.string.magpie_agents_talk_cut) else null)
            if (foot.isNotEmpty()) AgentsQuiet(foot.joinToString(" "), maxLines = 3)
        }
    }
}

@Composable
private fun AgentsBubble(role: String, words: String, fromUser: Boolean, clipped: Boolean) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .widthIn(max = maxWidth * 0.92f)
                .background(if (fromUser) Theme[colors][accentSoft] else Theme[colors][well], shape)
                .border(1.dp, Theme[colors][stroke], shape)
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                role.ifBlank { stringResource(Res.string.magpie_agents_role_message) },
                style = Theme[typography][dev.hermeskotlin.designsystem.label],
                color = Theme[colors][textTertiary],
            )
            Text(words.ifBlank { "…" }, style = Theme[typography][bodySmall], color = Theme[colors][text])
            if (clipped) AgentsQuiet(stringResource(Res.string.magpie_agents_shortened))
        }
    }
}

// ── coding agents ──────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentsCodingCard(reply: AgentsReply) {
    val (busy, idle) = reply.codingAgents()
    MagpieCard(
        title = stringResource(Res.string.magpie_agents_coding_title),
        subtitle = stringResource(Res.string.magpie_agents_coding_subtitle),
    ) {
        if (busy.isEmpty() && idle.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_agents_coding_empty))
            return@MagpieCard
        }
        if (busy.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val perRow = (maxWidth / 165.dp).toInt().coerceIn(1, 4).coerceAtMost(maxOf(busy.size, 2))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    busy.chunked(perRow).forEachIndexed { r, row ->
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEachIndexed { c, agent ->
                                AgentsCodingTile(agent, reply.requestsOf(agent.id), magpieSeriesColor(r * perRow + c + 2), Modifier.weight(1f).fillMaxHeight())
                            }
                            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (idle.isNotEmpty()) {
            AgentsBlock(stringResource(Res.string.magpie_agents_also_found, agentsRangePhrase(reply.days))) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    idle.forEach { a -> MagpiePill(a.displayName + if (a.version.isNotBlank()) "  v${a.version}" else "") }
                }
            }
        }
        AgentsOpenInMagpie(reply.dashboardUrl, null)
    }
}

@Composable
private fun AgentsCodingTile(agent: AgentsCodingAgent, requests: Long, color: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val providers = agent.sourceProviders
    Column(
        modifier
            .background(Theme[colors][surface2], shape)
            .border(1.dp, if (agent.update) Theme[colors][warning].copy(alpha = 0.5f) else Theme[colors][stroke], shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AgentsMono(agent.displayName, color, 26.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    agent.displayName,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                    color = Theme[colors][text],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row {
                    AgentsQuiet(if (agent.version.isNotBlank()) "v${agent.version}" else stringResource(Res.string.magpie_agents_version_unknown))
                    if (agent.update) {
                        Text(
                            " → " + agent.latest.ifBlank { stringResource(Res.string.magpie_agents_update) },
                            style = Theme[typography][caption],
                            color = Theme[colors][warning],
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (requests > 0) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(magpieCount(requests), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
                AgentsQuiet(stringResource(Res.string.magpie_agents_requests_word), Modifier.padding(bottom = 1.dp))
            }
        }
        agent.routes.forEach { rt ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AgentsQuiet(if (rt.role == "model") stringResource(Res.string.magpie_agents_uses) else rt.role)
                Text(rt.model, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (agent.source.isNotBlank()) {
            AgentsQuiet(
                when {
                    agent.source == "sub" -> stringResource(Res.string.magpie_agents_signed_sub)
                    agent.source == "chatgpt" -> stringResource(Res.string.magpie_agents_signed_chatgpt)
                    providers != null -> pluralStringResource(Res.plurals.magpie_agents_signed_providers, providers, providers)
                    else -> stringResource(Res.string.magpie_agents_signed_other, agent.source)
                },
                maxLines = 2,
            )
        }
    }
}

// ── caller keys ────────────────────────────────────────────────────────────────────────────

@Composable
private fun AgentsKeysCard(reply: AgentsReply) {
    var order by rememberSaveable { mutableStateOf(AgentsKeyOrder.Requests) }
    var all by rememberSaveable { mutableStateOf(false) }
    val keys = agentsSortKeys(reply.keys, order)
    MagpieCard(title = stringResource(Res.string.magpie_agents_keys_title), subtitle = stringResource(Res.string.magpie_agents_keys_subtitle)) {
        if (keys.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_agents_keys_empty))
            return@MagpieCard
        }
        AgentsChoiceFlow(AgentsKeyOrder.entries, order, { order = it }) { agentsKeyOrderLabel(it) }
        Column {
            (if (all) keys else keys.take(AgentsListShown)).forEachIndexed { i, k ->
                if (i > 0) MagpieDivider()
                AgentsKeyRow(k)
            }
        }
        if (keys.size > AgentsListShown) {
            AgentsLink(
                if (all) stringResource(Res.string.magpie_agents_show_top, AgentsListShown) else stringResource(Res.string.magpie_agents_show_all_keys, keys.size),
            ) { all = !all }
        }
        AgentsOpenInMagpie(reply.dashboardUrl, "gateway")
    }
}

@Composable
private fun AgentsKeyRow(k: AgentsKey) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            AgentsNameLine(k.name.ifBlank { k.id }) {
                if (k.hermes) MagpiePill(stringResource(Res.string.magpie_agents_pill_hermes), MagpieTone.Accent)
                if (k.lan) MagpiePill(stringResource(Res.string.magpie_agents_pill_lan))
            }
            if (k.masked.isNotBlank()) {
                Text(k.masked, style = Theme[typography][caption].copy(fontFamily = FontFamily.Monospace), color = Theme[colors][textTertiary], maxLines = 1)
            }
            if (k.today != null || k.month != null || k.total != null) {
                AgentsQuiet(agentsTogether(stringResource(Res.string.magpie_agents_key_spend, magpieUsd(k.today), magpieUsd(k.month), magpieUsd(k.total))), maxLines = 2)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            val period = k.period
            if (period != null && period.calls > 0) {
                Text(magpieCount(period.calls), style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1)
                AgentsQuiet(stringResource(Res.string.magpie_agents_key_range, magpieUsd(period.cost)))
            } else {
                AgentsQuiet(stringResource(Res.string.magpie_agents_key_unused))
            }
        }
    }
}

// ── small parts ────────────────────────────────────────────────────────────────────────────

/** A sheet's scrolling body, as tall as it needs up to the screen. */
@Composable
private fun ColumnScope.AgentsSheetBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.weight(1f, fill = false).fillMaxWidth().verticalScrollWithBar().padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
private fun AgentsSkeleton(lines: Int) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(lines) { Skeleton(Modifier.fillMaxWidth().height(if (it == 0) 64.dp else 18.dp)) }
    }
}

/** A labelled group inside a card or sheet. */
@Composable
private fun AgentsBlock(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
        content()
    }
}

/** A rounded letter tile standing in for an app's icon. */
@Composable
private fun AgentsMono(name: String, color: Color, size: Dp = 30.dp) {
    Box(
        Modifier.size(size).background(color.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(agentsMonogram(name), style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = color, maxLines = 1)
    }
}

/** A name, the pills after it wrapping under it when they don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentsNameLine(name: String, quiet: Boolean = false, weight: FontWeight = FontWeight.SemiBold, pills: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            style = Theme[typography][bodySmall].copy(fontWeight = weight, fontSize = 14.sp),
            color = if (quiet) Theme[colors][textSecondary] else Theme[colors][text],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        pills()
    }
}

@Composable
private fun AgentsQuiet(
    words: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    color: Color = Theme[colors][textTertiary],
    align: TextAlign = TextAlign.Start,
) {
    Text(words, style = Theme[typography][caption].copy(textAlign = align), color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A choice of a few options as chips that wrap to the next line when they don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> AgentsChoiceFlow(options: List<T>, selected: T, onSelect: (T) -> Unit, label: @Composable (T) -> String) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option -> MagpieChoices(listOf(option), selected, onSelect, label = label) }
    }
}

@Composable
private fun AgentsLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
        color = Theme[colors][accent],
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
    )
}

/** Each " · "-separated part of [line] kept on one line: a line breaks between them, not inside "ran 4 h 15 min". */
private fun agentsTogether(line: String): String = line.split(" · ").joinToString(" · ") { it.replace(' ', '\u00A0') }

/** "Open in Magpie", a link to its dashboard (on [view] when given); nothing when the dashboard's address isn't known. */
@Composable
private fun AgentsOpenInMagpie(dashboardUrl: String, view: String?) {
    if (!dashboardUrl.startsWith("http://") && !dashboardUrl.startsWith("https://")) return
    val uri = LocalUriHandler.current
    val target = dashboardUrl.trimEnd('/') + "/" + (view?.let { "?view=$it" } ?: "")
    Row(
        Modifier.clickable(role = Role.Button) { runCatching { uri.openUri(target) } }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(Lucide.ExternalLink, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.magpie_agents_open_magpie), style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][accent])
    }
}

@Composable
private fun agentsRangeLabel(days: Int): String = stringResource(
    when (days) {
        1 -> Res.string.magpie_agents_range_today
        30 -> Res.string.magpie_agents_range_30
        else -> Res.string.magpie_agents_range_7
    },
)

@Composable
private fun agentsRangePhrase(days: Int): String = stringResource(
    when (days) {
        1 -> Res.string.magpie_agents_in_today
        30 -> Res.string.magpie_agents_in_30
        else -> Res.string.magpie_agents_in_7
    },
)

@Composable
private fun agentsMetricLabel(metric: AgentsMetric): String = stringResource(
    when (metric) {
        AgentsMetric.Calls -> Res.string.magpie_agents_stat_requests
        AgentsMetric.Tokens -> Res.string.magpie_agents_stat_tokens
        AgentsMetric.Cost -> Res.string.magpie_agents_stat_cost
    },
)

@Composable
private fun agentsSortLabel(sort: AgentsSessionSort): String = stringResource(
    when (sort) {
        AgentsSessionSort.Cost -> Res.string.magpie_agents_sort_cost
        AgentsSessionSort.Recent -> Res.string.magpie_agents_sort_recent
        AgentsSessionSort.Longest -> Res.string.magpie_agents_sort_long
    },
)

@Composable
private fun agentsKeyOrderLabel(order: AgentsKeyOrder): String = stringResource(
    when (order) {
        AgentsKeyOrder.Requests -> Res.string.magpie_agents_stat_requests
        AgentsKeyOrder.RangeCost -> Res.string.magpie_agents_key_range_cost
        AgentsKeyOrder.Today -> Res.string.magpie_agents_key_today
        AgentsKeyOrder.Month -> Res.string.magpie_agents_key_month
        AgentsKeyOrder.AllTime -> Res.string.magpie_agents_key_all_time
        AgentsKeyOrder.Name -> Res.string.magpie_agents_key_name
    },
)
