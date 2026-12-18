package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.CalendarDays
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Hourglass
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Newspaper
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Sunrise
import com.composables.icons.lucide.Wallet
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
import dev.hermeskotlin.ui.inbox.LunaFeedCard
import dev.hermeskotlin.ui.inbox.LunaFeedDivider
import dev.hermeskotlin.ui.inbox.LunaFeedLabel
import dev.hermeskotlin.ui.inbox.LunaFeedRow
import dev.hermeskotlin.ui.inbox.LunaFeedSkeleton
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import com.composables.icons.lucide.CloudRain
import com.composables.icons.lucide.Package
import com.composables.icons.lucide.Users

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
 * coming up and what changed. Tapping an item discusses it: a chat opens with the item quoted. The brief is written by
 * an ordinary cron job the user creates here, after a confirmation that says when it runs and that each run is a paid
 * model turn. [embedded]: drawn inside Today's own scrolling page, without a scroll of its own.
 */
@Composable
internal fun TodayBriefView(
    gateway: GatewayUrl,
    profile: String?,
    opener: ProactiveOpener,
    embedded: Boolean = false,
    /** Opens the brief on its own page, from the overview's card; null there. */
    onReadAll: (() -> Unit)? = null,
) {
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

    val content: @Composable () -> Unit = {
        BriefStateView(
            state = state,
            plan = plan,
            problem = problem,
            onPlan = { plan = it },
            onCreate = { confirm = plan },
            onRetry = { loads++ },
            onRefresh = { s ->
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
            onDoIt = { job, item -> opener.open(job.profile, null, item.title, ComposeDraft(briefYes(item), start = DraftStart.Send)) },
            onDiscuss = { job, item -> opener.open(job.profile, null, item.title, ComposeDraft(briefQuote(item), start = DraftStart.Typing)) },
            play = { brief ->
                val spoken = listOfNotNull(brief.greeting, brief.headline, brief.summary).joinToString(". ")
                if (spoken.isNotBlank()) ProactivePlayButton(voice, "proactive-brief", spoken, gateway, profile)
            },
            onReadAll = onReadAll,
        )
    }
    if (embedded) {
        content()
    } else {
        Column(Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding)) { content() }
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

/**
 * The brief part of Today, from its state: a skeleton while it loads, a retry when the gateway can't be reached, the
 * setup card on first run, else the brief's cards. [play] draws the read-aloud button for a brief (none in pictures).
 */
@Composable
internal fun BriefStateView(
    state: BriefTabState,
    plan: ProactiveBriefPlan,
    problem: String?,
    onPlan: (ProactiveBriefPlan) -> Unit,
    onCreate: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: (BriefTabState.Ready) -> Unit,
    onDoIt: (CronJob, ProactiveBriefItem) -> Unit,
    onDiscuss: (CronJob, ProactiveBriefItem) -> Unit,
    play: @Composable (ProactiveBrief) -> Unit = {},
    /** Opens the whole brief on a page of its own (the overview's link). */
    onReadAll: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 12.dp)) }
        when (state) {
            BriefTabState.Loading -> LunaFeedSkeleton(cards = 1, rows = 3, inset = false)
            BriefTabState.Offline -> LunaFeedCard {
                ProactiveNote(stringResource(Res.string.proactive_offline)) {
                    Button(stringResource(Res.string.proactive_retry), onClick = onRetry, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                }
            }
            BriefTabState.NoJob -> BriefSetup(plan, onPlan = onPlan, onCreate = onCreate)
            is BriefTabState.Ready -> {
                BriefHeaderCard(state, onRefresh = { onRefresh(state) }, play = play)
                state.brief?.let { brief ->
                    BriefCards(
                        brief,
                        onDoIt = { onDoIt(state.job, it) },
                        onDiscuss = { onDiscuss(state.job, it) },
                        itemLimit = if (onReadAll != null) 3 else Int.MAX_VALUE,
                    )
                }
                if (onReadAll != null && state.brief != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(stringResource(Res.string.luna_today_read_brief), onClick = onReadAll, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    }
                }
            }
        }
    }
}

