package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.magpie.MagpieVoiceBurn
import dev.hermeskotlin.core.magpie.MagpieVoiceFilter
import dev.hermeskotlin.core.magpie.MagpieVoiceHermes
import dev.hermeskotlin.core.magpie.MagpieVoiceModel
import dev.hermeskotlin.core.magpie.MagpieVoiceProvider
import dev.hermeskotlin.core.magpie.MagpieVoiceReply
import dev.hermeskotlin.core.magpie.MagpieVoiceRequests
import dev.hermeskotlin.core.magpie.MagpieVoiceStatus
import dev.hermeskotlin.core.magpie.MagpieVoiceWho
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.core.magpie.magpieVoiceAny
import dev.hermeskotlin.core.magpie.magpieVoiceBurn
import dev.hermeskotlin.core.magpie.magpieVoiceChart
import dev.hermeskotlin.core.magpie.magpieVoiceDefaultWho
import dev.hermeskotlin.core.magpie.magpieVoiceGroups
import dev.hermeskotlin.core.magpie.magpieVoiceMatching
import dev.hermeskotlin.core.magpie.magpieVoiceMillis
import dev.hermeskotlin.core.magpie.magpieVoiceNextReset
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.components.fill
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.rememberTimeWords
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The Voice tab: speech providers on Magpie with their credits, voice requests, Hermes's voice setup, voice models. */
@Composable
internal fun MagpieVoiceTab() {
    val load = rememberMagpie("voice", every = 5.minutes) { it.decodeMagpie<MagpieVoiceReply>() }
    MagpieLoaded(load) { reply -> MagpieVoiceView(reply, notes = load.notes, fetchedAt = load.fetchedAt) }
}

/** The Voice tab drawn from a decoded [reply], at [now]. */
@OptIn(ExperimentalTime::class)
@Composable
internal fun MagpieVoiceView(
    reply: MagpieVoiceReply,
    notes: List<String> = emptyList(),
    fetchedAt: String? = null,
    now: Instant = Clock.System.now(),
    initialFilter: MagpieVoiceFilter = MagpieVoiceFilter.All,
) {
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    // Which providers' long notes are unfolded; kept here, as a card is composed twice to line up a row.
    var unfolded by remember { mutableStateOf(emptySet<String>()) }
    val nowMs = now.toEpochMilliseconds()
    val providers = reply.providers
    val groups = providers.magpieVoiceMatching(filter).magpieVoiceGroups()
    MagpieTabScroll {
        MagpieNotes(notes)
        MagpieChoices(
            MagpieVoiceFilter.entries,
            filter,
            { filter = it },
            { voiceFilterLabel(it) },
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        )
        VoiceStats(reply, nowMs)
        if (groups.gauges.isNotEmpty()) {
            VoiceGrid(groups.gauges.size, maxColumns = 2, minWidth = 420.dp) { i, modifier -> VoiceGaugeCard(groups.gauges[i], nowMs, modifier) }
        }
        if (groups.cards.isNotEmpty()) {
            VoiceGrid(groups.cards.size, maxColumns = 3, minWidth = 300.dp) { i, modifier ->
                val p = groups.cards[i]
                VoiceProviderCard(p, nowMs, open = p.id in unfolded, onToggle = { unfolded = if (p.id in unfolded) unfolded - p.id else unfolded + p.id }, modifier = modifier)
            }
        }
        if (groups.quiet.isNotEmpty()) VoiceQuietCard(groups.quiet)
        if (groups.gauges.isEmpty() && groups.cards.isEmpty() && groups.quiet.isEmpty()) {
            MagpieCard { MagpieEmpty(stringResource(if (providers.isEmpty()) Res.string.magpie_voice_no_providers else Res.string.magpie_voice_no_offer)) }
        }
        VoiceUsageCard(reply)
        MagpieColumns(
            left = { VoiceSetupCard(reply.hermes, reply.requests) },
            right = { VoiceModelsCard(reply) },
        )
        MagpieUpdated(fetchedAt)
    }
}

