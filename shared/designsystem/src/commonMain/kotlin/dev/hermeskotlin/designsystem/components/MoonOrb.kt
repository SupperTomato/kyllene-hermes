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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
 * A sphere lit from the top left in the moon's own golds, with craters from 40dp up and a glow scaled to its [size]. At
 * rest ([MoonOrbState.Idle]) it shows [phase]: by default tonight's real moon (Settings › Follow the real moon), or a
 * calm crescent. The unlit side is a soft shade offset sideways by the lit fraction, left while waxing and right while
 * waning, so a little earthshine still shows. [MoonOrbState.Thinking] adds a rotating gold arc;
 * [MoonOrbState.Listening] and [MoonOrbState.Speaking] show a full moon that ripples or glows with the voice's level.
 * Motion stops with reduced motion and in battery saver ([lunaMotionAllowed]). The rings and glow draw outside [size]:
 * leave room around it (a third of its size for the glow, 0.35 for the rings).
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
        remember { mutableFloatStateOf(0f) }
    }
    val ripples: State<Float> = if (state is MoonOrbState.Listening && motion) {
        rememberInfiniteTransition(label = "moon ripples").animateFloat(
            0f, 1f, infiniteRepeatable(tween(RIPPLE_MILLIS, easing = LinearEasing), RepeatMode.Restart), label = "ripple",
        )
    } else {
        // Still, the rings rest a third of the way out each, as one frame of the ripple.
        remember { mutableFloatStateOf(0.18f) }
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
                val c = Offset(this.size.width / 2, this.size.height / 2)
                val sphere = Brush.radialGradient(
                    0f to MoonLight, 0.36f to MoonPale, 0.70f to MoonGold, 1f to MoonDeep,
                    center = Offset(c.x - r + 2 * r * 0.34f, c.y - r + 2 * r * 0.30f),
                    radius = 2 * r * 0.962f,
                )
                val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
                val crater = if (craters) Craters.map { it.brush(c, r) } else emptyList()
                // The shade: a disc as large as the moon (and a pixel more), slid sideways by the lit fraction.
                val dx = (if (shown.waxing) -1f else 1f) * shown.litFraction.toFloat() * 2 * r * 1.04f
                val shadeCentre = Offset(c.x + dx, c.y)
                val soft = max(2 * r * 0.045f, 0.5f)
                val shadeBrush = Brush.radialGradient(
                    0f to shade, ((r + 1 - soft) / (r + 1 + soft)).coerceIn(0f, 1f) to shade, 1f to shade.copy(alpha = 0f),
                    center = shadeCentre, radius = r + 1 + soft,
                )
                val ringWidth = 1.5.dp.toPx()
                onDrawBehind {
                    if (glowing) {
                        val boost = if (speaking) 1f + level * 0.7f else 1f
                        val reach = r + 2 * r * 0.42f * boost
                        drawCircle(
                            Brush.radialGradient(0f to glow, (r / reach) to glow, 1f to glow.copy(alpha = 0f), center = c, radius = reach),
                            radius = reach, center = c,
                        )
                    }
                    clipPath(disc) {
                        drawCircle(sphere, radius = r, center = c)
                        crater.forEach { drawCircle(it.second, radius = it.first.second, center = it.first.first) }
                        if (shown.litFraction < 0.995) drawCircle(shadeBrush, radius = r + 1 + soft, center = shadeCentre)
                    }
                    if (thinking) {
                        val ringR = r + 2 * r * 0.16f
                        rotate(spin.value, c) {
                            val box = androidx.compose.ui.geometry.Rect(c, ringR)
                            // The top quarter in gold, the right one fainter, as a border lit on two sides.
                            drawArc(ring, -135f, 90f, false, box.topLeft, box.size, style = Stroke(ringWidth, cap = StrokeCap.Round))
                            drawArc(ring.copy(alpha = ring.alpha * 0.35f), -45f, 90f, false, box.topLeft, box.size, style = Stroke(ringWidth, cap = StrokeCap.Round))
                        }
                    }
                    if (listening) {
                        val strength = 0.45f + 0.55f * level
                        repeat(3) { k ->
                            val t = (ripples.value + k / 3f) % 1f
                            val ringR = r * (1f + 0.7f * t)
                            drawCircle(ripple.copy(alpha = (ripple.alpha * 1.4f * 0.9f * (1f - t) * strength).coerceIn(0f, 1f)), ringR, c, style = Stroke(ringWidth))
                        }
                    }
                }
            },
    )
}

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
private val MoonGlowNight = Color(0xFFF2CE86).copy(alpha = 0.4f)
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
