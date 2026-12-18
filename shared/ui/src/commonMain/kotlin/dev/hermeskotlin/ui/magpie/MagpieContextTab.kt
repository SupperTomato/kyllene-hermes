package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.CONTEXT_OTHER
import dev.hermeskotlin.core.magpie.ContextAgent
import dev.hermeskotlin.core.magpie.ContextGrade
import dev.hermeskotlin.core.magpie.ContextReply
import dev.hermeskotlin.core.magpie.ContextSession
import dev.hermeskotlin.core.magpie.ContextSort
import dev.hermeskotlin.core.magpie.ContextTag
import dev.hermeskotlin.core.magpie.ContextWho
import dev.hermeskotlin.core.magpie.contextGrade
import dev.hermeskotlin.core.magpie.contextMine
import dev.hermeskotlin.core.magpie.contextParts
import dev.hermeskotlin.core.magpie.contextSessions
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val DAYS = listOf(1, 7, 30)

/** The Context tab: how big prompts get, how fast sessions grow, how full the window gets, per agent and session. */
@Composable
internal fun MagpieContextTab() {
    var days by rememberSaveable { mutableStateOf(7) }
    val load = trafficKeep(rememberMagpie("context", mapOf("days" to "$days")) { it.decodeMagpie<ContextReply>() })
    MagpieLoaded(load) { reply ->
        MagpieContextView(reply, days = days, onDays = { days = it }, notes = load.notes, fetchedAt = load.fetchedAt)
    }
}

/** The Context tab drawn from its reply. */
@Composable
internal fun MagpieContextView(
    reply: ContextReply,
    days: Int = reply.days,
    onDays: (Int) -> Unit = {},
    notes: List<String> = emptyList(),
    fetchedAt: String? = null,
) {
    MagpieTabScroll {
        Intro(days, onDays, fetchedAt)
        if (reply.agents.isEmpty()) {
            MagpieCard(title = stringResource(Res.string.magpie_context_none)) {
                Text(
                    notes.joinToString(" · ").ifEmpty { stringResource(Res.string.magpie_context_none_detail) },
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
            }
            return@MagpieTabScroll
        }
        MagpieNotes(notes)
        val mine = reply.mine
        HermesCard(reply, mine)
        MagpieSectionTitle(stringResource(Res.string.magpie_context_by_agent))
        Text(stringResource(Res.string.magpie_context_by_agent_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 12.dp))
        TrafficGrid(reply.agents, minWidth = 300.dp, maxPerRow = 3, spacing = 12.dp, rowSpacing = 12.dp) { agent, modifier ->
            AgentCard(agent, hermes = agent.agent == reply.hermes.agent && mine.isNotEmpty(), modifier = modifier)
        }
        Sessions(reply, hasHermes = mine.isNotEmpty())
    }
}

@Composable
private fun Intro(days: Int, onDays: (Int) -> Unit, fetchedAt: String?) {
    var why by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MagpieChoices(DAYS, days, onDays, {
                if (it == 1) stringResource(Res.string.magpie_context_today) else stringResource(Res.string.magpie_context_days, it)
            }, Modifier.weight(1f))
            MagpieUpdated(fetchedAt)
        }
        Text(stringResource(Res.string.magpie_context_intro), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        Row(
            Modifier.clickable { why = !why }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            UnstyledIcon(Lucide.Info, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(14.dp))
            Text(stringResource(Res.string.magpie_context_why_title), style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = Theme[colors][accent])
        }
        if (why) MagpieNotice(stringResource(Res.string.magpie_context_why), MagpieTone.Accent, icon = Lucide.Info)
    }
}

// Names and colours.

@Composable
private fun agentName(id: String): String = when (id) {
    "scripts" -> stringResource(Res.string.magpie_context_agent_scripts)
    "claude" -> "Claude Code"
    "codex" -> "Codex"
    "pi" -> "Pi"
    "opencode" -> "OpenCode"
    "gemini" -> "Gemini CLI"
    "" -> stringResource(Res.string.magpie_context_agent_unnamed)
    else -> id
}

private val PART_NAMES: Map<String, StringResource> = mapOf(
    "system" to Res.string.magpie_context_part_system,
    "tools" to Res.string.magpie_context_part_tools,
    "skills" to Res.string.magpie_context_part_skills,
    "memory" to Res.string.magpie_context_part_memory,
    "files" to Res.string.magpie_context_part_files,
    "results" to Res.string.magpie_context_part_results,
    "chat" to Res.string.magpie_context_part_chat,
    "upstream" to Res.string.magpie_context_part_upstream,
    CONTEXT_OTHER to Res.string.magpie_context_part_other,
)

