package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowDownUp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.core.magpie.ChatsChat
import dev.hermeskotlin.core.magpie.ChatsCostSource
import dev.hermeskotlin.core.magpie.ChatsModelTotal
import dev.hermeskotlin.core.magpie.ChatsReply
import dev.hermeskotlin.core.magpie.ChatsSlot
import dev.hermeskotlin.core.magpie.ChatsSort
import dev.hermeskotlin.core.magpie.ChatsTokens
import dev.hermeskotlin.core.magpie.chatsModelKey
import dev.hermeskotlin.core.magpie.chatsModelName
import dev.hermeskotlin.core.magpie.chatsModelTotals
import dev.hermeskotlin.core.magpie.chatsSorted
import dev.hermeskotlin.core.magpie.decodeMagpie
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.DropdownMenu
import dev.hermeskotlin.designsystem.components.MenuChoice
import dev.hermeskotlin.designsystem.components.verticalScrollWithBar
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.heading as headingStyle
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.sqrt
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

// The Chats tab: what each Hermes chat cost through Magpie, the last 24 hours chat by chat, the cost by model, and
// each chat's detail in a sheet. The desktop page opens a chat from its row; the Magpie page here is given no way to
// open one, so the detail says what the chat cost and stops there.

private val PERIODS = listOf(1, 7, 30)
private const val PAGE = 40
private const val LANES = 8
private const val DAY_SECONDS = 86_400

/** The token parts' colours (new prompt, cached, written to cache, output), here and on the chat's usage sheet. */
internal val ChatsTokenColors: List<Color>
    @Composable get() = magpieSeries().let { listOf(it[5], it[6], it[0], it[2]) }

/** The token parts' names, in [ChatsTokenColors]' order. */
internal val ChatsTokenNames = listOf(
    Res.string.magpie_chats_tokens_fresh,
    Res.string.magpie_chats_tokens_cached,
    Res.string.magpie_chats_tokens_cache_write,
    Res.string.magpie_chats_tokens_output,
)

internal fun chatsTokenParts(tokens: ChatsTokens): List<Long> = listOf(tokens.fresh, tokens.cached, tokens.cacheWrite, tokens.output)

@Composable
internal fun MagpieChatsTab() {
    var days by rememberSaveable { mutableIntStateOf(30) }
    var sort by rememberSaveable { mutableStateOf(ChatsSort.Cost) }
    val load = rememberMagpie("chats", mapOf("days" to days.toString()), every = 2.minutes) { it.decodeMagpie<ChatsReply>() }
    MagpieTabScroll {
        ChatsToolbar(days, { days = it }, sort, { sort = it })
        MagpieNotes(load.notes)
        MagpieLoaded(load) { reply -> MagpieChatsBody(reply, sort) }
        MagpieUpdated(load.fetchedAt)
    }
}

/** The tab drawn from [reply], toolbar included, for previews and snapshots; [opened] shows a chat's detail. */
@Composable
internal fun MagpieChatsView(
    reply: ChatsReply,
    days: Int = reply.days,
    sort: ChatsSort = ChatsSort.Cost,
    onDays: (Int) -> Unit = {},
    onSort: (ChatsSort) -> Unit = {},
    opened: ChatsChat? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ChatsToolbar(days, onDays, sort, onSort)
        MagpieChatsBody(reply, sort, opened)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatsToolbar(days: Int, onDays: (Int) -> Unit, sort: ChatsSort, onSort: (ChatsSort) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        MagpieChoices(PERIODS, days, onDays, { chatsPeriodLabel(it) })
        ChatsPick(ChatsSort.entries, sort, onSort, { chatsSortLabel(it) }, Lucide.ArrowDownUp)
    }
}

@Composable
private fun chatsPeriodLabel(days: Int): String = when (days) {
    1 -> stringResource(Res.string.magpie_chats_period_today)
    7 -> stringResource(Res.string.magpie_chats_period_7)
    else -> stringResource(Res.string.magpie_chats_period_30)
}

