package dev.hermeskotlin.designsystem.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentHigh
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.skyGlow
import dev.hermeskotlin.designsystem.skyMid
import dev.hermeskotlin.designsystem.skyTop
import dev.hermeskotlin.designsystem.skyWash
import dev.hermeskotlin.designsystem.skyWash2
import dev.hermeskotlin.designsystem.text
import kotlin.math.max
import dev.hermeskotlin.designsystem.skyBottom

/**
 * Luna's sky settings (Settings › Appearance › Sky): [stars] may twinkle where a screen asks for them, the moonglow
 * and colour washes ([glow]) light the top of each screen, and the assistant's moon follows tonight's real phase
 * ([realMoon]; off, a calm crescent). The app provides them from its settings; the defaults are its defaults.
 */
@Immutable
data class LunaSky(val stars: Boolean = true, val glow: Boolean = true, val realMoon: Boolean = true)

/** The [LunaSky] settings in force here. */
val LocalLunaSky = staticCompositionLocalOf { LunaSky() }

/**
 * Whether Luna's slow decorative motion (twinkling stars, the moon's ring and ripples, shimmers) may run: null asks the
 * platform ([lunaMotionAllowed]); a test or a preview sets false to draw it still.
 */
val LocalLunaMotion = compositionLocalOf<Boolean?> { null }

/**
 * Whether decorative motion may run here: not with the system's animations off (reduced motion, animator scale 0) or
 * in battery saver, nor where [LocalLunaMotion] says no.
 */
@Composable
fun lunaMotionAllowed(): Boolean = LocalLunaMotion.current ?: platformLunaMotionAllowed()

/** The platform's answer for [lunaMotionAllowed]: Android reads the animator scale and battery saver. */
@Composable
internal expect fun platformLunaMotionAllowed(): Boolean

/**
 * The screen's background: Luna's night (or dawn) sky behind [content]. The gradient runs from the sky's top down to the
 * scheme's background; a gold moonglow lights the top right and a periwinkle wash the top left (Dawn: a peach glow and
 * a lavender wash) while the Moonlight glow setting and the Glow setting are on. With [stars], and the Stars setting
 * on, a few stars twinkle slowly in the top ~220dp at Night. Schemes without a sky (graphite, the editor styles, a
 * look with its own background) draw their flat background with the old halo.
 */
@Composable
fun SkyBackground(modifier: Modifier = Modifier, stars: Boolean = false, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.skyBackground(stars), content = content)
}

/** Paints [SkyBackground]'s sky behind this element. Brushes are made once per size; nothing is allocated per frame. */
@Composable
fun Modifier.skyBackground(stars: Boolean = false): Modifier {
    val glowColor = Theme[colors][skyGlow]
    if (glowColor.alpha == 0f) return this.halo(lunaSky = false)
    val ground = Theme[colors][background]
    val top = Theme[colors][skyTop]
    val mid = Theme[colors][skyMid]
    val bottom = Theme[colors][skyBottom]
    val wash = Theme[colors][skyWash]
    val wash2 = Theme[colors][skyWash2]
    val sky = LocalLunaSky.current
    val glowing = sky.glow && LocalGlow.current
    val night = ground.luminanceBelowHalf()
    val starry = stars && sky.stars && night
    val whiteStar = Theme[colors][text]
    val warmStar = lerp(whiteStar, Theme[colors][accentHigh], 0.4f)
    val twinkle: State<Float> = if (starry && lunaMotionAllowed()) {
        rememberInfiniteTransition(label = "stars").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(STAR_CYCLE_MILLIS, easing = LinearEasing), RepeatMode.Restart),
            label = "twinkle",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    return drawWithCache {
        val w = size.width
        val h = size.height
        // The design's stops: the middle colour at 52 % at Night, 58 % at Dawn.
        val gradient = Brush.verticalGradient(0f to top, (if (night) 0.52f else 0.58f) to mid, 1f to bottom)
        // The CSS sky's ellipses (luna-moonlight.html `--sky`), each as a circle squashed to the ellipse.
        val moonglow = SkyGlow(glowColor, Offset(w * 0.88f, -h * 0.08f), w * 1.15f, h * 0.55f, 0.58f)
        val leftWash = SkyGlow(wash, Offset(-w * 0.12f, h * 0.06f), w * 0.9f, h * 0.46f, 0.62f)
        val tealWash = SkyGlow(wash2, Offset(w * 0.4f, -h * 0.04f), w * 0.6f, h * 0.34f, 0.7f)
        val starDp = 1.dp.toPx()
        onDrawBehind {
            drawRect(gradient)
            if (glowing) {
                drawGlow(moonglow)
                drawGlow(leftWash)
                if (wash2.alpha > 0f) drawGlow(tealWash)
            }
            if (starry) drawStars(starDp, twinkle.value, whiteStar, warmStar)
        }
    }
}