private val PART_COLORS: Map<String, Int> = mapOf(
    "system" to 0, "tools" to 4, "skills" to 6, "memory" to 7, "files" to 2, "results" to 3, "chat" to 5,
)

@Composable
private fun partColor(kind: String): Color = PART_COLORS[kind]?.let { magpieSeriesColor(it) } ?: Theme[colors][textMuted].copy(alpha = 0.6f)

/** Plain accent below 75% of the window, a warning from it, a problem from 90%. */
private fun fillTone(fill: Double?): MagpieTone = when {
    fill == null -> MagpieTone.Neutral
    fill >= 0.9 -> MagpieTone.Bad
    fill >= 0.75 -> MagpieTone.Warn
    else -> MagpieTone.Accent
}

/** A good score stays the plain accent: it says nothing about how full a session got. */
private fun gradeTone(grade: ContextGrade): MagpieTone = when (grade) {
    ContextGrade.Excellent, ContextGrade.Good -> MagpieTone.Accent
    ContextGrade.Fair -> MagpieTone.Warn
    ContextGrade.NeedsCare -> MagpieTone.Bad
}

@Composable
private fun gradeName(grade: ContextGrade): String = stringResource(
    when (grade) {
        ContextGrade.Excellent -> Res.string.magpie_context_grade_excellent
        ContextGrade.Good -> Res.string.magpie_context_grade_good
        ContextGrade.Fair -> Res.string.magpie_context_grade_fair
        ContextGrade.NeedsCare -> Res.string.magpie_context_grade_care
    },
)

private fun tokens(value: Double): String = magpieCount(value.toLong())

@Composable
private fun sessionTitle(s: ContextSession): String =
    s.hermes?.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.magpie_context_session_of, agentName(s.agent))

// Hermes's chats.

@Composable
private fun HermesCard(reply: ContextReply, mine: List<ContextSession>) {
    if (mine.isEmpty()) {
        MagpieNotice(
            stringResource(Res.string.magpie_context_no_hermes, reply.totalSessions),
            MagpieTone.Warn,
            icon = Lucide.Search,
        )
        return
    }
    val agent = reply.hermesAgent
    val sum = contextMine(mine)
    val biggest = sum.biggest
    MagpieCard(
        title = stringResource(Res.string.magpie_context_hermes_title),
        subtitle = stringResource(Res.string.magpie_context_hermes_hint, agentName(reply.hermes.agent)),
        trailing = agent?.let {
            {
                val grade = contextGrade(it.score)
                MagpiePill(stringResource(Res.string.magpie_context_score, it.score), gradeTone(grade))
            }
        },
    ) {
        val facts = listOf(
            Triple(stringResource(Res.string.magpie_context_chats_seen), reply.hermes.chats.toString(), pluralStringResource(Res.plurals.magpie_context_n_sessions, mine.size, mine.size)),
            Triple(
                stringResource(Res.string.magpie_context_biggest),
                biggest?.let { tokens(it.peak) } ?: "—",
                biggest?.let { b -> if (b.window > 0) stringResource(Res.string.magpie_context_of_window, magpiePercent(b.fill), tokens(b.window)) else sessionTitle(b) }.orEmpty(),
            ),
            Triple(stringResource(Res.string.magpie_context_per_request), "+" + tokens(sum.growth), stringResource(Res.string.magpie_context_median_growth)),
            Triple(
                stringResource(Res.string.magpie_context_compactions),
                sum.compacts.toString(),
                stringResource(if (sum.compacts > 0) Res.string.magpie_context_compacted else Res.string.magpie_context_none_needed),
            ),
            Triple(stringResource(Res.string.magpie_context_from_cache), sum.cache?.let { magpiePercent(it) } ?: "—", stringResource(Res.string.magpie_context_of_the_prompt)),
        )
        TrafficGrid(facts, minWidth = 120.dp, maxPerRow = 5, rowSpacing = 12.dp) { (name, value, sub), modifier ->
            TrafficFact(name, value, modifier, sub = sub, tone = if (name == facts[1].first && (biggest?.fill ?: 0.0) >= 0.75) MagpieTone.Warn else MagpieTone.Neutral)
        }
        SessionList(mine.take(6))
    }
}

// The agents.