@Composable
private fun voiceFilterLabel(filter: MagpieVoiceFilter): String = stringResource(
    when (filter) {
        MagpieVoiceFilter.All -> Res.string.magpie_voice_filter_all
        MagpieVoiceFilter.Speech -> Res.string.magpie_voice_service_speech
        MagpieVoiceFilter.Transcription -> Res.string.magpie_voice_service_transcription
        MagpieVoiceFilter.Realtime -> Res.string.magpie_voice_filter_realtime
    },
)

@Composable
private fun voiceService(service: String): String = when (service) {
    "speech" -> stringResource(Res.string.magpie_voice_service_speech)
    "transcription" -> stringResource(Res.string.magpie_voice_service_transcription)
    "realtime" -> stringResource(Res.string.magpie_voice_service_realtime)
    "agent" -> stringResource(Res.string.magpie_voice_service_agent)
    else -> service
}

@Composable
private fun voiceServices(p: MagpieVoiceProvider): String = p.services.map { voiceService(it) }.joinToString(", ")

@Composable
private fun voiceStatusLabel(status: MagpieVoiceStatus): String = stringResource(
    when (status) {
        MagpieVoiceStatus.Bad -> Res.string.magpie_voice_status_bad
        MagpieVoiceStatus.Warn -> Res.string.magpie_voice_status_warn
        MagpieVoiceStatus.Empty -> Res.string.magpie_voice_status_empty
        MagpieVoiceStatus.Error -> Res.string.magpie_voice_status_error
        MagpieVoiceStatus.Ok -> Res.string.magpie_voice_status_ok
        MagpieVoiceStatus.Info -> Res.string.magpie_voice_status_info
        MagpieVoiceStatus.Unknown -> Res.string.magpie_voice_status_unknown
        MagpieVoiceStatus.None -> Res.string.magpie_voice_status_none
    },
)

private fun voiceStatusTone(status: MagpieVoiceStatus): MagpieTone = when {
    status.bad -> MagpieTone.Bad
    status == MagpieVoiceStatus.Warn -> MagpieTone.Warn
    status == MagpieVoiceStatus.Ok -> MagpieTone.Good
    else -> MagpieTone.Neutral
}

/** A credit amount: whole numbers compact ("12.4K"), others with one decimal. */
private fun voiceAmount(v: Double?): String = when {
    v == null || !v.isFinite() -> "—"
    v == floor(v) -> magpieCount(v.toLong())
    else -> magpieFixed(v, 1)
}

/** "Dec 17" in the app's language. */
@Composable
private fun voiceShortDate(ms: Long): String {
    val words = rememberTimeWords()
    val at = localMoment(ms)
    return fill(words.monthDay, words.monthsShort[at.month - 1], at.day)
}

/** What's used and what's left, in the provider's unit: ("120 of 500 credits used", "380 credits left"). */
@Composable
private fun voiceAmounts(p: MagpieVoiceProvider): Pair<String?, String?> {
    val unit = if (p.unit.isNotBlank()) " ${p.unit}" else ""
    val used = p.used?.takeIf { it.isFinite() }?.let {
        val amount = if (p.total?.isFinite() == true) stringResource(Res.string.magpie_voice_amount_of, voiceAmount(it), voiceAmount(p.total)) else voiceAmount(it)
        stringResource(Res.string.magpie_voice_amount_used, amount + unit)
    }
    val left = p.left?.takeIf { it.isFinite() }?.let { stringResource(Res.string.magpie_voice_amount_left, voiceAmount(it) + unit) }
    return used to left
}

