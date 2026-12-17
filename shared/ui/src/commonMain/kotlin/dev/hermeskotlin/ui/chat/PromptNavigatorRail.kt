package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * A thin rail beside a long chat's transcript with one tick per prompt the user sent; hovering or pressing one shows the
 * prompt, and letting go jumps to that turn. The prompts on screen are marked. Drawn in one pass however many prompts
 * there are, so a chat of thousands stays light. Covers the pages loaded so far; the dot at its top loads the page
 * before. The idea is hermes-flux's PromptNavigatorRail (hermes-flux @f67b5e7, MIT), written afresh here.
 */

/** A prompt the rail marks: [index] is its place in the transcript's list. */
internal data class PromptMark(val index: Int, val text: String)

/** The user's prompts in [messages], in order. */
internal fun promptMarks(messages: List<ChatMessage>): List<PromptMark> =
    messages.mapIndexedNotNull { index, message ->
        (message as? ChatMessage.User)?.let { PromptMark(index, it.text.replace(Regex("""\s+"""), " ").trim()) }
    }

/** Where the [ordinal]th of [count] prompts' tick sits, as a fraction of the rail's height: spread evenly. */
internal fun promptRailFraction(ordinal: Int, count: Int): Float = if (count <= 0) 0f else (ordinal + 0.5f) / count

/** The prompt a press at [fraction] of the rail's height falls on, of [count]. */
internal fun promptRailOrdinalAt(fraction: Float, count: Int): Int =
    if (count <= 0) -1 else floor(fraction.coerceIn(0f, 0.9999f) * count).toInt().coerceIn(0, count - 1)

@Composable
internal fun PromptNavigatorRail(
    messages: List<ChatMessage>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    /** The reader moved the list: it stops following the end. */
    onJump: () -> Unit,
    /** Loads the page before the oldest loaded; null when there is none. */
    onLoadOlder: (() -> Unit)?,
) {
    val prompts = remember(messages) { promptMarks(messages) }
    if (prompts.size < MIN_PROMPTS) return
    val scope = rememberCoroutineScope()
    var height by remember { mutableStateOf(0) }
    var hovered by remember { mutableStateOf<Int?>(null) }
    val visible by remember(prompts) {
        derivedStateOf {
            val shown = listState.layoutInfo.visibleItemsInfo.mapTo(HashSet()) { it.index }
            prompts.indices.filterTo(HashSet()) { prompts[it].index in shown }
        }
    }
    val tick = Theme[colors][textMuted]
    val current = Theme[colors][accent]
    val label = stringResource(Res.string.port2_prompt_rail)
    val previewGap = with(LocalDensity.current) { (RAIL_WIDTH + 8.dp).roundToPx() }
    fun ordinalAt(y: Float) = promptRailOrdinalAt(if (height == 0) 0f else y / height, prompts.size)
    Column(modifier.width(RAIL_WIDTH), horizontalAlignment = Alignment.CenterHorizontally) {
        if (onLoadOlder != null) {
            Box(
                Modifier.size(RAIL_WIDTH).handCursor().clickable(role = Role.Button, onClickLabel = stringResource(Res.string.port2_prompt_rail_older)) {
                    onLoadOlder()
                },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(4.dp).background(tick, CircleShape)) }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = label }
                .onSizeChanged { height = it.height }
                .handCursor()
                .pointerInput(prompts) {
                    awaitPointerEventScope {
                        var pressed = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            when (event.type) {
                                PointerEventType.Enter, PointerEventType.Move -> hovered = ordinalAt(change.position.y)
                                PointerEventType.Press -> {
                                    pressed = true
                                    hovered = ordinalAt(change.position.y)
                                    change.consume()
                                }
                                PointerEventType.Release -> {
                                    val target = hovered?.let(prompts::getOrNull)
                                    if (pressed && target != null) {
                                        onJump()
                                        scope.launch { listState.scrollToItem(target.index) }
                                    }
                                    pressed = false
                                    // A finger lifts away: nothing stays shown under it.
                                    if (change.type != PointerType.Mouse) hovered = null
                                }
                                PointerEventType.Exit -> if (!pressed) hovered = null
                            }
                        }
                    }
                },
        ) {
            Canvas(Modifier.fillMaxHeight().width(RAIL_WIDTH)) {
                val count = prompts.size
                // Ticks thin out as they crowd, never under a pixel.
                val thickness = max(1f, min(3.dp.toPx(), size.height / count - 1f))
                for (ordinal in 0 until count) {
                    val y = promptRailFraction(ordinal, count) * size.height - thickness / 2
                    val on = ordinal in visible || ordinal == hovered
                    val width = if (on) size.width else size.width * 0.55f
                    drawRect(if (on) current else tick, Offset(size.width - width, y), Size(width, thickness))
                }
            }
            val shown = hovered?.let(prompts::getOrNull)
            if (shown != null && height > 0) {
                val y = (promptRailFraction(hovered!!, prompts.size) * height).toInt()
                Popup(alignment = Alignment.TopEnd, offset = IntOffset(-previewGap, y)) {
                    Text(
                        shown.text.ifEmpty { "…" },
                        Modifier.widthIn(max = 320.dp)
                            .background(Theme[colors][surface], RoundedCornerShape(Theme[radii][radiusSmall]))
                            .border(1.dp, Theme[colors][stroke], RoundedCornerShape(Theme[radii][radiusSmall]))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][text],
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A chat needs this many prompts before a rail helps. */
private const val MIN_PROMPTS = 4

private val RAIL_WIDTH = 12.dp
