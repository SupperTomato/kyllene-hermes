package dev.hermeskotlin.ui.chatnav4

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.chat.ChatMessage

/**
 * The recents switcher's two-finger gestures on the transcript, while Settings › Chats › Getting around has them on;
 * nothing otherwise. Watches without taking: a pinch or swipe is acted on only once it is made out, and never when a
 * view under the fingers (a wide table, a code block, a card's pinch) used the movement itself.
 */
object ChatNav4Gestures {
    @Composable
    fun Modifier.recents(): Modifier {
        val host = LocalChatNav4Host.current ?: return this
        if (!host.settings.recentsGestures) return this
        val current by rememberUpdatedState(host)
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        return pointerInput(rtl) {
            val tracker = TwoFingerTracker(swipePx = SWIPE_DISTANCE.toPx())
            awaitEachGesture {
                var othersConsumed = false
                while (true) {
                    // After the views under the fingers have had the event: a sideways movement one of them took (a wide
                    // table, a code block, a card's pinch) rules the touch out. The list's own up-and-down scroll doesn't.
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.changes.any { it.isConsumed && sidewaysMove(it.position - it.previousPosition) }) othersConsumed = true
                    val down = event.changes.filter { it.pressed }.associate { it.id.value to it.position }
                    when (val made = tracker.update(down, othersConsumed, rtl)) {
                        is TwoFingerGesture.Swipe -> {
                            val host = current
                            chatNav4Neighbour(host.recents(), host.openId, made.forward)?.let(host.open)
                        }
                        TwoFingerGesture.Pinch -> current.recentsShown = true
                        null -> Unit
                    }
                    if (down.isEmpty()) break
                }
            }
        }
    }
}

/**
 * chatnav4's parts drawn over a chat's transcript, from ChatScreen's list: the sticky prompt and the timeline rail
 * when turned on, and the recents switcher's cards when opened. [top] and [bottom] are how far the bar and the
 * composer float over the transcript; [wideRail] says the wide screens' prompt rail is drawn already, and [onJump]
 * stops the list following its end before one of these moves it.
 */
@Composable
fun ChatNav4TranscriptLayer(
    messages: List<ChatMessage>,
    listState: LazyListState,
    top: Dp,
    bottom: Dp,
    wideRail: Boolean = false,
    onJump: () -> Unit = {},
) {
    val host = LocalChatNav4Host.current ?: return
    // A side chat's way back, or a chat's side chats, at the top; what else sits there goes below it.
    val strip = SideChatStrip(host, top)
    if (host.settings.stickyPrompt) StickyPrompt(messages, listState, if (strip) top + 40.dp else top, onJump)
    if (host.settings.timelineRail && !wideRail) TimelineRail(messages, listState, top, bottom, onJump)
    ChatEmojiAsker(host, messages)
    ChatNav4RecentsLayer(host, top, bottom)
}

/** How far both fingers go sideways before a swipe moves to another chat. */
private val SWIPE_DISTANCE = 72.dp

/** A movement more across than up or down. */
internal fun sidewaysMove(delta: Offset): Boolean = kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y)
