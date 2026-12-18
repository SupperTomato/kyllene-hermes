package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.BellRing
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sunrise
import com.composables.icons.lucide.Target
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.fill
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.inbox.LunaFeedCard
import dev.hermeskotlin.ui.inbox.LunaFeedDivider
import dev.hermeskotlin.ui.inbox.LunaFeedLabel
import dev.hermeskotlin.ui.inbox.LunaFeedRow
import dev.hermeskotlin.ui.inbox.lunaFeedTint
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.lunaMoonPhaseName
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** A job that runs later today, for Today's Coming up: its name, when (epoch seconds) and how often. */
internal data class TodayComingUp(val id: String, val name: String, val at: Double, val schedule: String)

/**
 * The jobs due to run between [nowMillis] and the end of the local day ([endOfDayMillis]), soonest first, at most
 * [max]: enabled, not paused, with a next run the gateway gave.
 */
internal fun todayComingUp(
    jobs: List<dev.hermeskotlin.core.cron.CronJob>,
    nowMillis: Long,
    endOfDayMillis: Long,
    max: Int = 5,
): List<TodayComingUp> = jobs
    .filter { it.enabled && !it.paused }
    .mapNotNull { job -> job.nextRunEpochSeconds?.let { TodayComingUp(job.id, job.displayName, it, job.scheduleDisplay) } }
    .filter { it.at * 1000 >= nowMillis && it.at * 1000 < endOfDayMillis }
    .sortedBy { it.at }
    .take(max)

/** The end of the local day that [nowMillis] is in, as epoch milliseconds. */
internal fun todayEndOfDay(nowMillis: Long): Long {
    val m = localMoment(nowMillis)
    return nowMillis + ((24L * 60 - (m.hour * 60 + m.minute)) * 60_000L) - (nowMillis % 60_000L)
}

/** Today's date as the overview heads it, in the app's language: "Thursday, Dec 17". */
@Composable
internal fun rememberTodayDate(nowMillis: Long = proactiveNow()): String {
    val words = TimeWords.current
    val m = localMoment(nowMillis)
    val day = fill(words.monthDay, words.monthsShort[m.month - 1], m.day)
    return stringResource(Res.string.luna_today_date, words.weekdays[m.dayOfWeek - 1], day)
}

/**
 * The overview: tonight's moon (while Settings › Follow the real moon is on), the brief, the rest of today's schedule,
 * the summary across bots, and the other panels. Reads the gateway's jobs once as it opens.
 */
@Composable
internal fun TodayOverview(gateway: GatewayUrl, profile: String?, opener: ProactiveOpener, onOpen: (TodayTab) -> Unit) {
    val cron = remember { proactiveKoin<CronApi>() }
    var comingUp by remember(gateway) { mutableStateOf<List<TodayComingUp>>(emptyList()) }
    LaunchedEffect(gateway) {
        val jobs = (cron?.jobs(gateway) as? ApiResult.Success)?.value ?: return@LaunchedEffect
        val now = proactiveNow()
        comingUp = todayComingUp(jobs, now, todayEndOfDay(now))
    }
    TodayOverviewView(
        moon = if (LocalLunaSky.current.realMoon) rememberShownMoon() else null,
        comingUp = comingUp,
        onOpen = onOpen,
        brief = { TodayBriefView(gateway, profile, opener, embedded = true, onReadAll = { onOpen(TodayTab.Brief) }) },
        recap = { ProactiveOverviewStrip(gateway, profile, waiting = emptyList()) },
    )
}

/** The overview from its parts, for the page and for pictures of it. */
@Composable
internal fun TodayOverviewView(
    moon: MoonPhase?,
    comingUp: List<TodayComingUp>,
    onOpen: (TodayTab) -> Unit,
    brief: @Composable () -> Unit,
    recap: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().verticalScrollWithBar().then(TodayListPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (moon != null) TodayMoonCard(moon)
        brief()
        if (comingUp.isNotEmpty()) TodayComingUpSection(comingUp)
        recap()
        TodayMoreSection(onOpen)
    }
}

