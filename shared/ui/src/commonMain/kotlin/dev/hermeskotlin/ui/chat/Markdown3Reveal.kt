package dev.hermeskotlin.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.MotionDurationScale
import dev.hermeskotlin.core.settings.Markdown3RevealSpeed
import dev.hermeskotlin.ui.LocalAppSettings

/**
 * Paces a streaming reply's text so it flows in evenly instead of jumping a whole network chunk at a time. Each chunk
 * sets a speed that spreads what isn't shown yet over the usual gap between chunks, so the text keeps moving until the
 * next one lands; when the turn ends the rest drains in [FINISH_MS]. It never falls far behind: a backlog over
 * [LAG_BUDGET] characters, or a reply over [MAX_SMOOTHED], shows at once, and text that arrived is shown at the latest
 * [Markdown3RevealSpeed.maxHoldMs] after it did. Pure and clock-free: times are passed in.
 */
internal class Markdown3RevealPacer(initiallyShown: Int, private val speed: Markdown3RevealSpeed) {
    private var shown = initiallyShown.toFloat()
    private var target = initiallyShown
    private var lastFrameMs = NO_TIME
    private var lastArrivalMs = NO_TIME
    private var gapMs = FIRST_GAP_MS
    private var charsPerSecond = speed.minCharsPerSecond

    /** Each growth of the text: when it came and how long the text was then, until it must be on screen. */
    private val arrivals = ArrayDeque<Pair<Long, Int>>()

    val revealed: Int get() = shown.toInt()

    /** One frame at [nowMs] with the reply [length] characters long; returns how many to show. */
    fun step(length: Int, nowMs: Long, streaming: Boolean): Int {
        val dtSeconds = if (lastFrameMs == NO_TIME) 0f else ((nowMs - lastFrameMs).coerceIn(0L, MAX_FRAME_MS) / 1000f)
        lastFrameMs = nowMs
        if (shown > length) shown = length.toFloat()
        if (length > target) {
            if (lastArrivalMs != NO_TIME) {
                val gap = (nowMs - lastArrivalMs).toFloat().coerceIn(MIN_GAP_MS, MAX_GAP_MS)
                gapMs += GAP_SMOOTHING * (gap - gapMs)
            }
            lastArrivalMs = nowMs
            arrivals.addLast(nowMs to length)
            charsPerSecond = ((length - shown) / (gapMs * GAP_SLACK / 1000f)).coerceIn(speed.minCharsPerSecond, MAX_CPS)
        }
        target = length
        val backlog = length - shown
        when {
            backlog <= 0f -> Unit
            backlog > LAG_BUDGET || length > MAX_SMOOTHED -> shown = length.toFloat()
            else -> {
                val pace = if (streaming) charsPerSecond else maxOf(charsPerSecond, backlog / (FINISH_MS / 1000f))
                shown = (shown + pace * dtSeconds).coerceAtMost(length.toFloat())
            }
        }
        // Whatever the pace, text doesn't wait on screen longer than the speed allows.
        while (arrivals.isNotEmpty() && nowMs - arrivals.first().first >= speed.maxHoldMs) {
            val (_, mustShow) = arrivals.removeFirst()
            if (shown < mustShow) shown = minOf(mustShow, length).toFloat()
        }
        // Less than a character left is all of it.
        if (length - shown < 1f) shown = length.toFloat()
        return revealed
    }

    companion object {
        private const val NO_TIME = Long.MIN_VALUE
        const val MAX_CPS = 6_000f
        const val FIRST_GAP_MS = 150f
        const val MAX_GAP_MS = 800f
        const val MIN_GAP_MS = 16f
        const val FINISH_MS = 150L
        const val LAG_BUDGET = 1_200
        const val MAX_SMOOTHED = 20_000
        private const val GAP_SLACK = 1.15f
        private const val GAP_SMOOTHING = 0.3f
        /** A stalled frame (the app in the background, jank) doesn't dump the backlog at once. */
        private const val MAX_FRAME_MS = 100L
    }
}

/**
 * Where [text] may be cut after [count] characters without splitting what reads as one character: a surrogate pair, a
 * combining mark, a variation selector or skin tone, an emoji joined by a zero-width joiner, a flag's tags.
 */
internal fun markdown3SafeCut(text: String, count: Int): Int {
    var end = count.coerceIn(0, text.length)
    while (end in 1 until text.length) {
        val previous = text[end - 1]
        val next = text[end]
        val joins = previous.isHighSurrogate() ||
            next.isLowSurrogate() ||
            previous == ZWJ ||
            next == ZWJ ||
            next in '\uFE00'..'\uFE0F' ||
            next == '\u20E3' ||
            next.category == CharCategory.NON_SPACING_MARK ||
            next.category == CharCategory.ENCLOSING_MARK ||
            next.category == CharCategory.COMBINING_SPACING_MARK ||
            // A skin tone (U+1F3FB…U+1F3FF) or a flag's tag (U+E0020…U+E007F) after the emoji it changes.
            (next == '\uD83C' && end + 1 < text.length && text[end + 1] in '\uDFFB'..'\uDFFF') ||
            (next == '\uDB40' && end + 1 < text.length && text[end + 1] in '\uDC20'..'\uDC7F')
        if (!joins) break
        end++
    }
    return end
}

private const val ZWJ = '\u200D'

/** How often the shown text moves on: often enough to read as flowing, seldom enough not to re-render every frame. */
private const val TICK_MS = 33L

/**
 * [text] as [content] should show it now, paced by [Markdown3RevealPacer] at the user's speed (Settings › Chat, Smooth
 * streaming; off by default). Text already there when the reply first draws (history, a finished reply, one scrolled
 * back) shows at once; so does everything when the speed is off or the system asks for reduced motion. [content] also
 * hears whether text is still being let out after the turn ended, to keep drawing it as streaming meanwhile.
 * The spoken reply and the live-call captions read the reply itself, not this, so pacing never holds them back.
 */
@Composable
internal fun Markdown3Revealed(
    text: String,
    streaming: Boolean,
    key: Any,
    content: @Composable (shown: String, revealing: Boolean) -> Unit,
) {
    val speed = LocalAppSettings.current.markdown3.revealSpeed
    val scope = rememberCoroutineScope()
    val reduceMotion = scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    if (speed == Markdown3RevealSpeed.Off || reduceMotion) {
        content(text, false)
        return
    }
    val pacer = remember(key, speed) { Markdown3RevealPacer(text.length, speed) }
    var shown by remember(key, speed) { mutableIntStateOf(text.length) }
    LaunchedEffect(pacer, text, streaming) {
        var lastTick = Long.MIN_VALUE
        while (true) {
            val caughtUp = withFrameMillis { now ->
                if (now - lastTick >= TICK_MS || lastTick == Long.MIN_VALUE) {
                    lastTick = now
                    shown = pacer.step(text.length, now, streaming)
                }
                shown >= text.length
            }
            if (caughtUp) break
        }
    }
    val end = markdown3SafeCut(text, shown)
    val visible = if (end >= text.length) text else text.substring(0, end)
    content(visible, visible.length < text.length)
}