/** The brief's own card: the moon, its greeting, when it was written (Play and Refresh), its headline and summary. */
@Composable
private fun BriefHeaderCard(s: BriefTabState.Ready, onRefresh: () -> Unit, play: @Composable (ProactiveBrief) -> Unit) {
    val brief = s.brief
    LunaFeedCard {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MoonOrb(30.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    brief?.greeting?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.luna_today_brief_title),
                    style = Theme[typography][dev.hermeskotlin.designsystem.heading],
                    color = Theme[colors][text],
                    maxLines = 1,
                )
                val at = brief?.at
                Text(
                    when {
                        s.running -> stringResource(Res.string.proactive_brief_running)
                        at != null -> stringResource(Res.string.proactive_brief_written, messageTime(at, uses24HourClock()))
                        else -> stringResource(Res.string.proactive_brief_none_yet)
                    },
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                )
            }
            if (s.job.paused) Tag(stringResource(Res.string.proactive_paused))
            if (brief != null) play(brief)
            IconButton(
                Lucide.RefreshCw,
                contentDescription = stringResource(Res.string.proactive_brief_refresh),
                enabled = !s.running,
                onClick = onRefresh,
                tint = Theme[colors][textSecondary],
            )
        }
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (brief == null) {
                Text(stringResource(Res.string.proactive_brief_none_yet_detail, s.job.scheduleDisplay), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            } else {
                brief.headline?.let { Text(it, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text]) }
                brief.summary?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
            }
        }
    }
}