@Composable
private fun chatsSortLabel(sort: ChatsSort): String = stringResource(
    when (sort) {
        ChatsSort.Cost -> Res.string.magpie_chats_sort_cost
        ChatsSort.Recent -> Res.string.magpie_chats_sort_recent
        ChatsSort.Tokens -> Res.string.magpie_chats_sort_tokens
        ChatsSort.Requests -> Res.string.magpie_chats_sort_requests
    },
)

/** A small button naming the choice made, opening a menu of [options]. */
@Composable
private fun <T> ChatsPick(options: List<T>, selected: T, onSelect: (T) -> Unit, label: @Composable (T) -> String, icon: ImageVector) {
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
        Button(label(selected), onClick = { open = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small, trailingIcon = Lucide.ChevronDown)
    }
}

/** The series colours a model takes, the red one left out: red here means a failure. */
private val CHATS_SERIES = listOf(0, 1, 2, 4, 5, 6, 7)

/** The [index]th model's colour (red left out, as a failure's colour). */
@Composable
internal fun chatsSeriesColor(index: Int): Color = magpieSeriesColor(CHATS_SERIES[((index % CHATS_SERIES.size) + CHATS_SERIES.size) % CHATS_SERIES.size])

/** Model name to colour: the series colours by cost over the shown chats, the rest one quiet colour. */
private class ChatsPalette(val ranked: List<ChatsModelTotal>, private val other: Color, series: List<Color>) {
    private val byKey = ranked.take(CHATS_SERIES.size).mapIndexed { i, m -> chatsModelKey(m.name) to series[CHATS_SERIES[i] % series.size] }.toMap()
    fun of(name: String): Color = byKey[chatsModelKey(name)] ?: other
}

@Composable
private fun rememberChatsPalette(chats: List<ChatsChat>): ChatsPalette {
    val other = Theme[colors][textTertiary]
    val series = magpieSeries()
    return remember(chats, other, series) { ChatsPalette(chatsModelTotals(chats), other, series) }
}

@Composable
private fun MagpieChatsBody(reply: ChatsReply, sort: ChatsSort, opened: ChatsChat? = null) {
    val palette = rememberChatsPalette(reply.chats)
    var open by remember(opened) { mutableStateOf(opened) }
    val list = remember(reply.chats, sort) { chatsSorted(reply.chats, sort) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ChatsHeadline(reply)
        if (list.isNotEmpty()) {
            MagpieColumns(
                left = { ChatsDay(reply, palette) },
                right = { ChatsModelMix(palette.ranked, palette) },
            )
        }
        ChatsList(reply, list, palette, onOpen = { open = it })
        ChatsFoot(reply)
    }
    BottomSheet(visible = open != null, onDismiss = { open = null }) {
        open?.let { chat ->
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScrollWithBar().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
            ) {
                MagpieChatsDetail(chat, reply, palette.of(chat.models.firstOrNull()?.name.orEmpty()), palette::of)
            }
        }
    }
}