@Composable
private fun AgentCard(a: ContextAgent, hermes: Boolean, modifier: Modifier) {
    val grade = contextGrade(a.score)
    var explained by remember(a) { mutableStateOf<ContextTag?>(null) }
    MagpieCard(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(agentName(a.agent), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (hermes) MagpiePill("Hermes", MagpieTone.Accent)
                }
                Text(
                    stringResource(Res.string.magpie_context_sessions_requests, a.sessions, magpieCount(a.requests)),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                )
                if (a.scores.isNotEmpty()) {
                    Text(
                        a.scores.map { "${scoreName(it.key)} ${it.points}/${it.most}" }.joinToString(" · "),
                        style = Theme[typography][caption].copy(fontSize = 12.sp),
                        color = Theme[colors][textTertiary],
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Gauge(a.score, gradeName(grade), gradeTone(grade))
        }
        TrafficGrid(
            listOf(
                Triple(stringResource(Res.string.magpie_context_typical), tokens(a.median), "p90 " + tokens(a.p90)),
                Triple(stringResource(Res.string.magpie_context_fixed_start), tokens(a.baseline), stringResource(Res.string.magpie_context_system_tools)),
                Triple(stringResource(Res.string.magpie_context_growth), "+" + tokens(a.growth), stringResource(Res.string.magpie_context_per_request_lower)),
                Triple(stringResource(Res.string.magpie_context_cache), a.cache?.let { magpiePercent(it) } ?: "—", pluralStringResource(Res.plurals.magpie_context_n_compactions, a.compacts, a.compacts)),
            ),
            minWidth = 110.dp,
            maxPerRow = 2,
            rowSpacing = 10.dp,
        ) { (name, value, sub), m -> TrafficFact(name, value, m, sub = sub) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text(stringResource(Res.string.magpie_context_fullest), style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
                val fill = a.peakFill
                Text(
                    if (fill != null) stringResource(Res.string.magpie_context_fill_of, magpiePercent(fill), tokens(a.window)) else "—",
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                    color = fillTone(fill).color(),
                )
            }
            MagpieMeter(a.peakFill ?: 0.0, tone = fillTone(a.peakFill), height = 5.dp)
        }
        if (a.shares.isNotEmpty()) Parts(a.shares.toList(), percent = true)
        if (a.tags.isNotEmpty()) {
            TrafficLegendRow {
                a.tags.forEach { t ->
                    val tone = when (t.tone) {
                        "good" -> MagpieTone.Good
                        "warn" -> MagpieTone.Warn
                        "bad" -> MagpieTone.Bad
                        else -> MagpieTone.Neutral
                    }
                    MagpiePill(tagName(t.key), tone, Modifier.clickable { explained = if (explained == t) null else t })
                }
            }
            explained?.let { Text(tagWhy(it), style = Theme[typography][caption], color = Theme[colors][textSecondary]) }
        }
    }
}

@Composable
private fun scoreName(key: String): String = when (key) {
    "cache" -> stringResource(Res.string.magpie_context_score_cache)
    "lean" -> stringResource(Res.string.magpie_context_score_lean)
    "pace" -> stringResource(Res.string.magpie_context_score_pace)
    "reliable" -> stringResource(Res.string.magpie_context_score_reliable)
    else -> key
}

@Composable
private fun tagName(key: String): String = when (key) {
    "cache-friendly" -> stringResource(Res.string.magpie_context_tag_cache_friendly)
    "cache-misses" -> stringResource(Res.string.magpie_context_tag_cache_misses)
    "lean" -> stringResource(Res.string.magpie_context_tag_lean)
    "heavy-start" -> stringResource(Res.string.magpie_context_tag_heavy_start)
    "mcp-heavy" -> stringResource(Res.string.magpie_context_tag_mcp_heavy)
    "tool-heavy" -> stringResource(Res.string.magpie_context_tag_tool_heavy)
    "file-reader" -> stringResource(Res.string.magpie_context_tag_file_reader)
    "memory-heavy" -> stringResource(Res.string.magpie_context_tag_memory_heavy)
    "fills-fast" -> stringResource(Res.string.magpie_context_tag_fills_fast)
    "near-full" -> stringResource(Res.string.magpie_context_tag_near_full)
    "compacts" -> stringResource(Res.string.magpie_context_tag_compacts)
    "steady" -> stringResource(Res.string.magpie_context_tag_steady)
    "flaky" -> stringResource(Res.string.magpie_context_tag_flaky)
    else -> key
}

@Composable
private fun tagWhy(t: ContextTag): String {
    val pct = magpiePercent(t.value)
    val tok = tokens(t.value)
    return when (t.key) {
        "cache-friendly" -> stringResource(Res.string.magpie_context_why_cache_friendly, pct)
        "cache-misses" -> stringResource(Res.string.magpie_context_why_cache_misses, pct)
        "lean" -> stringResource(Res.string.magpie_context_why_lean, tok)
        "heavy-start" -> stringResource(Res.string.magpie_context_why_heavy_start, tok)
        "mcp-heavy" -> stringResource(Res.string.magpie_context_why_mcp_heavy, tok)
        "tool-heavy" -> stringResource(Res.string.magpie_context_why_tool_heavy, pct)
        "file-reader" -> stringResource(Res.string.magpie_context_why_file_reader, pct)
        "memory-heavy" -> stringResource(Res.string.magpie_context_why_memory_heavy, pct)
        "fills-fast" -> stringResource(Res.string.magpie_context_why_fills_fast, tok)
        "near-full" -> stringResource(Res.string.magpie_context_why_near_full, pct)
        "compacts" -> stringResource(Res.string.magpie_context_why_compacts, t.value.toLong().toString())
        "steady" -> stringResource(Res.string.magpie_context_why_steady)
        "flaky" -> stringResource(Res.string.magpie_context_why_flaky, pct)
        else -> t.key
    }
}

/** Magpie's score out of 100 as a ring, its grade under it. */
@Composable
private fun Gauge(score: Int, grade: String, tone: MagpieTone) {
    val track = Theme[colors][well]
    val fill = tone.color()
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.size(58.dp).semantics(mergeDescendants = true) { contentDescription = "$score / 100, $grade" }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(58.dp)) {
                val w = 6.dp.toPx()
                val arc = Size(size.width - w, size.height - w)
                val tl = Offset(w / 2, w / 2)
                drawArc(track, 135f, 270f, false, topLeft = tl, size = arc, style = Stroke(w, cap = StrokeCap.Round))
                val sweep = 270f * (score.coerceIn(0, 100) / 100f)
                if (sweep > 0) drawArc(fill, 135f, sweep, false, topLeft = tl, size = arc, style = Stroke(w, cap = StrokeCap.Round))
            }
            Text(score.toString(), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp), color = Theme[colors][text])
        }
        Text(grade, style = Theme[typography][caption].copy(fontSize = 12.sp), color = fill, maxLines = 1)
    }
}

