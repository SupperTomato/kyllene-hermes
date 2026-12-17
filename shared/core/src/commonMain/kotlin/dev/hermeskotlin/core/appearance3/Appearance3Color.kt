package dev.hermeskotlin.core.appearance3

import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Colour maths for the appearance port, on opaque `0xRRGGBB` ints (alpha, where a token has one, is kept apart):
 * parsing what skins and VS Code themes write, sRGB mixing, WCAG contrast, and stepping a colour until it reads.
 * Ported from Hermes Desktop's `@hermes/shared/color` and `themes/color.ts` (MIT, Nous Research), so a skin or an
 * imported theme comes out the colours Desktop paints.
 */

/** `#RRGGBB` for an opaque [rgb]. */
fun appearance3Hex(rgb: Int): String = "#" + (rgb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/**
 * A colour as skins and VS Code themes write it: `#rgb`, `#rgba`, `#rrggbb` or `#rrggbbaa` (the `#` optional), with any
 * alpha flattened over [backdrop]; null for anything else (named colours, `rgb()`), so the caller falls back.
 */
fun appearance3ParseHex(value: String?, backdrop: Int = 0x000000): Int? {
    var clean = value?.trim()?.removePrefix("#") ?: return null
    if (clean.length == 3 || clean.length == 4) clean = clean.map { "$it$it" }.joinToString("")
    if (clean.length != 6 && clean.length != 8) return null
    if (clean.any { it.digitToIntOrNull(16) == null }) return null
    val rgb = clean.take(6).toInt(16)
    if (clean.length == 6) return rgb
    val alpha = clean.substring(6, 8).toInt(16) / 255.0
    fun ch(c: Int, b: Int) = (b + (c - b) * alpha).roundToInt().coerceIn(0, 255)
    return rgbOf(
        ch(red(rgb), red(backdrop)),
        ch(green(rgb), green(backdrop)),
        ch(blue(rgb), blue(backdrop)),
    )
}

internal fun red(rgb: Int) = (rgb shr 16) and 0xFF
internal fun green(rgb: Int) = (rgb shr 8) and 0xFF
internal fun blue(rgb: Int) = rgb and 0xFF
internal fun rgbOf(r: Int, g: Int, b: Int) = (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

/** sRGB lerp from [a] to [b] by [t] (Desktop's `mix`, rounded per channel). */
fun appearance3Mix(a: Int, b: Int, t: Double): Int {
    fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt()
    return rgbOf(ch(red(a), red(b)), ch(green(a), green(b)), ch(blue(a), blue(b)))
}

/** WCAG relative luminance, 0..1. */
fun appearance3Luminance(rgb: Int): Double {
    fun ch(v: Int): Double {
        val n = v / 255.0
        return if (n <= 0.03928) n / 12.92 else ((n + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * ch(red(rgb)) + 0.7152 * ch(green(rgb)) + 0.0722 * ch(blue(rgb))
}

/** Desktop's naive luminance for light/dark bucketing (no gamma), 0..1. */
internal fun naiveLuminance(rgb: Int): Double = (0.2126 * red(rgb) + 0.7152 * green(rgb) + 0.0722 * blue(rgb)) / 255.0

/** WCAG contrast ratio between two opaque colours, 1..21. */
fun appearance3Contrast(a: Int, b: Int): Double {
    val la = appearance3Luminance(a)
    val lb = appearance3Luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

/**
 * [color] mixed toward white (on a dark [ground]) or black (on a light one) in rungs of [step] until it reads at [min]
 * on [ground]; unchanged when it already does. Desktop's `ensureContrast`: each rung mixes from the original colour, so
 * the hue fades evenly, and it stops at the first rung that passes.
 */
fun appearance3EnsureContrast(color: Int, ground: Int, min: Double, step: Double = 0.2): Int {
    if (appearance3Contrast(color, ground) >= min) return color
    val pole = if (appearance3Luminance(ground) < 0.5) 0xFFFFFF else 0x000000
    var best = color
    var amount = step
    while (amount <= 1.0001) {
        best = appearance3Mix(color, pole, minOf(amount, 1.0))
        if (appearance3Contrast(best, ground) >= min) return best
        amount += step
    }
    return best
}

/** Desktop's ink for a fill: near-black `#161616` or white, whichever measures better (a tie goes to white). */
fun appearance3ReadableInk(fill: Int): Int =
    if (appearance3Contrast(fill, INK_DARK) > appearance3Contrast(fill, 0xFFFFFF)) INK_DARK else 0xFFFFFF

private const val INK_DARK = 0x161616
