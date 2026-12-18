package dev.hermeskotlin.wear

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The moon on a given day, as the phone's design system works it out (designsystem `MoonPhase`): its [litFraction]
 * (0 new, 1 full) and whether it is [waxing]. The watch has no design system, so the few lines it needs live here.
 */
internal data class WatchMoonPhase(val litFraction: Double, val waxing: Boolean) {
    companion object {
        /** Full: the moon while Hermes listens or speaks. */
        val Full = WatchMoonPhase(1.0, waxing = false)

        /**
         * The moon at [epochMillis] (UTC), from the sun's and the moon's mean positions with the six largest periodic
         * terms (Meeus, Astronomical Algorithms, ch. 48–49): the same sum as the phone's, so both show one moon.
         */
        fun at(epochMillis: Long): WatchMoonPhase {
            val jd = epochMillis / 86_400_000.0 + 2_440_587.5
            val t = (jd - 2_451_545.0) / 36_525.0
            val d = deg(297.8501921 + 445_267.1114034 * t)
            val m = deg(357.5291092 + 35_999.0502909 * t)
            val mp = deg(134.9633964 + 477_198.8675055 * t)
            val i = 180 - d -
                6.289 * sinDeg(mp) + 2.100 * sinDeg(m) - 1.274 * sinDeg(2 * d - mp) -
                0.658 * sinDeg(2 * d) - 0.214 * sinDeg(2 * mp) - 0.110 * sinDeg(d)
            val elongation = deg(180 - i)
            return WatchMoonPhase((1 + cos(i * PI / 180)) / 2, elongation < 180)
        }

        private fun deg(x: Double): Double = ((x % 360) + 360) % 360

        private fun sinDeg(x: Double): Double = sin(x * PI / 180)
    }
}

/** Tonight's moon, worked out again every hour while it shows. */
@Composable
internal fun rememberTonightsMoon(): WatchMoonPhase {
    var now by remember { mutableStateOf(WatchMoonPhase.at(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60 * 60 * 1000L)
            now = WatchMoonPhase.at(System.currentTimeMillis())
        }
    }
    return now
}

/** The moon's disc, as a fraction of the box [WatchMoon] draws in: the rest is room for its glow, arc and ripples. */
internal const val MOON_DISC = 0.62f

/**
 * Hermes on the watch: Luna's moon, as the phone's MoonOrb draws it. A sphere in the moon's golds lit from the top left,
 * with craters from 40dp up and a glow. At rest it shows [phase] (tonight's moon by default); while Hermes works a gold
 * arc circles it (amber while it waits on the phone); listening it is full and three rings ripple out with your voice's
 * [level]; speaking, its glow follows the voice. [OrbMood.Failed] rings it in danger. A thin ring outside the disc fills
 * clockwise with how full the chat's [context] is (0–1, null: not known yet), amber then red near the end.
 *
 * It moves only while [moving] ([orbMoves]: the microphone or speaker in use, on screen); otherwise it is drawn still
 * on the frame it stopped at and asks for no frames, which spares the battery. In a call, [picture] (the call target's)
 * sits in the disc.
 */
