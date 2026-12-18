package dev.hermeskotlin.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.SCREEN_USE_SHOWN_MS
import dev.hermeskotlin.core.chat.ScreenUseKind
import dev.hermeskotlin.core.chat.ScreenUseNotice
import dev.hermeskotlin.core.chat.ScreenUseTracker
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.screenUseTold
import dev.hermeskotlin.core.settings.withScreenUseQuiet
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.bots.LocalBotFaces
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.math.abs
import kotlin.time.Clock

/**
 * "<bot> is using its browser / the computer's screen": a capsule over the chat when its bot starts a `browser_*` or
 * `computer_use` tool live, once per bot per few minutes. It goes after a few seconds, on a swipe or ✕; Stop ends the
 * turn, and "Not for this bot" turns the notice off for this bot (Settings › Chat brings it back).
 */
@Composable
internal fun ScreenUseCapsule(state: ChatState, bot: String?, onStop: () -> Unit) {
    val settings = LocalAppSettings.current
    val tracker = remember(bot) { ScreenUseTracker() }
    var notice by remember(bot) { mutableStateOf<ScreenUseNotice?>(null) }
    LaunchedEffect(state, bot) {
        val next = tracker.next(state, bot, Clock.System.now().toEpochMilliseconds()) ?: return@LaunchedEffect
        if (settings.screenUseTold(bot)) notice = next
    }
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        delay(SCREEN_USE_SHOWN_MS)
        notice = null
    }
    var shown by remember { mutableStateOf<ScreenUseNotice?>(null) }
    notice?.let { shown = it }
    AnimatedVisibility(visible = notice != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        shown?.let { current ->
            val name = LocalBotFaces.current.find(current.bot)?.label ?: current.bot ?: stringResource(Res.string.screenuse_your_bot)
            var dragged by remember { mutableStateOf(0f) }
            Row(
                Modifier
                    .widthIn(max = 460.dp)
                    .padding(horizontal = 12.dp)
                    .background(Theme[colors][surface], RoundedCornerShape(50))
                    .draggable(
                        rememberDraggableState { dragged += it },
                        Orientation.Horizontal,
                        onDragStopped = { if (abs(dragged) > SWIPE_PX) notice = null; dragged = 0f },
                    )
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnstyledIcon(if (current.kind == ScreenUseKind.Browser) Lucide.Globe else Lucide.Monitor, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.size(16.dp))
                Text(
                    stringResource(if (current.kind == ScreenUseKind.Browser) Res.string.screenuse_browser else Res.string.screenuse_screen, name),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][text],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // Watch the bot's screen, where the gateway offers one (botscreen/BotScreenEntry.kt).
                dev.hermeskotlin.ui.botscreen.BotScreenWatchButton(current.bot, name) { notice = null }
                Button(stringResource(Res.string.screenuse_stop), onClick = { notice = null; onStop() }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.screenuse_mute_bot), onClick = {
                    notice = null
                    screenUseSettings()?.update { it.withScreenUseQuiet(current.bot, true) }
                }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                IconButton(Lucide.X, contentDescription = stringResource(Res.string.screenuse_dismiss), onClick = { notice = null })
            }
        }
    }
}

private fun screenUseSettings(): SettingsStore? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull()

private const val SWIPE_PX = 80f