@Composable
private fun ChatsHeadline(reply: ChatsReply) {
    val totals = reply.totals
    val outside = reply.unmatched
    MagpieStatGrid(
        listOf(
            MagpieStat(
                magpieCount(totals.chats),
                stringResource(Res.string.magpie_chats_stat_chats),
                if (totals.estimated > 0) {
                    stringResource(Res.string.magpie_chats_stat_chats_split, magpieCount(totals.matched), magpieCount(totals.estimated))
                } else {
                    stringResource(Res.string.magpie_chats_stat_chats_all)
                },
            ),
            MagpieStat(
                magpieUsd(totals.cost),
                stringResource(Res.string.magpie_chats_stat_cost),
                if (totals.estimatedCost > 0) {
                    stringResource(Res.string.magpie_chats_stat_cost_estimated, magpieUsd(totals.estimatedCost))
                } else {
                    stringResource(Res.string.magpie_chats_stat_cost_prices)
                },
                MagpieTone.Accent,
            ),
            MagpieStat(
                magpieCount(totals.requests),
                stringResource(Res.string.magpie_chats_stat_requests),
                if (totals.errors > 0) {
                    stringResource(Res.string.magpie_chats_stat_failed, magpieCount(totals.errors))
                } else {
                    stringResource(Res.string.magpie_chats_stat_none_failed)
                },
            ),
            MagpieStat(chatsTokenCount(totals.tokens), stringResource(Res.string.magpie_chats_stat_tokens), stringResource(Res.string.magpie_chats_stat_tokens_detail)),
        ),
    )
    if (outside.requests > 0) {
        Text(
            stringResource(
                Res.string.magpie_chats_outside_explained,
                pluralStringResource(Res.plurals.magpie_chats_n_requests, chatsQuantity(outside.requests), magpieCount(outside.requests)),
                magpieUsd(outside.cost),
                magpieCount(outside.noSession),
                magpieCount(outside.otherSession),
            ),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}

/** Tokens, compact; past a thousand million as "1.1B" (the app's own compact count stops at millions). */
internal fun chatsTokenCount(n: Long): String = when {
    n >= 10_000_000_000 -> magpieFixed(n / 1e9, 0) + "B"
    n >= 1_000_000_000 -> magpieFixed(n / 1e9, 1) + "B"
    else -> magpieCount(n)
}

/** A count as a plural's quantity. */
internal fun chatsQuantity(n: Long): Int = n.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

/** One lane of the day: a chat's slots with requests, or for a chat no request carries, its span of activity. */
private class ChatsLane(val chat: ChatsChat, val slots: List<ChatsSlot>, val span: Pair<Float, Float>?, val requests: Long, val cost: Double)

@OptIn(ExperimentalTime::class)
private fun chatsLanes(reply: ChatsReply, dayStartMs: Long): List<ChatsLane> {
    val dayMs = DAY_SECONDS * 1000.0
    fun x(ms: Long) = ((ms - dayStartMs) / dayMs).toFloat().coerceIn(0f, 1f)
    return reply.chats.mapNotNull { chat ->
        val slots = chat.slots
        if (slots.isNotEmpty()) return@mapNotNull ChatsLane(chat, slots, null, slots.sumOf { it.requests }, slots.sumOf { it.cost })
        val last = magpieInstant(chat.lastAt)?.toEpochMilliseconds() ?: return@mapNotNull null
        if (last < dayStartMs) return@mapNotNull null
        val first = maxOf(dayStartMs, magpieInstant(chat.startedAt)?.toEpochMilliseconds() ?: last)
        ChatsLane(chat, emptyList(), x(first) to x(last), chat.requests, chat.cost ?: 0.0)
    }.sortedByDescending { it.requests }
}

@OptIn(ExperimentalTime::class)
private fun chatsDayStart(reply: ChatsReply): Long =
    magpieInstant(reply.dayStart)?.toEpochMilliseconds() ?: (Clock.System.now().toEpochMilliseconds() - DAY_SECONDS * 1000L)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatsDay(reply: ChatsReply, palette: ChatsPalette) {
    val dayStartMs = chatsDayStart(reply)
    val lanes = remember(reply, dayStartMs) { chatsLanes(reply, dayStartMs) }
    val shown = lanes.take(LANES)
    val slotSeconds = reply.activitySlotSeconds.coerceAtLeast(60)
    val slotCount = DAY_SECONDS / slotSeconds
    val peak = shown.flatMap { it.slots }.maxOfOrNull { it.requests }?.coerceAtLeast(1) ?: 1
    MagpieCard(
        title = stringResource(Res.string.magpie_chats_day_title),
        subtitle = stringResource(Res.string.magpie_chats_day_hint, slotSeconds / 60),
    ) {
        if (shown.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_chats_day_empty))
            return@MagpieCard
        }
        Text(
            chatsCounts(lanes.size.toLong(), lanes.sumOf { it.requests }),
            style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
            color = Theme[colors][textSecondary],
        )
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            shown.forEach { lane ->
                val color = lane.chat.models.firstOrNull()?.let { palette.of(it.name) } ?: Theme[colors][textTertiary]
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            chatsTitle(lane.chat),
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][text],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (lane.cost > 0) magpieUsd(lane.cost) else stringResource(Res.string.magpie_chats_requests_short, magpieCount(lane.requests)),
                            style = Theme[typography][caption],
                            color = Theme[colors][textSecondary],
                            maxLines = 1,
                        )
                    }
                    ChatsTrack(lane, slotCount, peak, color)
                }
            }
            ChatsAxis()
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ChatsNote(stringResource(Res.string.magpie_chats_day_legend_model))
            if (shown.any { lane -> lane.slots.any { it.errors > 0 } }) MagpieLegend(Theme[colors][danger], stringResource(Res.string.magpie_chats_day_legend_failed))
            if (shown.any { it.span != null }) ChatsNote(stringResource(Res.string.magpie_chats_day_legend_hatched))
            if (lanes.size > shown.size) ChatsNote(pluralStringResource(Res.plurals.magpie_chats_n_quieter, lanes.size - shown.size, lanes.size - shown.size))
        }
    }
}

