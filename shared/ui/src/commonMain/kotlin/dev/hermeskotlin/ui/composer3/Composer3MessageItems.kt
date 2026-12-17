package dev.hermeskotlin.ui.composer3

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AlarmClock
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.CornerLeftUp
import com.composables.icons.lucide.Forward
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.SmilePlus
import com.composables.icons.lucide.TableOfContents
import com.composables.icons.lucide.TextQuote
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.inverse
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.onInverse
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The composer3 rows of [message]'s menu (its long-press menu on a prompt, its More menu under a reply): Quote a
 * prompt, Forward…, Remind me about this, and Add reaction… on a reply the gateway can react to.
 */
@Composable
internal fun composer3MessageItems(message: ChatMessage): List<RowMenuItem> {
    val chat = LocalComposer3Chat.current ?: return emptyList()
    val body = forwardBody(message)
    if (body.isBlank()) return emptyList()
    val settled = when (message) {
        is ChatMessage.User -> !message.pending && !message.hidden
        is ChatMessage.Assistant -> !message.streaming
        else -> false
    }
    if (!settled) return emptyList()
    val quote = stringResource(Res.string.composer3_quote)
    val forward = stringResource(Res.string.composer3_forward)
    val remind = stringResource(Res.string.composer3_remind)
    val react = stringResource(Res.string.composer3_react_more)
    return listOfNotNull(
        RowMenuItem(quote, Lucide.TextQuote) { chat.actions.replyTo(message.key, body) }.takeIf { message is ChatMessage.User },
        RowMenuItem(forward, Lucide.Forward) { chat.forwarding = message }.takeIf { chat.canForward },
        RowMenuItem(remind, Lucide.AlarmClock) {
            chat.schedule = scheduleDraftFor(body, fromComposer = false, reminder = true)
        }.takeIf { chat.jobs != null },
        RowMenuItem(react, Lucide.SmilePlus) { chat.reactingTo = message.key }
            .takeIf { message is ChatMessage.Assistant && message.reactionRowId != null && chat.connected },
    )
}

/**
 * A transcript row's composer3 behaviour: marked for a moment after a jump to it (outline, quote), and on a phone a
 * swipe to the right quotes it in the composer, while Settings keeps that on.
 */
@Composable
fun Modifier.composer3Row(message: ChatMessage, canQuote: Boolean): Modifier {
    val chat = LocalComposer3Chat.current ?: return this
    val marked by animateFloatAsState(if (chat.highlight == message.key) 1f else 0f, tween(if (chat.highlight == message.key) 250 else 900))
    val mark = Theme[colors][accentSoft]
    val withMark = this.drawBehind {
        if (marked > 0f) {
            val out = 6.dp.toPx()
            drawRoundRect(
                mark.copy(alpha = mark.alpha * marked),
                topLeft = Offset(-out, -out),
                size = Size(size.width + 2 * out, size.height + 2 * out),
                cornerRadius = CornerRadius(12.dp.toPx()),
            )
        }
    }
    val body = forwardBody(message)
    val quotable = canQuote && body.isNotBlank() && when (message) {
        is ChatMessage.User -> !message.pending && !message.hidden
        is ChatMessage.Assistant -> !message.streaming
        else -> false
    }
    if (isDesktop || !quotable || !LocalAppSettings.current.composer3.swipeToQuote) return withMark
    val quoteLabel = stringResource(Res.string.composer3_quote)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offset = remember(message.key) { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 64.dp.toPx() }
    val quote by rememberUpdatedState { chat.actions.replyTo(message.key, body) }
    return withMark
        .semantics { customActions = listOf(CustomAccessibilityAction(quoteLabel) { quote(); true }) }
        .graphicsLayer { translationX = offset.value }
        .pointerInput(message.key, threshold) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var dx = 0f
                // Only a drag to the right is taken; one to the left is left to the chat (its swipe to the next chat).
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    if (over > 0f) {
                        change.consume()
                        dx = over
                    }
                } ?: return@awaitEachGesture
                var passed = false
                horizontalDrag(start.id) { change ->
                    dx = (dx + change.positionChange().x).coerceIn(0f, threshold * 1.4f)
                    change.consume()
                    if (!passed && dx >= threshold) {
                        passed = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    scope.launch { offset.snapTo(dx * 0.6f) }
                }
                if (dx >= threshold) quote()
                scope.launch { offset.animateTo(0f, tween(180)) }
            }
        }
}

