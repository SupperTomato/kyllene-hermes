package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.PromptCacheStatus
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/**
 * The open chat's prompt cache, live (with the minutes left) or cold, under the context window's numbers, as Hermes's
 * own status bars show it. Judged on this device's clock and kept current while shown; nothing while it's unknown.
 */
@Composable
internal fun PromptCachePill(warmUntil: Double?) {
    if (warmUntil == null) return
    val now by produceState(Clock.System.now().toEpochMilliseconds() / 1000.0, warmUntil) {
        while (true) {
            value = Clock.System.now().toEpochMilliseconds() / 1000.0
            delay(PROMPT_CACHE_TICK_MS)
        }
    }
    val status = PromptCacheStatus.at(warmUntil, now) ?: return
    val live = status is PromptCacheStatus.Live
    val label = when (status) {
        is PromptCacheStatus.Live -> stringResource(Res.string.port2_prompt_cache_live, promptCacheLeft(status.minutesLeft))
        PromptCacheStatus.Cold -> stringResource(Res.string.port2_prompt_cache_cold)
    }
    val detail = stringResource(if (live) Res.string.port2_prompt_cache_live_detail else Res.string.port2_prompt_cache_cold_detail)
    val tint = if (live) Theme[colors][success] else Theme[colors][textMuted]
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.background(Theme[colors][surface3], shape).padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).background(tint, CircleShape))
            Text(label, style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
        Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

/** Whole minutes left, as Hermes words them: 4 min, 1 h 5 min, and under a minute in the last one. */
@Composable
private fun promptCacheLeft(minutes: Long): String = when {
    minutes < 1 -> stringResource(Res.string.port2_prompt_cache_under_minute)
    minutes < 60 -> stringResource(Res.string.port2_prompt_cache_minutes, minutes.toInt())
    else -> stringResource(Res.string.port2_prompt_cache_hours, (minutes / 60).toInt(), (minutes % 60).toInt())
}

private const val PROMPT_CACHE_TICK_MS = 15_000L
