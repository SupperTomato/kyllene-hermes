package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composables.icons.lucide.CalendarCheck
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.LoaderCircle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.Ops4ChatJobLinks
import dev.hermeskotlin.core.cron.Ops4ChatJobs
import dev.hermeskotlin.core.cron.Ops4JobsChip
import dev.hermeskotlin.core.cron.Ops4JobsChipKind
import dev.hermeskotlin.core.cron.ops4Running
import dev.hermeskotlin.core.cron.problem
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.proactive.LocalProactiveChat
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.readableScheduleText
import dev.hermeskotlin.ui.sessions.shortAge
import dev.hermeskotlin.ui.sessions.shortUntil
import dev.hermeskotlin.ui.sessions.untilOf
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The chip over a chat for the scheduled jobs it made (ported from Iris's `ChatJobsChip.svelte`): a job running,
 * red after a failed run, when the next one runs, or a while after the last one ended. A tap lists them, each with
 * Run now and Pause or Resume. The jobs are read only while the chat is on screen and only for a chat that made
 * one ([Ops4ChatJobs]): once when it opens, after each scheduled-jobs tool call, when a run comes due, and every
 * minute while one runs. Nothing reads in the background.
 */
@Composable
internal fun Ops4ChatJobsChip(state: ChatState) {
    if (!LocalAppSettings.current.ops4.chatJobsChip) return
    val chat = LocalProactiveChat.current ?: return
    val chatId = state.storedSessionId ?: chat.sessionId ?: return
    val api = remember { ops4Koin<CronApi>() } ?: return
    val links = remember { ops4Koin<Ops4ChatJobLinks>() }
    // The chat's own scheduled-jobs tool calls; a reply that can't be read leaves the chip as it was.
    val (made, removed) = remember(state.messages) {
        runCatching { Ops4ChatJobs.fromMessages(state.messages) }.getOrDefault(emptyList<String>() to emptySet())
    }
    var linked by remember(chat.gateway, chatId) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(chat.gateway, chatId, made, removed) {
        linked = links?.record(chatId, made, removed) ?: (made - removed)
    }
    var jobs by remember(chat.gateway, chatId) { mutableStateOf<List<CronJob>>(emptyList()) }
    var refresh by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val chatIds = setOfNotNull(chatId, state.runtimeSessionId)
    LaunchedEffect(chat.gateway, linked, refresh) {
        if (linked.isEmpty()) {
            jobs = emptyList()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val read = api.jobs(chat.gateway)
                if (read is ApiResult.Success) jobs = Ops4ChatJobs.jobsFor(read.value, linked, chatIds)
                // Read again when something on the chip changes: a run comes due, or one in progress ends.
                val now = nowSeconds()
                val wait = when {
                    jobs.any { it.ops4Running(now) } -> RUNNING_POLL_MS
                    else -> jobs.mapNotNull { it.nextRunEpochSeconds }.filter { it > now }.minOrNull()
                        ?.let { ((it - now) * 1000).toLong() + DUE_SLACK_MS }?.coerceAtLeast(RUNNING_POLL_MS)
                } ?: return@repeatOnLifecycle
                delay(wait)
            }
        }
    }
    val chip = remember(jobs, refresh) { Ops4ChatJobs.chip(jobs, nowSeconds()) } ?: return
    var open by remember { mutableStateOf(false) }
    Ops4JobsChipView(chip, onClick = { open = true })
    if (open) {
        Ops4ChatJobsSheet(chip.jobs, chat.gateway, api, onDismiss = { open = false }, onChanged = { refresh++ })
    }
}

