package dev.hermeskotlin.designsystem.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentStroke
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.moonShade
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.max
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import dev.hermeskotlin.designsystem.fade
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** What the assistant's moon is doing. */
@Immutable
sealed interface MoonOrbState {
    /** Resting: lit as tonight's moon (or the phase given to [MoonOrb]). */
    data object Idle : MoonOrbState

    /** Working on a reply: a thin gold arc circles the moon once every 2.2 s. */
    data object Thinking : MoonOrbState

    /** Listening in a voice chat: a full moon with three rings rippling out; their strength follows [level] (0..1). */
    data class Listening(val level: Float = 0.5f) : MoonOrbState

    /** Speaking in a voice chat: a full moon whose glow follows [level] (0..1). */
    data class Speaking(val level: Float = 0.5f) : MoonOrbState

    /** Simply full. */
    data object Full : MoonOrbState
}

/**
 * The moon that stands for Hermes everywhere: the chat header, pinned chats, the Talk button, the voice screen, the
 * watch and the app icon.
 *
 * A sphere lit from the top left in the moon's own golds, with craters from 40dp up and a soft glow scaled to its
 * [size] (the design's `box-shadow: 0 0 .42s`). At rest ([MoonOrbState.Idle]) it shows [phase]: by default tonight's
 * real moon (Settings › Follow the real moon), or a calm crescent. The unlit side is the moon shade slid sideways by the
 * lit fraction, left while waxing and right while waning, with a blurred edge (a penumbra) and a little of the sphere
 * still showing through it (earthshine); a thin crescent keeps a visible sliver. [MoonOrbState.Thinking] adds a thin
 * gold arc with a fading tail, centred on the moon; [MoonOrbState.Listening] shows a full moon with three rings rippling
 * out, [MoonOrbState.Speaking] a full moon whose glow follows the voice. Motion stops with reduced motion and in battery
 * saver ([lunaMotionAllowed]). The rings and glow draw outside [size]: leave room around it (0.35 of its size for the
 * rings, about 0.4 for the glow, which has faded to almost nothing by then).
 *
 * [contentDescription] names it for screen readers (null: decorative).
 */
