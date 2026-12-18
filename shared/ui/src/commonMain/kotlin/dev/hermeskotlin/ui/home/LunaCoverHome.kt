package dev.hermeskotlin.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.MoonOrb
import dev.hermeskotlin.designsystem.components.MoonOrbState
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowStatus
import org.jetbrains.compose.resources.stringResource

/**
 * Home on a flip phone's cover screen (about 340×350dp): the moon (circling while Hermes works), the last one or two
 * [chats] as glass rows, and Talk in gold; All chats opens the full Home. Every part keeps a thumb's 48dp, and the
 * whole scrolls when large text needs more room.
 */
@Composable
fun LunaCoverHome(
    chats: List<SessionSummary>,
    statuses: Map<String, RowStatus>,
    onOpen: (SessionSummary) -> Unit,
    onTalk: () -> Unit,
    onAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val working = chats.any { statuses[it.id]?.running == true }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MoonOrb(40.dp, state = if (working) MoonOrbState.Thinking else MoonOrbState.Idle, modifier = Modifier.padding(8.dp))
            Text(
                stringResource(Res.string.luna_shell_wordmark),
                style = Theme[typography][wordmark],
                color = Theme[colors][text],
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        if (chats.isEmpty()) {
            Text(
                stringResource(Res.string.luna_shell_cover_none),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            Column(Modifier.fillMaxWidth()) {
                val shown = chats.take(2)
                shown.forEachIndexed { i, chat ->
                    LunaChatRow(
                        chat, statuses[chat.id], draft = false, selected = false,
                        first = i == 0, last = i == shown.lastIndex,
                        onClick = { onOpen(chat) }, onActions = { onOpen(chat) },
                        compact = true,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The screen's one gold action.
            Button(
                stringResource(Res.string.luna_shell_cover_talk), onClick = onTalk, leadingIcon = Lucide.AudioLines,
                modifier = Modifier.heightIn(min = 48.dp),
                accessibleLabel = stringResource(Res.string.luna_shell_dock_talk),
            )
            Button(
                stringResource(Res.string.luna_shell_cover_all), onClick = onAll,
                modifier = Modifier.heightIn(min = 48.dp),
                variant = ButtonVariant.Ghost, trailingIcon = Lucide.ChevronRight,
            )
        }
    }
}
