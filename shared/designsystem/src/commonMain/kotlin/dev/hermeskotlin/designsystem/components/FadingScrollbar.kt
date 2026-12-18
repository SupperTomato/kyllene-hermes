package dev.hermeskotlin.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.strokeStrong
import kotlinx.coroutines.delay

/**
 * A phone's scrollbar for a column scrolled with [state]: a thin thumb laid over the content's end edge that shows
 * while it scrolls and fades out a moment after. Nothing to drag, and no room taken: a finger scrolls the list itself.
 */
@Composable
fun FadingScrollbar(state: ScrollState, modifier: Modifier = Modifier) {
    Box(modifier.width(FADING_WIDTH).fadingScrollThumb(state.isScrollInProgress) { view -> scrollThumb(view, state.value.toFloat(), state.maxValue.toFloat(), view) })
}

/** The same for a lazy list scrolled with [state]; its length is estimated from the rows in view. */
@Composable
fun FadingScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    Box(modifier.width(FADING_WIDTH).fadingScrollThumb(state.isScrollInProgress) { view -> lazyThumb(state, view) })
}

/**
 * Draws a fading thumb over this element's end edge while [scrolling] (and for [FADE_DELAY_MILLIS] after);
 * [thumb] gives its top and height for a bar [view] pixels tall, or null when everything fits.
 */
internal fun Modifier.fadingScrollThumb(scrolling: Boolean, thumb: (view: Float) -> Pair<Float, Float>?): Modifier = composed {
    val ink = Theme[colors][strokeStrong]
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) {
            shown = true
        } else {
            delay(FADE_DELAY_MILLIS)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 120 else 450), label = "scroll thumb")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Firmer than a hairline, so it reads over cards as well as the sky.
    val color = ink.copy(alpha = (ink.alpha * 2.2f).coerceAtMost(1f))
    drawWithContent {
        drawContent()
        if (alpha > 0f) drawThumb(thumb(size.height), color.copy(alpha = color.alpha * alpha), rtl)
    }
}

private fun DrawScope.drawThumb(at: Pair<Float, Float>?, color: androidx.compose.ui.graphics.Color, rtl: Boolean) {
    val (top, height) = at ?: return
    val w = THUMB_WIDTH.toPx()
    val x = if (rtl) 0f else size.width - w
    drawRoundRect(color, topLeft = Offset(x, top), size = Size(w, height), cornerRadius = CornerRadius(w / 2))
}

/** A thumb's top and height on a bar [bar] pixels tall, for [scrolled] of [max] pixels with [view] pixels in view. */
internal fun scrollThumb(bar: Float, scrolled: Float, max: Float, view: Float): Pair<Float, Float>? {
    if (max <= 0f || max >= Int.MAX_VALUE.toFloat() || bar <= 0f || view <= 0f) return null
    val height = (bar * view / (view + max)).coerceIn(minOf(MIN_THUMB_PX, bar), bar)
    return (bar - height) * (scrolled / max).coerceIn(0f, 1f) to height
}

private fun lazyThumb(state: LazyListState, bar: Float): Pair<Float, Float>? {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (info.totalItemsCount == 0 || visible.isEmpty()) return null
    val view = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val average = visible.sumOf { it.size }.toFloat() / visible.size
    val content = average * info.totalItemsCount + info.beforeContentPadding + info.afterContentPadding
    val scrolled = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
    return scrollThumb(bar, scrolled, (content - view).coerceAtLeast(0f), view)
}

private val FADING_WIDTH = 6.dp
private val THUMB_WIDTH = 3.dp
private const val MIN_THUMB_PX = 48f
private const val FADE_DELAY_MILLIS = 700L