@Composable
private fun ChatsNote(text: String) {
    Text(text, style = Theme[typography][caption], color = Theme[colors][textTertiary])
}

/** "N chats · N requests", each in its plural. */
@Composable
private fun chatsCounts(chats: Long, requests: Long): String =
    pluralStringResource(Res.plurals.magpie_chats_n_chats, chatsQuantity(chats), magpieCount(chats)) + " · " +
        pluralStringResource(Res.plurals.magpie_chats_n_requests, chatsQuantity(requests), magpieCount(requests))

/** Under the day: how long ago each quarter of it was, each label centred under its mark (the ends kept inside). */
@Composable
private fun ChatsAxis() {
    val labels = listOf(24, 18, 12, 6).map { stringResource(Res.string.magpie_hours_ago, it) } + stringResource(Res.string.magpie_chats_day_now)
    Layout(
        content = {
            labels.forEach { label ->
                Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            placeables.forEachIndexed { i, p ->
                val center = width * i / (placeables.size - 1).coerceAtLeast(1)
                p.place((center - p.width / 2).coerceIn(0, (width - p.width).coerceAtLeast(0)), 0)
            }
        }
    }
}

@Composable
private fun ChatsTrack(lane: ChatsLane, slotCount: Int, peak: Long, color: Color) {
    val track = Theme[colors][well]
    val grid = Theme[colors][stroke]
    val bad = Theme[colors][danger]
    val hatch = Theme[colors][textTertiary]
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(3.dp.toPx()))
        for (q in 1..3) drawRect(grid, topLeft = Offset(size.width * q / 4f, 0f), size = Size(1f, size.height))
        val inset = 2.dp.toPx()
        val w = (size.width / slotCount).coerceAtLeast(2.dp.toPx())
        lane.slots.forEach { s ->
            val x = (size.width * s.slot / slotCount).coerceIn(0f, size.width - w)
            val alpha = 0.35f + 0.65f * sqrt((s.requests.toFloat() / peak).coerceIn(0f, 1f))
            drawRoundRect(
                (if (s.errors > 0) bad else color).copy(alpha = alpha),
                topLeft = Offset(x, inset),
                size = Size(w, size.height - 2 * inset),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }
        lane.span?.let { (from, to) ->
            val left = (size.width * from).coerceAtMost(size.width * 0.96f)
            val width = (size.width * (to - from)).coerceAtLeast(size.width * 0.04f).coerceAtMost(size.width - left)
            drawRect(hatch.copy(alpha = 0.3f), topLeft = Offset(left, inset), size = Size(width, size.height - 2 * inset))
            var stripe = left
            val step = 4.dp.toPx()
            while (stripe < left + width) {
                drawRect(hatch.copy(alpha = 0.6f), topLeft = Offset(stripe, inset), size = Size(1.2.dp.toPx(), size.height - 2 * inset))
                stripe += step
            }
        }
    }
}

