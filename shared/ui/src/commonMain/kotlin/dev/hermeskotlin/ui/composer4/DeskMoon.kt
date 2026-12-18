package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*

/**
 * The desk screen's moon: Luna's [MoonOrb] at tonight's phase, without its glow (no lamp in a dark room), drawn at
 * [strength], with the unlit side in the night sky's own colour and a crisp edge, so it reads as the moon's dark side
 * rather than a grey smudge. While Hermes works, the orb's thinking arc shows as everywhere else.
 */
@Composable
internal fun DeskMoon(moonSize: Dp, thinking: Boolean, modifier: Modifier = Modifier, strength: Float = DESK_MOON_STRENGTH) {
    val shown = rememberShownMoon()
    val shade = Theme[colors][background]
    Box(
        modifier
            // Its own layer, so the shade below paints over the moon's pixels only (SrcAtop).
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen, alpha = strength)
            .drawWithContent {
                drawContent()
                val lit = shown.litFraction.toFloat()
                if (lit >= DESK_MOON_FULL) return@drawWithContent
                val d = moonSize.toPx()
                val r = d / 2
                val c = Offset(this.size.width / 2, this.size.height / 2)
                // A thin crescent keeps a visible sliver.
                val shownLit = lit.coerceAtLeast(DESK_MOON_SLIVER)
                val dx = (if (shown.waxing) -1f else 1f) * shownLit * d * 1.04f
                // Shade only inside the moon's own disc: a brush that ends at its rim keeps the thinking arc clear.
                val edge = 1f
                val inside = Brush.radialGradient(
                    0f to shade, (r - edge) / r to shade, 1f to shade.copy(alpha = 0f),
                    center = c, radius = r,
                )
                drawCircle(inside, radius = r + edge, center = Offset(c.x + dx, c.y), blendMode = BlendMode.SrcAtop)
            },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalGlow provides false) {
            MoonOrb(moonSize, if (thinking) MoonOrbState.Thinking else MoonOrbState.Idle, phase = MoonPhase.Full)
        }
    }
}

/** How strongly the desk moon is drawn: a quiet companion to the clock. */
private const val DESK_MOON_STRENGTH = 0.82f

/** From this lit fraction on, the moon is drawn full. */
private const val DESK_MOON_FULL = 0.97f

/** The least of the moon shown lit, so a new moon still shows a sliver. */
private const val DESK_MOON_SLIVER = 0.1f
