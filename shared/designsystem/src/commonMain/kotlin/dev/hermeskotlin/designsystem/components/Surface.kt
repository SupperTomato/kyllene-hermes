package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
 * Luna's glass on any shape: [color] (the surface by default), a hairline, the top highlight, and under it Dawn's card
 * shadow, or the floating lift when [floating]. For cards and panels that aren't a [Surface].
 */
@Composable
fun Modifier.glass(shape: Shape, color: Color = Theme[colors][surface], floating: Boolean = false): Modifier {
    val edge = Theme[colors][highlight]
    val under = if (floating) Theme[colors][lift] else Theme[colors][cardShadow]
    val shadow = when {
        under.alpha == 0f -> Modifier
        floating -> Modifier.dropShadow(shape, Shadow(radius = 34.dp, color = under, offset = DpOffset(0.dp, 12.dp)))
        else -> Modifier
            .dropShadow(shape, Shadow(radius = 30.dp, color = under, offset = DpOffset(0.dp, 12.dp)))
            .dropShadow(shape, Shadow(radius = 2.dp, color = under.copy(alpha = under.alpha * 0.6f), offset = DpOffset(0.dp, 1.dp)))
    }
    return this
        .then(shadow)
        .clip(shape)
        .background(color)
        .border(1.dp, Theme[colors][stroke], shape)
        .then(
            if (edge.alpha == 0f) {
                Modifier
            } else {
                Modifier.drawWithContent {
                    drawContent()
                    // The lit top edge, inside the hairline, kept clear of where the corners turn.
                    val inset = 16.dp.toPx().coerceAtMost(size.width / 4)
                    drawLine(edge, Offset(inset, 1.5f), Offset(size.width - inset, 1.5f), strokeWidth = 1.dp.toPx())
                }
            },
        )
}
