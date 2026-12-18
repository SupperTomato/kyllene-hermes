package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.designsystem.components.glass

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.compactCount
import dev.hermeskotlin.core.insights.RankedChat
import dev.hermeskotlin.core.insights.UsageBudget
import dev.hermeskotlin.core.insights.UsageDay
import dev.hermeskotlin.core.insights.UsageReport
import dev.hermeskotlin.core.insights.hourlyTokens
import dev.hermeskotlin.core.insights.rankChatsByTokens
import dev.hermeskotlin.core.insights.usageCalendar
import dev.hermeskotlin.core.settings.ModelsUsageSettings
import dev.hermeskotlin.core.settings.ModelsUsageSpendCaps
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.usd
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.time.Clock

/** What the Insights page needs for its extras; absent in previews, which then show none. */
class InsightsExtrasHost(
    val state: InsightsExtrasState,
    val setAllProfiles: (Boolean) -> Unit,
    val updateSettings: ((ModelsUsageSettings) -> ModelsUsageSettings) -> Unit,
    val onOpenChat: ((id: String, title: String?) -> Unit)?,
    /** The page's own report and period's days, for the CSV and the usage card. */
    val exportCsv: (List<UsageDay>) -> Unit,
    val shareCard: (UsageReport) -> Unit,
)

val LocalInsightsExtras = staticCompositionLocalOf<InsightsExtrasHost?> { null }

/** [state] with every profile's usage in place of the one profile's while the all-profiles view is on. */
internal fun InsightsUiState.withAllProfiles(extras: InsightsExtrasState): InsightsUiState =
    if (!extras.allProfiles) this
    else copy(report = extras.combined, loading = extras.combinedLoading, error = if (extras.combinedLoading) null else error)

/** The all-profiles switch, shown above the report. */
@Composable
internal fun InsightsAllProfilesChip(modifier: Modifier = Modifier) {
    val host = LocalInsightsExtras.current ?: return
    Row(modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(stringResource(Res.string.models_usage_this_profile), selected = !host.state.allProfiles, onClick = { host.setAllProfiles(false) })
        Chip(stringResource(Res.string.models_usage_all_profiles), selected = host.state.allProfiles, onClick = { host.setAllProfiles(true) })
    }
}

/** The Insights extras under the report: budgets, chats by tokens, today by hour, the month's calendar and exports. */
@Composable
internal fun InsightsExtras(report: UsageReport, days: List<UsageDay>) {
    val host = LocalInsightsExtras.current ?: return
    val state = host.state
    val settings = LocalAppSettings.current.modelsUsage
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Budgets(state, settings, host.updateSettings)
        if (!state.allProfiles) {
            ChatRanking(state, host.onOpenChat)
            TodayByHour(state)
        }
        UsageCalendar(report)
        BotCaps(state, settings, host.updateSettings)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.models_usage_export_csv), onClick = { host.exportCsv(days) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.models_usage_share_card), onClick = { host.shareCard(report) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    // A card's title, as the report's own cards have it.
    Text(text, style = Theme[typography][dev.hermeskotlin.designsystem.heading], color = Theme[colors][dev.hermeskotlin.designsystem.text], modifier = Modifier.semantics { heading() })
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier.fillMaxWidth().glass(shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
private fun Meter(fraction: Double, alert: Boolean, over: Boolean) {
    val shape = RoundedCornerShape(3.dp)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(shape).background(Theme[colors][surface2])) {
        Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0.0, 1.0).toFloat()).fillMaxHeight().background(
                when {
                    over -> Theme[colors][danger]
                    alert -> Theme[colors][warning]
                    else -> Theme[colors][accent]
                },
            ),
        )
    }
}