@Composable
private fun ChatsModelMix(ranked: List<ChatsModelTotal>, palette: ChatsPalette) {
    val rows = ranked.filter { it.requests > 0 || it.cost > 0 }
    val priced = rows.any { it.cost > 0 }
    val value = { m: ChatsModelTotal -> if (priced) m.cost else m.requests.toDouble() }
    val total = rows.sumOf(value)
    val top = rows.take(6)
    val rest = rows.drop(6)
    val other = Theme[colors][textTertiary]
    MagpieCard(
        title = stringResource(if (priced) Res.string.magpie_chats_mix_cost else Res.string.magpie_chats_mix_requests),
        subtitle = stringResource(Res.string.magpie_chats_mix_hint),
    ) {
        if (top.isEmpty() || total <= 0) {
            MagpieEmpty(stringResource(Res.string.magpie_chats_mix_empty))
            return@MagpieCard
        }
        val restValue = rest.sumOf(value)
        MagpieShareBar(top.map(value) + listOfNotNull(restValue.takeIf { it > 0 }), top.map { palette.of(it.name) } + other)
        Column {
            top.forEach { m ->
                ChatsMixRow(
                    palette.of(m.name),
                    chatsModelName(m.name),
                    chatsCounts(m.chats.toLong(), m.requests),
                    if (priced) magpieUsd(m.cost) else magpieCount(m.requests),
                    magpiePercent(value(m) / total),
                )
            }
            if (restValue > 0) {
                ChatsMixRow(
                    other,
                    pluralStringResource(Res.plurals.magpie_chats_n_more_models, rest.size, rest.size),
                    null,
                    if (priced) magpieUsd(rest.sumOf { it.cost }) else magpieCount(rest.sumOf { it.requests }),
                    magpiePercent(restValue / total),
                )
            }
        }
    }
}

@Composable
private fun ChatsMixRow(color: Color, name: String, detail: String?, value: String, share: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f)) {
            Text(name, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
        }
        Text(value, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1)
        Text(share, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 34.dp))
    }
}

@Composable
private fun ChatsList(reply: ChatsReply, list: List<ChatsChat>, palette: ChatsPalette, onOpen: (ChatsChat) -> Unit) {
    var shown by remember(list) { mutableIntStateOf(PAGE) }
    val maxCost = list.maxOfOrNull { it.cost ?: 0.0 } ?: 0.0
    val maxTokens = list.maxOfOrNull { it.tokens.total } ?: 0L
    MagpieCard(title = stringResource(Res.string.magpie_chats_list_title), subtitle = chatsPeriodSpan(reply.days)) {
        if (list.isEmpty()) {
            MagpieEmpty(
                if (reply.days == 1) stringResource(Res.string.magpie_chats_empty_today) else stringResource(Res.string.magpie_chats_empty_days, reply.days),
            )
            return@MagpieCard
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 640.dp
            Column {
                list.take(shown).forEachIndexed { index, chat ->
                    if (index > 0) MagpieDivider()
                    ChatsRow(chat, palette, maxCost, maxTokens, reply.totals.cost, wide) { onOpen(chat) }
                }
            }
        }
        if (list.size > shown) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.magpie_chats_showing, magpieCount(shown), magpieCount(list.size)),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.weight(1f),
                )
                Button(
                    stringResource(Res.string.magpie_chats_show_more, minOf(PAGE, list.size - shown)),
                    onClick = { shown += PAGE },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                )
            }
        }
    }
}

@Composable
private fun chatsPeriodSpan(days: Int): String =
    if (days == 1) stringResource(Res.string.magpie_chats_span_today) else stringResource(Res.string.magpie_chats_span_days, days)

@Composable
internal fun chatsTitle(chat: ChatsChat): String = chat.title.ifBlank { stringResource(Res.string.magpie_chats_untitled) }

@Composable
internal fun chatsSourceLabel(source: String): String = when (source.lowercase()) {
    "local", "gui" -> stringResource(Res.string.magpie_chats_source_desktop)
    "cli", "tui" -> stringResource(Res.string.magpie_chats_source_terminal)
    "oneshot" -> stringResource(Res.string.magpie_chats_source_oneshot)
    "cron" -> stringResource(Res.string.magpie_chats_source_scheduled)
    "subagent" -> stringResource(Res.string.magpie_chats_source_subagent)
    "tool" -> stringResource(Res.string.magpie_chats_source_tool)
    "api" -> "API"
    "" -> stringResource(Res.string.magpie_chats_source_chat)
    else -> source.replaceFirstChar { it.uppercase() }
}

