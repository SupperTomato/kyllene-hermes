package dev.hermeskotlin.ui.proactive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.proactive.ProactiveActivityReader
import dev.hermeskotlin.core.proactive.ProactiveActivityRow
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** The activity's rows grouped by the day they ended on this device's clock, newest day first. */
internal fun activityByDay(rows: List<ProactiveActivityRow>): List<Pair<Long, List<ProactiveActivityRow>>> =
    rows.groupBy { localMoment((it.at * 1000).toLong()).epochDay }.toList().sortedByDescending { it.first }

/**
 * What the agent did: one row per turn across every chat, cron run and messaging platform over the last days,
 * grouped by day, each with what was asked, what came of it, where and when. Tapping one opens its chat.
 */
@Composable
internal fun ActivityView(gateway: GatewayUrl, profile: String?, opener: ProactiveOpener) {
    val reader = remember { proactiveKoin<ProactiveActivityReader>() } ?: return ProactiveNote(stringResource(Res.string.proactive_unavailable))
    val bots = remember { proactiveKoin<BotsApi>() }
    var result by remember(gateway) { mutableStateOf<ProactiveActivityReader.Result?>(null) }
    var days by remember { mutableIntStateOf(1) }
    var loads by remember { mutableIntStateOf(0) }
    LaunchedEffect(gateway, days, loads) {
        result = null
        val profiles = runCatching { bots?.roster()?.bots }.getOrNull()?.map { if (it.isDefault) null else it.name } ?: listOf(profile)
        val today = localMoment(proactiveNow())
        val since = (proactiveNow() - ((today.hour * 60 + today.minute) * 60_000L) - (days - 1) * 86_400_000L) / 1000.0
        result = runCatching { reader.read(gateway, profiles.ifEmpty { listOf(profile) }, since) }.getOrNull()
            ?: ProactiveActivityReader.Result(emptyList(), ProactiveActivityReader.From.Chats)
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(Res.string.proactive_activity_today), selected = days == 1, onClick = { days = 1 })
            Chip(stringResource(Res.string.proactive_activity_week), selected = days == 7, onClick = { days = 7 })
            Row(Modifier.weight(1f)) {}
            IconButton(Lucide.RefreshCw, contentDescription = stringResource(Res.string.proactive_refresh), onClick = { loads++ })
        }
        val r = result
        when {
            r == null -> Spinner(Modifier.padding(16.dp))
            r.rows.isEmpty() -> ProactiveNote(stringResource(Res.string.proactive_activity_none))
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp)) {
                if (r.from == ProactiveActivityReader.From.Chats) item {
                    Text(stringResource(Res.string.proactive_activity_no_plugin), style = Theme[typography][caption], color = Theme[colors][textTertiary], modifier = Modifier.padding(vertical = 6.dp))
                }
                for ((day, rows) in activityByDay(r.rows)) {
                    item(key = "day$day") {
                        SectionLabel(messageTime(rows.first().at, uses24HourClock()).substringBefore(' ').let { dayLabel(day, it) }, Modifier.padding(top = 12.dp, bottom = 4.dp))
                    }
                    items(rows, key = { "${it.sessionId}/${it.at}" }) { row -> ActivityRowView(row) { opener.open(row.profile, row.sessionId, row.chatTitle.ifBlank { row.title }) } }
                }
            }
        }
    }
}

@Composable
private fun dayLabel(day: Long, fallback: String): String {
    val today = localMoment(proactiveNow()).epochDay
    return when (day) {
        today -> stringResource(Res.string.proactive_activity_today)
        today - 1 -> stringResource(Res.string.proactive_activity_yesterday)
        else -> fallback
    }
}

@Composable
internal fun ActivityRowView(row: ProactiveActivityRow, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = when (row.status) {
                "failed" -> danger
                "unanswered", "running" -> warning
                else -> success
            }
            Box(Modifier.size(8.dp).clip(CircleShape).background(Theme[colors][tint]))
            Text(row.title, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(messageTime(row.at, uses24HourClock()), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        row.summary?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 3, overflow = TextOverflow.Ellipsis) }
        val where = listOfNotNull(row.chatTitle.takeIf { it.isNotBlank() && it != row.title }, row.source, row.profile).joinToString(" · ")
        if (where.isNotEmpty()) Text(where, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}