/** One soft elliptical light: [color] at [center], fading out at [fade] of its [rx] by [ry] ellipse. */
private class SkyGlow(color: Color, val center: Offset, val rx: Float, val ry: Float, fade: Float) {
    val brush = Brush.radialGradient(0f to color, fade to color.copy(alpha = 0f), center = center, radius = max(rx, 1f))
    val squash = if (rx > 0f) ry / rx else 1f
}

private fun DrawScope.drawGlow(glow: SkyGlow) {
    // Squashed about the glow's centre, the circle becomes the ellipse; the rectangle drawn covers the whole screen.
    scale(scaleX = 1f, scaleY = glow.squash, pivot = glow.center) {
        val reach = glow.rx
        drawRect(glow.brush, topLeft = Offset(glow.center.x - reach, glow.center.y - reach), size = androidx.compose.ui.geometry.Size(reach * 2, reach * 2))
    }
}

/**
 * The mockup's two star sets, in dp on a 360dp-wide sky (x, y, brightness), repeated across wider screens. The first
 * set is white and twinkles on a 7 s cycle; the second, warm, on 9 s and the other way round.
 */
private val WhiteStars = floatArrayOf(
    42f, 58f, .75f, 118f, 28f, .5f, 298f, 92f, .65f, 252f, 150f, .35f, 76f, 196f, .3f, 332f, 258f, .4f,
    204f, 50f, .5f, 168f, 118f, .3f, 344f, 42f, .6f, 12f, 120f, .35f, 230f, 236f, .25f, 140f, 210f, .22f,
)
private val WarmStars = floatArrayOf(
    24f, 22f, .55f, 186f, 84f, .45f, 312f, 186f, .35f, 96f, 132f, .35f, 270f, 24f, .6f, 58f, 268f, .2f, 318f, 124f, .3f,
)

/** One full twinkle cycle covers 7 s and 9 s cycles alike (63 s), so both loop without a jump. */
private const val STAR_CYCLE_MILLIS = 63_000

private fun DrawScope.drawStars(dp: Float, cycle: Float, whiteStar: Color, warmStar: Color) {
    // Each set breathes between full and 35 % brightness, the warm one on the opposite beat.
    val white = twinkleAlpha(cycle * 9f)
    val warm = twinkleAlpha(1f - cycle * 7f)
    val tile = 360f * dp
    var x0 = 0f
    while (x0 < size.width) {
        starSet(WhiteStars, whiteStar, white, x0, dp)
        starSet(WarmStars, warmStar, warm, x0, dp)
        x0 += tile
    }
}

private fun DrawScope.starSet(stars: FloatArray, color: Color, alpha: Float, x0: Float, dp: Float) {
    var i = 0
    while (i < stars.size) {
        val y = stars[i + 1] * dp
        // Full brightness down to 96dp, gone by 220dp, as the mockup's mask.
        val fade = ((220f * dp - y) / (124f * dp)).coerceIn(0f, 1f)
        if (fade > 0f) drawCircle(color.copy(alpha = stars[i + 2] * alpha * fade), radius = 0.8f * dp, center = Offset(x0 + stars[i] * dp, y))
        i += 3
    }
}

/** 1 → 0.35 → 1 over each whole [beats], eased like CSS ease-in-out. */
private fun twinkleAlpha(beats: Float): Float {
    val t = beats - kotlin.math.floor(beats)
    val wave = (1f - kotlin.math.cos(t * 2f * kotlin.math.PI.toFloat())) / 2f
    return 1f - 0.65f * wave
}

/** Whether a ground is dark (its luminance under a half). */
internal fun Color.luminanceBelowHalf(): Boolean = (0.2126f * red + 0.7152f * green + 0.0722f * blue) < 0.5f