/** The first-run card: what the brief is, when it runs (a morning hour, an optional evening one), and Set up. */
@Composable
private fun BriefSetup(plan: ProactiveBriefPlan, onPlan: (ProactiveBriefPlan) -> Unit, onCreate: () -> Unit) {
    LunaFeedCard {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TintedIcon(Lucide.Sunrise, Theme[colors][tintAmber], size = TintedIconSize.Large)
                Text(
                    stringResource(Res.string.proactive_brief_setup_title),
                    style = Theme[typography][dev.hermeskotlin.designsystem.heading],
                    color = Theme[colors][text],
                    modifier = Modifier.weight(1f),
                )
            }
            Text(stringResource(Res.string.proactive_brief_setup_detail), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            Text(stringResource(Res.string.proactive_brief_morning), style = Theme[typography][label], color = Theme[colors][textSecondary])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (hour in listOf(6, 7, 8, 9)) Chip(clock(hour), selected = plan.morningHour == hour, onClick = { onPlan(plan.copy(morningHour = hour)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.proactive_brief_evening), style = Theme[typography][label], color = Theme[colors][textSecondary], modifier = Modifier.weight(1f))
                Chip(stringResource(Res.string.proactive_off), selected = !plan.evening, onClick = { onPlan(plan.copy(evening = false)) })
                Chip(clock(plan.eveningHour), selected = plan.evening, onClick = { onPlan(plan.copy(evening = true)) })
            }
            Text(stringResource(Res.string.proactive_paid_note), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Button(stringResource(Res.string.proactive_brief_setup_button), onClick = onCreate, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * The brief's sections as cards, decisions waiting on the user first (under Needs you): each item a row with an icon
 * for its kind, its time or when it's due (overdue in the warning colour), and its detail. Tapping an item discusses
 * it; a suggestion with an action also has Do it.
 */
@Composable
internal fun BriefCards(
    brief: ProactiveBrief,
    onDoIt: (ProactiveBriefItem) -> Unit,
    onDiscuss: (ProactiveBriefItem) -> Unit,
    itemLimit: Int = Int.MAX_VALUE,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val decisions = brief.decisions
        if (decisions.isNotEmpty()) {
            LunaFeedLabel(stringResource(Res.string.proactive_brief_needs_you))
            LunaFeedCard {
                decisions.forEachIndexed { i, item ->
                    if (i > 0) LunaFeedDivider()
                    BriefItemRow(item, sectionId = "needs", suggestion = false, onDoIt, onDiscuss)
                }
            }
        }
        // The overview keeps decisions visible and leaves room for the schedule and the rest of Today.
        var remaining = itemLimit
        for (section in brief.sections) {
            if (remaining == 0) break
            val items = section.items.filterNot { it.decision }.take(remaining)
            if (items.isEmpty()) continue
            remaining -= items.size
            LunaFeedLabel(section.title)
            LunaFeedCard {
                items.forEachIndexed { i, item ->
                    if (i > 0) LunaFeedDivider()
                    BriefItemRow(item, sectionId = section.id, suggestion = section.id == "suggestions", onDoIt, onDiscuss)
                }
            }
        }
    }
}

@Composable
private fun BriefItemRow(item: ProactiveBriefItem, sectionId: String, suggestion: Boolean, onDoIt: (ProactiveBriefItem) -> Unit, onDiscuss: (ProactiveBriefItem) -> Unit) {
    val (icon, tint) = briefItemLook(item, sectionId)
    val area = item.area
    val action = item.action.takeIf { suggestion }
    LunaFeedRow(
        headline = item.title,
        detail = item.detail,
        icon = icon,
        tint = tint,
        time = item.time ?: item.`when`,
        timeColor = when {
            item.overdue -> Theme[colors][warning]
            item.time != null -> Theme[colors][accentText]
            else -> Theme[colors][textTertiary]
        },
        onClick = { onDiscuss(item) },
        onClickLabel = stringResource(Res.string.proactive_discuss),
        detailLines = 3,
        extra = if (area != null || action != null) {
            {
                if (area != null) Text(area, style = Theme[typography][caption], color = Theme[colors][textTertiary])
                if (action != null) {
                    Row(Modifier.padding(top = 6.dp)) {
                        Button(stringResource(Res.string.proactive_do_it), onClick = { onDoIt(item) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Play)
                    }
                }
            }
        } else {
            null
        },
    )
}

/** An item's icon and tint: by its kind when it says, else by its section. */
@Composable
private fun briefItemLook(item: ProactiveBriefItem, sectionId: String): Pair<ImageVector, Color> = when {
    item.decision || sectionId == "needs" -> Lucide.ShieldAlert to Theme[colors][accent]
    else -> briefWordLook(item.title + " " + item.detail.orEmpty()) ?: briefKindLook(item, sectionId)
}

/** An icon for what an item says (weather, a parcel, a meeting, a payment), when it says one of those. */
@Composable
private fun briefWordLook(words: String): Pair<ImageVector, Color>? {
    val w = words.lowercase()
    return when {
        listOf("rain", "snow", "storm", "umbrella", "weather").any { it in w } -> Lucide.CloudRain to Theme[colors][tintSky]
        listOf("parcel", "package", "delivery", "courier").any { it in w } -> Lucide.Package to Theme[colors][tintAmber]
        listOf("meeting", "review", "call", "interview").any { it in w } -> Lucide.Users to Theme[colors][tintPeriwinkle]
        listOf("pay", "invoice", "bill", "rent").any { it in w } -> Lucide.Wallet to Theme[colors][tintMint]
        else -> null
    }
}

/** An item's icon and tint by its kind when it says, else by its section. */
@Composable
private fun briefKindLook(item: ProactiveBriefItem, sectionId: String): Pair<ImageVector, Color> = when {
    item.kind == "schedule" -> Lucide.CalendarClock to Theme[colors][tintPeriwinkle]
    item.kind == "follow_up" -> Lucide.Clock to Theme[colors][tintAmber]
    item.kind == "change" -> Lucide.Repeat to Theme[colors][tintSky]
    sectionId == "today" -> Lucide.CalendarClock to Theme[colors][tintPeriwinkle]
    sectionId == "due" -> Lucide.Hourglass to Theme[colors][tintRose]
    sectionId == "suggestions" -> Lucide.Sparkles to Theme[colors][tintLilac]
    sectionId == "coming_up" -> Lucide.CalendarDays to Theme[colors][tintPeriwinkle]
    sectionId == "money" -> Lucide.Wallet to Theme[colors][tintMint]
    else -> Lucide.Newspaper to Theme[colors][tintSilver]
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