@Composable
fun MoonOrb(
    size: Dp,
    state: MoonOrbState = MoonOrbState.Idle,
    modifier: Modifier = Modifier,
    phase: MoonPhase? = null,
    craters: Boolean = size >= 40.dp,
    contentDescription: String? = null,
) {
    val full = state is MoonOrbState.Listening || state is MoonOrbState.Speaking || state is MoonOrbState.Full
    val shown = if (full) MoonPhase.Full else phase ?: rememberShownMoon()
    val motion = lunaMotionAllowed()
    val shade = Theme[colors][moonShade]
    val ring = Theme[colors][accent]
    val ripple = Theme[colors][accentStroke]
    val night = Theme[colors][background].luminanceBelowHalf()
    val glow = if (night) MoonGlowNight else MoonGlowDawn
    val glowing = LocalGlow.current
    val spin: State<Float> = if (state is MoonOrbState.Thinking && motion) {
        rememberInfiniteTransition(label = "moon ring").animateFloat(
            0f, 360f, infiniteRepeatable(tween(THINKING_MILLIS, easing = LinearEasing), RepeatMode.Restart), label = "spin",
        )
    } else {
        // Still, the arc's head rests at the top right.
        remember { mutableFloatStateOf(45f) }
    }
    val ripples: State<Float>? = if (state is MoonOrbState.Listening && motion) {
        rememberInfiniteTransition(label = "moon ripples").animateFloat(
            0f, 1f, infiniteRepeatable(tween(RIPPLE_MILLIS, easing = LinearEasing), RepeatMode.Restart), label = "ripple",
        )
    } else {
        null
    }
    val level = when (state) {
        is MoonOrbState.Listening -> state.level.coerceIn(0f, 1f)
        is MoonOrbState.Speaking -> state.level.coerceIn(0f, 1f)
        else -> 0f
    }
    val speaking = state is MoonOrbState.Speaking
    val thinking = state is MoonOrbState.Thinking
    val listening = state is MoonOrbState.Listening
    Box(
        modifier
            .size(size)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
            .drawWithCache {
                val r = this.size.minDimension / 2
                val d = 2 * r
                val c = Offset(this.size.width / 2, this.size.height / 2)
                val sphere = Brush.radialGradient(
                    0f to MoonLight, 0.36f to MoonPale, 0.70f to MoonGold, 1f to MoonDeep,
                    center = Offset(c.x - r + d * 0.34f, c.y - r + d * 0.30f),
                    radius = d * 0.962f,
                )
                val crater = if (craters) Craters.map { it.brush(c, r) } else emptyList()
                val lit = moonOrbShownLit(shown.litFraction.toFloat(), d, 1.2.dp.toPx())
                // The shade: a disc a pixel larger than the moon, slid sideways by the lit fraction (the design's
                // translateX of lit × 104 %), its edge blurred by 4.5 % of the moon (a penumbra).
                val shadeR = r + 1f
                val dx = (if (shown.waxing) -1f else 1f) * lit * (d + 2f) * 1.04f
                val shadeCentre = Offset(c.x + dx, c.y)
                val sigma = max(d * 0.045f, 0.6.dp.toPx())
                val shadeBrush = moonShadeBrush(shade, shadeCentre, shadeR, sigma)
                val shadeReach = shadeR + 2.5f * sigma
                val ringWidth = 1.5.dp.toPx()
                // The thinking ring sits where the design's border does: 16 % outside the moon, the stroke inside it.
                val ringR = r + d * 0.16f - ringWidth / 2
                val tail = Brush.sweepGradient(
                    0f to ring.copy(alpha = 0f), TAIL_START to ring.copy(alpha = 0f), 0.62f to ring.copy(alpha = ring.alpha * 0.35f),
                    TAIL_HEAD to ring, TAIL_HEAD + 0.001f to ring.copy(alpha = 0f), 1f to ring.copy(alpha = 0f),
                    center = c,
                )
                val glowStrength = if (speaking) 0.75f + 0.45f * level else 1f
                val blur = d * 0.42f * (if (speaking) 1f + 0.15f * level else 1f)
                val reach = r + blur
                val glowBrush = Brush.radialGradient(
                    0f to glow.fade(0.5f * glowStrength),
                    (r / reach) to glow.fade(0.5f * glowStrength),
                    ((r + blur * 0.25f) / reach) to glow.fade(0.3f * glowStrength),
                    ((r + blur * 0.5f) / reach) to glow.fade(0.14f * glowStrength),
                    ((r + blur * 0.75f) / reach) to glow.fade(0.05f * glowStrength),
                    1f to glow.copy(alpha = 0f),
                    center = c, radius = reach,
                )
                val layerRect = Rect(c, r + 1f)
                val layerPaint = Paint()
                onDrawBehind {
                    if (glowing) drawCircle(glowBrush, radius = reach, center = c)
                    // The disc in a layer of its own, the craters and the shade kept to it (SrcAtop): an antialiased
                    // edge on every platform, where a clip path is jagged on Android.
                    drawIntoCanvas { it.saveLayer(layerRect, layerPaint) }
                    drawCircle(sphere, radius = r, center = c)
                    crater.forEach { drawCircle(it.second, radius = it.first.second, center = it.first.first, blendMode = BlendMode.SrcAtop) }
                    if (shown.litFraction < 0.995) drawCircle(shadeBrush, radius = shadeReach, center = shadeCentre, blendMode = BlendMode.SrcAtop)
                    drawIntoCanvas { it.restore() }
                    if (thinking) {
                        rotate(spin.value, c) {
                            // A 220° sweep fading in from its tail to a bright head at the top.
                            drawArc(tail, -310f, 220f, false, Offset(c.x - ringR, c.y - ringR), Size(2 * ringR, 2 * ringR), style = Stroke(ringWidth, cap = StrokeCap.Round))
                        }
                    }
                    if (listening) {
                        val strength = 0.7f + 0.5f * level
                        val beat = ripples?.value
                        repeat(3) { k ->
                            // CSS's ease-out on both the scale and the fade; held still, three rings rest a third apart.
                            val eased = if (beat == null) STILL_RIPPLES[k] else easeOut((beat + k / 3f) % 1f)
                            val rr = r * (1f + 0.7f * eased)
                            val a = (ripple.alpha * 0.9f * (1f - eased) * strength).coerceIn(0f, 1f)
                            drawCircle(ripple.copy(alpha = a), rr, c, style = Stroke(ringWidth * (1f + 0.7f * eased)))
                        }
                    }
                }
            },
    )
}

/**
 * The lit fraction to draw for [lit] on a moon [d] pixels across: never a sliver thinner than [minSliver] pixels or
 * 3 % of the face, which would look clipped rather than young (a new moon, under 1 %, stays dark).
 */
internal fun moonOrbShownLit(lit: Float, d: Float, minSliver: Float): Float {
    if (lit < 0.01f || lit > 0.99f) return lit
    val least = max(0.03f, minSliver / (d * 1.04f))
    return lit.coerceAtLeast(least)
}

