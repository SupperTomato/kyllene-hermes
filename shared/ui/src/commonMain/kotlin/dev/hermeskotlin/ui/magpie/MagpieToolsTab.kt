package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleSlash
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.ListFilter
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.ToolsCalls
import dev.hermeskotlin.core.magpie.ToolsCatalogFilter
import dev.hermeskotlin.core.magpie.ToolsCatalogItem
import dev.hermeskotlin.core.magpie.ToolsFailure
import dev.hermeskotlin.core.magpie.ToolsHermesServer
import dev.hermeskotlin.core.magpie.ToolsHub
import dev.hermeskotlin.core.magpie.ToolsPeriod
import dev.hermeskotlin.core.magpie.ToolsReply
import dev.hermeskotlin.core.magpie.ToolsSearch
import dev.hermeskotlin.core.magpie.ToolsServer
import dev.hermeskotlin.core.magpie.ToolsServerStatus
import dev.hermeskotlin.core.magpie.ToolsSort
import dev.hermeskotlin.core.magpie.ToolsToolRow
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.toolsFilterCatalog
import dev.hermeskotlin.core.magpie.toolsMonogram
import dev.hermeskotlin.core.magpie.toolsSortedRows
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.fill
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.time.ExperimentalTime

// The Tools tab: the MCP servers Hermes reaches through Magpie, their calls and failures, who called, the tool hub,
// how web search is answered, Hermes's own MCP config and Magpie's featured servers to add. Read-only, as on the
// desktop page: servers and tools are changed in Magpie.

private const val PAGE = 12

/** The Tools tab. */
@Composable
internal fun MagpieToolsTab() {
    var period by rememberSaveable { mutableStateOf(ToolsPeriod.Week) }
    val load = rememberMagpie("tools", mapOf("period" to period.query)) { it.decodeMagpie<ToolsReply>() }
    // A new period keeps the last one's numbers on screen until its own arrive.
    var last by remember { mutableStateOf<ToolsReply?>(null) }
    load.value?.let { last = it }
    MagpieLoaded(load.copy(value = load.value ?: last)) { reply ->
        MagpieToolsView(
            reply = reply,
            period = period,
            onPeriod = { period = it },
            notes = load.notes,
            updating = load.loading || load.value == null,
            onRetry = load.retry,
        )
    }
}

/** The tab drawn from a decoded [reply]: [period] picked with [onPeriod], [notes] the parts Magpie couldn't read. */
@Composable
internal fun MagpieToolsView(
    reply: ToolsReply,
    period: ToolsPeriod = ToolsPeriod.Week,
    onPeriod: (ToolsPeriod) -> Unit = {},
    notes: List<String> = emptyList(),
    updating: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    val words = toolsPeriodWords(period)
    MagpieTabScroll {
        ToolsHeader(reply, period, onPeriod, words, updating)
        if (!reply.hasData) {
            MagpieNotice(
                stringResource(Res.string.magpie_tools_unreadable) + "\n" +
                    notes.joinToString(" · ").ifBlank { stringResource(Res.string.magpie_tools_no_answer) },
                MagpieTone.Warn,
            )
            if (onRetry != null) {
                Button(stringResource(Res.string.magpie_retry), onClick = onRetry, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw)
            }
            return@MagpieTabScroll
        }
        MagpieNotes(notes)
        ToolsStats(reply, words)
        MagpieColumns(
            left = { ToolsCallsCard(reply.calls) },
            right = { ToolsCallersCard(reply, words) },
        )
        ToolsServersCard(reply, words)
        val rows = reply.toolRows
        if (rows.isNotEmpty()) ToolsListCard(rows)
        reply.search?.let { ToolsSearchCard(it, reply.dashboardUrl) }
        MagpieColumns(
            left = { ToolsFailuresCard(reply.failures) },
            right = { ToolsHubCard(reply) },
        )
        ToolsCatalogue(reply)
    }
}

@Composable
private fun toolsPeriodWords(period: ToolsPeriod): String = stringResource(
    when (period) {
        ToolsPeriod.Day -> Res.string.magpie_tools_words_24h
        ToolsPeriod.Week -> Res.string.magpie_tools_words_7d
        ToolsPeriod.Month -> Res.string.magpie_tools_words_30d
    },
)

/** Magpie's dashboard at [url], at its [view] when given. */
private fun toolsMagpieUrl(url: String, view: String?): String =
    if (view == null) url else url.trimEnd('/') + "/?view=" + view

@Composable
private fun ToolsOpenButton(url: String, view: String?, words: String = stringResource(Res.string.magpie_tools_open_in_magpie)) {
    if (url.isBlank()) return
    val uri = LocalUriHandler.current
    Button(
        words,
        onClick = { runCatching { uri.openUri(toolsMagpieUrl(url, view)) } },
        variant = ButtonVariant.Outline,
        size = ButtonSize.Small,
        leadingIcon = Lucide.ExternalLink,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsHeader(reply: ToolsReply, period: ToolsPeriod, onPeriod: (ToolsPeriod) -> Unit, words: String, updating: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MagpieChoices(
                ToolsPeriod.entries,
                period,
                onPeriod,
                label = {
                    stringResource(
                        when (it) {
                            ToolsPeriod.Day -> Res.string.magpie_tools_period_24h
                            ToolsPeriod.Week -> Res.string.magpie_tools_period_7d
                            ToolsPeriod.Month -> Res.string.magpie_tools_period_30d
                        },
                    )
                },
            )
            Spacer(Modifier.weight(1f))
            ToolsOpenButton(reply.dashboardUrl, "library")
        }
        val detail = buildList {
            add(stringResource(Res.string.magpie_tools_detail, words))
            reply.fetchedAt?.let { add(stringResource(Res.string.magpie_updated, magpieAgo(it))) }
            if (updating) add(stringResource(Res.string.magpie_tools_updating))
        }.joinToString(" · ")
        Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    }
}

/** A failure share with a decimal when it's small: "0.4%", "12%". */
private fun toolsFailShare(rate: Double): String = magpiePercent(rate, if (rate > 0 && rate < 0.1) 1 else 0)

/** A median or other time: "<1 ms" for none. */
private fun toolsTime(ms: Double): String = if (ms <= 0) "<1 ms" else magpieDuration(ms)