@Composable
private fun VoiceStats(reply: MagpieVoiceReply, nowMs: Long) {
    val providers = reply.providers
    val meters = providers.count { it.hasMeter }
    val quiet = providers.count { it.state == MagpieVoiceStatus.None }
    val attention = providers.filter { it.state.needsAttention }
    val anyBad = attention.any { it.state.bad }
    val soonest = providers.magpieVoiceNextReset(nowMs)
    val models = reply.models
    val attentionDetail = if (attention.isEmpty()) stringResource(Res.string.magpie_voice_stat_attention_none)
    else attention.map { "${it.name} (${voiceStatusLabel(it.state).lowercase()})" }.joinToString(" · ")
    MagpieStatGrid(
        listOf(
            MagpieStat(magpieCount(providers.size), stringResource(Res.string.magpie_voice_stat_providers), stringResource(Res.string.magpie_voice_stat_providers_detail, meters, quiet)),
            MagpieStat(
                magpieCount(attention.size),
                stringResource(Res.string.magpie_voice_stat_attention),
                attentionDetail,
                if (anyBad) MagpieTone.Bad else if (attention.isNotEmpty()) MagpieTone.Warn else MagpieTone.Good,
            ),
            MagpieStat(
                soonest?.let { magpieDuration((it.second - nowMs).toDouble()) } ?: "—",
                stringResource(Res.string.magpie_voice_stat_reset),
                soonest?.let { "${it.first.name} · ${voiceShortDate(it.second)}" } ?: stringResource(Res.string.magpie_voice_stat_reset_none),
            ),
            MagpieStat(
                magpieCount(models.total),
                stringResource(Res.string.magpie_voice_stat_models),
                stringResource(Res.string.magpie_voice_stat_models_detail, models.speech.size, models.transcription.size, models.realtime.size),
            ),
        ),
        minTileWidth = 170.dp,
    )
}

/** [count] items in rows of as many as fit at [minWidth] (up to [maxColumns]), each [item] given its width. */
@Composable
private fun VoiceGrid(count: Int, maxColumns: Int, minWidth: Dp, item: @Composable (Int, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = voiceColumns(count, (maxWidth / minWidth).toInt().coerceIn(1, maxColumns))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            (0 until count).chunked(columns).forEach { row ->
                VoiceEqualRow(columns, 12.dp, row.size) { i, modifier -> item(row[i], modifier) }
            }
        }
    }
}

/**
 * How many of [count] items to a row when [fit] fit: as many as fit, or one fewer when that leaves fewer empty cells in
 * the last row (four as two and two, never three and one).
 */
private fun voiceColumns(count: Int, fit: Int): Int {
    if (count <= fit) return count.coerceAtLeast(1)
    fun empty(c: Int) = (c - count % c) % c
    return (fit downTo ((fit + 1) / 2).coerceAtLeast(1)).minByOrNull { empty(it) * 10 - it } ?: fit
}