/** When the chat was last active, where it ran and its subagents, as one quiet line. */
@Composable
private fun chatsMeta(chat: ChatsChat): String = listOfNotNull(
    magpieAgo(chat.lastAt),
    chatsSourceLabel(chat.source),
    chat.subagents.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_chats_n_subagents, it, it) },
).joinToString(" · ")

/** A bar's length on a square-root scale, so small chats stay visible. */
private fun chatsBar(value: Double, max: Double): Float =
    if (max > 0 && value > 0) sqrt(value / max).toFloat().coerceIn(0.03f, 1f) else 0f

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatsRow(chat: ChatsChat, palette: ChatsPalette, maxCost: Double, maxTokens: Long, totalCost: Double, wide: Boolean, onClick: () -> Unit) {
    val models = chat.models.filter { it.name.isNotBlank() }
    val priced = models.any { (it.cost ?: 0.0) > 0 }
    val modelParts = models.map { if (priced) it.cost ?: 0.0 else it.requests.toDouble() }
    val cost = chat.cost
    val failed = chat.errors ?: 0
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    chatsTitle(chat),
                    style = Theme[typography][body].copy(fontWeight = if (chat.title.isBlank()) FontWeight.Normal else FontWeight.Medium),
                    color = if (chat.title.isBlank()) Theme[colors][textSecondary] else Theme[colors][text],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    val meta = Theme[typography][caption]
                    Text(chatsMeta(chat), style = meta, color = Theme[colors][textTertiary])
                    models.firstOrNull()?.let { first ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MagpieLegend(palette.of(first.name), chatsModelName(first.name))
                            if (models.size > 1) {
                                Text(pluralStringResource(Res.plurals.magpie_chats_n_plus_models, models.size - 1, models.size - 1), style = meta, color = Theme[colors][textTertiary])
                            }
                        }
                    }
                }
            }
            if (wide) {
                Column(Modifier.width(210.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val t = chat.tokens
                    Text(
                        stringResource(Res.string.magpie_chats_tokens_line, magpieCount(t.fresh), magpieCount(t.cached), magpieCount(t.output)),
                        style = Theme[typography][caption],
                        color = Theme[colors][textSecondary],
                        maxLines = 1,
                    )
                    ChatsSplitBar(chatsBar(t.total.toDouble(), maxTokens.toDouble()), chatsTokenParts(t).map { it.toDouble() }, ChatsTokenColors, false)
                }
            }
            Column(
                if (wide) Modifier.width(150.dp) else Modifier.widthIn(min = 72.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (chat.estimate && cost != null) MagpiePill(stringResource(Res.string.magpie_chats_est))
                    Text(
                        cost?.let(::magpieUsd) ?: stringResource(Res.string.magpie_chats_no_price),
                        style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold),
                        color = if (cost == null || chat.estimate) Theme[colors][textSecondary] else Theme[colors][text],
                        maxLines = 1,
                    )
                }
                Text(
                    when {
                        !chat.matched -> stringResource(
                            Res.string.magpie_chats_row_by_hermes,
                            pluralStringResource(Res.plurals.magpie_chats_n_calls, chatsQuantity(chat.requests), magpieCount(chat.requests)),
                        )
                        failed > 0 -> stringResource(Res.string.magpie_chats_row_requests_failed, magpieCount(chat.requests), magpieCount(failed))
                        else -> stringResource(Res.string.magpie_chats_requests_short, magpieCount(chat.requests))
                    },
                    style = Theme[typography][caption],
                    color = if (chat.matched && failed > 0) Theme[colors][danger] else Theme[colors][textTertiary],
                    maxLines = 1,
                )
                if (!chat.estimate && totalCost > 0 && cost != null) {
                    Text(magpiePercent(cost / totalCost), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                }
            }
            UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
        val split = modelParts.any { it > 0 }
        val quiet = Theme[colors][textTertiary]
        val accentColor = Theme[colors][accent]
        ChatsSplitBar(
            chatsBar(cost ?: 0.0, maxCost),
            if (split) modelParts else listOf(1.0),
            if (split) models.map { palette.of(it.name) } else listOf(if (chat.estimate) quiet else accentColor),
            chat.estimate,
        )
    }
}