/** The monthly spend and daily token budgets against the month so far and today, with a warning past the line. */
@Composable
private fun Budgets(state: InsightsExtrasState, settings: ModelsUsageSettings, update: ((ModelsUsageSettings) -> ModelsUsageSettings) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle(stringResource(Res.string.models_usage_budgets)) }
            Button(stringResource(Res.string.models_usage_edit), onClick = { editing = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        val monthly = settings.monthlyBudgetUsd
        val daily = settings.dailyTokenBudget
        if (monthly == null && daily == null) {
            Text(stringResource(Res.string.models_usage_budgets_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        if (monthly != null) {
            val budget = UsageBudget(state.monthCost ?: 0.0, monthly, settings.budgetAlertPercent)
            Text(
                stringResource(Res.string.models_usage_month_spend, state.monthCost?.let(::usd) ?: "…", usd(monthly)),
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
            )
            Meter(budget.fraction, budget.alert, budget.over)
            if (state.monthCost != null && (budget.alert || budget.over)) {
                Text(
                    stringResource(if (budget.over) Res.string.models_usage_month_over else Res.string.models_usage_month_alert, (budget.fraction * 100).roundToInt()),
                    style = Theme[typography][bodySmall],
                    color = if (budget.over) Theme[colors][danger] else Theme[colors][warning],
                )
            }
        }
        if (daily != null) {
            val budget = UsageBudget((state.todayTokens ?: 0).toDouble(), daily.toDouble())
            Text(
                stringResource(Res.string.models_usage_today_tokens, state.todayTokens?.let(::compactCount) ?: "…", compactCount(daily)),
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
            )
            Meter(budget.fraction, budget.alert, budget.over)
            if (state.todayTokens != null && budget.over) {
                Text(stringResource(Res.string.models_usage_today_over), style = Theme[typography][bodySmall], color = Theme[colors][danger])
            }
        }
    }
    if (editing) BudgetDialog(settings, onDismiss = { editing = false }) { next ->
        update { next }
        editing = false
    }
}

@Composable
private fun BudgetDialog(settings: ModelsUsageSettings, onDismiss: () -> Unit, onSave: (ModelsUsageSettings) -> Unit) {
    val monthly = rememberTextFieldState(settings.monthlyBudgetUsd?.let(::plainNumber).orEmpty())
    val alert = rememberTextFieldState(settings.budgetAlertPercent.toString())
    val daily = rememberTextFieldState(settings.dailyTokenBudget?.toString().orEmpty())
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.models_usage_budgets),
        message = stringResource(Res.string.models_usage_budgets_note),
        actions = {
            Button(stringResource(Res.string.models_usage_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.models_usage_save), onClick = {
                onSave(
                    settings.copy(
                        monthlyBudgetUsd = monthly.number()?.takeIf { it > 0 },
                        budgetAlertPercent = alert.number()?.roundToInt()?.coerceIn(1, 100) ?: settings.budgetAlertPercent,
                        dailyTokenBudget = daily.number()?.toLong()?.takeIf { it > 0 },
                    ),
                )
            })
        },
    ) {
        NumberField(monthly, stringResource(Res.string.models_usage_monthly_budget))
        NumberField(alert, stringResource(Res.string.models_usage_alert_percent))
        NumberField(daily, stringResource(Res.string.models_usage_daily_tokens))
    }
}

@Composable
private fun NumberField(state: TextFieldState, label: String) {
    TextField(state, label = label, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
}

private fun TextFieldState.number(): Double? = text.toString().trim().replace(',', '.').toDoubleOrNull()

private fun plainNumber(value: Double): String = if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

/** The period's chats by the tokens they used, each with its share; a tap opens the chat. */
@Composable
private fun ChatRanking(state: InsightsExtrasState, onOpenChat: ((String, String?) -> Unit)?) {
    val chats = state.chats ?: return
    val ranked = remember(chats) { rankChatsByTokens(chats) }
    if (ranked.isEmpty()) return
    val untitled = stringResource(Res.string.models_usage_untitled)
    Card {
        SectionTitle(stringResource(Res.string.models_usage_chats_by_tokens))
        Text(stringResource(Res.string.models_usage_chats_by_tokens_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        for (row in ranked) RankedChatRow(row, untitled, onOpenChat)
    }
}

@Composable
private fun RankedChatRow(row: RankedChat, untitled: String, onOpenChat: ((String, String?) -> Unit)?) {
    val title = row.chat.displayTitle ?: untitled
    val percent = (row.share * 100).roundToInt()
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onOpenChat != null) Modifier.clickable(role = Role.Button) { onOpenChat(row.chat.id, row.chat.title) } else Modifier)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("${compactCount(row.chat.tokens)} · $percent%", style = Theme[typography][caption].copy(fontFamily = Theme[typography][code].fontFamily), color = Theme[colors][textSecondary])
        }
        Meter(row.share, alert = false, over = false)
        row.chat.model?.takeIf { it.isNotBlank() }?.let {
            Text(listOfNotNull(it, row.chat.cost?.let(::usd)).joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Tokens of the chats started today, by the hour they started, as 24 bars. */
@Composable
private fun TodayByHour(state: InsightsExtrasState) {
    val chats = state.chats ?: return
    val today = remember { localMoment(Clock.System.now().toEpochMilliseconds()).epochDay }
    val hours = remember(chats, today) {
        hourlyTokens(chats) { seconds -> localMoment((seconds * 1000).toLong()).takeIf { it.epochDay == today }?.hour }
    }
    val peak = hours.maxOrNull()?.takeIf { it > 0 } ?: return
    val accent = Theme[colors][accent]
    val quiet = Theme[colors][surface2]
    val spoken = stringResource(Res.string.models_usage_today_by_hour_spoken, compactCount(hours.sum()), hours.indexOf(peak))
    Card {
        SectionTitle(stringResource(Res.string.models_usage_today_by_hour))
        Canvas(Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = spoken }) {
            val slot = size.width / 24f
            val bar = slot * 0.66f
            hours.forEachIndexed { hour, tokens ->
                val h = if (tokens > 0) (tokens.toFloat() / peak * size.height).coerceAtLeast(2f) else 2f
                drawRect(if (tokens > 0) accent else quiet, topLeft = Offset(hour * slot + (slot - bar) / 2, size.height - h), size = Size(bar, h))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            for (label in listOf("0", "6", "12", "18", "23")) {
                Text(label, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
            }
        }
        Text(stringResource(Res.string.models_usage_today_by_hour_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

/** This month's days as a calendar, each shaded by the tokens it used. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageCalendar(report: UsageReport) {
    val moment = remember { localMoment(Clock.System.now().toEpochMilliseconds()) }
    val first = moment.epochDay - (moment.day - 1)
    val length = monthLength(moment.year, moment.month)
    val weeks = remember(report, first) { usageCalendar(report.daily, first, length) }
    val peak = weeks.flatten().maxOfOrNull { it?.tokens ?: 0 }?.takeIf { it > 0 } ?: return
    val accent = Theme[colors][accent]
    Card {
        SectionTitle(stringResource(Res.string.models_usage_calendar))
        for (week in weeks) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (cell in week) {
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (cell != null) {
                            val level = cell.tokens.toFloat() / peak
                            val dayNumber = cell.day.takeLast(2).trimStart('0')
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(4.dp))
                                    .background(if (cell.tokens > 0) accent.copy(alpha = 0.15f + 0.75f * level) else Color.Transparent)
                                    .border(1.dp, Theme[colors][stroke], RoundedCornerShape(4.dp))
                                    .semantics { contentDescription = "${cell.day}: ${compactCount(cell.tokens)}" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(dayNumber, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][text], textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun monthLength(year: Int, month: Int): Int = when (month) {
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

/** Each bot's spend against the caps set for it, as a ring; a tap sets its caps. */
@Composable
private fun BotCaps(state: InsightsExtrasState, settings: ModelsUsageSettings, update: ((ModelsUsageSettings) -> ModelsUsageSettings) -> Unit) {
    if (state.profiles.size < 2 && settings.botCaps.isEmpty()) return
    var editing by remember { mutableStateOf<String?>(null) }
    Card {
        SectionTitle(stringResource(Res.string.models_usage_bot_caps))
        for (profile in state.profiles) {
            val caps = settings.botCaps[profile.name]
            val spend = state.botSpend.firstOrNull { it.profile.name == profile.name }
            val fraction = listOfNotNull(
                caps?.dailyUsd?.let { cap -> (spend?.today ?: 0.0) / cap },
                caps?.monthlyUsd?.let { cap -> (spend?.month ?: 0.0) / cap },
            ).maxOrNull()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Button) { editing = profile.name },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpendRing(fraction)
                Text(profile.label, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        caps == null || !caps.any -> stringResource(Res.string.models_usage_no_cap)
                        fraction != null && spend != null -> "${(fraction * 100).roundToInt()}%"
                        else -> "…"
                    },
                    style = Theme[typography][caption],
                    color = if ((fraction ?: 0.0) >= 1.0) Theme[colors][danger] else Theme[colors][textSecondary],
                )
            }
        }
    }
    editing?.let { name ->
        CapsDialog(name, settings.botCaps[name] ?: ModelsUsageSpendCaps(), onDismiss = { editing = null }) { caps ->
            update { s -> s.copy(botCaps = if (caps.any) s.botCaps + (name to caps) else s.botCaps - name) }
            editing = null
        }
    }
}

@Composable
private fun SpendRing(fraction: Double?) {
    val track = Theme[colors][surface2]
    val fill = when {
        fraction == null -> Theme[colors][stroke]
        fraction >= 1.0 -> Theme[colors][danger]
        fraction >= 0.8 -> Theme[colors][warning]
        else -> Theme[colors][accent]
    }
    Canvas(Modifier.size(22.dp)) {
        val stroke = 3.dp.toPx()
        val inset = stroke / 2
        val box = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), box, style = Stroke(stroke))
        if (fraction != null) {
            drawArc(fill, -90f, 360f * fraction.coerceIn(0.0, 1.0).toFloat(), false, Offset(inset, inset), box, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun CapsDialog(name: String, caps: ModelsUsageSpendCaps, onDismiss: () -> Unit, onSave: (ModelsUsageSpendCaps) -> Unit) {
    val daily = rememberTextFieldState(caps.dailyUsd?.let(::plainNumber).orEmpty())
    val monthly = rememberTextFieldState(caps.monthlyUsd?.let(::plainNumber).orEmpty())
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.models_usage_caps_title, name),
        message = stringResource(Res.string.models_usage_budgets_note),
        actions = {
            Button(stringResource(Res.string.models_usage_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.models_usage_save), onClick = {
                onSave(ModelsUsageSpendCaps(daily.number()?.takeIf { it > 0 }, monthly.number()?.takeIf { it > 0 }))
            })
        },
    ) {
        NumberField(daily, stringResource(Res.string.models_usage_daily_cap))
        NumberField(monthly, stringResource(Res.string.models_usage_monthly_cap))
    }
}
