package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.proactive.ProactiveBrief
import dev.hermeskotlin.core.proactive.ProactiveBriefItem
import dev.hermeskotlin.core.proactive.ProactiveBriefJob
import dev.hermeskotlin.core.proactive.ProactiveBriefPlan
import dev.hermeskotlin.core.proactive.ProactiveBriefReader
import dev.hermeskotlin.core.proactive.ProactiveStore
import dev.hermeskotlin.core.proactive.proactiveSummaryModel
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The brief tab's state. */
internal sealed interface BriefTabState {
    data object Loading : BriefTabState
    data object Offline : BriefTabState

    /** No brief job on the gateway yet. */
    data object NoJob : BriefTabState
    data class Ready(val job: CronJob, val brief: ProactiveBrief?, val running: Boolean = false) : BriefTabState
}

/**
 * The daily brief as cards: decisions waiting on the user first, then today, due soon, suggestions (with Do it),
 * coming up and what changed. Discuss opens a chat with the item quoted. The brief is written by an ordinary cron job
 * the user creates here, after a confirmation that says when it runs and that each run is a paid model turn.
 */
@Composable
internal fun TodayBriefView(gateway: GatewayUrl, profile: String?, opener: ProactiveOpener) {
    val reader = remember { proactiveKoin<ProactiveBriefReader>() }
    val cron = remember { proactiveKoin<CronApi>() }
    val store = remember { proactiveKoin<ProactiveStore>() }
    val platform = remember { proactiveKoin<ProactivePlatform>() }
    val settings = rememberProactiveSettingsStore()?.settings?.value ?: AppSettings()
    val scope = rememberCoroutineScope()
    val voice = rememberProactiveReadAloud()
    var state by remember(gateway) { mutableStateOf<BriefTabState>(BriefTabState.Loading) }
    var loads by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<ProactiveBriefPlan?>(null) }
    var plan by remember { mutableStateOf(ProactiveBriefPlan()) }
    var problem by remember { mutableStateOf<String?>(null) }
    if (reader == null || cron == null) return ProactiveNote(stringResource(Res.string.proactive_unavailable))

    suspend fun load() {
        state = when (val job = reader.job(gateway)) {
            is ApiResult.Success -> job.value?.let { BriefTabState.Ready(it, reader.latest(gateway, it)) } ?: BriefTabState.NoJob
            else -> BriefTabState.Offline
        }
        val brief = (state as? BriefTabState.Ready)?.brief
        if (brief != null && store != null) {
            store.updateWidget { it.copy(headline = brief.headline ?: brief.summary, rows = brief.widgetRows(), briefAt = ((brief.at ?: 0.0) * 1000).toLong()) }
            platform?.refreshWidgets()
        }
    }
    LaunchedEffect(gateway, loads) { load() }

    Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        when (val s = state) {
            BriefTabState.Loading -> Spinner()
            BriefTabState.Offline -> ProactiveNote(stringResource(Res.string.proactive_offline)) {
                Button(stringResource(Res.string.proactive_retry), onClick = { loads++ }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
            }
            BriefTabState.NoJob -> BriefSetup(plan, onPlan = { plan = it }, onCreate = { confirm = plan })
            is BriefTabState.Ready -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val at = s.brief?.at
                    Text(
                        when {
                            s.running -> stringResource(Res.string.proactive_brief_running)
                            at != null -> stringResource(Res.string.proactive_brief_written, messageTime(at, uses24HourClock()))
                            else -> stringResource(Res.string.proactive_brief_none_yet)
                        },
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        modifier = Modifier.weight(1f),
                    )
                    if (s.job.paused) Text(stringResource(Res.string.proactive_paused), style = Theme[typography][caption], color = Theme[colors][warning])
                    s.brief?.let { brief ->
                        val spoken = listOfNotNull(brief.greeting, brief.headline, brief.summary).joinToString(". ")
                        if (spoken.isNotBlank()) ProactivePlayButton(voice, "proactive-brief", spoken, gateway, profile)
                    }
                    IconButton(
                        Lucide.RefreshCw,
                        contentDescription = stringResource(Res.string.proactive_brief_refresh),
                        enabled = !s.running,
                        onClick = {
                            scope.launch {
                                // Runs the job now (a paid turn the user asked for), then looks for its answer a while.
                                if (cron.trigger(gateway, s.job.id, s.job.profile) !is ApiResult.Success) {
                                    problem = null
                                    loads++
                                    return@launch
                                }
                                state = s.copy(running = true)
                                val before = s.brief?.at
                                repeat(REFRESH_POLLS) {
                                    delay(REFRESH_POLL_MS)
                                    val latest = reader.latest(gateway, s.job)
                                    if (latest != null && latest.at != before) {
                                        loads++
                                        return@launch
                                    }
                                }
                                loads++
                            }
                        },
                    )
                }
                val brief = s.brief
                if (brief == null) {
                    ProactiveNote(stringResource(Res.string.proactive_brief_none_yet_detail, s.job.scheduleDisplay))
                } else {
                    BriefCards(brief, onDoIt = { item ->
                        opener.open(s.job.profile, null, item.title, ComposeDraft(briefYes(item), start = DraftStart.Send))
                    }, onDiscuss = { item ->
                        opener.open(s.job.profile, null, item.title, ComposeDraft(briefQuote(item), start = DraftStart.Typing))
                    })
                }
            }
        }
    }
    val pending = confirm
    if (pending != null) {
        Dialog(
            visible = true,
            onDismissRequest = { confirm = null },
            title = stringResource(Res.string.proactive_brief_confirm_title),
            message = stringResource(
                if (pending.evening) Res.string.proactive_brief_confirm_two else Res.string.proactive_brief_confirm_one,
                clock(pending.morningHour), clock(pending.eveningHour),
            ),
            actions = {
                Button(stringResource(Res.string.proactive_cancel), onClick = { confirm = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.proactive_create), onClick = {
                    confirm = null
                    scope.launch {
                        val made = cron.create(gateway, ProactiveBriefJob.draft(pending, settings.proactiveSummaryModel()))
                        problem = if (made is ApiResult.Success) null else (made as? ApiResult.Failed)?.message ?: made.toString()
                        if (made is ApiResult.Success) {
                            proactiveFollow(gateway, made.value.id)
                            state = BriefTabState.Ready(made.value, null)
                            loads++
                        }
                    }
                })
            },
        )
    }
}

