package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.appearance3.Appearance3ThemeLook
import kotlinx.serialization.Serializable

/**
 * The E Ink look (round 4, after zenibako's Kompakt branch, reimplemented): black on white, no decorative motion, no
 * glass, shadow or glow, outlines instead of fills, a little tighter spacing; and, on a phone, the volume keys turn the
 * page of the list on screen. Off unless picked; this device's only, since it suits one screen and not another.
 */
@Serializable
data class EInk4Settings(
    val enabled: Boolean = false,
    /** Volume down turns to the next page of the list on screen, volume up to the one before (Android, E Ink on). */
    val volumePaging: Boolean = false,
)

/** Paper and ink: the colours the E Ink look lays over every scheme, light and dark alike. */
object EInk4Palette {
    private const val PAPER = 0xFFFFFFFF.toInt()
    private const val INK = 0xFF000000.toInt()
    private const val NONE = 0x00000000

    /** Every colour token by name (`0xAARRGGBB`), the same on both sides. */
    val colors: Map<String, Int> = mapOf(
        "background" to PAPER, "surface" to PAPER, "surface_2" to PAPER, "surface_3" to 0xFFEDEDED.toInt(),
        "well" to PAPER, "thumb" to INK, "surface_elevated" to PAPER, "input" to PAPER, "sidebar" to PAPER,
        "user_bubble" to PAPER, "user_bubble_stroke" to INK, "on_user_bubble" to INK,
        "text" to INK, "text_secondary" to INK, "text_tertiary" to INK, "text_muted" to INK,
        "accent" to INK, "on_accent" to PAPER, "accent_text" to INK, "accent_soft" to NONE,
        // The accent's own highlight, shade, outline and glow: flat ink, no gradient or halo to dither.
        "accent_high" to INK, "accent_low" to INK, "accent_stroke" to INK, "accent_glow" to NONE,
        "inverse" to INK, "on_inverse" to PAPER, "stroke" to INK, "stroke_strong" to INK,
        "danger" to INK, "success" to INK, "warning" to INK, "danger_soft" to NONE, "success_soft" to NONE, "warning_soft" to NONE,
        "nav_glass" to PAPER, "scrim" to 0x66000000, "highlight" to NONE, "card_shadow" to NONE, "lift" to NONE,
        "tint_periwinkle" to INK, "tint_lilac" to INK, "tint_mint" to INK, "tint_rose" to INK, "tint_amber" to INK, "tint_sky" to INK, "tint_silver" to INK,
    )

    /** The look for the theme: paper and ink on both sides, no accent of its own (the accent is ink). */
    val look: Appearance3ThemeLook = Appearance3ThemeLook(light = colors, dark = colors)

    /** How much the E Ink look tightens spacing: layout sizes are drawn at this share, text at its own size. */
    const val SPACING = 0.9f
}

/** [look] as the app draws it with [settings]: the E Ink look when it's on, else [look] as it is. */
fun eInk4ThemeLook(settings: EInk4Settings, look: Appearance3ThemeLook): Appearance3ThemeLook =
    if (settings.enabled) EInk4Palette.look else look