/** [composer3Row] on a bare modifier, for a call site that can't import it. */
@Composable
fun composer3RowModifier(message: ChatMessage, canQuote: Boolean): Modifier = Modifier.composer3Row(message, canQuote)

/** The quoted line of a prompt sent with a quote ("> …" first), without the quote's own marks. */
internal fun quotedLine(text: String): String? {
    if (!text.startsWith("> ")) return null
    return text.substringAfter("> ").substringBefore('\n').replace("@\u2060", "@").removeSuffix("…").trim().takeIf { it.length >= 3 }
}

/** The message before [before] that [quote] was taken from, by its words; -1 when none is loaded. */
internal fun quotedIndex(messages: List<ChatMessage>, before: Int, quote: String): Int {
    val wanted = quote.replace(Regex("\\s+"), " ").trim()
    for (i in (before - 1) downTo 0) {
        val m = messages[i]
        val words = when (m) {
            is ChatMessage.User -> if (m.hidden) continue else m.text
            is ChatMessage.Assistant -> m.text
            else -> continue
        }.replace(Regex("\\s+"), " ").trim()
        if (words.startsWith(wanted)) return i
    }
    return -1
}

/** Under a prompt sent with a quote: a tap goes to the message quoted, marked for a moment, with a way back. */
@Composable
fun Composer3QuoteJump(message: ChatMessage, messages: List<ChatMessage>, index: Int) {
    val chat = LocalComposer3Chat.current ?: return
    if (message !is ChatMessage.User) return
    val quote = quotedLine(message.text) ?: return
    val target = remember(messages, index, quote) { quotedIndex(messages, index, quote) }
    if (target < 0) return
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Row(
            Modifier.heightIn(min = 32.dp).clickable { chat.jumpTo(target, messages[target].key) }.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            UnstyledIcon(Lucide.CornerLeftUp, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(13.dp))
            Text(stringResource(Res.string.composer3_quote_jump), style = Theme[typography][caption], color = Theme[colors][accent])
        }
    }
}

/** Lets the outline and the quotes move the transcript: [list] is its list, [onNavigate] what a reader's jump sets. */
@Composable
fun Composer3ListHook(list: LazyListState, onNavigate: () -> Unit) {
    val chat = LocalComposer3Chat.current ?: return
    val navigate by rememberUpdatedState(onNavigate)
    DisposableEffect(chat, list) {
        chat.list = list
        chat.onNavigate = { navigate() }
        onDispose {
            if (chat.list === list) {
                chat.list = null
                chat.onNavigate = {}
            }
        }
    }
}

/** After a jump, a pill back to where the reader was; it goes by itself after a while. */
@Composable
fun Composer3ReturnPill(modifier: Modifier = Modifier) {
    val chat = LocalComposer3Chat.current ?: return
    val back = chat.returnTo ?: return
    LaunchedEffect(back) {
        delay(12_000)
        chat.forgetReturn()
    }
    val shape = RoundedCornerShape(50)
    Row(
        modifier.background(Theme[colors][inverse], shape).heightIn(min = 40.dp).clickable { chat.jumpBack() }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        UnstyledIcon(Lucide.ArrowDown, contentDescription = null, tint = Theme[colors][onInverse], modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.composer3_jump_back), style = Theme[typography][label], color = Theme[colors][onInverse])
    }
}

/** The chat menu's composer3 rows: Outline (in a long chat) and Chat display. */
@Composable
fun Composer3ChatMenuActions(dismiss: () -> Unit) {
    val chat = Composer3Active.chat.collectAsState().value ?: return
    if (chat.offersOutline()) {
        SheetAction(stringResource(Res.string.composer3_outline_title), Lucide.TableOfContents, {
            dismiss()
            chat.outlineOpen = true
        })
    }
    SheetAction(stringResource(Res.string.composer3_display_title), Lucide.SlidersHorizontal, {
        dismiss()
        chat.displayOpen = true
    })
}