/** A share bar with a one-line legend; parts under 2% fold into "Other". [percent]: values are shares, else tokens. */
@Composable
private fun Parts(items: List<Pair<String, Double>>, percent: Boolean) {
    val parts = contextParts(items)
    if (parts.isEmpty()) return
    val partColors = parts.map { partColor(it.first) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MagpieShareBar(parts.map { it.second }, partColors, height = 8.dp)
        TrafficLegendRow {
            parts.forEachIndexed { i, (kind, value, share) ->
                MagpieLegend(
                    partColors[i],
                    PART_NAMES[kind]?.let { stringResource(it) } ?: kind,
                    value = if (percent) magpiePercent(share) else tokens(value) + " · " + magpiePercent(share),
                )
            }
        }
    }
}

// The sessions.

@Composable
private fun Sessions(reply: ContextReply, hasHermes: Boolean) {
    var who by rememberSaveable { mutableStateOf(if (hasHermes) ContextWho.Others else ContextWho.All) }
    var sort by rememberSaveable { mutableStateOf(ContextSort.Biggest) }
    val list = contextSessions(reply.sessions, who, sort)
    MagpieCard(
        title = stringResource(Res.string.magpie_context_sessions),
        subtitle = stringResource(Res.string.magpie_context_sessions_hint, reply.sessions.size, reply.totalSessions.coerceAtLeast(reply.sessions.size)),
    ) {
        TrafficControls {
            MagpieChoices(ContextWho.entries, who, { who = it }, {
                stringResource(
                    when (it) {
                        ContextWho.All -> Res.string.magpie_context_who_all
                        ContextWho.Hermes -> Res.string.magpie_context_who_hermes
                        ContextWho.Others -> Res.string.magpie_context_who_others
                    },
                )
            })
            MagpieChoices(ContextSort.entries, sort, { sort = it }, {
                stringResource(
                    when (it) {
                        ContextSort.Biggest -> Res.string.magpie_context_sort_biggest
                        ContextSort.Growing -> Res.string.magpie_context_sort_growing
                        ContextSort.Latest -> Res.string.magpie_context_sort_latest
                    },
                )
            })
        }
        if (list.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_context_no_match))
        } else {
            SessionList(list)
        }
        Text(stringResource(Res.string.magpie_context_fill_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

/** Sessions one under the other; their prompt curve beside each where there's room. */
@Composable
private fun SessionList(list: List<ContextSession>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 560.dp
        Column {
            list.forEachIndexed { i, s ->
                if (i > 0) MagpieDivider()
                SessionRow(s, wide)
            }
        }
    }
}

@Composable
private fun SessionRow(s: ContextSession, wide: Boolean) {
    var open by remember(s.id) { mutableStateOf(false) }
    val tone = fillTone(s.fill)
    val sub = listOfNotNull(
        if (s.hermes == null) agentName(s.agent) else null,
        s.modelLabel.takeIf { it.isNotBlank() },
        stringResource(Res.string.magpie_context_n_requests, magpieCount(s.requests)),
        if (s.compacts > 0) pluralStringResource(Res.plurals.magpie_context_n_compactions, s.compacts, s.compacts) else null,
        s.last.takeIf { it.isNotBlank() }?.let { magpieAgo(it) },
    ).joinToString(" · ")
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UnstyledIcon(
                if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = Theme[colors][textTertiary],
                modifier = Modifier.size(14.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sessionTitle(s), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (s.hermes != null) MagpiePill("Hermes", MagpieTone.Accent)
                }
                Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (wide && s.curve.size >= 2) Curve(s.curve, s.window, tone.color(), Modifier.width(140.dp))
            Column(Modifier.widthIn(min = 64.dp), horizontalAlignment = Alignment.End) {
                Text(
                    s.fill?.let { stringResource(Res.string.magpie_context_full, magpiePercent(it)) } ?: tokens(s.peak),
                    style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                    color = if (s.fill == null) Theme[colors][text] else tone.color(),
                    maxLines = 1,
                    textAlign = TextAlign.End,
                )
                Text(stringResource(Res.string.magpie_context_growth_per_req, tokens(s.growth)), style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
            }
        }
        if (open) {
            Column(
                Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TrafficGrid(
                    listOf(
                        Triple(stringResource(Res.string.magpie_context_peak), tokens(s.peak), if (s.window > 0) stringResource(Res.string.magpie_context_of_a_window, tokens(s.window)) else stringResource(Res.string.magpie_context_window_unknown)),
                        Triple(stringResource(Res.string.magpie_context_latest), tokens(s.latest), stringResource(Res.string.magpie_context_last_request)),
                        Triple(stringResource(Res.string.magpie_context_per_request), "+" + tokens(s.growth), stringResource(Res.string.magpie_context_median_growth)),
                        Triple(stringResource(Res.string.magpie_context_from_cache), s.cache?.let { magpiePercent(it) } ?: "—", stringResource(Res.string.magpie_context_of_its_prompts)),
                    ),
                    minWidth = 110.dp,
                    maxPerRow = 4,
                    rowSpacing = 10.dp,
                ) { (name, value, sub2), m -> TrafficFact(name, value, m, sub = sub2) }
                if (s.curve.size >= 2) Curve(s.curve, s.window, tone.color(), Modifier.fillMaxWidth(), height = 56.dp)
                val held = s.partList
                if (held.isNotEmpty()) {
                    Text(stringResource(Res.string.magpie_context_latest_held), style = Theme[typography][caption].copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][textTertiary])
                    Parts(held, percent = false)
                }
            }
        }
    }
}

/** Prompt size request by request, as an area; the dashed line is 75% of the [window] when it's known. */
@Composable
private fun Curve(values: List<Double>, window: Double, color: Color, modifier: Modifier, height: Dp = 26.dp) {
    if (values.size < 2) return
    val dash = Theme[colors][textTertiary]
    Canvas(modifier.height(height)) {
        val top = maxOf(values.max(), window).takeIf { it > 0 } ?: 1.0
        val step = size.width / (values.size - 1)
        val yOf = { v: Double -> size.height - (v / top).toFloat() * (size.height - 2f) - 1f }
        val line = Path()
        values.forEachIndexed { i, v -> if (i == 0) line.moveTo(0f, yOf(v)) else line.lineTo(i * step, yOf(v)) }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, color.copy(alpha = 0.16f))
        drawPath(line, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        if (window > 0) {
            val y = yOf(window * 0.75)
            drawLine(dash, Offset(0f, y), Offset(size.width, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
        }
    }
}
