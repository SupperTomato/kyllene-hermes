package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.apiserver.ApiServerJob
import dev.hermeskotlin.core.apiserver.ApiServerJobAction
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.successSoft
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.components.LocalMoment
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.clockTime
import dev.hermeskotlin.ui.components.fill
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.connect.LunaOnbTint
import dev.hermeskotlin.ui.resources.*
import kotlin.time.Clock
import kotlin.time.Instant
import org.jetbrains.compose.resources.stringResource

/* polish9: the Jobs tab's rows and the line over a list, with its Refresh. Looks and words only. */

/** A list's own line over its card: what it holds, and its Refresh beside it. */
@Composable
internal fun ApiServerListHeader(heading: String, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            heading,
            style = Theme[typography][label],
            color = Theme[colors][textSecondary],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Button(
            stringResource(Res.string.port4_endpoints4_api_refresh),
            onClick = onRefresh,
            variant = ButtonVariant.Ghost,
            size = ButtonSize.Small,
            leadingIcon = Lucide.RefreshCw,
            modifier = Modifier.heightIn(min = MinTouchTarget),
        )
    }
}

/**
 * One scheduled job: its name with its state as a word (Active or Paused), its schedule and next run, then its two
 * actions as labelled buttons on a line of their own: Run now at the start, Pause or Resume at the far end, so a
 * thumb reaching for Pause doesn't start a run. [busy]: the job an action is under way for (all wait meanwhile).
 */
@Composable
internal fun ApiServerJobRow(job: ApiServerJob, busy: String?, onAction: (ApiServerJobAction) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(Lucide.CalendarClock, if (job.enabled) LunaOnbTint.key else LunaOnbTint.plain)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        job.name,
                        style = Theme[typography][body],
                        color = Theme[colors][textColor],
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    JobState(job.enabled)
                }
                if (job.schedule.isNotBlank()) Text(job.schedule, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                val next = job.nextRunAt?.takeIf { job.enabled }?.let { nextRunText(it) }
                if (next != null) Text(next, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(
                stringResource(Res.string.port4_endpoints4_api_job_run),
                onClick = { onAction(ApiServerJobAction.Run) },
                enabled = busy == null,
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Zap,
                modifier = Modifier.heightIn(min = MinTouchTarget),
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (busy == job.id) Spinner() }
            if (job.enabled) {
                Button(
                    stringResource(Res.string.port4_endpoints4_api_job_pause),
                    onClick = { onAction(ApiServerJobAction.Pause) },
                    enabled = busy == null,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Pause,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                )
            } else {
                Button(
                    stringResource(Res.string.port4_endpoints4_api_job_resume),
                    onClick = { onAction(ApiServerJobAction.Resume) },
                    enabled = busy == null,
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Play,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                )
            }
        }
    }
}

/** Active or Paused as a word in a small pill, so the state doesn't rest on the icon's colour. */
@Composable
private fun JobState(active: Boolean) {
    val fill = if (active) Theme[colors][successSoft] else Theme[colors][surface3]
    val ink = if (active) Theme[colors][success] else Theme[colors][textSecondary]
    Text(
        stringResource(if (active) Res.string.port4_polish9_api_job_active else Res.string.port4_endpoints4_api_job_paused),
        style = Theme[typography][label],
        color = ink,
        maxLines = 1,
        modifier = Modifier.background(fill, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** The next run in the device's time: "Next run tomorrow at 08:00" when it's near, with the date otherwise. */
@Composable
private fun nextRunText(iso: String): String {
    val today = stringResource(Res.string.port4_polish9_api_next_today)
    val tomorrow = stringResource(Res.string.port4_polish9_api_next_tomorrow)
    val on = stringResource(Res.string.port4_polish9_api_next_on)
    val use24 = uses24HourClock()
    val at = runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrNull()
        ?: return stringResource(Res.string.port4_endpoints4_api_job_next, apiServerTime(iso))
    return apiServerNextRun(localMoment(at), localMoment(Clock.System.now().toEpochMilliseconds()), use24, NextRunWords(today, tomorrow, on))
}

/** The patterns [apiServerNextRun] fills: today's and tomorrow's take the clock; [on] the day (a weekday or a date) and the clock. */
internal class NextRunWords(val today: String, val tomorrow: String, val on: String)

/** [at] as the next run seen from [now]: today, tomorrow, a weekday within the week, or the date (with its year when not this one's). */
internal fun apiServerNextRun(at: LocalMoment, now: LocalMoment, use24Hour: Boolean, words: NextRunWords, time: TimeWords = TimeWords.current): String {
    val clock = clockTime(at, use24Hour, time)
    val date = fill(time.monthDay, time.monthsShort[at.month - 1], at.day)
    return when (at.epochDay - now.epochDay) {
        0L -> fill(words.today, clock)
        1L -> fill(words.tomorrow, clock)
        in 2L..6L -> fill(words.on, time.weekdays[at.dayOfWeek - 1], clock)
        else -> fill(words.on, if (at.year == now.year) date else fill(time.withYear, date, at.year), clock)
    }
}
