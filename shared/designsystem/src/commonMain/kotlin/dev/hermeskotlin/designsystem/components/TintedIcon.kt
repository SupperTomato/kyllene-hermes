package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.highlight
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.heading
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.LunaOklch
import dev.hermeskotlin.designsystem.isWarmYellow

/** The sizes a [TintedIcon] comes in, each with its glyph's size: rows 38, list avatars 44, menu tiles 56. */
enum class TintedIconSize(val size: Dp, val glyph: Dp, val letter: TextUnit) {
    /** Brief rows and small avatars. */
    Small(30.dp, 16.dp, 13.sp),

    /** Brief items. */
    Medium(36.dp, 18.dp, 14.sp),

    /** Settings rows. */
    Row(38.dp, 19.dp, 15.sp),

    /** Chat list avatars, a page's lead row. */
    Large(44.dp, 20.dp, 16.sp),

    /** The menu's tiles. */
    Tile(56.dp, 24.dp, 18.sp),
}

/**
 * A category's icon (or a letter, for an avatar) in a round circle of its [tint], one of the theme's seven tint tokens
 * (`Theme[colors][tintMint]`). At night the circle is a soft wash of the tint with a bright glyph; at dawn a pastel
 * circle with a deep glyph. Category colour appears only here, never as a fill or as text. [glow] adds Night's faint
 * top highlight and halo (the menu's tiles). [shape] makes a rounded-square header icon for a reply card.
 */
@Composable
fun TintedIcon(
    icon: ImageVector?,
    tint: Color,
    modifier: Modifier = Modifier,
    size: TintedIconSize = TintedIconSize.Row,
    letter: String? = null,
    contentDescription: String? = null,
    glow: Boolean = false,
    shape: Shape = CircleShape,
) {
    val night = Theme[colors][background].luminanceBelowHalf()
    val (fill, ink) = tintedIconColors(tint, night, Theme[colors][textColor], Theme[colors][surface2])
    val edge = Theme[colors][highlight]
    val halo = glow && night && LocalGlow.current
    Box(
        modifier
            .size(size.size)
            .then(
                if (halo) {
                    Modifier.drawBehind {
                        val r = this.size.minDimension / 2
                        drawCircle(Brush.radialGradient(0f to tint.copy(alpha = 0.2f), 1f to tint.copy(alpha = 0f), radius = r * 1.8f, center = center), radius = r * 1.8f)
                    }
                } else {
                    Modifier
                },
            )
            .background(fill, shape)
            .then(
                if (halo) {
                    Modifier.drawBehind {
                        // Night's lit top edge: a 1dp line inside the circle's upper rim.
                        val r = this.size.minDimension / 2
                        drawArc(edge, 200f, 140f, false, topLeft = androidx.compose.ui.geometry.Offset(0.5f, 0.5f), size = androidx.compose.ui.geometry.Size(2 * r - 1f, 2 * r - 1f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                    }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            icon != null -> UnstyledIcon(icon, contentDescription = contentDescription, tint = ink, modifier = Modifier.size(size.glyph))
            letter != null -> Text(letter.take(2), style = Theme[typography][heading].copy(fontSize = size.letter, lineHeight = size.letter), color = ink, singleLine = true)
        }
    }
}

/**
 * The circle and the glyph a [tint] gives a [TintedIcon] at night or at dawn. Worked out in OKLCH, so each keeps its
 * hue: at night a soft circle of the tint, deepened and calmed (a translucent pastel over the navy sky turns grey, and
 * amber brown), with the glyph in the full tint; at dawn a pastel circle with the tint deepened for the glyph. All
 * seven tints stay apart. [ink] and [paper] are kept for callers; the mix no longer needs them.
 */
@Suppress("UNUSED_PARAMETER")
fun tintedIconColors(tint: Color, night: Boolean, ink: Color, paper: Color): Pair<Color, Color> {
    val t = LunaOklch.of(tint)
    return if (night) {
        // Yellows go brown when darkened: they sit a step lighter and calmer.
        val warm = t.isWarmYellow()
        val fill = LunaOklch(if (warm) 0.44f else 0.39f, minOf(t.c * 0.6f, if (warm) 0.05f else 0.062f), t.h).toColor()
        fill to tint
    } else {
        val fill = LunaOklch(0.935f, minOf(t.c * 0.42f, 0.05f), t.h).toColor()
        fill to LunaOklch(0.45f, (t.c * 1.25f).coerceIn(0.03f, 0.14f), t.h).toColor()
    }
}

/** The rounded square a reply card's header icon sits in. */
val TintedIconSquare: Shape = RoundedCornerShape(9.dp)
