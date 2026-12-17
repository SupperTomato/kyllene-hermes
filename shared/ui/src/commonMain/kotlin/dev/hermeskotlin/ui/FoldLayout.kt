package dev.hermeskotlin.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A foldable's hinge, in window pixels: [horizontal] when it runs across the screen (a Flip held upright and half
 * closed, "table-top"), else down it (a book-style fold). [halfOpened] while it's bent rather than flat.
 */
data class FoldHinge(
    val halfOpened: Boolean,
    val horizontal: Boolean,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    /** Half closed across the screen: the top half shows, the bottom half lies on the table. */
    val tableTop: Boolean get() = halfOpened && horizontal

    /** Down the middle of an unfolded screen: two pages side by side, bent or flat. */
    val book: Boolean get() = !horizontal
}

/** The window's hinge, when the device has one and it crosses the window; null elsewhere (and on desktops). */
val LocalFoldHinge = staticCompositionLocalOf<FoldHinge?> { null }

/** The hinge of the window this is drawn in, as the platform reports it; null where there's none. */
@Composable
internal expect fun rememberFoldHinge(): FoldHinge?

/**
 * How a window is used, from its size: [Cover] is a flip phone's outer screen (small and near square), [Phone] a
 * phone's, [Wide] an unfolded foldable, a tablet or a desktop window.
 */
enum class WindowFit { Cover, Phone, Wide }

val LocalWindowFit = staticCompositionLocalOf { WindowFit.Phone }

/** The [WindowFit] of a window [width] by [height]. */
fun windowFitOf(width: Dp, height: Dp): WindowFit = when {
    width < COVER_MAX_WIDTH && height < COVER_MAX_HEIGHT -> WindowFit.Cover
    width >= WIDE_FROM -> WindowFit.Wide
    else -> WindowFit.Phone
}

/**
 * The app's screens fitted to the window: on a flip phone's cover screen, drawn a little smaller ([compactCover]) so
 * the chat, its composer and the list fit the small outer display; the hinge of a foldable made known to what's
 * drawn ([LocalFoldHinge]).
 */
@Composable
fun AdaptiveWindow(compactCover: Boolean, content: @Composable () -> Unit) {
    val hinge = if (isDesktop) null else rememberFoldHinge()
    BoxWithConstraints {
        val fit = windowFitOf(maxWidth, maxHeight)
        val density = LocalDensity.current
        val scaled = if (fit == WindowFit.Cover && compactCover) {
            Density(density.density * COVER_SCALE, density.fontScale)
        } else density
        CompositionLocalProvider(LocalWindowFit provides fit, LocalFoldHinge provides hinge, LocalDensity provides scaled, content = content)
    }
}

/**
 * The docked sidebar's width on a book-style foldable: up to the hinge, so the chat list fills the left page and the
 * chat the right one. Null elsewhere, for the usual width.
 */
@Composable
fun hingeSidebarWidth(): Dp? {
    val hinge = LocalFoldHinge.current?.takeIf { it.book } ?: return null
    val width = with(LocalDensity.current) { hinge.left.toDp() }
    return width.takeIf { it in MIN_HINGE_SIDEBAR..MAX_HINGE_SIDEBAR }
}

/**
 * Lifts what sits at the bottom of the window (the chat's composer) to just below a half-closed hinge, so in
 * table-top the conversation reads on the upright half and the composer lies on the flat one.
 */
fun Modifier.tableTopLift(): Modifier = composed {
    val hinge = LocalFoldHinge.current?.takeIf { it.tableTop }
    var lift by remember { mutableFloatStateOf(0f) }
    if (hinge == null) {
        lift = 0f
        return@composed this
    }
    val density = LocalDensity.current
    this
        .onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            lift = tableTopLiftPx(bounds.bottom, bounds.height - lift, hinge.bottom)
        }
        .padding(bottom = with(density) { lift.toDp() })
}

/**
 * How far content [height] tall, at the bottom of a box ending at [bottom], moves up for its top to sit at
 * [hingeBottom]; none when it already reaches over the hinge.
 */
internal fun tableTopLiftPx(bottom: Float, height: Float, hingeBottom: Float): Float =
    ((bottom - hingeBottom) - height).coerceAtLeast(0f)

/** A flip phone's cover screen is narrower and shorter than any phone's main one. */
private val COVER_MAX_WIDTH = 440.dp
private val COVER_MAX_HEIGHT = 560.dp

/** Where a window counts as wide: a tablet, an unfolded foldable, a desktop. */
private val WIDE_FROM = 840.dp

/** How much smaller the cover screen draws everything: enough for the composer and a few lines of chat. */
private const val COVER_SCALE = 0.88f

private val MIN_HINGE_SIDEBAR = 240.dp
private val MAX_HINGE_SIDEBAR = 480.dp