/**
 * The moon shade as a disc of radius [r] at [centre] whose edge is blurred like a Gaussian of [sigma] (the design's
 * `filter: blur()`): opaque inside, fading through the rim to clear 2.5 σ out.
 */
private fun moonShadeBrush(shade: Color, centre: Offset, r: Float, sigma: Float): Brush {
    val reach = r + 2.5f * sigma
    val stops = ShadeSteps.map { k ->
        val at = ((r + k * sigma) / reach).coerceIn(0f, 1f)
        at to shade.fade(1f - normalCdf(k))
    }
    val inner = ((r - 2.5f * sigma) / reach).coerceIn(0f, 1f)
    return Brush.radialGradient(*(listOf(0f to shade, inner to shade) + stops).sortedBy { it.first }.distinctBy { it.first }.toTypedArray(), center = centre, radius = reach)
}

private val ShadeSteps = listOf(-2.5f, -2f, -1.5f, -1f, -0.5f, 0f, 0.5f, 1f, 1.5f, 2f, 2.5f)

/** The standard normal distribution's CDF (Abramowitz and Stegun 7.1.26), good to 1e-7: a blurred edge's profile. */
private fun normalCdf(x: Float): Float {
    val z = abs(x) / sqrt(2f)
    val t = 1f / (1f + 0.3275911f * z)
    val erf = 1f - (((((1.061405429f * t - 1.453152027f) * t) + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t * exp(-z * z)
    return 0.5f * (1f + if (x < 0f) -erf else erf)
}

/** CSS's ease-out, near enough: quick at first, settling at the end. */
private fun easeOut(t: Float): Float {
    val u = 1f - t.coerceIn(0f, 1f)
    return 1f - u * u * u
}

/** The rings' places, eased, while the ripples are held still: near, middle and far. */
private val STILL_RIPPLES = floatArrayOf(0.18f, 0.5f, 0.8f)

/** Where the thinking ring's tail starts and its head ends, as fractions of a turn from 3 o'clock (50° and 270°). */
private const val TAIL_START = 50f / 360f
private const val TAIL_HEAD = 270f / 360f

/**
 * The moon to show at rest: tonight's real one (worked out again every hour) while Settings › Follow the real moon is
 * on, else the calm crescent.
 */
@Composable
fun rememberShownMoon(): MoonPhase {
    if (!LocalLunaSky.current.realMoon) return MoonPhase.CalmCrescent
    var now by remember { mutableStateOf(MoonPhase.at(lunaNowMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60 * 60 * 1000L)
            now = MoonPhase.at(lunaNowMillis())
        }
    }
    return now
}

/** The wall clock in epoch milliseconds, for tonight's moon ([MoonPhase.at]). */
expect fun lunaNowMillis(): Long

/** The moon's own golds, lit from the top left (the design's `.orb` gradient): not theme colours. */
private val MoonLight = Color(0xFFFFF9EA)
private val MoonPale = Color(0xFFF7E0AC)
private val MoonGold = Color(0xFFE4B96C)
private val MoonDeep = Color(0xFFB4853F)
private val CraterInk = Color(0xFFB08038)
private val MoonGlowNight = Color(0xFFF6D597).copy(alpha = 0.4f)
private val MoonGlowDawn = Color(0xFFDDA746).copy(alpha = 0.45f)

/** One crater: where (fractions of the box), how large (a fraction of its farthest corner), how dark. */
private class Crater(val x: Float, val y: Float, val size: Float, val alpha: Float) {
    /** Its centre and radius on a moon of radius [r] at [c], and its soft-edged fill. */
    fun brush(c: Offset, r: Float): Pair<Pair<Offset, Float>, Brush> {
        val at = Offset(c.x - r + 2 * r * x, c.y - r + 2 * r * y)
        val reach = 2 * r * hypot(max(x, 1 - x), max(y, 1 - y))
        val radius = reach * size
        val brush = Brush.radialGradient(0f to CraterInk.copy(alpha = alpha), 0.92f to CraterInk.copy(alpha = alpha), 1f to CraterInk.copy(alpha = 0f), center = at, radius = radius)
        return (at to radius) to brush
    }
}

private val Craters = listOf(
    Crater(0.62f, 0.36f, 0.076f, 0.30f),
    Crater(0.40f, 0.64f, 0.096f, 0.24f),
    Crater(0.70f, 0.68f, 0.056f, 0.20f),
    Crater(0.30f, 0.40f, 0.046f, 0.16f),
    Crater(0.52f, 0.20f, 0.040f, 0.14f),
)

private const val THINKING_MILLIS = 2_200
private const val RIPPLE_MILLIS = 3_600
