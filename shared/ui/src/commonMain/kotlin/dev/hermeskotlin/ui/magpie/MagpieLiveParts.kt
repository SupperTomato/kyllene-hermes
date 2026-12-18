package dev.hermeskotlin.ui.magpie

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.components.TimeWords
import dev.hermeskotlin.ui.components.clockTime
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.uses24HourClock
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Instant

// Parts the Live and Overview tabs share: the clock that moves their timers, words for a request's phase and speed,
// a quiet link to another tab.

/** Now, in epoch ms, moved on every [stepMs] while shown: the Live tab's timers run between readings. */
@Composable
internal fun rememberLiveClock(stepMs: Long = 1000): Long {
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(stepMs) {
        while (true) {
            delay(stepMs)
            now = Clock.System.now().toEpochMilliseconds()
        }
    }
    return now
}

/** [ms] as an [Instant], for the kit's ago and until words. */
internal fun liveInstant(ms: Long): Instant = Instant.fromEpochMilliseconds(ms)

/** A running timer: "42s", "3m 05s", "1h 02m". */
internal fun liveElapsed(ms: Long): String {
    if (ms < 0) return "—"
    val s = ms / 1000
    val m = s / 60
    return when {
        s < 60 -> "${s}s"
        m < 60 -> "${m}m ${(s % 60).toString().padStart(2, '0')}s"
        else -> "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m"
    }
}

/** Output speed: "142 tok/s", "38.5 tok/s". */
internal fun liveTps(value: Double): String = (if (value >= 100) value.roundToLong().toString() else magpieFixed(value, 1)) + " tok/s"

/** A wait as the desktop page writes it: "850 ms", "4.8 s", "12 s", "2.5 min". */
internal fun liveSeconds(ms: Double?): String = when {
    ms == null || ms.isNaN() -> "—"
    ms < 1000 -> "${ms.roundToLong()} ms"
    ms < 120_000 -> magpieFixed(ms / 1000, if (ms < 10_000) 1 else 0) + " s"
    else -> magpieFixed(ms / 60_000, 1) + " min"
}

/** A share with one decimal, two under 1%: "0.48%", "4.2%". */
internal fun livePercent(fraction: Double?): String =
    magpiePercent(fraction, if (fraction != null && fraction > 0 && fraction < 0.01) 2 else 1)

/** The clock time of [ms] on this device: "14:05" or "2:05 PM". */
@Composable
internal fun liveClockTime(ms: Long): String = clockTime(localMoment(ms), uses24HourClock(), TimeWords.current)

/** A chat's name: its title, else "Chat" and the start of its id. */
@Composable
internal fun liveChatName(title: String, chat: String): String = when {
    title.isNotBlank() -> title
    chat.isNotBlank() -> stringResource(Res.string.magpie_live_chat_short, chat.take(6))
    else -> stringResource(Res.string.magpie_live_chat_unnamed)
}

/** A request's phase in words. */
@Composable
internal fun livePhaseName(phase: String): String = stringResource(
    when (phase) {
        "waiting" -> Res.string.magpie_live_phase_waiting
        "thinking" -> Res.string.magpie_live_phase_thinking
        "answering" -> Res.string.magpie_live_phase_answering
        "tool" -> Res.string.magpie_live_phase_tool
        else -> Res.string.magpie_live_phase_working
    },
)

/** A request's phase as a colour: waiting orange, thinking the accent, answering green, a tool violet. */
@Composable
internal fun livePhaseColor(phase: String): Color = when (phase) {
    "waiting" -> Theme[colors][warning]
    "thinking" -> Theme[colors][accent]
    "answering" -> Theme[colors][success]
    "tool" -> LIVE_VIOLET
    else -> Theme[colors][textTertiary]
}

internal val LIVE_VIOLET: Color
    @Composable get() = magpieSeriesColor(4)

/** "1 thinking · 2 answering" for the requests in flight. */
@Composable
internal fun livePhaseSummary(items: List<dev.hermeskotlin.core.magpie.LiveRequest>): List<String> =
    dev.hermeskotlin.core.magpie.livePhaseCounts(items).map { (phase, n) -> "$n ${livePhaseName(phase).lowercase()}" }

/** A quiet link in the accent colour, to another tab or a detail. */
@Composable
internal fun MagpieLiveLink(words: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 36.dp).clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            words,
            style = Theme[typography][dev.hermeskotlin.designsystem.label],
            color = Theme[colors][accentText],
            maxLines = 1,
        )
    }
}

/** A masked account's start ("som…"), as a small grey tag. */
@Composable
internal fun MagpieLiveTag(account: String, modifier: Modifier = Modifier) {
    if (account.isBlank()) return
    Text(
        account.removeSuffix("…") + "…",
        style = Theme[typography][caption].copy(fontSize = 12.sp),
        color = Theme[colors][textSecondary],
        maxLines = 1,
        modifier = modifier.background(Theme[colors][surface2], CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** A tinted row for something that needs a look: an [icon] in [tone], a [headline] and its [detail]. */
@Composable
internal fun MagpieLiveProblemRow(
    icon: ImageVector,
    tone: MagpieTone,
    headline: String,
    detail: String?,
    modifier: Modifier = Modifier,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().background(tone.soft(), RoundedCornerShape(Theme[radii][radiusMedium])).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        TintedIcon(icon, tone.tint(), size = TintedIconSize.Small)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(headline, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            if (!detail.isNullOrBlank()) Text(detail, style = Theme[typography][caption], color = Theme[colors][textSecondary])
            extra?.invoke(this)
        }
        trailing?.invoke()
    }
}

/** A small number with its caption and a line under it, for a card's row of minis. */
@Composable
internal fun MagpieLiveMini(
    name: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    tone: MagpieTone = MagpieTone.Neutral,
    faint: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value,
            style = Theme[typography][title].copy(fontSize = 19.sp, lineHeight = 24.sp),
            color = when {
                tone != MagpieTone.Neutral -> tone.textColor()
                faint -> Theme[colors][textTertiary]
                else -> Theme[colors][text]
            },
            maxLines = 1,
        )
        if (sub != null) Text(sub, style = Theme[typography][caption].copy(fontSize = 12.sp), color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** [items] as rows of [perRow] equal cells. */
@Composable
internal fun <T> MagpieLiveGrid(
    items: List<T>,
    perRow: Int,
    modifier: Modifier = Modifier,
    gap: androidx.compose.ui.unit.Dp = 12.dp,
    /** Each row's cells as tall as its tallest (the cell must fill the height it's given). */
    equalHeight: Boolean = false,
    cell: @Composable (T, Modifier) -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        items.chunked(perRow.coerceAtLeast(1)).forEach { row ->
            Row(
                Modifier.fillMaxWidth().then(if (equalHeight) Modifier.height(IntrinsicSize.Min) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                row.forEach { cell(it, if (equalHeight) Modifier.weight(1f).fillMaxHeight() else Modifier.weight(1f)) }
                repeat(perRow - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