/** The chip itself, drawn from what [Ops4ChatJobs.chip] decided. */
@Composable
internal fun Ops4JobsChipView(chip: Ops4JobsChip, onClick: () -> Unit) {
    val failed = chip.kind == Ops4JobsChipKind.Failed
    val running = chip.kind == Ops4JobsChipKind.Running
    val tint = if (failed) Theme[colors][danger] else Theme[colors][accentText]
    // Running wears the accent and a failed run the danger colour, fill and words alike; idle stays plain glass.
    val fill = when {
        failed -> Theme[colors][dangerSoft]
        running -> Theme[colors][accentSoft]
        else -> Theme[colors][surface]
    }
    val edge = when {
        failed -> Theme[colors][danger].fade(0.5f)
        running -> Theme[colors][accentText].fade(0.65f)
        else -> Theme[colors][strokeStrong]
    }
    val ink = when {
        failed -> Theme[colors][danger]
        running -> Theme[colors][accentText]
        else -> Theme[colors][text]
    }
    val words = when (chip.kind) {
        Ops4JobsChipKind.Running -> stringResource(Res.string.ops4_jobs_running)
        Ops4JobsChipKind.Failed -> stringResource(Res.string.ops4_jobs_failed)
        Ops4JobsChipKind.Scheduled -> untilOf(chip.nextRunEpochSeconds)?.let { stringResource(Res.string.ops4_jobs_next, shortUntil(it)) }
            ?: stringResource(Res.string.ops4_jobs_scheduled)
        Ops4JobsChipKind.Ended -> stringResource(Res.string.ops4_jobs_ended)
    }
    val count = pluralStringResource(Res.plurals.ops4_jobs_count, chip.jobs.size, chip.jobs.size)
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .background(fill, CircleShape)
            .border(1.dp, edge, CircleShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.ops4_jobs_open), onClick = onClick)
            .handCursor()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(
            when (chip.kind) {
                Ops4JobsChipKind.Running -> Lucide.LoaderCircle
                Ops4JobsChipKind.Failed -> Lucide.TriangleAlert
                Ops4JobsChipKind.Scheduled -> Lucide.CalendarClock
                Ops4JobsChipKind.Ended -> Lucide.CalendarCheck
            },
            contentDescription = null, tint = tint, modifier = Modifier.size(14.dp),
        )
        Text("$count · $words", style = Theme[typography][caption].copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The chat's jobs: how each stands, with Run now and Pause or Resume; a change is sent on its button only. */
@Composable
private fun Ops4ChatJobsSheet(jobs: List<CronJob>, gateway: GatewayUrl, api: CronApi, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    BottomSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.ops4_jobs_title), stringResource(Res.string.ops4_jobs_subtitle))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (job in jobs) {
                Ops4ChatJobRow(job, busy = busy == job.id) { action ->
                    busy = job.id
                    failure = null
                    scope.launch {
                        val result = when (action) {
                            Ops4JobAction.RunNow -> api.trigger(gateway, job.id, job.profile)
                            Ops4JobAction.Pause -> api.pause(gateway, job.id, job.profile)
                            Ops4JobAction.Resume -> api.resume(gateway, job.id, job.profile)
                        }
                        busy = null
                        if (result is ApiResult.Success) onChanged() else failure = (result as? ApiResult.Failed)?.message ?: ""
                    }
                }
            }
            failure?.let { Text(stringResource(Res.string.ops4_jobs_action_failed, it), style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        }
    }
}

private enum class Ops4JobAction { RunNow, Pause, Resume }

@Composable
private fun Ops4ChatJobRow(job: CronJob, busy: Boolean, onAction: (Ops4JobAction) -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    val now = nowSeconds()
    Column(Modifier.fillMaxWidth().glass(shape).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(job.displayName, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
        job.scheduleDisplay.takeIf { it.isNotBlank() && it != "?" }?.let {
            Text(readableScheduleText(it), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        val status = when {
            job.ops4Running(now) -> stringResource(Res.string.ops4_jobs_running)
            job.problem != null -> job.problem.orEmpty()
            job.paused -> stringResource(Res.string.ops4_jobs_paused)
            job.nextRunEpochSeconds != null -> untilOf(job.nextRunEpochSeconds)?.let { stringResource(Res.string.ops4_jobs_next, shortUntil(it)) }
            job.lastRunEpochSeconds != null -> stringResource(Res.string.ops4_jobs_last, shortAge(job.lastRunEpochSeconds))
            else -> null
        }
        status?.let {
            Text(it, style = Theme[typography][caption], color = if (job.problem != null) Theme[colors][danger] else Theme[colors][textTertiary], maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(stringResource(Res.string.ops4_jobs_run_now), onClick = { onAction(Ops4JobAction.RunNow) }, size = ButtonSize.Small, leadingIcon = Lucide.Zap, loading = busy)
            if (job.state != "completed") {
                Button(
                    stringResource(if (job.paused) Res.string.ops4_jobs_resume else Res.string.ops4_jobs_pause),
                    onClick = { onAction(if (job.paused) Ops4JobAction.Resume else Ops4JobAction.Pause) },
                    variant = ButtonVariant.Secondary, size = ButtonSize.Small,
                    leadingIcon = if (job.paused) Lucide.Play else Lucide.Pause,
                    enabled = !busy,
                )
            }
        }
    }
}

private fun nowSeconds(): Double = Clock.System.now().toEpochMilliseconds() / 1000.0

private inline fun <reified T : Any> ops4Koin(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

private const val RUNNING_POLL_MS = 60_000L
private const val DUE_SLACK_MS = 20_000L