@Composable
private fun BriefSetup(plan: ProactiveBriefPlan, onPlan: (ProactiveBriefPlan) -> Unit, onCreate: () -> Unit) {
    ProactiveCard(stringResource(Res.string.proactive_brief_setup_title)) {
        Text(stringResource(Res.string.proactive_brief_setup_detail), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        Text(stringResource(Res.string.proactive_brief_morning), style = Theme[typography][body], color = Theme[colors][text])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (hour in listOf(6, 7, 8, 9)) Chip(clock(hour), selected = plan.morningHour == hour, onClick = { onPlan(plan.copy(morningHour = hour)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.proactive_brief_evening), style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
            Chip(stringResource(Res.string.proactive_off), selected = !plan.evening, onClick = { onPlan(plan.copy(evening = false)) })
            Chip(clock(plan.eveningHour), selected = plan.evening, onClick = { onPlan(plan.copy(evening = true)) })
        }
        Text(stringResource(Res.string.proactive_paid_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        Button(stringResource(Res.string.proactive_brief_setup_button), onClick = onCreate, size = ButtonSize.Small)
    }
}

@Composable
internal fun BriefCards(brief: ProactiveBrief, onDoIt: (ProactiveBriefItem) -> Unit, onDiscuss: (ProactiveBriefItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProactiveCard {
            brief.greeting?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary]) }
            brief.headline?.let { Text(it, style = Theme[typography][heading], color = Theme[colors][text]) }
            brief.summary?.let { Text(it, style = Theme[typography][body], color = Theme[colors][textSecondary]) }
        }
        val decisions = brief.decisions
        if (decisions.isNotEmpty()) ProactiveCard(stringResource(Res.string.proactive_brief_needs_you)) {
            decisions.forEach { BriefItemRow(it, suggestion = false, onDoIt, onDiscuss) }
        }
        for (section in brief.sections) {
            val items = section.items.filterNot { it.decision }
            if (items.isEmpty()) continue
            ProactiveCard(section.title) {
                items.forEach { BriefItemRow(it, suggestion = section.id == "suggestions", onDoIt, onDiscuss) }
            }
        }
    }
}

@Composable
private fun BriefItemRow(item: ProactiveBriefItem, suggestion: Boolean, onDoIt: (ProactiveBriefItem) -> Unit, onDiscuss: (ProactiveBriefItem) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            item.time?.let { Text(it, style = Theme[typography][label], color = Theme[colors][accentText]) }
            Text(item.title, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
            item.`when`?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][if (item.overdue) warning else textTertiary]) }
        }
        item.detail?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary]) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            item.area?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f)) }
                ?: Row(Modifier.weight(1f)) {}
            if (suggestion && item.action != null) {
                Button(stringResource(Res.string.proactive_do_it), onClick = { onDoIt(item) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play)
            }
            Button(stringResource(Res.string.proactive_discuss), onClick = { onDiscuss(item) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.MessageSquare)
        }
    }
}

/** What Do it sends: a yes to the suggestion's action. */
internal fun briefYes(item: ProactiveBriefItem): String =
    "Yes, please go ahead with this from my daily brief: ${item.action ?: item.title}"

/** What Discuss puts in the composer: the item quoted, for the user to say more. */
internal fun briefQuote(item: ProactiveBriefItem): String = buildString {
    append("> ").append(item.title)
    item.detail?.let { append("\n> ").append(it) }
    append("\n\n")
}

private fun clock(hour: Int) = "${hour.toString().padStart(2, '0')}:00"

private const val REFRESH_POLLS = 18
private const val REFRESH_POLL_MS = 10_000L
