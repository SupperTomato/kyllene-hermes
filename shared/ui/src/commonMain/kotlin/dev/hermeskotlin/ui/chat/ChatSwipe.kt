package dev.hermeskotlin.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SquarePen
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.ChatSwipeAction
import dev.hermeskotlin.designsystem.background as backgroundColor
import dev.hermeskotlin.designsystem.caption as captionStyle
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.title as titleStyle
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.OtherChat
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Where a left swipe in a chat goes: the next chat with something new, or a new chat. */
internal sealed interface ChatSwipeDestination {
    data class Next(val chat: OtherChat) : ChatSwipeDestination

    data object New : ChatSwipeDestination
}

/** What a left swipe offers now under [action]; null when there's nowhere to go (nothing waiting, already a new chat). */
internal fun chatSwipeDestination(action: ChatSwipeAction, peekNext: (() -> OtherChat?)?, newChat: (() -> Unit)?): ChatSwipeDestination? =
    when (action) {
        ChatSwipeAction.NextUnread -> peekNext?.invoke()?.let { ChatSwipeDestination.Next(it) }
        ChatSwipeAction.NewChat -> ChatSwipeDestination.New.takeIf { newChat != null }
        ChatSwipeAction.DoNothing -> null
    }

/** A swipe goes through once it has crossed a good third of the chat; let go before, it springs back. */
internal fun shouldCommitChatSwipe(distance: Float, width: Float): Boolean = width > 0 && distance >= width * 0.35f

/**
 * The open chat, which a left swipe on a phone slides away to show where it goes (Settings › Swipe left in a chat):
 * the next chat with something new, or a new chat. The same layout whether the swipe is on or not, so turning it
 * on or off (a dialog opening) keeps the chat's state. [resetKey] is the chat shown: a new one ends the swipe.
 */
@Composable
internal fun ChatSwipeLeftHost(
    enabled: Boolean,
    peekNext: (() -> OtherChat?)?,
    onOpenNext: (OtherChat) -> Unit,
    onNewChat: (() -> Unit)?,
    resetKey: Any?,
    content: @Composable () -> Unit,
) {
    val action = LocalAppSettings.current.chatSwipeLeft
    val active = !isDesktop && enabled && action != ChatSwipeAction.DoNothing
    var preview by remember(resetKey) { mutableStateOf<ChatSwipeDestination?>(null) }
    var distance by remember(resetKey) { mutableFloatStateOf(0f) }
    var settle by remember(resetKey) { mutableStateOf<Boolean?>(null) }
    var width by remember { mutableFloatStateOf(0f) }
    val latestPeek by rememberUpdatedState(peekNext)
    val latestOpen by rememberUpdatedState(onOpenNext)
    val latestNew by rememberUpdatedState(onNewChat)
    LaunchedEffect(resetKey, settle) {
        val commit = settle ?: return@LaunchedEffect
        Animatable(distance).animateTo(if (commit) width else 0f) { distance = value }
        if (commit) {
            when (val destination = preview) {
                is ChatSwipeDestination.Next -> latestOpen(destination.chat)
                ChatSwipeDestination.New -> latestNew?.invoke()
                null -> Unit
            }
            // The chat changing ends this; the wait only recovers when nothing opened.
            delay(1_000L)
        }
        distance = 0f
        preview = null
        settle = null
    }
    val swipe = if (active) Modifier.pointerInput(resetKey, action) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Touch || settle != null) return@awaitEachGesture
            // A code block or a diff that scrolls sideways takes the drag first; only a free left drag swipes.
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                if (overSlop < 0f) {
                    preview = chatSwipeDestination(action, latestPeek, latestNew)
                    if (preview != null) {
                        distance = -overSlop
                        change.consume()
                    }
                }
            } ?: return@awaitEachGesture
            var travel = distance
            val released = horizontalDrag(start.id) { change ->
                travel -= change.positionChange().x
                distance = travel.coerceIn(0f, size.width.toFloat())
                change.consume()
            }
            settle = released && shouldCommitChatSwipe(distance, size.width.toFloat())
        }
    } else Modifier
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { width = it.width.toFloat() }.then(swipe)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -distance }) { content() }
        preview?.let { destination ->
            Box(
                Modifier.fillMaxSize().graphicsLayer { translationX = size.width - distance }
                    .background(Theme[colors][backgroundColor]).clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) { ChatSwipePreview(destination) }
        }
    }
}

/** What slides in: the chat the swipe opens, by name, or a new chat. */
@Composable
private fun ChatSwipePreview(destination: ChatSwipeDestination) {
    val next = (destination as? ChatSwipeDestination.Next)?.chat
    Column(
        Modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(
            if (next == null) Lucide.SquarePen else Lucide.ArrowRight,
            contentDescription = null,
            tint = Theme[colors][textTertiary],
            modifier = Modifier.size(28.dp),
        )
        Text(
            next?.title ?: stringResource(Res.string.chat_new_chat),
            style = Theme[typography][titleStyle],
            color = Theme[colors][textSecondary],
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (next != null) Text(
            stringResource(Res.string.settings_chat_swipe_next_unread),
            style = Theme[typography][captionStyle],
            color = Theme[colors][textTertiary],
        )
    }
}
