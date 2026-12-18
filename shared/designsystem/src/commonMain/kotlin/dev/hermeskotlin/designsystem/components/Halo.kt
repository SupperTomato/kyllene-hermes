package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.skyGlow

/**
 * The light behind the top of a screen. In Luna's Moonlight ([lunaSky], when the scheme has a sky) it is the whole
 * sky ([skyBackground]: the gradient, the moonglow and the washes). Elsewhere it is the one soft accent glow, brightest
 * near the top-left corner and gone by [HALO_REACH] down, however wide the screen. Every screen's ground carries one.
 */
@Composable
fun Modifier.halo(lunaSky: Boolean = true): Modifier {
    if (lunaSky && Theme[colors][skyGlow].alpha > 0f) return skyBackground()
    // Off, every screen's ground is one flat color.
    if (!LocalGlow.current) return this
    val glow = Theme[colors][accentSoft]
    return drawWithCache {
        // The glow fades out at FADE of the radius; capping the radius keeps that within the reach.
        val radius = minOf(size.width * 0.8f, HALO_REACH.toPx() / FADE)
        val brush = Brush.radialGradient(0f to glow, FADE to Color.Transparent, center = Offset(size.width * 0.15f, 0f), radius = radius)
        onDrawBehind { drawRect(brush) }
    }
}

private const val FADE = 0.7f
private val HALO_REACH = 260.dp