@Composable
internal fun WatchMoon(
    mood: OrbMood,
    level: Float,
    moving: Boolean,
    modifier: Modifier = Modifier,
    context: Float? = null,
    picture: ImageBitmap? = null,
    phase: WatchMoonPhase? = null,
) {
    val fill by animateFloatAsState(context?.coerceIn(0f, 1f) ?: 0f, if (moving) tween(600) else snap(), label = "context")
    val accent = MaterialTheme.colorScheme.primaryContainer
    val accentText = MaterialTheme.colorScheme.primary
    val tint by animateColorAsState(orbTint(mood, accent), if (moving) spring() else snap(), label = "tint")
    // The moon's clock: one turn every MOON_PERIOD_MS while it moves, held where it is while it doesn't.
    val clock = remember { Animatable(0f) }
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        while (true) {
            clock.animateTo(1f, tween(((1f - clock.value) * MOON_PERIOD_MS).toInt().coerceAtLeast(1), easing = LinearEasing))
            clock.snapTo(0f)
        }
    }
    val time = clock.value
    val listening = mood == OrbMood.Listening
    val speaking = mood == OrbMood.Speaking
    // Square root, so a watch mic's quiet range still visibly moves it.
    val voice by animateFloatAsState(
        if ((listening || speaking) && moving) sqrt((level * 4f).coerceIn(0f, 1f)) else 0f,
        if (moving) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "level",
    )
    val full = listening || speaking
    val tonight = rememberTonightsMoon()
    val shown = if (full) WatchMoonPhase.Full else phase ?: tonight
    val circling = mood == OrbMood.Working || mood == OrbMood.Waiting
    Box(modifier.drawBehind {
        val box = size.minDimension / 2f
        val c = center
        val r = box * MOON_DISC
        // The glow: warm light around the moon, stronger while it speaks.
        val glowReach = r * (1.38f + 0.22f * voice)
        val glowAlpha = if (speaking) 0.34f + 0.3f * voice else 0.26f
        drawCircle(
            Brush.radialGradient(0f to MoonGlow.copy(alpha = glowAlpha), r / glowReach to MoonGlow.copy(alpha = glowAlpha * 0.8f), 1f to Color.Transparent, center = c, radius = glowReach),
            radius = glowReach, center = c,
        )
        if (listening) {
            // Three rings rippling out, their strength following the voice (still: a third of the way out each).
            val stroke = 1.5.dp.toPx()
            val strength = 0.45f + 0.55f * voice
            repeat(3) { k ->
                val t = ((if (moving) time * RIPPLES_PER_TURN else 0.18f) + k / 3f) % 1f
                val ringR = r * (1f + (box / r - 1f) * t)
                drawCircle(tint.copy(alpha = (0.55f * (1f - t) * strength).coerceIn(0f, 1f)), ringR, c, style = Stroke(stroke))
            }
        }
        drawMoonDisc(c, r, shown, craters = r * 2 >= 40.dp.toPx(), shade = picture == null)
        if (context != null) {
            val width = 2.dp.toPx()
            val ringR = r + 4.dp.toPx()
            val topLeft = Offset(c.x - ringR, c.y - ringR)
            val ringBox = Size(ringR * 2, ringR * 2)
            drawCircle(Color.White.copy(alpha = 0.1f), radius = ringR, center = c, style = Stroke(width))
            if (fill > 0f) {
                drawArc(contextTint(fill, accentText), startAngle = -90f, sweepAngle = 360f * fill, useCenter = false, topLeft = topLeft, size = ringBox, style = Stroke(width, cap = StrokeCap.Round))
            }
        }
        if (circling) {
            // A thin arc circling the moon, bright at its head and fading behind it (the phone's working ring).
            val ringR = r + (if (context != null) 9 else 6).dp.toPx()
            val stroke = 1.5.dp.toPx()
            rotate(time * ARC_TURNS * 360f, c) {
                val box2 = Rect(c, ringR)
                drawArc(tint, -135f, 90f, false, box2.topLeft, box2.size, style = Stroke(stroke, cap = StrokeCap.Round))
                drawArc(tint.copy(alpha = 0.35f), -45f, 90f, false, box2.topLeft, box2.size, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        if (mood == OrbMood.Failed) {
            drawCircle(tint, radius = r + 6.dp.toPx(), center = c, style = Stroke(1.5.dp.toPx()))
        }
    }, contentAlignment = Alignment.Center) {
        if (picture != null) {
            Image(picture, contentDescription = null, modifier = Modifier.fillMaxSize(MOON_DISC * 0.92f).clip(CircleShape), contentScale = ContentScale.Crop)
        }
    }
}

/**
 * The moon's disc at [c], radius [r]: the gold sphere, its craters, and the unlit side as a soft shade slid sideways by
 * the lit fraction (left while waxing, right while waning), so a little earthshine shows. Without [shade], full.
 */
internal fun DrawScope.drawMoonDisc(c: Offset, r: Float, phase: WatchMoonPhase, craters: Boolean, shade: Boolean = true) {
    val sphere = Brush.radialGradient(
        0f to MoonLight, 0.36f to MoonPale, 0.70f to MoonGold, 1f to MoonDeep,
        center = Offset(c.x - r + 2 * r * 0.34f, c.y - r + 2 * r * 0.30f), radius = 2 * r * 0.962f,
    )
    val disc = Path().apply { addOval(Rect(c, r)) }
    clipPath(disc) {
        drawCircle(sphere, radius = r, center = c)
        if (craters) Craters.forEach { crater ->
            val at = Offset(c.x - r + 2 * r * crater.x, c.y - r + 2 * r * crater.y)
            val reach = 2 * r * hypot(max(crater.x, 1 - crater.x), max(crater.y, 1 - crater.y))
            val radius = reach * crater.size
            drawCircle(
                Brush.radialGradient(0f to CraterInk.copy(alpha = crater.alpha), 0.92f to CraterInk.copy(alpha = crater.alpha), 1f to Color.Transparent, center = at, radius = radius),
                radius = radius, center = at,
            )
        }
        if (shade && phase.litFraction < 0.995) {
            val dx = (if (phase.waxing) -1f else 1f) * phase.litFraction.toFloat() * 2 * r * 1.04f
            val shadeCentre = Offset(c.x + dx, c.y)
            val soft = max(2 * r * 0.08f, 0.5f)
            val reach = r + 1 + soft
            drawCircle(
                Brush.radialGradient(0f to MoonShade, ((r + 1 - soft) / reach).coerceIn(0f, 1f) to MoonShade, 1f to MoonShade.copy(alpha = 0f), center = shadeCentre, radius = reach),
                radius = reach, center = shadeCentre,
            )
        }
    }
}

/**
 * The moon's clock: one lap is 18 turns of the working arc (2.2 s each) and 11 waves of ripples (3.6 s each), so both
 * run on smoothly as the clock starts over.
 */
private const val MOON_PERIOD_MS = 39_600
private const val ARC_TURNS = 18f
private const val RIPPLES_PER_TURN = 11f

/** The moon's own golds, lit from the top left (the design's `.orb`), and its shade (`--shade`) over the watch's dark. */
private val MoonLight = Color(0xFFFFF9EA)
private val MoonPale = Color(0xFFF7E0AC)
private val MoonGold = Color(0xFFE4B96C)
private val MoonDeep = Color(0xFFB4853F)
private val CraterInk = Color(0xFFB08038)
private val MoonGlow = Color(0xFFF2CE86).copy(alpha = 0.4f)
private val MoonShade = Color(0xD1090D1B)

private class Crater(val x: Float, val y: Float, val size: Float, val alpha: Float)

private val Craters = listOf(
    Crater(0.62f, 0.36f, 0.076f, 0.30f),
    Crater(0.40f, 0.64f, 0.096f, 0.24f),
    Crater(0.70f, 0.68f, 0.056f, 0.20f),
    Crater(0.30f, 0.40f, 0.046f, 0.16f),
    Crater(0.52f, 0.20f, 0.040f, 0.14f),
)
