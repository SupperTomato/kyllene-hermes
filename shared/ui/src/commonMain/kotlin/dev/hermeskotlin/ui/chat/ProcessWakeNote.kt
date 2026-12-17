package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.BackgroundProcess
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * On a running process Hermes will come back to by itself: started with `notify_on_complete` (it carries on when the
 * process ends) or `watch_patterns` (when its output matches). A quiet chat with one of these will resume on its own,
 * so there's no need to nudge it.
 */
@Composable
internal fun ProcessWakeNote(process: BackgroundProcess) {
    if (!process.wakesHermes) return
    val patterns = process.watchPatterns.filter { it.isNotBlank() }
    val text = when {
        patterns.isNotEmpty() && process.notifyOnComplete ->
            stringResource(Res.string.port2_process_wakes_on_match_or_end, patterns.joinToString(", ") { "“$it”" })
        patterns.isNotEmpty() -> stringResource(Res.string.port2_process_wakes_on_match, patterns.joinToString(", ") { "“$it”" })
        else -> stringResource(Res.string.port2_process_wakes_on_end)
    }
    Row(
        Modifier
            .background(Theme[colors][accentSoft], RoundedCornerShape(Theme[radii][radiusSmall]))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        UnstyledIcon(Lucide.AlarmClock, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(12.dp))
        Text(
            text,
            style = Theme[typography][caption],
            color = Theme[colors][accentText],
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
