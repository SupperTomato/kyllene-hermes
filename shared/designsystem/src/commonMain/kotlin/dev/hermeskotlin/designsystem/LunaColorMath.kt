package dev.hermeskotlin.designsystem

import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * A colour in OKLCH: perceived lightness [l] (0..1), chroma [c] (0 grey, about 0.37 the most vivid) and hue [h] in
 * radians. Mixing and stepping colours here keeps their hue as they get lighter or darker, where a plain mix in sRGB
 * turns a pastel over navy grey or khaki (Björn Ottosson's OKLab, as CSS's `oklch()` and `color-mix(in oklab)`).
 */
internal class LunaOklch(val l: Float, val c: Float, val h: Float) {

    /** The colour, its channels clipped into sRGB. */
    fun toColor(alpha: Float = 1f): Color {
        val a = c * cos(h)
        val b = c * sin(h)
        val l1 = (l + 0.3963377774f * a + 0.2158037573f * b).cube()
        val m1 = (l - 0.1055613458f * a - 0.0638541728f * b).cube()
        val s1 = (l - 0.0894841775f * a - 1.2914855480f * b).cube()
        val r = 4.0767416621f * l1 - 3.3077115913f * m1 + 0.2309699292f * s1
        val g = -1.2684380046f * l1 + 2.6097574011f * m1 - 0.3413193965f * s1
        val bl = -0.0041960863f * l1 - 0.7034186147f * m1 + 1.7076147010f * s1
        return Color(toSrgb(r), toSrgb(g), toSrgb(bl), alpha.coerceIn(0f, 1f))
    }

    companion object {
        /** [color] in OKLCH (its alpha left out). */
        fun of(color: Color): LunaOklch {
            val r = toLinear(color.red)
            val g = toLinear(color.green)
            val b = toLinear(color.blue)
            val l1 = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
            val m1 = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
            val s1 = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
            val l = 0.2104542553f * l1 + 0.7936177850f * m1 - 0.0040720468f * s1
            val a = 1.9779984951f * l1 - 2.4285922050f * m1 + 0.4505937099f * s1
            val bb = 0.0259040371f * l1 + 0.7827717662f * m1 - 0.8086757660f * s1
            return LunaOklch(l, hypot(a, bb), atan2(bb, a))
        }

        private fun Float.cube() = this * this * this

        private fun toLinear(v: Float): Float = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

        private fun toSrgb(v: Float): Float {
            val c = v.coerceIn(0f, 1f)
            return if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
        }
    }
}

/** Whether a hue (radians) is a warm yellow-orange one (amber, gold), which turns brown when darkened. */
internal fun LunaOklch.isWarmYellow(): Boolean {
    val deg = ((h * 180.0 / kotlin.math.PI % 360) + 360) % 360
    return deg in 40.0..110.0
}
