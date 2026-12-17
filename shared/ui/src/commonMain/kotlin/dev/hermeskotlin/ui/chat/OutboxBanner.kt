package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.OfflineOutbox
import dev.hermeskotlin.core.chat.OutboxEntry
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Over the composer while prompts written offline wait for this chat ([OfflineOutbox]): how many, and Edit, which
 * takes them back into the composer so they don't go. Nothing without the outbox (a preview).
 */
@Composable
internal fun OutboxBanner(composer: TextFieldState) {
    val sources = remember {
        runCatching {
            val koin = KoinPlatform.getKoinOrNull()
            koin?.getOrNull<OfflineOutbox>() to koin?.getOrNull<ChatHost>()
        }.getOrNull()
    }
    val outbox = sources?.first ?: return
    val all by outbox.entries.collectAsState()
    val session by (sources.second?.session ?: NO_CHAT).collectAsState()
    val chat = session ?: return
    val state by chat.state.collectAsState()
    val waiting: List<OutboxEntry> = all.filter { entry ->
        entry.gateway == chat.gateway.value && entry.profile == chat.profile && entry.storedSessionId == state.storedSessionId
    }
    if (waiting.isEmpty()) return
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .background(Theme[colors][accentSoft], shape)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Clock, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(16.dp))
        Text(
            stringResource(Res.string.chat_outbox_waiting, waiting.size),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textColor],
            modifier = Modifier.weight(1f).padding(vertical = 6.dp),
        )
        Button(
            stringResource(Res.string.chat_outbox_edit),
            onClick = {
                scope.launch {
                    val texts = waiting.mapNotNull { outbox.withdraw(it.id) }
                    val typed = composer.text.toString()
                    composer.setTextAndPlaceCursorAtEnd((texts + typed).filter { it.isNotBlank() }.joinToString("\n\n"))
                }
            },
            variant = ButtonVariant.Ghost,
            size = ButtonSize.Small,
        )
    }
}

private val NO_CHAT = MutableStateFlow(null)