/** The provider's name, one line of what it is, and [trailing] beside them. */
@Composable
private fun VoiceHead(p: MagpieVoiceProvider, trailing: (@Composable () -> Unit)? = null) {
    val meta = listOfNotNull(
        p.plan.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_voice_plan, it) },
        p.models.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_voice_models_n, it, it) },
        when {
            p.accounts <= 1 -> null
            p.accountsFailing > 0 -> stringResource(Res.string.magpie_voice_accounts_failing, p.accounts, p.accountsFailing)
            else -> stringResource(Res.string.magpie_voice_accounts, p.accounts)
        },
        if (p.off) stringResource(Res.string.magpie_voice_off) else null,
    ).joinToString(" · ").ifBlank { voiceServices(p) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(p.name.ifBlank { p.id }, style = Theme[typography][bodySmall].copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            Text(meta, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** A small label over a value, and an optional line under it. */
@Composable
private fun VoiceMini(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null, tone: MagpieTone = MagpieTone.Neutral) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary], maxLines = 1)
        Text(
            value,
            style = Theme[typography][bodySmall].copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub != null) Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The colour a credit meter fills in: the accent while there's room, then warning and problem colours. */
@Composable
private fun voiceMeterColor(pct: Double) =
    magpieUsedTone(pct / 100, warn = 0.8, bad = 0.95).let { if (it == MagpieTone.Good) MagpieTone.Accent else it }.color()

/** A ring filled to [pct] percent, the share in its middle. */
@Composable
private fun VoiceRing(pct: Double, tone: MagpieTone, size: Dp = 92.dp) {
    val track = Theme[colors][well]
    val fill = voiceMeterColor(pct)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 9.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            val sweep = (pct.coerceIn(0.0, 100.0) * 3.6).toFloat()
            if (sweep > 0f) drawArc(fill, -90f, sweep, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "${pct.roundToInt()}%",
                style = Theme[typography][bodySmall].copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
                color = if (tone == MagpieTone.Neutral) Theme[colors][text] else tone.color(),
            )
            Text(stringResource(Res.string.magpie_voice_used_short), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

/** A provider with a credit meter: the ring, what's left, the reset and where the pace leads. */
@Composable
private fun VoiceGaugeCard(p: MagpieVoiceProvider, nowMs: Long, modifier: Modifier) {
    val pct = p.pct ?: 0.0
    val burn = p.magpieVoiceBurn(nowMs)
    val (used, left) = voiceAmounts(p)
    val reset = magpieVoiceMillis(p.resetsAt)
    val tone = when {
        p.state.bad -> MagpieTone.Bad
        p.state == MagpieVoiceStatus.Warn || burn?.runsOutMs != null -> MagpieTone.Warn
        else -> MagpieTone.Neutral
    }
    MagpieCard(modifier) {
        VoiceHead(p) { MagpiePill(voiceStatusLabel(p.state), voiceStatusTone(p.state)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            VoiceRing(pct, tone)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VoiceMini(stringResource(Res.string.magpie_voice_left), left ?: used ?: "—", sub = if (left != null) used else null)
                if (reset != null) {
                    VoiceMini(
                        stringResource(Res.string.magpie_voice_resets),
                        if (reset > nowMs) magpieDuration((reset - nowMs).toDouble()) else stringResource(Res.string.magpie_now),
                        sub = voiceShortDate(reset),
                    )
                }
            }
        }
        if (burn != null) VoicePace(p, pct, burn, nowMs)
        if (p.error.isNotBlank()) Text(p.error, style = Theme[typography][caption], color = Theme[colors][danger])
    }
}

/** The month so far: credit used against the share of the month gone (the mark), and the pace's verdict. */
@Composable
private fun VoicePace(p: MagpieVoiceProvider, pct: Double, burn: MagpieVoiceBurn, nowMs: Long) {
    val track = Theme[colors][well]
    val fill = voiceMeterColor(pct)
    val mark = Theme[colors][text]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val barTop = 3.dp.toPx()
            val barHeight = size.height - 2 * barTop
            val radius = CornerRadius(barHeight / 2)
            drawRoundRect(track, Offset(0f, barTop), Size(size.width, barHeight), radius)
            val used = (pct / 100).coerceIn(0.0, 1.0).toFloat()
            if (used > 0f) drawRoundRect(fill, Offset(0f, barTop), Size((size.width * used).coerceAtLeast(barHeight), barHeight), radius)
            val x = (size.width * burn.elapsed.coerceIn(0.0, 1.0).toFloat()).coerceIn(1f, size.width - 1f)
            drawLine(mark, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
        Text(
            stringResource(Res.string.magpie_voice_month_mark, magpiePercent(burn.elapsed)),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        val runsOut = burn.runsOutMs
        val (message, tone) = when {
            runsOut != null -> stringResource(
                Res.string.magpie_voice_runs_out,
                stringResource(Res.string.magpie_in, magpieDuration((runsOut - nowMs).coerceAtLeast(0).toDouble())),
                magpieDuration(maxOf(3_600_000L, burn.resetMs - runsOut).toDouble()),
            ) to if (p.state.bad) MagpieTone.Bad else MagpieTone.Warn
            burn.projected < 1 -> stringResource(Res.string.magpie_voice_barely) to MagpieTone.Good
            else -> stringResource(Res.string.magpie_voice_pace, magpiePercent(burn.projected / 100)) to
                if (burn.projected >= 85) MagpieTone.Warn else MagpieTone.Good
        }
        MagpieNotice(message, tone)
    }
}

/** A provider without a credit meter: its state, services, own numbers and notes (long ones folded). */
@Composable
private fun VoiceProviderCard(p: MagpieVoiceProvider, nowMs: Long, open: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val (used, left) = voiceAmounts(p)
    val notes = p.notes.filter { it.text.isNotBlank() }
    val shown = if (open || notes.size <= 3) notes else notes.take(2)
    val lead = when (p.state) {
        MagpieVoiceStatus.Empty -> stringResource(Res.string.magpie_voice_lead_empty)
        MagpieVoiceStatus.Error -> stringResource(Res.string.magpie_voice_lead_error)
        MagpieVoiceStatus.Unknown -> stringResource(Res.string.magpie_voice_lead_unknown)
        else -> null
    }
    MagpieCard(modifier) {
        VoiceHead(p)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MagpiePill(voiceStatusLabel(p.state), voiceStatusTone(p.state))
            p.services.forEach { MagpiePill(voiceService(it)) }
        }
        if (lead != null) {
            Text(lead, style = Theme[typography][bodySmall], color = if (p.state.bad) Theme[colors][danger] else Theme[colors][textTertiary])
        }
        if (used != null || left != null) {
            Text(listOfNotNull(used, left).joinToString(" · "), style = Theme[typography][bodySmall], color = Theme[colors][text])
        }
        magpieVoiceMillis(p.resetsAt)?.let { reset ->
            val until = if (reset > nowMs) stringResource(Res.string.magpie_in, magpieDuration((reset - nowMs).toDouble())) else stringResource(Res.string.magpie_now)
            Text(stringResource(Res.string.magpie_voice_resets_line, until, voiceShortDate(reset)), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        if (p.error.isNotBlank()) Text(p.error, style = Theme[typography][caption], color = Theme[colors][danger])
        if (shown.isNotEmpty()) {
            MagpieDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEach { note ->
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(note.label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary])
                        val numeric = note.value != null && note.text.all { it.isDigit() || it == '.' || it == ',' || it.isWhitespace() }
                        Text(
                            if (numeric) voiceAmount(note.value) else note.text,
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][textSecondary],
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (notes.size > 3) {
            VoiceLink(if (open) stringResource(Res.string.magpie_voice_less) else stringResource(Res.string.magpie_voice_more_notes, notes.size - 2), onToggle)
        }
    }
}

@Composable
private fun VoiceLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
        color = MagpieTone.Accent.color(),
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
    )
}

/** Voice providers without a balance feed, as chips. */
@Composable
private fun VoiceQuietCard(quiet: List<MagpieVoiceProvider>) {
    MagpieCard(title = stringResource(Res.string.magpie_voice_quiet_title), subtitle = stringResource(Res.string.magpie_voice_quiet_hint)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            quiet.forEach { p ->
                Row(
                    Modifier.background(Theme[colors][surface2], CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.name.ifBlank { p.id }, style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
                    Text(
                        voiceServices(p) + if (p.off) " · " + stringResource(Res.string.magpie_voice_off) else "",
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Voice requests per day through Magpie, stacked by provider, the whole gateway's or Hermes's. */
@Composable
private fun VoiceUsageCard(reply: MagpieVoiceReply) {
    val usage = reply.usage
    if (!usage.magpieVoiceAny) {
        MagpieNotice(stringResource(Res.string.magpie_voice_usage_none), MagpieTone.Neutral, icon = Lucide.ChartColumn)
        return
    }
    var who by remember(usage) { mutableStateOf(usage.magpieVoiceDefaultWho()) }
    var picked by remember(usage, who) { mutableStateOf<Int?>(null) }
    val chart = usage.magpieVoiceChart(who)
    val nameOf = { id: String -> reply.providers.firstOrNull { it.id == id }?.name?.ifBlank { null } ?: id }
    MagpieCard(
        title = stringResource(Res.string.magpie_voice_usage_title, chart.days.size),
        subtitle = stringResource(Res.string.magpie_voice_usage_hint),
    ) {
        MagpieChoices(
            MagpieVoiceWho.entries,
            who,
            { who = it },
            { stringResource(if (it == MagpieVoiceWho.Gateway) Res.string.magpie_voice_who_gateway else Res.string.magpie_voice_who_hermes) },
        )
        if (chart.total <= 0) {
            MagpieEmpty(stringResource(if (who == MagpieVoiceWho.Hermes) Res.string.magpie_voice_usage_empty_hermes else Res.string.magpie_voice_usage_empty))
            return@MagpieCard
        }
        val summary = listOfNotNull(
            pluralStringResource(Res.plurals.magpie_voice_requests_n, chart.total.toInt(), magpieCount(chart.total)),
            chart.cost.takeIf { it > 0 }?.let { magpieUsd(it) },
            chart.skipped.takeIf { it > 0 }?.let { stringResource(Res.string.magpie_voice_usage_before, it) },
        ).joinToString(" · ")
        Text(summary, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        val stacks = chart.days.indices.map { d -> chart.series.map { it.second[d].toDouble() } }
        val busyDays = stacks.count { it.sum() > 0 }
        MagpieStackedBars(
            stacks,
            chart.series.indices.map { magpieSeriesColor(it) },
            height = if (busyDays > 2) 140.dp else 100.dp,
            selected = picked,
            onSelect = { picked = it },
            description = summary,
        )
        // Days are dates; noon keeps them on the same day in any time zone.
        val noon = 43_200_000L
        Row(Modifier.fillMaxWidth()) {
            val first = magpieVoiceMillis(chart.days.firstOrNull())
            val last = magpieVoiceMillis(chart.days.lastOrNull())
            Text(first?.let { voiceShortDate(it + noon) } ?: "", style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Spacer(Modifier.weight(1f))
            Text(last?.let { voiceShortDate(it + noon) } ?: "", style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        val day = picked
        if (day != null && day in chart.days.indices) {
            val at = magpieVoiceMillis(chart.days[day])
            val count = chart.series.sumOf { it.second[day] }
            Text(
                listOfNotNull(at?.let { voiceShortDate(it + noon) }, pluralStringResource(Res.plurals.magpie_voice_requests_n, count.toInt(), magpieCount(count))).joinToString(" · "),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            chart.series.forEachIndexed { i, (id, calls) ->
                MagpieLegend(magpieSeriesColor(i), nameOf(id), value = magpieCount(if (day != null) calls.getOrElse(day) { 0 } else calls.sum()))
            }
        }
    }
}

/** Hermes's voice settings (names only) and its voice requests through Magpie. */
@Composable
private fun VoiceSetupCard(h: MagpieVoiceHermes?, requests: MagpieVoiceRequests?) {
    MagpieCard(title = stringResource(Res.string.magpie_voice_setup_title), subtitle = stringResource(Res.string.magpie_voice_setup_hint)) {
        if (h == null) {
            MagpieEmpty(stringResource(Res.string.magpie_voice_setup_unread))
        } else {
            val off = stringResource(Res.string.magpie_voice_off_short)
            val notSet = stringResource(Res.string.magpie_voice_not_set)
            fun side(provider: String, model: String) = if (provider.isBlank()) notSet else provider + if (model.isNotBlank()) " · $model" else ""
            VoiceSetupEntry(
                stringResource(Res.string.magpie_voice_service_transcription),
                side(h.stt.provider, h.stt.model),
                listOfNotNull(
                    off.takeIf { !h.stt.enabled },
                    h.stt.streamingModel.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_voice_streaming, it) },
                ).joinToString(" · "),
                h.stt.viaMagpie,
            )
            VoiceSetupEntry(
                stringResource(Res.string.magpie_voice_service_speech),
                side(h.tts.provider, h.tts.model),
                listOfNotNull(
                    off.takeIf { !h.tts.enabled },
                    stringResource(Res.string.magpie_voice_voice_chosen).takeIf { h.tts.voiceSet },
                    stringResource(if (h.autoTts) Res.string.magpie_voice_auto_tts_on else Res.string.magpie_voice_auto_tts_off),
                ).joinToString(" · "),
                h.tts.viaMagpie,
            )
            h.live.forEach { VoiceSetupEntry(it.name.ifBlank { it.id }, it.model, "", it.viaMagpie) }
            if (h.mode.isNotBlank()) {
                VoiceSetupEntry(
                    stringResource(Res.string.magpie_voice_mode),
                    h.mode,
                    h.streamingStt.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.magpie_voice_streaming_stt, it) }.orEmpty(),
                    false,
                )
            }
        }
        MagpieDivider()
        Text(
            stringResource(Res.string.magpie_voice_requests_title),
            style = Theme[typography][dev.hermeskotlin.designsystem.label],
            color = Theme[colors][textTertiary],
        )
        when {
            requests == null -> MagpieEmpty(stringResource(Res.string.magpie_voice_requests_unread))
            requests.calls <= 0 -> MagpieEmpty(stringResource(Res.string.magpie_voice_requests_none))
            else -> {
                val noErrors = stringResource(Res.string.magpie_voice_no_errors)
                val tiles = listOf(
                        MagpieStat(
                            magpieCount(requests.calls),
                            stringResource(Res.string.magpie_voice_requests_30d),
                            if (requests.errors > 0) pluralStringResource(Res.plurals.magpie_voice_errors_n, requests.errors.toInt(), requests.errors.toInt()) else noErrors,
                        ),
                    ) + requests.byProvider.map { r ->
                        MagpieStat(
                            magpieCount(r.calls),
                            r.name.ifBlank { r.id },
                            listOfNotNull(
                                r.errors.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_voice_errors_n, it.toInt(), it.toInt()) },
                                r.cost?.takeIf { it.isFinite() }?.let { magpieUsd(it) },
                            ).joinToString(" · ").ifBlank { null },
                        )
                    }
                VoiceGrid(tiles.size, maxColumns = 4, minWidth = 104.dp) { i, modifier -> MagpieStatTile(tiles[i], modifier) }
                if (!requests.scopeExact) {
                    Text(stringResource(Res.string.magpie_voice_scope_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
            }
        }
    }
}

@Composable
private fun VoiceSetupEntry(label: String, value: String, sub: String, viaMagpie: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            if (viaMagpie) MagpiePill(stringResource(Res.string.magpie_voice_via_magpie), MagpieTone.Accent)
        }
        if (sub.isNotBlank()) Text(sub, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

/** The voice models Magpie serves, grouped by what they do. */
@Composable
private fun VoiceModelsCard(reply: MagpieVoiceReply) {
    val groups = listOf(
        stringResource(Res.string.magpie_voice_service_speech) to reply.models.speech,
        stringResource(Res.string.magpie_voice_service_transcription) to reply.models.transcription,
        stringResource(Res.string.magpie_voice_service_realtime) to reply.models.realtime,
    )
    MagpieCard(title = stringResource(Res.string.magpie_voice_models_title), subtitle = stringResource(Res.string.magpie_voice_models_hint)) {
        groups.forEachIndexed { i, (name, models) ->
            if (i > 0) MagpieDivider()
            VoiceModelGroup(name, models)
        }
    }
}

@Composable
private fun VoiceModelGroup(name: String, models: List<MagpieVoiceModel>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.magpie_voice_group, name, models.size), style = Theme[typography][dev.hermeskotlin.designsystem.label], color = Theme[colors][textTertiary])
        if (models.isEmpty()) {
            Text(stringResource(Res.string.magpie_voice_none), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        models.forEach { m ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.name.ifBlank { m.id }, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(m.owner, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
            }
        }
    }
}

/**
 * [count] cells in a row of [columns] slots [gap] apart, all as tall as the tallest: each is composed once to
 * measure and once, stretched, to show, so a wrapping row of chips can't be under-measured.
 */
@Composable
private fun VoiceEqualRow(columns: Int, gap: Dp, count: Int, cell: @Composable (Int, Modifier) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gapPx = gap.roundToPx()
        val width = ((constraints.maxWidth - gapPx * (columns - 1)) / columns).coerceAtLeast(0)
        val natural = subcompose("measure") { repeat(count) { cell(it, Modifier) } }
            .map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        val height = natural.maxOfOrNull { it.height } ?: 0
        val shown = subcompose("show") { repeat(count) { cell(it, Modifier.fillMaxHeight()) } }
            .map { it.measure(Constraints.fixed(width, height)) }
        layout(constraints.maxWidth, height) {
            shown.forEachIndexed { i, p -> p.placeRelative(i * (width + gapPx), 0) }
        }
    }
}
