package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * A held recording's slides, measured from where the finger landed: back past [cancelPx] (left, or right in a
 * right-to-left layout) throws it away, up past [lockPx] locks it so the finger can let go while it goes on. Whichever
 * way the finger went further decides, so a diagonal drag doesn't do both; once one has, the rest of the drag does
 * nothing. Doomie's thresholds: 92 dp back, 58 dp up.
 */
internal class Dictation3Slide(private val cancelPx: Float, private val lockPx: Float, private val rtl: Boolean = false) {
    enum class Outcome { None, Cancel, Lock }

    /** How far towards the cancel line (0..1) and the lock (0..1) the finger is now. */
    var cancelProgress = 0f
        private set
    var lockProgress = 0f
        private set

    /** The slide decided already: Cancel or Lock, until [reset]. */
    var outcome = Outcome.None
        private set

    fun reset() {
        cancelProgress = 0f
        lockProgress = 0f
        outcome = Outcome.None
    }

    /** The finger is [dx], [dy] away from where it landed (y grows down). */
    fun move(dx: Float, dy: Float): Outcome {
        if (outcome != Outcome.None) return Outcome.None
        val back = if (rtl) dx else -dx
        val up = -dy
        cancelProgress = (back / cancelPx).coerceIn(0f, 1f)
        lockProgress = (up / lockPx).coerceIn(0f, 1f)
        outcome = when {
            back >= cancelPx && back >= up -> Outcome.Cancel
            up >= lockPx && up > back -> Outcome.Lock
            else -> Outcome.None
        }
        return outcome
    }
}

/**
 * Where the ✕ a held recording can be dropped on sits, in the mic's own coordinates: [DICT3_DROP_DX] before the mic's
 * centre, as wide as [DICT3_DROP_SIZE]. Let go inside it grown by [slopPx] on each side (a dragging finger is less
 * precise than a tap: Orca's 12 px) throws the recording away.
 */
internal fun dictation3DropTarget(micSize: Float, density: Float, rtl: Boolean): Rect {
    val centre = micSize / 2f
    val dx = DICT3_DROP_DX.value * density
    val half = DICT3_DROP_SIZE.value * density / 2f
    val x = if (rtl) centre + dx else centre - dx
    return Rect(x - half, centre - half, x + half, centre + half)
}

/** Whether [at] (the mic's coordinates) is on [target] grown by [slopPx]. */
internal fun dictation3DroppedOn(at: Offset, target: Rect, slopPx: Float): Boolean =
    at.x >= target.left - slopPx && at.x <= target.right + slopPx && at.y >= target.top - slopPx && at.y <= target.bottom + slopPx

/** The drop zone reaches this far past the ✕ (Orca's DROP_SLOP), in pixels. */
internal const val DICT3_DROP_SLOP_PX = 12f
internal val DICT3_CANCEL_DISTANCE: Dp = 92.dp
internal val DICT3_LOCK_DISTANCE: Dp = 58.dp
internal val DICT3_DROP_DX: Dp = 72.dp
internal val DICT3_DROP_SIZE: Dp = 40.dp

/**
 * What a held recording shows around the mic it's held on ([micSize] square): a ✕ to slide back to and let go on, with
 * how far there is left, and a lock above to slide up to. Drawn in a popup over the composer so nothing clips it; the
 * touches stay with the mic.
 */
@Composable
internal fun Dictation3SlideHints(micSize: Dp, cancelProgress: Float, lockProgress: Float) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val width = 240.dp
    val height = micSize + DICT3_LOCK_DISTANCE + 24.dp
    val position = remember(rtl) { Dictation3HintsPosition(rtl) }
    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
        Box(Modifier.size(width, height)) {
            val dropX = width - micSize / 2 - DICT3_DROP_DX - DICT3_DROP_SIZE / 2
            val dropY = height - micSize / 2 - DICT3_DROP_SIZE / 2
            // The ✕, nearer and redder as the finger comes back to it.
            Box(
                Modifier
                    .offset(x = if (rtl) width - dropX - DICT3_DROP_SIZE else dropX, y = dropY)
                    .size(DICT3_DROP_SIZE)
                    .scale(1f + 0.15f * cancelProgress)
                    .background(Theme[colors][danger].copy(alpha = 0.15f + 0.75f * cancelProgress), CircleShape)
                    .border(1.dp, Theme[colors][danger].copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                UnstyledIcon(Lucide.X, contentDescription = null, tint = if (cancelProgress >= 1f) Theme[colors][onAccent] else Theme[colors][danger], modifier = Modifier.size(18.dp))
            }
            // "Slide to cancel", fading as the ✕ is reached.
            Row(
                Modifier
                    .align(if (rtl) Alignment.BottomEnd else Alignment.BottomStart)
                    .padding(bottom = (micSize - 20.dp) / 2)
                    .alpha(1f - cancelProgress)
                    .background(Theme[colors][surface2], CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                UnstyledIcon(if (rtl) Lucide.ChevronRight else Lucide.ChevronLeft, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(12.dp))
                Text(stringResource(Res.string.dict3_slide_cancel), style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
            // The lock, rising to meet the finger.
            val lockY = height - micSize - 8.dp - (DICT3_LOCK_DISTANCE - 16.dp) * lockProgress - 28.dp
            Box(
                Modifier
                    .offset(x = if (rtl) (micSize - 32.dp) / 2 else width - micSize / 2 - 16.dp, y = lockY)
                    .size(32.dp)
                    .background(if (lockProgress >= 1f) Theme[colors][accent] else Theme[colors][surface2], CircleShape)
                    .border(1.dp, Theme[colors][stroke], CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                UnstyledIcon(Lucide.Lock, contentDescription = stringResource(Res.string.dict3_slide_lock), tint = if (lockProgress >= 1f) Theme[colors][onAccent] else Theme[colors][textSecondary], modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** The hints' popup: its bottom corner on the mic's own (bottom right, or bottom left right to left). */
private class Dictation3HintsPosition(private val rtl: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (rtl) anchorBounds.left else anchorBounds.right - popupContentSize.width
        return IntOffset(x, anchorBounds.bottom - popupContentSize.height)
    }
}

/** A small lock on the mic while a held recording is locked: it goes on hands-free, a tap finishes it. */
@Composable
internal fun Dictation3LockedBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.size(14.dp).background(Theme[colors][accent], CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        UnstyledIcon(Lucide.Lock, contentDescription = stringResource(Res.string.dict3_slide_locked), tint = Theme[colors][onAccent], modifier = Modifier.size(9.dp))
    }
}
