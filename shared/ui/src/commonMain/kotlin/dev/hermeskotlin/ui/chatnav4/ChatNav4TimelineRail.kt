package dev.hermeskotlin.ui.chatnav4

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.promptMarks
import dev.hermeskotlin.ui.chat.promptRailFraction
import dev.hermeskotlin.ui.chat.promptRailOrdinalAt
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The timeline rail on a phone (chatnav4, R4-2-8): a thin rail on the right edge with a tick per prompt, shown while
 * the chat scrolls and faded when it rests; dragging along it scrubs through the chat, the ticks near the finger
 * spread apart (a fish-eye) and a card shows the prompt under it. After Wing's TranscriptTimelineRail
 * (tarkilhk/Wing @b732b75, MIT), written afresh; the wide screens' PromptNavigatorRail stays as it is.
 */

/**
 * Where the [ordinal]th of [count] ticks is drawn, as a fraction of the rail, with the ticks within [reach] (a
 * fraction) of the finger at [focus] pushed apart by up to [strength]: the fish-eye. Without a finger, evenly spread.
 */
internal fun railTickFraction(ordinal: Int, count: Int, focus: Float?, reach: Float = 0.12f, strength: Float = 0.5f): Float {
    val even = promptRailFraction(ordinal, count)
    if (focus == null || count < 2) return even
    val d = even - focus
    if (abs(d) >= reach) return even
    // Pushed away from the finger, most at half the reach, back to none at the finger and at the reach's edge.
    val push = d * strength * (1f - abs(d) / reach)
    return (even + push).coerceIn(0f, 1f)
}

/** Whether the rail shows: while the list moves or the finger is on it, and for [linger] ms after. */
@Composable
private fun railShown(listState: LazyListState, dragging: Boolean, linger: Long = 1_200): Boolean {
    var shown by remember { mutableStateOf(false) }
    val moving = listState.isScrollInProgress || dragging
    LaunchedEffect(moving) {
        if (moving) shown = true else {
            delay(linger)
            shown = false
        }
    }
    return shown || moving
}

/**
 * The rail over the transcript's right edge between [top] and [bottom]. It takes touches only while shown, so at rest
 * nothing under the edge is covered; scrubbing tells [onJump] first so the list stops following the end.
 */
@Composable
internal fun TimelineRail(
    messages: List<ChatMessage>,
    listState: LazyListState,
    top: Dp,
    bottom: Dp,
    onJump: () -> Unit,
    /** Drawn as if a finger rested there (a fraction of the rail), for snapshots. */
    previewFocus: Float? = null,
) {
    val prompts = remember(messages) { promptMarks(messages) }
    if (prompts.size < RAIL_MIN_PROMPTS) return
    var dragging by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf(previewFocus) }
    val live = railShown(listState, dragging)
    val shown = previewFocus != null || live
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 120 else 400), label = "rail")
    if (alpha == 0f && !shown) return
    val scope = rememberCoroutineScope()
    val onScreen by remember(prompts) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo.mapTo(HashSet()) { it.index }
            prompts.indices.filterTo(HashSet()) { prompts[it].index in visible }
        }
    }
    val tick = Theme[colors][textTertiary]
    val lit = Theme[colors][accent]
    val label = stringResource(Res.string.port4_chatnav4_rail)
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = top + 8.dp, bottom = bottom + 8.dp)) {
        val railHeight = constraints.maxHeight.toFloat()
        val hovered = focus?.let { promptRailOrdinalAt(it, prompts.size) }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .width(RAIL_TOUCH)
                .alpha(alpha)
                .semantics { contentDescription = label }
                .then(
                    if (!shown) Modifier else Modifier.pointerInput(prompts) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            dragging = true
                            fun go(y: Float) {
                                val f = if (railHeight <= 0f) 0f else (y / railHeight).coerceIn(0f, 1f)
                                focus = f
                                val target = prompts.getOrNull(promptRailOrdinalAt(f, prompts.size)) ?: return
                                onJump()
                                scope.launch { listState.scrollToItem(target.index) }
                            }
                            go(down.position.y)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                go(change.position.y)
                            }
                            dragging = false
                            focus = null
                        }
                    },
                ),
        ) {
            Canvas(Modifier.align(Alignment.TopEnd).fillMaxHeight().width(RAIL_WIDTH).padding(end = 2.dp)) {
                val count = prompts.size
                val thickness = maxOf(1f, minOf(3.dp.toPx(), size.height / count - 1f))
                for (ordinal in 0 until count) {
                    val y = railTickFraction(ordinal, count, focus) * size.height - thickness / 2
                    val on = ordinal in onScreen || ordinal == hovered
                    val w = if (ordinal == hovered) size.width else if (on) size.width * 0.8f else size.width * 0.55f
                    drawRect(if (on) lit else tick, Offset(size.width - w, y), Size(w, thickness))
                }
            }
        }
        // The prompt under the finger, beside the rail.
        val at = hovered
        val shownPrompt = at?.let(prompts::getOrNull)
        if (at != null && shownPrompt != null && focus != null) {
            val density = LocalDensity.current
            val y = (railTickFraction(at, prompts.size, focus) * railHeight).roundToInt()
            val lift = with(density) { 20.dp.roundToPx() }
            Text(
                shownPrompt.text.ifEmpty { "\u2026" },
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-with(density) { (RAIL_TOUCH + 4.dp).roundToPx() }, (y - lift).coerceAtLeast(0)) }
                    .widthIn(max = 260.dp)
                    // The sheet glass is see-through: on the ground first, so the chat under it doesn't show.
                    .background(Theme[colors][background], RoundedCornerShape(Theme[radii][radiusMedium]))
                    .background(Theme[colors][surfaceElevated], RoundedCornerShape(Theme[radii][radiusMedium]))
                    .border(1.dp, Theme[colors][strokeStrong], RoundedCornerShape(Theme[radii][radiusMedium]))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A chat needs this many prompts before the rail shows. */
private const val RAIL_MIN_PROMPTS = 4

/** The ticks' width, drawn at the very edge. */
private val RAIL_WIDTH = 14.dp

/** The rail's touch strip while shown: a thumb's width at the edge. */
private val RAIL_TOUCH = 28.dp
