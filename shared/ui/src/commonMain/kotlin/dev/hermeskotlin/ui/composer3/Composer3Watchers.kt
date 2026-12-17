package dev.hermeskotlin.ui.composer3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Binoculars
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.composer3.Composer3Jobs
import dev.hermeskotlin.core.composer3.Composer3Reading
import dev.hermeskotlin.core.composer3.composer3Changed
import dev.hermeskotlin.core.composer3.composer3WatchedThing
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** What the Scheduled page's composer3 parts act on: the gateway, and the bot whose Routines these are (if any). */
private fun koinJobs(): Composer3Jobs? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Composer3Jobs>() }.getOrNull()

private fun koinLinks(): ChatLinks? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ChatLinks>() }.getOrNull()

/** The words that hand a description to Hermes's cron tool (sorsama/coma's Automate box, MIT). */
internal fun composer3DescribePrompt(description: String): String =
    "Set this up as a scheduled job with your cron tool: ${description.trim()}"

/**
 * Over the Scheduled list (and a bot's Routines): "Describe a new automation", handed to Hermes in a chat that shows
 * the words before they go, and the way to the Watchers page.
 */
@Composable
fun Composer3ScheduledExtras(botProfile: String?, onWatchers: (() -> Unit)?) {
    val links = remember { koinLinks() } ?: return
    val field = remember { TextFieldState() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(
            field, Modifier.fillMaxWidth(),
            placeholder = stringResource(Res.string.composer3_describe_hint),
            supportingText = stringResource(Res.string.composer3_describe_detail),
            singleLine = false, maxLines = 4,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                stringResource(Res.string.composer3_describe_send),
                onClick = {
                    val words = field.text.toString().trim()
                    if (words.isEmpty()) return@Button
                    val prompt = composer3DescribePrompt(words)
                    if (botProfile != null) links.shareToBot(botProfile, ComposeDraft(text = prompt, start = DraftStart.Typing))
                    // A new chat that shows the words and sends them only on the user's Send.
                    else links.newChatFromLink(AppLink.NewChatWith(text = prompt, profile = null, title = null, send = true))
                    field.clearText()
                },
                size = ButtonSize.Small,
                enabled = field.text.isNotBlank(),
                leadingIcon = Lucide.Sparkles,
            )
            if (onWatchers != null) {
                Button(stringResource(Res.string.composer3_watchers_title), onClick = onWatchers, variant = ButtonVariant.Outline, size = ButtonSize.Small, leadingIcon = Lucide.Binoculars)
            }
        }
    }
}

/**
 * Watchers: the gateway's "Watch: …" jobs as cards, each with its last value, whether it changed and its last few
 * readings, and Pause, Run now and Delete. Readings come from the runs' replies; nothing is stored on the device.
 */