/** A count of calls in words: "1 call", "12.4K calls". */
@Composable
private fun toolsCalls(n: Long): String =
    pluralStringResource(Res.plurals.magpie_tools_calls, n.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), magpieCount(n))

@Composable
private fun ToolsStats(reply: ToolsReply, words: String) {
    val c = reply.calls
    val hub = reply.hub?.let { stringResource(if (it.on) Res.string.magpie_tools_hub_on_short else Res.string.magpie_tools_hub_off_short) }
    val callsDetail = when {
        c == null -> stringResource(Res.string.magpie_tools_no_statistics)
        else -> listOfNotNull(
            c.change?.let { toolsChange(it) },
            if (c.last.isNotBlank()) stringResource(Res.string.magpie_tools_last_call, magpieAgo(c.last))
            else stringResource(Res.string.magpie_tools_none_in, words),
        ).joinToString(" · ")
    }
    val failTone = when {
        c == null -> MagpieTone.Neutral
        c.failRate > 0.05 -> MagpieTone.Bad
        c.failRate > 0.01 -> MagpieTone.Warn
        else -> MagpieTone.Neutral
    }
    val any = c != null && c.calls > 0
    MagpieStatGrid(
        listOf(
            MagpieStat(
                magpieCount(reply.servers.size),
                stringResource(Res.string.magpie_tools_servers),
                listOfNotNull(stringResource(Res.string.magpie_tools_with_calls, reply.busyServers.size), hub).joinToString(" · "),
            ),
            MagpieStat(c?.let { magpieCount(it.calls) } ?: "—", stringResource(Res.string.magpie_tools_mcp_calls), callsDetail),
            MagpieStat(
                if (any) toolsFailShare(c!!.failRate) else "—",
                stringResource(Res.string.magpie_tools_failed),
                c?.let { toolsCalls(it.failed) },
                failTone,
            ),
            MagpieStat(
                if (any) toolsTime(c!!.p50) else "—",
                stringResource(Res.string.magpie_tools_median_time),
                if (any) stringResource(Res.string.magpie_tools_p95_within, toolsTime(c!!.p95)) else null,
            ),
        ),
    )
}

/** A change against the period before: "+12% vs before", "−5% vs before". */
@Composable
private fun toolsChange(fraction: Double): String {
    val sign = if (fraction >= 0) "+" else "−"
    return stringResource(Res.string.magpie_tools_vs_before, sign + magpiePercent(abs(fraction)))
}

/** When a slot of the calls chart starts: its hour for hourly slots, its date for daily ones, in local time. */
@OptIn(ExperimentalTime::class)
private fun toolsSlotLabel(iso: String, hourly: Boolean): String {
    val at = magpieInstant(iso) ?: return ""
    val m = localMoment(at.toEpochMilliseconds())
    val words = TimeWords.current
    return if (hourly) m.hour.toString().padStart(2, '0') + ":00" else fill(words.monthDay, words.monthsShort[m.month - 1], m.day)
}

@Composable
private fun ToolsCallsCard(c: ToolsCalls?) {
    MagpieCard(title = stringResource(Res.string.magpie_tools_calls_title), subtitle = stringResource(Res.string.magpie_tools_calls_hint)) {
        if (c == null || c.series.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_tools_no_call_statistics))
            return@MagpieCard
        }
        var selected by remember(c) { mutableStateOf<Int?>(null) }
        val okColor = Theme[colors][accent]
        val failColor = Theme[colors][danger]
        val slots = c.slots
        MagpieStackedBars(
            stacks = slots.map { (ok, failed) -> listOf(ok.toDouble(), failed.toDouble()) },
            partColors = listOf(okColor, failColor),
            height = 120.dp,
            selected = selected,
            onSelect = { selected = it },
            description = stringResource(Res.string.magpie_tools_calls_chart),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(toolsSlotLabel(c.starts.firstOrNull().orEmpty(), c.hourly), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Spacer(Modifier.weight(1f))
            Text(toolsSlotLabel(c.starts.lastOrNull().orEmpty(), c.hourly), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        val pick = selected
        if (pick != null && pick in slots.indices) {
            val (ok, failed) = slots[pick]
            Text(
                stringResource(
                    Res.string.magpie_tools_slot,
                    toolsSlotLabel(c.starts.getOrNull(pick).orEmpty(), c.hourly),
                    toolsCalls(ok + failed),
                    magpieCount(failed),
                ),
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MagpieLegend(okColor, stringResource(Res.string.magpie_tools_succeeded))
            MagpieLegend(failColor, stringResource(Res.string.magpie_tools_failed))
        }
    }
}

/** A row of a bar list: the [name] (and a Hermes mark), a bar of [n] against [max], the count and its share of [total]. */
@Composable
private fun ToolsBarRow(name: String, n: Long, max: Long, total: Long, hermes: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    name,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hermes) MagpiePill(stringResource(Res.string.magpie_tools_hermes), MagpieTone.Accent)
            }
            Text(
                magpieCount(n),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][text],
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 44.dp),
            )
            if (total > 0) {
                Text(
                    magpiePercent(n.toDouble() / total),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(36.dp),
                )
            }
        }
        MagpieMeter(if (max > 0) n.toDouble() / max else 0.0, tone = if (hermes) MagpieTone.Accent else MagpieTone.Neutral, height = 5.dp)
    }
}

@Composable
private fun ToolsCallersCard(reply: ToolsReply, words: String) {
    MagpieCard(title = stringResource(Res.string.magpie_tools_callers_title), subtitle = stringResource(Res.string.magpie_tools_callers_hint)) {
        if (reply.agents.isEmpty()) {
            MagpieEmpty(
                if (reply.calls != null) stringResource(Res.string.magpie_tools_no_calls_in, words)
                else stringResource(Res.string.magpie_tools_no_statistics),
            )
            return@MagpieCard
        }
        val max = reply.agents.maxOf { it.calls }
        val total = reply.calls?.calls ?: reply.agents.sumOf { it.calls }
        reply.agents.forEach { ToolsBarRow(it.agent, it.calls, max, total, it.hermesLikely) }
    }
}

