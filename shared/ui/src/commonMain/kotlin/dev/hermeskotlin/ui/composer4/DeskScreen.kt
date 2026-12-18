package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Calendar
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.PlugZap
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.composer4.DESK_GLANCE_EVERY_MS
import dev.hermeskotlin.core.composer4.DESK_GLANCE_PROMPT
import dev.hermeskotlin.core.composer4.DeskGlance
import dev.hermeskotlin.core.composer4.DeskGlanceCache
import dev.hermeskotlin.core.look4.Look4Slots
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.bedside.bedsideNight
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/*
 * The ambient desk screen (glance4, R4-3-4), built onto bedside mode (bedside/BedsideMode.kt): its night follows the
 * theme schedule's Night part where one is set (look4), a tap at night lifts the dimming for a while, and with
 * Hermes's glance on it shows the next event and the unread mail count from [DeskGlanceCache], asked only while it
 * shows. Plugging the phone in can open it (androidApp composer4/DeskScreenOnCharge.kt).
 */

/**
 * Night for the desk screen at [minuteOfDay]: with the theme schedule on, its Night part, from the Night slot's start
 * to the next part's start; else bedside mode's 22:00 to 07:00.
 */
fun deskScreenNight(settings: AppSettings, minuteOfDay: Int): Boolean {
    val look = settings.look4
    if (look.schedule && !settings.eInk4.enabled) {
        val slots = look.slots.sortedBy { it.startMinute }
        val night = slots.firstOrNull { it.id == Look4Slots.NIGHT }
        val after = slots.filter { it.id != Look4Slots.NIGHT }
        if (night != null && after.isNotEmpty()) {
            val from = night.startMinute
            val until = (after.firstOrNull { it.startMinute > from } ?: after.first()).startMinute
            return if (from <= until) minuteOfDay in from until until else minuteOfDay >= from || minuteOfDay < until
        }
    }
    return bedsideNight(minuteOfDay / 60)
}

/** [deskScreenNight] now, in local time. */
fun deskScreenNightNow(settings: AppSettings, epochMillis: Long): Boolean {
    val moment = localMoment(epochMillis)
    return deskScreenNight(settings, moment.hour * 60 + moment.minute)
}

/** A tap at night lifts the dimming for [DESK_WAKE_MS]. */
@Stable
class DeskWake {
    private var until by mutableLongStateOf(0L)

    fun poke(now: Long = Clock.System.now().toEpochMilliseconds()) {
        until = now + DESK_WAKE_MS
    }

    /** Woken by a tap and not yet faded back. */
    @Composable
    fun awake(): Boolean {
        val end = until
        var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
        LaunchedEffect(end) {
            now = Clock.System.now().toEpochMilliseconds()
            if (end > now) {
                delay(end - now)
                now = Clock.System.now().toEpochMilliseconds()
            }
        }
        return end > now
    }
}

const val DESK_WAKE_MS: Long = 20_000L

@Composable
fun rememberDeskWake(): DeskWake = remember { DeskWake() }

/**
 * The glance while the desk screen shows, with Hermes's glance on: asked now if due and again every
 * [DESK_GLANCE_EVERY_MS] while it stays open; null while off or before anything was read.
 */
@Composable
fun deskGlanceShown(settings: AppSettings): DeskGlance? {
    val cache = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DeskGlanceCache>() }.getOrNull() } ?: return null
    val on = settings.composer4.deskGlance
    LaunchedEffect(cache, on) {
        if (!on) {
            cache.forget()
            return@LaunchedEffect
        }
        while (true) {
            runCatching { cache.refresh() }
            delay(DESK_GLANCE_EVERY_MS)
        }
    }
    val state by cache.state.collectAsState()
    return state.glance.takeIf { on }
}

/**
 * Under the clock: the next event and the unread mail, each on its line, as one group on one left edge. The event's
 * time is shown as Hermes gave it, so a day it names ("tomorrow 08:00") shows too, capitalised.
 */
@Composable
fun DeskGlanceLines(glance: DeskGlance?, compact: Boolean = false, dim: Boolean = false, modifier: Modifier = Modifier) {
    if (glance == null || glance.isEmpty) return
    Column(
        modifier.widthIn(max = 360.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp),
    ) {
        glance.eventTitle?.let { title ->
            val start = glance.eventStart?.replaceFirstChar { it.uppercaseChar() }
            DeskGlanceLine(Lucide.Calendar, listOfNotNull(start, title).joinToString(" · "), compact, dim)
        }
        glance.unreadMail?.let { count ->
            DeskGlanceLine(
                Lucide.Mail,
                if (count == 0) stringResource(Res.string.composer4_desk_no_unread) else pluralStringResource(Res.plurals.composer4_desk_unread, count, count),
                compact,
                dim,
            )
        }
    }
}

@Composable
private fun DeskGlanceLine(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String, compact: Boolean, dim: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(if (compact) 16.dp else 20.dp))
        Text(
            words,
            style = Theme[typography][body].copy(
                fontSize = if (compact) 15.sp else 19.sp,
                lineHeight = if (compact) 20.sp else 26.sp,
            ),
            // At night below the clock's warm gold, never brighter than it.
            color = Theme[colors][if (dim) textSecondary else text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Settings › Voice › Bedside mode: Hermes's glance (with the prompt it sends) and opening on charge. */
@Composable
fun DeskScreenSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.composer4_desk_glance),
        detail = stringResource(Res.string.composer4_desk_glance_detail),
        checked = settings.composer4.deskGlance,
        onCheckedChange = { on -> onUpdate { it.copy(composer4 = it.composer4.copy(deskGlance = on)) } },
        icon = Lucide.Sparkles,
    )
    if (settings.composer4.deskGlance) DeskGlancePrompt()
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.composer4_desk_on_charge),
            detail = stringResource(Res.string.composer4_desk_on_charge_detail),
            checked = settings.composer4.deskOnCharge,
            onCheckedChange = { on -> onUpdate { it.copy(composer4 = it.composer4.copy(deskOnCharge = on)) } },
            icon = Lucide.PlugZap,
        )
    }
}

/** What the glance asks Hermes, word for word: a quoted block on the row's own text edge. */
@Composable
internal fun DeskGlancePrompt() {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    // 14dp: SwitchRow's own side padding, so the label and the block line up with the row's title.
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(Res.string.composer4_desk_prompt_label),
            style = Theme[typography][caption].copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            color = Theme[colors][textSecondary],
        )
        Box(
            Modifier
                .fillMaxWidth()
                .background(Theme[colors][well], shape)
                .border(1.dp, Theme[colors][stroke], shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(DESK_GLANCE_PROMPT, style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
    }
}
