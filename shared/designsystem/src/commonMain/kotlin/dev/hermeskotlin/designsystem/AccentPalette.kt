package dev.hermeskotlin.designsystem

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/** The accent the app is drawn in, for colors outside the theme's tokens (the assistant's edge light). */
val LocalAccentPalette = staticCompositionLocalOf { AccentPalette.Blue }

/**
 * The colors one accent gives a scheme: [accent] as a fill with [onAccent] on it, [text] for the accent as
 * text or an icon, the [soft] tint, and the user's bubble, which is filled with the accent.
 */
class AccentColors(
    val accent: Color,
    val onAccent: Color,
    val text: Color,
    val soft: Color,
    val bubble: Color = accent,
    val bubbleStroke: Color = accent,
)

/**
 * An accent the user can pick in Settings. [Blue] is Herald blue #2F6BF5: one fill with white on it in both
 * schemes, and a lighter blue for text on dark. The others use their accent as fill and text alike, so a preset
 * only needs a light and a dark accent. Light accents carry white text and dark accents near-black text, each
 * at 4.5:1 or more, and every accent's text reads at 4.5:1 on its background (AccentPaletteTest).
 */
class AccentPalette private constructor(
    val name: String,
    val light: AccentColors,
    val dark: AccentColors,
    val black: AccentColors,
) {
    companion object {
        private val DarkText = Color(0xFF0A0A0C)

        private val HeraldBlue = Color(0xFF2F6BF5)

        val Blue = AccentPalette(
            "Blue",
            light = AccentColors(HeraldBlue, Color.White, text = Color(0xFF1F56D6), soft = HeraldBlue.copy(alpha = 0.10f)),
            dark = AccentColors(HeraldBlue, Color.White, text = Color(0xFF7AA5FF), soft = Color(0xFF4A84FE).copy(alpha = 0.14f)),
            black = AccentColors(HeraldBlue, Color.White, text = Color(0xFF7AA5FF), soft = Color(0xFF4A84FE).copy(alpha = 0.14f)),
        )
        val Violet = mixed("Violet", light = Color(0xFF7C3AED), dark = Color(0xFFA78BFA))
        val Green = mixed("Green", light = Color(0xFF137538), dark = Color(0xFF3FB950))
        val Orange = mixed("Orange", light = Color(0xFFB04700), dark = Color(0xFFF0883E))
        val Pink = mixed("Pink", light = Color(0xFFB0327E), dark = Color(0xFFF778BA))
        val Teal = mixed("Teal", light = Color(0xFF0C6A84), dark = Color(0xFF22D3EE))

        // Gold, with dusk indigo on it. Light takes a darker gold, which reads at 4.5:1 as text on the light cards.
        val Olympus = AccentPalette(
            "Olympus",
            light = AccentColors(Color(0xFF8A5F00), Color.White, text = Color(0xFF8A5F00), soft = Color(0xFF8A5F00).copy(alpha = 0.10f)),
            dark = AccentColors(Color(0xFFF6C667), Color(0xFF1E1B3A), text = Color(0xFFF6C667), soft = Color(0xFFF6C667).copy(alpha = 0.14f)),
            black = AccentColors(Color(0xFFF6C667), Color(0xFF1E1B3A), text = Color(0xFFF6C667), soft = Color(0xFFF6C667).copy(alpha = 0.14f)),
        )

        val all: List<AccentPalette> = listOf(Blue, Violet, Green, Orange, Pink, Teal, Olympus)

        /**
         * The palette called [name]: a preset's name, or a custom colour as `#RRGGBB` ([custom]); [Blue] for a name
         * this version doesn't know.
         */
        fun named(name: String?): AccentPalette =
            all.firstOrNull { it.name == name } ?: parseAccentHex(name)?.let(::custom) ?: Blue

        /**
         * A palette from any one colour, as a custom or system accent is. The fill is the colour itself, with white or
         * near-black on it, whichever reads better; as text, it is darkened on light grounds and lightened on dark
         * ones until it reads at 4.5:1 (AccentPaletteTest). Its [name] is the colour's `#RRGGBB`.
         */
        fun custom(color: Color): AccentPalette {
            val fill = color.copy(alpha = 1f)
            val on = if (accentContrast(fill, Color.White) >= accentContrast(fill, DarkText)) Color.White else DarkText
            val lightText = readableOn(fill, LIGHT_GROUND)
            val darkText = readableOn(fill, DARK_GROUND)
            val dark = AccentColors(fill, on, text = darkText, soft = darkText.copy(alpha = 0.14f))
            return AccentPalette(
                accentHex(fill),
                light = AccentColors(fill, on, text = lightText, soft = fill.copy(alpha = 0.10f)),
                dark = dark,
                black = dark,
            )
        }

        // The tints sit at Blue's alphas.
        private fun mixed(name: String, light: Color, dark: Color): AccentPalette {
            val darkColors = AccentColors(dark, DarkText, text = dark, soft = dark.copy(alpha = 0.14f))
            return AccentPalette(
                name,
                light = AccentColors(light, Color.White, text = light, soft = light.copy(alpha = 0.10f)),
                dark = darkColors,
                black = darkColors,
            )
        }
    }
}

/** The light and dark grounds an accent's text must read on. */
// The darkest light ground and the lightest dark one (surface 3, with the soft tint over it), so it reads on every step.
private val LIGHT_GROUND = Color(0xFFE2E2EA)
private val DARK_GROUND = Color(0xFF2C2C33)

/** `#RRGGBB` for [color]. */
fun accentHex(color: Color): String {
    val r = (color.red * 255 + .5f).toInt()
    val g = (color.green * 255 + .5f).toInt()
    val b = (color.blue * 255 + .5f).toInt()
    return "#" + listOf(r, g, b).joinToString("") { it.toString(16).padStart(2, '0').uppercase() }
}

/** The colour in `#RRGGBB` (or `RRGGBB`), or null for anything else. */
fun parseAccentHex(value: String?): Color? {
    val hex = value?.trim()?.removePrefix("#") ?: return null
    if (hex.length != 6 || hex.any { it.digitToIntOrNull(16) == null }) return null
    return Color(0xFF000000 or hex.toLong(16))
}

/** WCAG contrast between two opaque colours. */
internal fun accentContrast(a: Color, b: Color): Float {
    val la = luminanceOf(a)
    val lb = luminanceOf(b)
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

private fun luminanceOf(c: Color): Float {
    fun ch(v: Float): Float = if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * ch(c.red) + 0.7152f * ch(c.green) + 0.0722f * ch(c.blue)
}

/** [color] stepped toward black (on a light [ground]) or white (on a dark one) until it reads at 4.5:1 on [ground]. */
internal fun readableOn(color: Color, ground: Color): Color {
    val towards = if (luminanceOf(ground) > 0.5f) Color.Black else Color.White
    var t = 0f
    var c = color
    while (accentContrast(c, ground) < 4.5f && t < 1f) {
        t += 0.05f
        c = Color(
            red = color.red + (towards.red - color.red) * t,
            green = color.green + (towards.green - color.green) * t,
            blue = color.blue + (towards.blue - color.blue) * t,
        )
    }
    return c
}
