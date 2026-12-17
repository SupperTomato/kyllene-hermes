package dev.hermeskotlin.ui.composer3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Binoculars
import com.composables.icons.lucide.BookMarked
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircleQuestion
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.composer3.Composer3Clock
import dev.hermeskotlin.core.composer3.Composer3Mode
import dev.hermeskotlin.core.composer3.Composer3SchedulePhrases
import dev.hermeskotlin.core.composer3.Composer3When
import dev.hermeskotlin.core.composer3.composer3Date
import dev.hermeskotlin.core.composer3.composer3RepeatsAsk
import dev.hermeskotlin.core.composer3.gatewaySchedule
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.ChatActions
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/** The device's clock for the schedule parser: the local day and time, and the zone's offset. */
fun composer3Clock(nowMillis: Long = Clock.System.now().toEpochMilliseconds()): Composer3Clock {
    val m = localMoment(nowMillis)
    val localMinutes = m.epochDay * 1_440 + m.hour * 60 + m.minute
    val utcMinutes = nowMillis.floorDiv(60_000L)
    return Composer3Clock(m.epochDay, m.hour, m.minute, (localMinutes - utcMinutes).toInt())
}

/** The composer's button for saved prompts, the mode, Schedule this and Watch (beside +). */
@Composable
fun Composer3ToolsButton(enabled: Boolean = true) {
    val chat = LocalComposer3Chat.current ?: return
    val mode = chat.mode()
    IconButton(
        when (mode) {
            Composer3Mode.Agent -> Lucide.BookMarked
            Composer3Mode.Plan -> Lucide.ListChecks
            Composer3Mode.Ask -> Lucide.MessageCircleQuestion
        },
        contentDescription = stringResource(Res.string.composer3_tools),
        onClick = { chat.toolsOpen = true },
        enabled = enabled,
        tint = if (mode == Composer3Mode.Agent) Theme[colors][textSecondary] else Theme[colors][accent],
    )
}

/** What a mode's composer says while empty; null in Agent, which keeps the chat's own words. */
@Composable
fun composer3Placeholder(): String? {
    val chat = LocalComposer3Chat.current ?: return null
    return when (chat.mode()) {
        Composer3Mode.Agent -> null
        Composer3Mode.Plan -> stringResource(Res.string.composer3_mode_plan_placeholder)
        Composer3Mode.Ask -> stringResource(Res.string.composer3_mode_ask_placeholder)
    }
}

/**
 * Over the composer's field: the mode while it isn't Agent, the pinned saved prompts on an empty chat, the offer to
 * schedule what reads as a reminder or schedule, the offer to watch what was asked before, and the last notice.
 */