/** A track filled to [fraction], the fill split into [parts] in [partColors]. */
@Composable
private fun ChatsSplitBar(fraction: Float, parts: List<Double>, partColors: List<Color>, dim: Boolean, height: Dp = 6.dp) {
    val track = Theme[colors][surface3]
    val series = magpieSeries()
    Canvas(Modifier.fillMaxWidth().height(height)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        val filled = size.width * fraction
        val total = parts.sum()
        if (filled <= 0f || total <= 0) return@Canvas
        var x = 0f
        parts.forEachIndexed { i, part ->
            if (part <= 0 || x >= filled) return@forEachIndexed
            val w = (filled * (part / total).toFloat()).coerceAtLeast(2f).coerceAtMost(filled - x)
            val c = partColors.getOrElse(i) { series[i % series.size] }
            drawRect(if (dim) c.copy(alpha = 0.55f) else c, topLeft = Offset(x, 0f), size = Size(w, size.height))
            x += w
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatsFoot(reply: ChatsReply) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The rows show their tokens only this wide (see ChatsList), so only then is their legend needed.
        val wide = maxWidth >= 640.dp
        Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (wide) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ChatsTokenNames.forEachIndexed { i, name -> MagpieLegend(ChatsTokenColors[i], stringResource(name)) }
                }
            }
            ChatsNote(stringResource(Res.string.magpie_chats_bars_note))
            ChatsHow(reply)
        }
    }
}