/** Tonight's moon: the orb in its phase, the phase's name, how much is lit and when it is next full, and a gold bar. */
@Composable
internal fun TodayMoonCard(moon: MoonPhase) {
    val lit = (moon.litFraction * 100).roundToInt().coerceIn(0, 100)
    val name = lunaMoonPhaseName(moon.name)
    val full = when (val days = moon.daysToFull) {
        0 -> stringResource(Res.string.luna_today_full_tonight)
        1 -> stringResource(Res.string.luna_today_full_tomorrow)
        else -> stringResource(Res.string.luna_today_full_in, days.toString())
    }
    val litWords = stringResource(Res.string.luna_today_moon_lit, "$lit%")
    LunaFeedCard(Modifier.semantics(mergeDescendants = true) {}) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MoonOrb(72.dp, phase = moon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = Theme[typography][dev.hermeskotlin.designsystem.heading], color = Theme[colors][text])
                Text("$litWords · $full", style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .height(6.dp)
                        .background(Theme[colors][surface3], CircleShape)
                        .clearAndSetSemantics { contentDescription = litWords },
                ) {
                    Box(Modifier.fillMaxWidth(lit / 100f).height(6.dp).background(Theme[colors][accent], CircleShape))
                }
            }
        }
    }
}

/** What's scheduled for the rest of today, as rows: the job, its time in gold, and how often it runs. */
@Composable
internal fun TodayComingUpSection(items: List<TodayComingUp>) {
    val clock = uses24HourClock()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LunaFeedLabel(stringResource(Res.string.luna_today_coming_up))
        LunaFeedCard {
            items.forEachIndexed { i, job ->
                if (i > 0) LunaFeedDivider()
                LunaFeedRow(
                    headline = job.name,
                    detail = job.schedule.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.luna_today_scheduled_every, it) },
                    icon = Lucide.Clock,
                    tint = lunaFeedTint(job.id),
                    time = messageTime(job.at, clock),
                    timeColor = Theme[colors][accentText],
                    detailLines = 1,
                )
            }
        }
    }
}

/** The other panels of Today, one row each with what it holds; a row opens its page. */
@Composable
internal fun TodayMoreSection(onOpen: (TodayTab) -> Unit) {
    val rows = listOf(
        TodayLink(TodayTab.CheckIns, Lucide.BellRing, Theme[colors][tintRose], Res.string.luna_today_checkins_detail),
        TodayLink(TodayTab.Goals, Lucide.Target, Theme[colors][tintMint], Res.string.luna_today_goals_detail),
        TodayLink(TodayTab.Ideas, Lucide.Lightbulb, Theme[colors][tintAmber], Res.string.luna_today_ideas_detail),
        TodayLink(TodayTab.Panels, Lucide.LayoutDashboard, Theme[colors][tintSky], Res.string.luna_today_panels_detail),
        TodayLink(TodayTab.Apps, Lucide.AppWindow, Theme[colors][tintLilac], Res.string.luna_today_apps_detail),
        TodayLink(TodayTab.Activity, Lucide.Activity, Theme[colors][tintPeriwinkle], Res.string.luna_today_activity_detail),
        TodayLink(TodayTab.Brief, Lucide.Sunrise, Theme[colors][tintSilver], Res.string.luna_today_brief_detail),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LunaFeedLabel(stringResource(Res.string.luna_today_more))
        LunaFeedCard {
            rows.forEachIndexed { i, row ->
                if (i > 0) LunaFeedDivider()
                val name = stringResource(row.tab.label)
                LunaFeedRow(
                    headline = name,
                    detail = stringResource(row.detail),
                    icon = row.icon,
                    tint = row.tint,
                    onClick = { onOpen(row.tab) },
                    onClickLabel = name,
                    detailLines = 1,
                    trailing = {
                        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
                    },
                )
            }
        }
    }
}

private class TodayLink(val tab: TodayTab, val icon: ImageVector, val tint: Color, val detail: StringResource)
