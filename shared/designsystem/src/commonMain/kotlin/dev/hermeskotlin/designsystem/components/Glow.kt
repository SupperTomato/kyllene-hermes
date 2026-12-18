package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalGraphicsContext
import kotlin.math.ceil

/**
 * Whether the app's colored glows draw (the Glow setting): the [halo] behind each screen; the soft light under
 * prompts, the app mark, Send, New chat, the main buttons and live subagent cards; the voice screen's glows; and
 * the assistant edge's wide halo (its crisp line stays). Off, the same things sit flat. Plain black depth shadows
 * aren't glows and draw either way.
 */
val LocalGlow = compositionLocalOf { true }

/**
 * A colored [shadow] around the element in [shape], when [LocalGlow] is on. Like [outerShadow] it is light around the
 * element, never under it: under a translucent element a gold glow turns the element khaki.
 *
 * The shadow is painted from a bitmap as large as the element, so an element too large for one ([glowFits]) sits
 * flat: a prompt many screens tall would otherwise ask for a bitmap Android refuses to draw, and crash the app
 * each time the chat opens.
 */
@Composable
fun Modifier.glow(shape: Shape, shadow: Shadow): Modifier {
    if (!LocalGlow.current || shadow.color.alpha == 0f) return this
    return outerShadow(shape, shadow)
}

/**
 * A [shadow] drawn only outside the element's [shape], as CSS's box-shadow is. Compose's own drop shadow fills the
 * shape's inside too, and that shows through glass: Dawn's warm card shadow greyed the white cards, the lift darkened
 * a toast, a gold glow turned the user's bubble khaki. Opaque elements look the same either way.
 *
 * Like [glow], an element too large for the shadow's bitmap ([glowFits]) draws none.
 */
@Composable
fun Modifier.outerShadow(shape: Shape, shadow: Shadow): Modifier {
    if (shadow.color.alpha == 0f) return this
    val shadows = LocalGraphicsContext.current.shadowContext
    val painter = remember(shadows, shape, shadow) { shadows.createDropShadowPainter(shape, shadow) }
    return drawWithCache {
        val inside = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val fits = glowFits(size, shadow.radius.toPx(), shadow.spread.toPx())
        onDrawBehind {
            if (fits) clipPath(inside, ClipOp.Difference) { with(painter) { draw(size) } }
        }
    }
}

/**
 * Whether the shadow of an element of [size] pixels, blurred by [radius] and grown by [spread], fits the bitmap
 * a glow may take. The bitmap has a byte per pixel and covers the element plus the blur and spread on each side.
 */
internal fun glowFits(size: Size, radius: Float, spread: Float): Boolean {
    val outset = (radius + spread) * 2
    return ceil(size.width + outset).toLong() * ceil(size.height + outset).toLong() <= GLOW_MAX_PIXELS
}

/** About three phone screens of a prompt. Android refuses to draw a bitmap over 100 MB; this stays far below. */
private const val GLOW_MAX_PIXELS = 8_000_000L
