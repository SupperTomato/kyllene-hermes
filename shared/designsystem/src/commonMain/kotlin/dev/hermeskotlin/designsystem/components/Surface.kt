package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.cardShadow
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.highlight
import dev.hermeskotlin.designsystem.lift
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surfaceElevated

/**
 * Panels, as glass: the surface fill, a 1dp hairline and a 1dp highlight along the top edge, at the card radius (22).
 * Dawn's paper cards sit on a soft shadow. [elevated] is for floating panels only (dialogs, popovers): the sheet glass
 * lifted on a soft shadow.
 */
@Composable
fun Surface(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    color: Color = if (elevated) Theme[colors][surfaceElevated] else Theme[colors][surface],
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Box(modifier = modifier.glass(shape, color, floating = elevated), content = content)
}

/**
 * Luna's glass on any shape: [color] (the surface by default), a hairline, the 1dp highlight just inside the top edge
 * (following the corners, as the design's `inset 0 1px 0`), and under it Dawn's card shadow, or the floating lift when
 * [floating]. Shadows fall only outside the shape ([outerShadow]), so they never grey the glass. For cards and panels
 * that aren't a [Surface].
 */
@Composable
fun Modifier.glass(shape: Shape, color: Color = Theme[colors][surface], floating: Boolean = false): Modifier {
    val edge = Theme[colors][highlight]
    val under = if (floating) Theme[colors][lift] else Theme[colors][cardShadow]
    val hairline = Theme[colors][stroke]
    // Dawn's paper cards (the only scheme with a card shadow) keep their warm hairline a step firmer than the dividers
    // inside them, which sit on white alone.
    val line = if (!floating && under.alpha > 0f) hairline.copy(alpha = (hairline.alpha * 1.3f).coerceAtMost(1f)) else hairline
    val shadow = when {
        under.alpha == 0f -> Modifier
        floating -> Modifier.outerShadow(shape, Shadow(radius = 34.dp, color = under, offset = DpOffset(0.dp, 12.dp)))
        else -> Modifier
            .outerShadow(shape, Shadow(radius = 30.dp, color = under, offset = DpOffset(0.dp, 12.dp)))
            .outerShadow(shape, Shadow(radius = 2.dp, color = under.copy(alpha = under.alpha * 0.6f), offset = DpOffset(0.dp, 1.dp)))
    }
    return this
        .then(shadow)
        .clip(shape)
        .background(color)
        .border(1.dp, line, shape)
        .then(if (edge.alpha == 0f) Modifier else Modifier.glassHighlight(shape, edge))
}

/**
 * The lit top edge of glass: a 1dp band just inside the hairline, as the shape's inside less itself moved down 1dp,
 * so it thins out where the corners turn.
 */
private fun Modifier.glassHighlight(shape: Shape, edge: Color): Modifier = drawWithCache {
    val border = 1.dp.toPx()
    val inner = Size((size.width - 2 * border).coerceAtLeast(0f), (size.height - 2 * border).coerceAtLeast(0f))
    val outline = shape.createOutline(inner, layoutDirection, this)
    val top = Path().apply { addOutline(outline); translate(Offset(border, border)) }
    val lower = Path().apply { addOutline(outline); translate(Offset(border, border + 1.dp.toPx())) }
    val band = Path().apply { op(top, lower, PathOperation.Difference) }
    onDrawWithContent {
        drawContent()
        drawPath(band, edge)
    }
}