@Composable
private fun ChatsHow(reply: ChatsReply) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UnstyledIcon(Lucide.Info, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.padding(top = 1.dp).size(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.magpie_chats_how_title), style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][textSecondary])
            Text(stringResource(Res.string.magpie_chats_how_text), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            if (reply.filter.isNotBlank()) Text(reply.filter, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.padding(top = 4.dp))
            if (reply.truncated) Text(stringResource(Res.string.magpie_chats_truncated), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

/** What [kind] of cost this is, in words. */
internal fun chatsCostSourceText(kind: ChatsCostSource): StringResource = when (kind) {
    ChatsCostSource.Magpie -> Res.string.magpie_chats_source_magpie
    ChatsCostSource.Hermes -> Res.string.magpie_chats_source_hermes
    ChatsCostSource.Price -> Res.string.magpie_chats_source_price
    ChatsCostSource.None -> Res.string.magpie_chats_source_none
}

/** One chat in full: what it cost and how that was worked out, its requests and tokens, its models, its day. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieChatsDetail(chat: ChatsChat, reply: ChatsReply, mainColor: Color, colorOf: (String) -> Color) {
    val cost = chat.cost
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                chatsTitle(chat),
                style = Theme[typography][headingStyle],
                color = Theme[colors][text],
                modifier = Modifier.semantics { heading() },
            )
            Text(
                listOfNotNull(
                    chatsSourceLabel(chat.source),
                    stringResource(Res.string.magpie_chats_detail_started, magpieAgo(chat.startedAt)),
                    stringResource(Res.string.magpie_chats_detail_last, magpieAgo(chat.lastAt)),
                    chat.subagents.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.magpie_chats_n_subagents, it, it) },
                ).joinToString(" · "),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    cost?.let(::magpieUsd) ?: stringResource(Res.string.magpie_chats_no_price),
                    style = Theme[typography][title].copy(fontSize = 28.sp, fontWeight = FontWeight.SemiBold),
                    color = if (cost == null) Theme[colors][textSecondary] else Theme[colors][text],
                )
                if (chat.estimate && cost != null) MagpiePill(stringResource(Res.string.magpie_chats_est))
            }
            Text(stringResource(chatsCostSourceText(chat.kind)), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        MagpieStatGrid(
            listOf(
                MagpieStat(magpieCount(chat.requests), stringResource(Res.string.magpie_chats_stat_requests)),
                MagpieStat(
                    chat.errors?.let(::magpieCount) ?: "—",
                    stringResource(Res.string.magpie_chats_detail_failed),
                    tone = if ((chat.errors ?: 0) > 0) MagpieTone.Bad else MagpieTone.Neutral,
                ),
                MagpieStat(chatsTokenCount(chat.tokens.total), stringResource(Res.string.magpie_chats_stat_tokens)),
                MagpieStat(
                    if (chat.matched && reply.totals.cost > 0 && cost != null) magpiePercent(cost / reply.totals.cost) else "—",
                    stringResource(Res.string.magpie_chats_detail_share),
                ),
            ),
            minTileWidth = 150.dp,
        )
        ChatsTokensBlock(chat.tokens)
        ChatsModelsBlock(chat, colorOf)
        ChatsActivityBlock(chat, reply, mainColor)
    }
}

/** The chat's tokens as one split bar and its parts with their counts. */
@Composable
private fun ChatsTokensBlock(tokens: ChatsTokens) {
    if (tokens.total <= 0) return
    val parts = chatsTokenParts(tokens)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MagpieSectionTitle(stringResource(Res.string.magpie_chats_stat_tokens))
        MagpieShareBar(parts.map { it.toDouble() }, ChatsTokenColors)
        MagpieChatsTokenLegend(parts)
    }
}

/** The token parts two to a row: swatch, name, count. */
@Composable
internal fun MagpieChatsTokenLegend(parts: List<Long>) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ChatsTokenNames.indices.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                pair.forEach { i ->
                    Row(
                        Modifier.weight(1f).semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(ChatsTokenColors[i], RoundedCornerShape(2.dp)))
                        Text(
                            stringResource(ChatsTokenNames[i]),
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][textSecondary],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(chatsTokenCount(parts.getOrElse(i) { 0L }), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatsModelsBlock(chat: ChatsChat, colorOf: (String) -> Color) {
    val models = chat.models.filter { it.name.isNotBlank() }
    if (models.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MagpieSectionTitle(stringResource(Res.string.magpie_chats_detail_models))
        models.forEach { m ->
            ChatsMixRow(
                colorOf(m.name),
                chatsModelName(m.name),
                if (m.requests > 0) pluralStringResource(Res.plurals.magpie_chats_n_requests, chatsQuantity(m.requests), magpieCount(m.requests)) else null,
                m.cost?.let(::magpieUsd) ?: "—",
                if (chat.requests > 0 && m.requests > 0) magpiePercent(m.requests.toDouble() / chat.requests) else "",
            )
        }
    }
}

@Composable
private fun ChatsActivityBlock(chat: ChatsChat, reply: ChatsReply, color: Color) {
    val slotSeconds = reply.activitySlotSeconds.coerceAtLeast(60)
    val count = DAY_SECONDS / slotSeconds
    val slots = chat.slots
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MagpieSectionTitle(stringResource(Res.string.magpie_chats_day_title))
        if (slots.isEmpty()) {
            MagpieEmpty(stringResource(Res.string.magpie_chats_detail_no_activity))
            return@Column
        }
        val values = DoubleArray(count)
        val failed = BooleanArray(count)
        slots.forEach { s ->
            if (s.slot in 0 until count) {
                values[s.slot] += s.requests.toDouble()
                if (s.errors > 0) failed[s.slot] = true
            }
        }
        val bad = Theme[colors][danger]
        MagpieBars(values.toList(), height = 64.dp, color = color, barColors = failed.map { if (it) bad else color })
        ChatsAxis()
        Text(
            stringResource(
                Res.string.magpie_chats_detail_activity,
                slots.sumOf { it.requests }.let { pluralStringResource(Res.plurals.magpie_chats_n_requests, chatsQuantity(it), magpieCount(it)) },
            ),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}