@Composable
fun Composer3AboveField(actions: ChatActions, emptyChat: Boolean) {
    val chat = LocalComposer3Chat.current ?: return
    val settings = LocalAppSettings.current.composer3
    val composer = actions.composer
    val mode = chat.mode()
    if (mode != Composer3Mode.Agent) {
        ModeChip(mode) { chat.setMode(Composer3Mode.Agent) }
    }
    val typed by remember(composer) { derivedStateOf { composer.text.toString() } }
    if (emptyChat && typed.isBlank()) {
        val pinned = settings.savedPrompts.filter { it.pinned }
        if (pinned.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                pinned.forEach { prompt -> Chip(prompt.label, selected = false, onClick = { chat.usePrompt(prompt) }) }
            }
        }
    }
    // A reminder or schedule in what's typed: offered, never made unasked.
    val intent = remember(typed, settings.scheduleDetect, chat.jobs) {
        if (!settings.scheduleDetect || chat.jobs == null || typed.isBlank()) null
        else Composer3SchedulePhrases.parse(typed, composer3Clock())
    }
    if (intent != null && chat.dismissedSuggestion != typed && chat.schedule == null) {
        SuggestionRow(
            Lucide.AlarmClock,
            stringResource(Res.string.composer3_schedule_suggest, composer3WhenWords(intent.whenAt)),
            action = stringResource(Res.string.composer3_schedule_review),
            onAction = {
                chat.schedule = Composer3ScheduleDraft(
                    prompt = intent.prompt,
                    schedule = intent.whenAt.gatewaySchedule(composer3Clock().offsetMinutes),
                    name = intent.name,
                    words = intent.whenAt,
                    fromComposer = true,
                )
            },
            onDismiss = { chat.dismissedSuggestion = typed },
        )
    } else if (settings.suggestWatchers && chat.jobs != null && typed.isNotBlank() && chat.dismissedWatch != typed) {
        val earlier = remember(chat.messages) {
            chat.messages.filterIsInstance<ChatMessage.User>().filterNot { it.hidden }.map { it.text }.takeLast(40)
        }
        val repeats = remember(typed, earlier) { composer3RepeatsAsk(typed, earlier) }
        if (repeats) {
            SuggestionRow(
                Lucide.Binoculars,
                stringResource(Res.string.composer3_watch_suggest),
                action = stringResource(Res.string.composer3_watch_action),
                onAction = { chat.watch = Composer3WatchDraft(typed.trim()) },
                onDismiss = { chat.dismissedWatch = typed },
            )
        }
    }
    chat.notice?.let { said ->
        Text(said, style = Theme[typography][caption], color = Theme[colors][textSecondary], modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

/** A saved prompt used from a chip or the list: sent at once when it says so and nothing is typed, else put in the composer. */
fun Composer3Chat.usePrompt(prompt: dev.hermeskotlin.core.composer3.Composer3SavedPrompt) {
    val composer = actions.composer
    if (prompt.sendNow && composer.text.isBlank() && connected) {
        composer.setTextAndPlaceCursorAtEnd(prompt.text)
        actions.send()
    } else {
        composer.insertAtCursor(prompt.text)
    }
}

/** Puts [text] where the cursor is (over any selection), with a space or line before it when it would run on. */
fun TextFieldState.insertAtCursor(text: String) {
    edit {
        val start = selection.min
        val end = selection.max
        val before = if (start > 0 && !this.asCharSequence()[start - 1].isWhitespace()) " " else ""
        replace(start, end, before + text)
        placeCursorBeforeCharAt(start + before.length + text.length)
    }
}

@Composable
private fun ModeChip(mode: Composer3Mode, onClear: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val label = stringResource(if (mode == Composer3Mode.Plan) Res.string.composer3_mode_plan_on else Res.string.composer3_mode_ask_on)
    val clear = stringResource(Res.string.composer3_mode_back_to_agent)
    Row(
        Modifier.padding(start = 10.dp, bottom = 4.dp).background(Theme[colors][accentSoft], shape).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Theme[typography][caption], color = Theme[colors][accent])
        IconButton(Lucide.X, contentDescription = clear, onClick = onClear, iconSize = 14.dp, tint = Theme[colors][accent])
    }
}

@Composable
private fun SuggestionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    action: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val dismiss = stringResource(Res.string.composer3_dismiss)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .background(Theme[colors][surface2], shape).border(1.dp, Theme[colors][stroke], shape)
            .heightIn(min = 44.dp)
            .clickable(onClick = onAction)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "$message. $action"
            }
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(16.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(message, style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(action, style = Theme[typography][caption], color = Theme[colors][accent])
        }
        IconButton(Lucide.X, contentDescription = dismiss, onClick = onDismiss, iconSize = 14.dp, tint = Theme[colors][textTertiary])
    }
}

/** [w] in plain words: "Every weekday at 09:00", "Once, tomorrow at 10:00", "Every 2 hours". */
@Composable
fun composer3WhenWords(w: Composer3When): String {
    val days = stringResource(Res.string.composer3_day_names).split(',').map { it.trim() }
    return when (w) {
        is Composer3When.Once -> {
            val today = composer3Clock().epochDay
            val day = when (w.epochDay - today) {
                0L -> stringResource(Res.string.composer3_today)
                1L -> stringResource(Res.string.composer3_tomorrow)
                else -> {
                    val (y, m, d) = composer3Date(w.epochDay)
                    val dow = days.getOrNull(dev.hermeskotlin.core.composer3.composer3DayOfWeek(w.epochDay) - 1).orEmpty()
                    "$dow $y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
                }
            }
            stringResource(Res.string.composer3_when_once, day, clock(w.hour, w.minute))
        }
        is Composer3When.Every -> when {
            w.minutes % 1_440 == 0 && w.minutes / 1_440 == 1 -> stringResource(Res.string.composer3_when_every_day_interval)
            w.minutes % 1_440 == 0 -> stringResource(Res.string.composer3_when_every_days, w.minutes / 1_440)
            w.minutes == 60 -> stringResource(Res.string.composer3_when_every_hour)
            w.minutes % 60 == 0 -> stringResource(Res.string.composer3_when_every_hours, w.minutes / 60)
            else -> stringResource(Res.string.composer3_when_every_minutes, w.minutes)
        }
        is Composer3When.Days -> {
            val at = clock(w.hour, w.minute)
            when {
                w.daily -> stringResource(Res.string.composer3_when_daily, at)
                w.weekdays -> stringResource(Res.string.composer3_when_weekdays, at)
                w.weekends -> stringResource(Res.string.composer3_when_weekends, at)
                else -> stringResource(Res.string.composer3_when_days, w.days.sorted().joinToString(", ") { days.getOrNull(it - 1).orEmpty() }, at)
            }
        }
    }
}

private fun clock(hour: Int, minute: Int) = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

/** The settings flow, for composables that react to the composer3 settings without an app graph. */
@Composable
internal fun Composer3Chat.liveSettings() = settings?.settings?.collectAsState()?.value?.composer3 ?: settingsNow()