/** Two letters for a server or app in a rounded square, tinted by [tone]. */
@Composable
private fun ToolsMonogram(name: String, tone: MagpieTone, size: Dp = 30.dp) {
    Box(Modifier.size(size).background(tone.soft(), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
        Text(
            toolsMonogram(name),
            style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = if (tone == MagpieTone.Neutral) Theme[colors][textSecondary] else tone.color(),
        )
    }
}

private class ToolsWhere(val words: StringResource, val icon: ImageVector, val tone: MagpieTone)

private fun toolsWhere(where: String): ToolsWhere = when (where) {
    ToolsServer.MAGPIE -> ToolsWhere(Res.string.magpie_tools_where_magpie, Lucide.Server, MagpieTone.Accent)
    ToolsServer.LOCAL -> ToolsWhere(Res.string.magpie_tools_where_local, Lucide.Plug, MagpieTone.Neutral)
    else -> ToolsWhere(Res.string.magpie_tools_where_remote, Lucide.Globe, MagpieTone.Neutral)
}

/** Bars of [values] against a shared [peak], so one call never looks like five hundred. */
@Composable
private fun ToolsScaledBars(values: List<Long>, peak: Long, modifier: Modifier = Modifier, height: Dp = 26.dp) {
    if (values.isEmpty()) return
    val fillColor = Theme[colors][accent]
    val stub = Theme[colors][stroke]
    Canvas(modifier.fillMaxWidth().height(height)) {
        val slot = size.width / values.size
        val gap = (slot * 0.25f).coerceIn(1f, 6f)
        val w = (slot - gap).coerceAtLeast(1f)
        values.forEachIndexed { i, v ->
            val h = if (v > 0) (size.height * (v.toFloat() / peak.coerceAtLeast(1))).coerceIn(2f, size.height) else 2f
            drawRoundRect(
                if (v > 0) fillColor else stub,
                topLeft = Offset(i * slot + gap / 2, size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(minOf(w / 2, 3f)),
            )
        }
    }
}

/** A small number with its name over it, for a server's calls, failures and median. */
@Composable
private fun ToolsMiniStat(name: String, value: String, modifier: Modifier = Modifier, sub: String? = null, tone: MagpieTone = MagpieTone.Neutral) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
        Text(
            value,
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
            color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            maxLines = 1,
        )
        if (sub != null) Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToolsServerCard(
    s: ToolsServer,
    hermes: Boolean,
    peak: Long,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val st = s.stats
    val where = toolsWhere(s.where)
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier
            .background(Theme[colors][surface2], shape)
            .border(1.dp, if (expanded) Theme[colors][strokeStrong] else Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (s.tools.isNotEmpty()) Modifier.clickable(role = Role.Button, onClick = onToggle) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ToolsMonogram(s.displayName, if (s.where == ToolsServer.MAGPIE) MagpieTone.Accent else MagpieTone.Neutral)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        s.displayName,
                        style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                        color = Theme[colors][text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (hermes) MagpiePill(stringResource(Res.string.magpie_tools_hermes), MagpieTone.Accent)
                }
                val sub = if (s.title.isNotBlank() && s.title != s.name) s.name
                else listOf(s.transport, s.host).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { stringResource(where.words) }
                Text(sub, style = Theme[typography][code].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when (s.status) {
                ToolsServerStatus.Working -> Unit
                ToolsServerStatus.Failing -> MagpiePill(stringResource(Res.string.magpie_tools_status_failing), MagpieTone.Bad)
                ToolsServerStatus.NotSignedIn -> MagpiePill(stringResource(Res.string.magpie_tools_status_signed_out), MagpieTone.Warn)
                ToolsServerStatus.Off -> MagpiePill(stringResource(Res.string.magpie_tools_status_off))
            }
            if (s.tools.isNotEmpty()) {
                UnstyledIcon(
                    if (expanded) Lucide.ChevronUp else Lucide.ChevronDown,
                    contentDescription = stringResource(if (expanded) Res.string.magpie_tools_hide_tools else Res.string.magpie_tools_show_tools),
                    tint = Theme[colors][textTertiary],
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        ToolsScaledBars(st?.series.orEmpty(), peak)
        val failed = st?.failed ?: 0
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolsMiniStat(stringResource(Res.string.magpie_tools_calls_label), magpieCount(s.calls), Modifier.weight(1f))
            ToolsMiniStat(
                stringResource(Res.string.magpie_tools_failed),
                if (s.calls > 0) toolsFailShare(st?.failRate ?: 0.0) else "—",
                Modifier.weight(1f),
                sub = if (failed > 0) toolsCalls(failed) else stringResource(Res.string.magpie_tools_none),
                tone = if (failed > 0) MagpieTone.Bad else MagpieTone.Neutral,
            )
            ToolsMiniStat(stringResource(Res.string.magpie_tools_median), toolsTime(st?.p50 ?: 0.0), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MagpiePill(stringResource(where.words), where.tone)
            if (s.agentNames.isNotEmpty()) {
                MagpiePill(pluralStringResource(Res.plurals.magpie_tools_direct_in_apps, s.agentNames.size, s.agentNames.size))
            }
            Spacer(Modifier.weight(1f))
            val lastCall = st?.last.orEmpty()
            if (lastCall.isNotBlank()) Text(magpieAgo(lastCall), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
        }
        if (expanded) {
            MagpieDivider()
            s.tools.forEach { tl ->
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(tl.name, style = Theme[typography][code], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val line = buildList {
                        add(toolsCalls(tl.calls))
                        add(stringResource(Res.string.magpie_tools_median_of, toolsTime(tl.p50)))
                        if (tl.failed > 0) add(stringResource(Res.string.magpie_tools_n_failed, magpieCount(tl.failed)))
                    }.joinToString(" · ")
                    Text(line, style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    if (tl.lastError.isNotBlank()) {
                        Text(
                            stringResource(Res.string.magpie_tools_last_failure, tl.lastError),
                            style = Theme[typography][caption],
                            color = Theme[colors][danger],
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else if (s.tools.isNotEmpty()) {
            val names = s.tools.take(3).joinToString(", ") { it.name } + if (s.tools.size > 3) " +${s.tools.size - 3}" else ""
            Text(
                pluralStringResource(Res.plurals.magpie_tools_tools_used, s.tools.size, s.tools.size, names),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How many columns of cards fit [width]: one on a phone, two from 600 dp, [most] from 900 dp. */
private fun toolsColumns(width: Dp, most: Int = 3): Int = when {
    width >= 900.dp -> most
    width >= 600.dp -> 2.coerceAtMost(most)
    else -> 1
}

/**
 * [items] in rows of [columns], each row's cards as tall as its tallest; an item [alone] takes a row of its own
 * (an opened server, whose tools need the width).
 */
@Composable
private fun <T> ToolsGrid(items: List<T>, columns: Int, alone: (T) -> Boolean = { false }, gap: Dp = 10.dp, cell: @Composable (T, Modifier) -> Unit) {
    val rows = buildList {
        var row = mutableListOf<T>()
        items.forEach { item ->
            if (alone(item)) {
                if (row.isNotEmpty()) add(row)
                add(listOf(item))
                row = mutableListOf()
            } else {
                row += item
                if (row.size == columns) {
                    add(row)
                    row = mutableListOf()
                }
            }
        }
        if (row.isNotEmpty()) add(row)
    }
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.forEach { row ->
            val wide = row.size == 1 && alone(row[0])
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { cell(it, Modifier.weight(1f).fillMaxHeight()) }
                if (!wide) repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ToolsServersCard(reply: ToolsReply, words: String) {
    val busy = reply.busyServers
    val idle = reply.idleServers
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    MagpieCard(title = stringResource(Res.string.magpie_tools_servers), subtitle = stringResource(Res.string.magpie_tools_servers_hint)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = toolsColumns(maxWidth, most = if (busy.size == 4) 2 else 3)
            val idleColumns = when {
                maxWidth >= 900.dp -> 4
                maxWidth >= 360.dp -> 2
                else -> 1
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (busy.isEmpty()) {
                    MagpieEmpty(
                        if (reply.servers.isEmpty()) stringResource(Res.string.magpie_tools_no_servers)
                        else stringResource(Res.string.magpie_tools_no_server_calls, words),
                    )
                } else {
                    val peak = reply.serverSeriesPeak
                    ToolsGrid(busy, columns, alone = { it.name == expanded }) { s, mod ->
                        ToolsServerCard(
                            s,
                            hermes = reply.hermesReaches(s),
                            peak = peak,
                            expanded = expanded == s.name,
                            onToggle = { expanded = if (expanded == s.name) null else s.name },
                            modifier = mod,
                        )
                    }
                }
                if (idle.isNotEmpty()) {
                    MagpieDivider()
                    Text(
                        pluralStringResource(
                            if (busy.isNotEmpty()) Res.plurals.magpie_tools_more_idle else Res.plurals.magpie_tools_idle,
                            idle.size,
                            idle.size,
                            words,
                        ),
                        style = Theme[typography][dev.hermeskotlin.designsystem.label],
                        color = Theme[colors][textTertiary],
                    )
                    // Dealt round-robin, so the columns stay even.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(idleColumns) { k ->
                            Column(Modifier.weight(1f)) {
                                idle.filterIndexed { i, _ -> i % idleColumns == k }.forEach { ToolsIdleServer(it, reply.hermesReaches(it)) }
                            }
                        }
                    }
                    if (idle.any { reply.hermesReaches(it) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MagpieDot(MagpieTone.Accent, size = 7.dp)
                            Text(stringResource(Res.string.magpie_tools_hermes_dot), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                        }
                    }
                }
            }
        }
        ToolsLibraryLink()
    }
}

@Composable
private fun ToolsIdleServer(s: ToolsServer, hermes: Boolean) {
    val where = toolsWhere(s.where)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(24.dp).background(where.tone.soft(), RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
            UnstyledIcon(
                where.icon,
                contentDescription = null,
                tint = if (where.tone == MagpieTone.Accent) where.tone.color() else Theme[colors][textTertiary],
                modifier = Modifier.size(13.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(s.displayName, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(
                stringResource(where.words),
                if (s.unused) stringResource(Res.string.magpie_tools_unused_30) else null,
                if (s.signedIn == false) stringResource(Res.string.magpie_tools_status_signed_out) else null,
            ).joinToString(" · ")
            Text(sub, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hermes) MagpieDot(MagpieTone.Accent, size = 7.dp)
    }
}

@Composable
private fun ToolsLibraryLink() {
    val magpie = LocalMagpie.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(Res.string.magpie_tools_library_note),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            modifier = Modifier.weight(1f, fill = false),
        )
        if (magpie != null) ToolsLink(stringResource(Res.string.magpie_tools_open_library)) { magpie.select(MagpieTab.Library) }
    }
}

@Composable
private fun ToolsLink(words: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        words,
        style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
        color = Theme[colors][accent],
        maxLines = 1,
        modifier = modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
    )
}

@Composable
private fun ToolsSearchBox(placeholder: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberTextFieldState()
    val typed = state.text.toString()
    LaunchedEffect(typed) { onChange(typed) }
    TextField(state, modifier, placeholder = placeholder, leadingIcon = Lucide.Search, clearable = true)
}

@Composable
private fun toolsSortLabel(sort: ToolsSort): String = stringResource(
    when (sort) {
        ToolsSort.Calls -> Res.string.magpie_tools_calls_label
        ToolsSort.Failed -> Res.string.magpie_tools_failed
        ToolsSort.Median -> Res.string.magpie_tools_median
        ToolsSort.Last -> Res.string.magpie_tools_last_call_label
    },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsListCard(rows: List<ToolsToolRow>) {
    var sort by rememberSaveable { mutableStateOf(ToolsSort.Calls) }
    var query by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableIntStateOf(PAGE) }
    val list = remember(rows, sort, query) { toolsSortedRows(rows, sort, query) }
    val max = rows.maxOf { it.tool.calls }.coerceAtLeast(1)
    MagpieCard(title = stringResource(Res.string.magpie_tools_tools_title), subtitle = stringResource(Res.string.magpie_tools_tools_hint)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 700.dp
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!wide || rows.size > 8) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!wide) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                UnstyledIcon(Lucide.ArrowDown, contentDescription = stringResource(Res.string.magpie_tools_sort), tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                                MagpieChoices(ToolsSort.entries, sort, { sort = it }, label = { toolsSortLabel(it) })
                            }
                        }
                        if (rows.size > 8) {
                            ToolsSearchBox(
                                stringResource(Res.string.magpie_tools_find_tool),
                                onChange = {
                                    if (it != query) {
                                        query = it
                                        shown = PAGE
                                    }
                                },
                                modifier = if (wide) Modifier.widthIn(max = 280.dp) else Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (wide) ToolsTableHead(sort) { sort = it }
                list.take(shown).forEachIndexed { i, r ->
                    if (i > 0 || wide) MagpieDivider()
                    if (wide) ToolsTableRow(r, max) else ToolsPhoneRow(r, max)
                }
                if (list.isEmpty()) MagpieEmpty(stringResource(Res.string.magpie_tools_nothing_matches, query.trim()))
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (query.isNotBlank()) pluralStringResource(Res.plurals.magpie_tools_tools_match, list.size, list.size)
                        else pluralStringResource(Res.plurals.magpie_tools_tools_with_calls, rows.size, rows.size),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        modifier = Modifier.weight(1f),
                    )
                    if (list.size > shown) {
                        ToolsLink(stringResource(Res.string.magpie_tools_show_more, list.size - shown)) { shown += PAGE * 2 }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolsPhoneRow(r: ToolsToolRow, max: Long) {
    val t = r.tool
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t.name, style = Theme[typography][code], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(magpieCount(t.calls), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        }
        MagpieMeter(t.calls.toDouble() / max, tone = MagpieTone.Accent, height = 4.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val bits = buildList {
                add(r.server)
                add(stringResource(Res.string.magpie_tools_median_of, toolsTime(t.p50)))
                if (t.last.isNotBlank()) add(magpieAgo(t.last))
            }.joinToString(" · ")
            Text(bits, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (t.failed > 0) {
                Text(
                    stringResource(Res.string.magpie_tools_failed_share, magpieCount(t.failed), toolsFailShare(t.failRate)),
                    style = Theme[typography][caption],
                    color = Theme[colors][danger],
                    maxLines = 1,
                )
            }
        }
    }
}

private val TOOLS_COLUMNS = listOf(2.4f, 1.6f, 0.7f, 1.0f, 0.8f, 0.7f, 1.0f)

@Composable
private fun RowScope.ToolsHeadCell(words: String, weight: Float, sort: ToolsSort, by: ToolsSort? = null, end: Boolean = true, onSort: (ToolsSort) -> Unit) {
    Row(
        Modifier.weight(weight).then(if (by != null) Modifier.clickable(role = Role.Button) { onSort(by) } else Modifier),
        horizontalArrangement = if (end) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            words,
            style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.sp),
            color = if (by != null && by == sort) Theme[colors][text] else Theme[colors][textTertiary],
            maxLines = 1,
        )
        if (by != null && by == sort) {
            UnstyledIcon(Lucide.ArrowDown, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.padding(start = 3.dp).size(11.dp))
        }
    }
}

@Composable
private fun ToolsTableHead(sort: ToolsSort, onSort: (ToolsSort) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ToolsHeadCell(stringResource(Res.string.magpie_tools_tool), TOOLS_COLUMNS[0], sort, end = false, onSort = onSort)
        ToolsHeadCell(stringResource(Res.string.magpie_tools_share), TOOLS_COLUMNS[1], sort, end = false, onSort = onSort)
        ToolsHeadCell(stringResource(Res.string.magpie_tools_calls_label), TOOLS_COLUMNS[2], sort, ToolsSort.Calls, onSort = onSort)
        ToolsHeadCell(stringResource(Res.string.magpie_tools_failed), TOOLS_COLUMNS[3], sort, ToolsSort.Failed, onSort = onSort)
        ToolsHeadCell(stringResource(Res.string.magpie_tools_median), TOOLS_COLUMNS[4], sort, ToolsSort.Median, onSort = onSort)
        ToolsHeadCell("95%", TOOLS_COLUMNS[5], sort, onSort = onSort)
        ToolsHeadCell(stringResource(Res.string.magpie_tools_last_call_label), TOOLS_COLUMNS[6], sort, ToolsSort.Last, onSort = onSort)
    }
}

@Composable
private fun ToolsTableRow(r: ToolsToolRow, max: Long) {
    val t = r.tool
    val num = Theme[typography][bodySmall]
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(TOOLS_COLUMNS[0])) {
            Text(t.name, style = Theme[typography][code], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(r.server, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MagpieMeter(t.calls.toDouble() / max, Modifier.weight(TOOLS_COLUMNS[1]), tone = MagpieTone.Accent, height = 5.dp)
        Text(magpieCount(t.calls), style = num.copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], textAlign = TextAlign.End, modifier = Modifier.weight(TOOLS_COLUMNS[2]))
        Text(
            if (t.failed > 0) stringResource(Res.string.magpie_tools_failed_share, magpieCount(t.failed), toolsFailShare(t.failRate)) else "0",
            style = num,
            color = if (t.failed > 0) Theme[colors][danger] else Theme[colors][textTertiary],
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.weight(TOOLS_COLUMNS[3]),
        )
        Text(toolsTime(t.p50), style = num, color = Theme[colors][text], textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(TOOLS_COLUMNS[4]))
        Text(if (t.p95 > 0) magpieDuration(t.p95) else "—", style = num, color = Theme[colors][textTertiary], textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(TOOLS_COLUMNS[5]))
        Text(if (t.last.isNotBlank()) magpieAgo(t.last) else "—", style = num, color = Theme[colors][textTertiary], textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(TOOLS_COLUMNS[6]))
    }
}

/** One step of a flow (an app, the hub, a server): a small name, the [value] and a line under it. */
@Composable
private fun ToolsNode(name: String, value: String, sub: String, modifier: Modifier = Modifier, hub: Boolean = false, mono: Boolean = false) {
    val shape = RoundedCornerShape(11.dp)
    Column(
        modifier
            .background(if (hub) Theme[colors][accentSoft] else Theme[colors][well], shape)
            .border(1.dp, if (hub) Theme[colors][accent].copy(alpha = 0.35f) else Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(name, style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
        Text(
            value,
            style = (if (mono) Theme[typography][code] else Theme[typography][bodySmall]).copy(fontWeight = FontWeight.SemiBold),
            color = Theme[colors][text],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Steps joined by wires: side by side when there's room, one under the other on a phone. */
@Composable
private fun ToolsFlow(on: Boolean, steps: List<@Composable (Modifier) -> Unit>) {
    val wire = if (on) Theme[colors][accent] else Theme[colors][strokeStrong]
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 520.dp) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                steps.forEachIndexed { i, step ->
                    if (i > 0) Box(Modifier.width(16.dp).height(2.dp).background(wire))
                    step(Modifier.weight(1f).fillMaxHeight())
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                steps.forEachIndexed { i, step ->
                    if (i > 0) Box(Modifier.padding(start = 22.dp).width(2.dp).height(10.dp).background(wire))
                    step(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** A line of a facts list: an icon, then the words. */
@Composable
private fun ToolsFact(icon: ImageVector, words: String, tone: MagpieTone = MagpieTone.Accent) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UnstyledIcon(icon, contentDescription = null, tint = tone.color(), modifier = Modifier.padding(top = 2.dp).size(14.dp))
        Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ToolsSearchCard(s: ToolsSearch, url: String) {
    var all by rememberSaveable { mutableStateOf(false) }
    val on = s.apisOn
    val off = s.apisOff
    val apisName = stringResource(Res.string.magpie_tools_search_apis)
    val provider = when (s.mode) {
        "off" -> stringResource(Res.string.magpie_tools_search_off)
        "named" -> s.provider
        else -> stringResource(Res.string.magpie_tools_search_auto, s.auto.ifBlank { stringResource(Res.string.magpie_tools_search_none_can) })
    }
    val order = if (s.apisFirst) listOf(apisName, provider) else listOf(provider, apisName)
    val keyed = on.count { it.key == "set" }
    val mixWords = stringResource(if (s.mix == "all") Res.string.magpie_tools_search_all_at_once else Res.string.magpie_tools_search_in_order)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wideCard = maxWidth >= 560.dp
    MagpieCard(
        title = stringResource(Res.string.magpie_tools_search_title),
        subtitle = stringResource(Res.string.magpie_tools_search_hint),
        trailing = if (wideCard && url.isNotBlank()) ({ ToolsOpenButton(url, "settings") }) else null,
    ) {
        val backend = s.hermes.backend
        val hermesValue = when {
            backend == "magpie" -> stringResource(Res.string.magpie_tools_search_through_magpie)
            backend.isNotBlank() -> stringResource(Res.string.magpie_tools_search_own, backend)
            else -> stringResource(Res.string.magpie_tools_search_default)
        }
        val hermesSub = if (s.hermes.cacheMin > 0) stringResource(Res.string.magpie_tools_search_cache, s.hermes.cacheMin.toInt())
        else stringResource(Res.string.magpie_tools_search_no_cache)
        val hermesName = stringResource(Res.string.magpie_tools_hermes)
        val stepNames = listOf(stringResource(Res.string.magpie_tools_search_first), stringResource(Res.string.magpie_tools_search_then))
        val stepSubs = order.map { step ->
            when {
                step == apisName -> stringResource(Res.string.magpie_tools_search_apis_on, on.size, mixWords)
                s.mode == "named" -> stringResource(Res.string.magpie_tools_search_picked)
                else -> stringResource(Res.string.magpie_tools_search_magpie_picks)
            }
        }
        val steps = buildList<@Composable (Modifier) -> Unit> {
            add { mod -> ToolsNode(hermesName, hermesValue, hermesSub, mod) }
            order.forEachIndexed { i, step -> add { mod -> ToolsNode(stepNames[i], step, stepSubs[i], mod, hub = i == 0) } }
        }
        ToolsFlow(on = true, steps = steps)
        if (backend.isNotBlank() && backend != "magpie") {
            MagpieNotice(stringResource(Res.string.magpie_tools_search_own_notice, backend), MagpieTone.Accent, icon = Lucide.Info)
        }
        s.failed?.let { f ->
            val who = s.provider.ifBlank { stringResource(Res.string.magpie_tools_search_the_provider) }
            val why = f.why + if (f.instead.isNotBlank()) stringResource(Res.string.magpie_tools_search_instead, f.instead) else ""
            MagpieNotice(stringResource(Res.string.magpie_tools_search_failed, who, why), MagpieTone.Warn)
        }
        if (s.unused.isNotBlank()) MagpieNotice(stringResource(Res.string.magpie_tools_search_unused, s.unused), MagpieTone.Warn)
        val facts = listOf(
            stringResource(Res.string.magpie_tools_search_results) to s.count.toString(),
            stringResource(Res.string.magpie_tools_search_reader) to s.reader.ifBlank { stringResource(Res.string.magpie_tools_search_own_fetch) },
            stringResource(Res.string.magpie_tools_search_models_alone) to
                stringResource(if (s.allModels) Res.string.magpie_tools_search_use_magpie else Res.string.magpie_tools_search_use_own),
            stringResource(Res.string.magpie_tools_search_fetch) to stringResource(if (s.fetch) Res.string.magpie_tools_on else Res.string.magpie_tools_off),
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= 700.dp) 4 else 2
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                facts.chunked(perRow).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        row.forEach { (name, value) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(name, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2)
                                Text(value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        MagpieDivider()
        val head = listOfNotNull(
            stringResource(if (s.mix == "all") Res.string.magpie_tools_search_apis_all else Res.string.magpie_tools_search_apis_order),
            stringResource(Res.string.magpie_tools_n_on, on.size),
            if (keyed > 0) stringResource(Res.string.magpie_tools_n_with_key, keyed) else null,
        ).joinToString(" · ")
        Text(head, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
        val list = if (all) on else on.take(8)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cols = if (maxWidth >= 700.dp) 3 else if (maxWidth >= 480.dp) 2 else 1
            val perCol = ((list.size + cols - 1) / cols).coerceAtLeast(1)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(cols) { k ->
                    Column(Modifier.weight(1f)) {
                        list.drop(k * perCol).take(perCol).forEachIndexed { j, api ->
                            ToolsApiRow(k * perCol + j + 1, api.name, api.key, api.ready)
                        }
                    }
                }
            }
        }
        if (on.size > 8) {
            ToolsLink(if (all) stringResource(Res.string.magpie_tools_show_fewer) else stringResource(Res.string.magpie_tools_show_all, on.size)) { all = !all }
        }
        if (off.isNotEmpty()) {
            val keySet = stringResource(Res.string.magpie_tools_key_set_note)
            Column(
                Modifier.fillMaxWidth().background(Theme[colors][well], RoundedCornerShape(9.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(stringResource(Res.string.magpie_tools_off_n, off.size), style = Theme[typography][dev.hermeskotlin.designsystem.label].copy(fontSize = 12.sp), color = Theme[colors][textTertiary])
                Text(
                    off.joinToString(" · ") { it.name + if (it.key == "set") " $keySet" else "" },
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                )
            }
        }
        val foot = listOfNotNull(
            if (s.relays.isNotEmpty()) stringResource(Res.string.magpie_tools_search_relays, s.relays.joinToString(", ")) else null,
            if (s.leftOut > 0) pluralStringResource(Res.plurals.magpie_tools_search_left_out, s.leftOut.toInt(), s.leftOut.toInt()) else null,
        )
        if (foot.isNotEmpty()) Text(foot.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        if (!wideCard) ToolsOpenButton(url, "settings")
    }
    }
}

@Composable
private fun ToolsApiRow(number: Int, name: String, key: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$number.", style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.widthIn(min = 18.dp))
        Text(
            name,
            style = Theme[typography][bodySmall],
            color = if (ready) Theme[colors][text] else Theme[colors][textTertiary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        when (key) {
            "set" -> MagpiePill(stringResource(Res.string.magpie_tools_key_set), MagpieTone.Good)
            "sign-in" -> MagpiePill(stringResource(Res.string.magpie_tools_key_sign_in), MagpieTone.Accent)
            "missing" -> MagpiePill(stringResource(Res.string.magpie_tools_key_missing), MagpieTone.Warn)
            "not needed", "" -> Unit
            else -> MagpiePill(key)
        }
    }
}

@Composable
private fun ToolsFailuresCard(failures: List<ToolsFailure>) {
    MagpieCard(title = stringResource(Res.string.magpie_tools_failures_title), subtitle = stringResource(Res.string.magpie_tools_failures_hint)) {
        if (failures.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnstyledIcon(Lucide.CircleCheck, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.size(16.dp))
                MagpieEmpty(stringResource(Res.string.magpie_tools_no_failures))
            }
            return@MagpieCard
        }
        var open by remember(failures) { mutableStateOf<Int?>(null) }
        Column {
            failures.forEachIndexed { i, f ->
                if (i > 0) MagpieDivider()
                ToolsFailureRow(f, open == i) { open = if (open == i) null else i }
            }
        }
    }
}

@Composable
private fun ToolsFailureRow(f: ToolsFailure, expanded: Boolean, onToggle: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).padding(vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            UnstyledIcon(Lucide.CircleAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(14.dp))
            Text(
                "${f.server} › ${f.tool}",
                style = Theme[typography][code].copy(fontSize = 12.sp),
                color = Theme[colors][text],
                maxLines = if (expanded) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (f.t.isNotBlank()) Text(magpieAgo(f.t), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            UnstyledIcon(
                if (expanded) Lucide.ChevronUp else Lucide.ChevronDown,
                contentDescription = stringResource(if (expanded) Res.string.magpie_tools_hide_error else Res.string.magpie_tools_show_error),
                tint = Theme[colors][textTertiary],
                modifier = Modifier.size(14.dp),
            )
        }
        Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (f.count > 1) MagpiePill("×${f.count}", MagpieTone.Bad)
            if (f.hermesLikely) MagpiePill(stringResource(Res.string.magpie_tools_hermes), MagpieTone.Accent)
            Text(
                f.error,
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(top = 1.dp),
            )
        }
        if (expanded && f.agents.isNotEmpty()) {
            val by = stringResource(Res.string.magpie_tools_called_by, f.agents.joinToString(", ")) +
                (f.ms?.let { " · " + stringResource(Res.string.magpie_tools_failed_after, magpieDuration(it)) } ?: "")
            Text(by, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.padding(start = 20.dp))
        }
    }
}

@Composable
private fun ToolsHubCard(reply: ToolsReply) {
    val hub = reply.hub
    MagpieCard(title = stringResource(Res.string.magpie_tools_hub_title), subtitle = stringResource(Res.string.magpie_tools_hub_hint)) {
        if (hub == null) {
            MagpieEmpty(stringResource(Res.string.magpie_tools_hub_unknown))
        } else {
            ToolsHubFlow(hub, reply)
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                ToolsFact(
                    if (hub.on) Lucide.CircleCheck else Lucide.CircleSlash,
                    stringResource(if (hub.on) Res.string.magpie_tools_hub_fact_on else Res.string.magpie_tools_hub_fact_off),
                    if (hub.on) MagpieTone.Accent else MagpieTone.Neutral,
                )
                if (hub.onDemandOver > 0) ToolsFact(Lucide.ListFilter, stringResource(Res.string.magpie_tools_hub_fact_on_demand, hub.onDemandOver.toInt()))
                ToolsFact(
                    if (hub.code) Lucide.Code else Lucide.CircleSlash,
                    stringResource(if (hub.code) Res.string.magpie_tools_hub_fact_code_on else Res.string.magpie_tools_hub_fact_code_off),
                    if (hub.code) MagpieTone.Accent else MagpieTone.Neutral,
                )
                if (hub.findsItself.isNotEmpty()) ToolsFact(Lucide.Search, stringResource(Res.string.magpie_tools_hub_fact_apps, hub.findsItself.joinToString(", ")))
            }
        }
        MagpieDivider()
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.magpie_tools_hermes_own), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
            Text(stringResource(Res.string.magpie_tools_hermes_own_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (reply.hermes.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_tools_hermes_none))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { reply.hermes.forEach { ToolsHermesRow(it) } }
        }
    }
}

@Composable
private fun ToolsHubFlow(hub: ToolsHub, reply: ToolsReply) {
    val apps = hub.findsItself
    val state = when {
        !hub.on -> stringResource(Res.string.magpie_tools_off)
        hub.code -> stringResource(Res.string.magpie_tools_hub_on_code)
        else -> stringResource(Res.string.magpie_tools_on)
    }
    val appsName = stringResource(Res.string.magpie_tools_apps)
    val appsValue = if (hub.hermesUses) stringResource(Res.string.magpie_tools_hermes) else apps.firstOrNull() ?: stringResource(Res.string.magpie_tools_your_apps)
    val appsSub = if (apps.isNotEmpty()) stringResource(Res.string.magpie_tools_find_alone, apps.size) else stringResource(Res.string.magpie_tools_add_one_entry)
    val hubName = stringResource(Res.string.magpie_tools_hub)
    val serversName = stringResource(Res.string.magpie_tools_servers)
    val builtIn = stringResource(Res.string.magpie_tools_built_in, reply.builtInCount)
    ToolsFlow(
        on = hub.on,
        steps = listOf(
            { mod -> ToolsNode(appsName, appsValue, appsSub, mod) },
            { mod -> ToolsNode(hubName, hub.path.ifBlank { "/mcp/magpie/hub/" }, state, mod, hub = true, mono = true) },
            { mod -> ToolsNode(serversName, magpieCount(reply.servers.size), builtIn, mod) },
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsHermesRow(h: ToolsHermesServer) {
    val viaTone = if (h.via == "magpie") MagpieTone.Accent else MagpieTone.Neutral
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, Theme[colors][stroke], RoundedCornerShape(10.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ToolsMonogram(h.name, if (h.enabled) viaTone else MagpieTone.Neutral)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    h.name,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                    color = if (h.enabled) Theme[colors][text] else Theme[colors][textTertiary],
                )
                MagpiePill(
                    stringResource(
                        when {
                            h.hub -> Res.string.magpie_tools_via_hub
                            h.via == "magpie" -> Res.string.magpie_tools_via_magpie
                            h.via == "remote" -> Res.string.magpie_tools_via_remote
                            else -> Res.string.magpie_tools_via_local
                        },
                    ),
                    viaTone,
                )
                if (!h.enabled) MagpiePill(stringResource(Res.string.magpie_tools_off))
            }
            val include = h.include
            val line = listOfNotNull(
                h.transport.takeIf { it.isNotBlank() },
                when {
                    include != null -> pluralStringResource(Res.plurals.magpie_tools_only_allowed, include.size, include.size)
                    h.hub -> stringResource(Res.string.magpie_tools_every_hub_tool)
                    else -> null
                },
                if (h.exclude > 0) stringResource(Res.string.magpie_tools_n_blocked, h.exclude.toInt()) else null,
            ).joinToString(" · ")
            if (line.isNotBlank()) Text(line, style = Theme[typography][caption], color = Theme[colors][textTertiary])
            if (!include.isNullOrEmpty()) {
                Text(
                    include.take(8).joinToString(", ") + if (include.size > 8) " +${include.size - 8}" else "",
                    style = Theme[typography][code].copy(fontSize = 12.sp),
                    color = Theme[colors][textTertiary],
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsCatalogue(reply: ToolsReply) {
    var filter by rememberSaveable { mutableStateOf(ToolsCatalogFilter.NotAdded) }
    var query by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableIntStateOf(PAGE) }
    val all = reply.catalog
    val list = remember(all, filter, query) { toolsFilterCatalog(all, filter, query) }
    MagpieSectionTitle(stringResource(Res.string.magpie_tools_catalog_title)) {
        ToolsOpenButton(reply.dashboardUrl, "library", stringResource(Res.string.magpie_tools_add_in_magpie))
    }
    val detail = stringResource(Res.string.magpie_tools_catalog_detail, all.count { it.added }, all.size) +
        if (reply.catalogTotal > 0) " · " + stringResource(Res.string.magpie_tools_catalog_market, magpieCount(reply.catalogTotal)) else ""
    Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ToolsSearchBox(
            stringResource(Res.string.magpie_tools_search_servers),
            onChange = {
                if (it != query) {
                    query = it
                    shown = PAGE
                }
            },
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        )
        MagpieChoices(
            ToolsCatalogFilter.entries,
            filter,
            {
                filter = it
                shown = PAGE
            },
            label = {
                stringResource(
                    when (it) {
                        ToolsCatalogFilter.NotAdded -> Res.string.magpie_tools_filter_new
                        ToolsCatalogFilter.All -> Res.string.magpie_tools_filter_all
                        ToolsCatalogFilter.Added -> Res.string.magpie_tools_filter_added
                    },
                )
            },
        )
    }
    if (list.isEmpty()) {
        MagpieEmpty(
            when {
                query.isNotBlank() -> stringResource(Res.string.magpie_tools_nothing_matches, query.trim())
                filter == ToolsCatalogFilter.Added -> stringResource(Res.string.magpie_tools_none_added)
                else -> stringResource(Res.string.magpie_tools_all_added)
            },
        )
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = toolsColumns(maxWidth)
        ToolsGrid(list.take(shown), columns) { c, mod -> ToolsCatalogCard(c, mod, even = columns > 1) }
    }
    if (list.size > shown) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ToolsLink(stringResource(Res.string.magpie_tools_show_more, list.size - shown)) { shown += PAGE * 2 }
        }
    }
}

@Composable
private fun ToolsCatalogCard(c: ToolsCatalogItem, modifier: Modifier = Modifier, even: Boolean = false) {
    val uri = LocalUriHandler.current
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val maker = c.makerShown
    Column(
        modifier
            .glass(shape)
            .border(1.dp, if (c.added) Theme[colors][success].copy(alpha = 0.4f) else Theme[colors][stroke], shape)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            ToolsMonogram(
                c.title,
                when {
                    c.added -> MagpieTone.Good
                    c.kind.contains("magpie", ignoreCase = true) -> MagpieTone.Accent
                    else -> MagpieTone.Neutral
                },
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    c.title,
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
                    color = Theme[colors][text],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(maker ?: c.kind, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (c.added) MagpiePill(stringResource(Res.string.magpie_tools_added), MagpieTone.Good)
        }
        Text(
            c.description.ifBlank { stringResource(Res.string.magpie_tools_no_description) },
            style = Theme[typography][bodySmall],
            color = Theme[colors][textSecondary],
            maxLines = 3,
            // Side by side, cards keep one height; alone, a card is as tall as its words.
            minLines = if (even) 3 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (maker != null && c.kind.isNotBlank()) MagpiePill(c.kind)
            if (c.needsKey) MagpiePill(stringResource(Res.string.magpie_tools_needs_key), MagpieTone.Warn)
            Spacer(Modifier.weight(1f))
            if (c.users > 0) {
                Text(stringResource(Res.string.magpie_tools_users, magpieCount(c.users)), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
            if (c.homepage.isNotBlank()) {
                val open = stringResource(Res.string.magpie_tools_open_homepage, c.title)
                Box(
                    Modifier.size(28.dp).clip(CircleShape).clickable(role = Role.Button) { runCatching { uri.openUri(c.homepage) } },
                    contentAlignment = Alignment.Center,
                ) {
                    UnstyledIcon(Lucide.ExternalLink, contentDescription = open, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}