@Composable
fun Composer3WatchersPage(gateway: GatewayUrl, onBack: () -> Unit) {
    val jobs = remember { koinJobs() }
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<CronJob>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    val readings = remember { mutableStateMapOf<String, List<Composer3Reading>>() }
    var deleting by remember { mutableStateOf<CronJob?>(null) }
    var creating by remember { mutableStateOf(false) }
    val failed = stringResource(Res.string.composer3_watchers_failed)
    LaunchedEffect(gateway, reload, jobs) {
        val api = jobs ?: return@LaunchedEffect
        when (val r = api.watchers(gateway)) {
            is ApiResult.Success -> {
                list = r.value
                error = null
                r.value.forEach { job -> readings[job.id] = api.readings(gateway, job) }
            }
            is ApiResult.Failed -> error = r.message.ifBlank { failed }
            else -> error = failed
        }
    }
    Box(Modifier.fillMaxSize().background(Theme[colors][background])) {
        Column(Modifier.fillMaxSize()) {
            SubpageHeader(stringResource(Res.string.composer3_watchers_title), onBack = onBack, subtitle = stringResource(Res.string.composer3_watchers_subtitle)) {
                Button(stringResource(Res.string.composer3_watch_new_short), onClick = { creating = true }, size = ButtonSize.Small, leadingIcon = Lucide.Plus)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
                val shown = list
                when {
                    shown == null && error == null -> Text(stringResource(Res.string.composer3_loading), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    shown != null && shown.isEmpty() -> Text(stringResource(Res.string.composer3_watchers_none), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                }
                shown.orEmpty().forEach { job ->
                    WatcherCard(
                        job, readings[job.id],
                        onPause = { scope.launch { jobs?.pause(gateway, job); reload++ } },
                        onRun = { scope.launch { jobs?.runNow(gateway, job); reload++ } },
                        onDelete = { deleting = job },
                    )
                }
            }
        }
    }
    Dialog(
        visible = deleting != null,
        onDismissRequest = { deleting = null },
        title = stringResource(Res.string.composer3_watcher_delete_title),
        message = stringResource(Res.string.composer3_watcher_delete_detail, deleting?.composer3WatchedThing.orEmpty()),
        actions = {
            Button(stringResource(Res.string.composer3_cancel), onClick = { deleting = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.composer3_delete), onClick = {
                val job = deleting ?: return@Button
                deleting = null
                scope.launch { jobs?.delete(gateway, job); reload++ }
            }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
    NewWatcherDialog(creating, gateway, jobs, onDone = { made -> creating = false; if (made) reload++ })
}

@Composable
private fun NewWatcherDialog(visible: Boolean, gateway: GatewayUrl, jobs: Composer3Jobs?, onDone: (Boolean) -> Unit) {
    val what = remember(visible) { TextFieldState() }
    val every = remember(visible) { TextFieldState("every 1h") }
    var busy by remember(visible) { mutableStateOf(false) }
    var error by remember(visible) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val failed = stringResource(Res.string.composer3_schedule_failed)
    Dialog(
        visible = visible,
        onDismissRequest = { onDone(false) },
        title = stringResource(Res.string.composer3_watch_title),
        message = stringResource(Res.string.composer3_watch_cost),
        actions = {
            Button(stringResource(Res.string.composer3_cancel), onClick = { onDone(false) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.composer3_watch_confirm), onClick = {
                val api = jobs ?: return@Button
                busy = true
                scope.launch {
                    when (val r = api.watch(gateway, what.text.toString(), every.text.toString(), profile = null)) {
                        is ApiResult.Success -> onDone(true)
                        is ApiResult.Failed -> { busy = false; error = r.message.ifBlank { failed } }
                        else -> { busy = false; error = failed }
                    }
                }
            }, size = ButtonSize.Small, loading = busy, enabled = !busy && what.text.isNotBlank() && every.text.isNotBlank())
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(what, Modifier.fillMaxWidth(), label = stringResource(Res.string.composer3_watch_what), placeholder = stringResource(Res.string.composer3_watch_what_hint), singleLine = false, maxLines = 4)
            TextField(every, Modifier.fillMaxWidth(), label = stringResource(Res.string.composer3_watch_how_often), supportingText = stringResource(Res.string.composer3_schedule_when_detail))
            error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        }
    }
}

@Composable
private fun WatcherCard(job: CronJob, readings: List<Composer3Reading>?, onPause: () -> Unit, onRun: () -> Unit, onDelete: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val use24 = uses24HourClock()
    Column(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.composer3WatchedThing, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(job.scheduleDisplay.takeIf { it.isNotBlank() }, stringResource(Res.string.composer3_watcher_paused).takeIf { job.paused }).joinToString(" · "),
                    style = Theme[typography][caption], color = Theme[colors][textTertiary],
                )
            }
            val changed = readings?.let { composer3Changed(it) }
            if (changed != null) {
                Text(
                    stringResource(if (changed) Res.string.composer3_watcher_changed else Res.string.composer3_watcher_same),
                    style = Theme[typography][caption], color = Theme[colors][if (changed) warning else success],
                )
            }
        }
        val latest = readings?.firstOrNull()
        when {
            readings == null -> Text(stringResource(Res.string.composer3_loading), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            latest == null -> Text(stringResource(Res.string.composer3_watcher_no_runs), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            else -> {
                Text(latest.value, style = Theme[typography][body], color = Theme[colors][accent])
                latest.change?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
                readings.drop(1).take(4).forEach { r ->
                    Text("${messageTime(r.at, use24)} · ${r.value}", style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(if (job.paused) Res.string.composer3_watcher_resume else Res.string.composer3_watcher_pause), onClick = onPause, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = if (job.paused) Lucide.Play else Lucide.Pause)
            Button(stringResource(Res.string.composer3_watcher_run), onClick = onRun, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw)
            Button(stringResource(Res.string.composer3_delete), onClick = onDelete, variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Trash2)
        }
    }
}
