package dev.hermeskotlin.core.appearance3

/** Text in a high-contrast theme reads at this ratio or more on every ground (WCAG AAA). */
const val APPEARANCE3_HC_TEXT = 7.0

/** Outlines in a high-contrast theme show at this ratio or more on the background. */
const val APPEARANCE3_HC_OUTLINE = 4.6

/**
 * A high-contrast theme (diaktor's HC skins, reimplemented): a ground, an ink and an accent for the dark side and for the
 * light side. Everything else is mixed from those three, then every text colour is stepped until it reads at 7:1 on
 * every ground and every outline until it shows at 4.6:1 ([appearance3ClampContrast]), against 4.5:1 for a normal theme.
 * For the cover screen in sunlight, and for anyone who needs it.
 */
enum class Appearance3HighContrast(
    val key: String,
    private val darkGround: Int,
    private val darkInk: Int,
    private val darkAccent: Int,
    private val lightGround: Int,
    private val lightInk: Int,
    private val lightAccent: Int,
) {
    /** White on true black, with yellow for what's live. */
    Obsidian("hc_obsidian", 0x000000, 0xFFFFFF, 0xFFD60A, 0xFFFFFF, 0x000000, 0x0033B8),

    /** White on deep navy, with sky blue. */
    Cobalt("hc_cobalt", 0x00122E, 0xFFFFFF, 0x7CD4FF, 0xF4F8FF, 0x001A4D, 0x003B99),

    /** Amber on black, an old terminal's glow. */
    Amber("hc_amber", 0x000000, 0xFFCC66, 0xFFB000, 0xFFF8E6, 0x1F1300, 0x6B3F00),

    /** Mint on forest black. */
    Emerald("hc_emerald", 0x00140B, 0xE6FFF1, 0x3DFF9E, 0xF0FFF6, 0x00210F, 0x00663A),
    ;

    /** This theme's every colour token for a light or a dark scheme. */
    fun palette(dark: Boolean): Map<String, Int> = if (dark) {
        appearance3HighContrastPalette(darkGround, darkInk, darkAccent, dark = true)
    } else {
        appearance3HighContrastPalette(lightGround, lightInk, lightAccent, dark = false)
    }

    /** Its ground and accent, for a swatch. */
    fun swatch(dark: Boolean): Pair<Int, Int> = if (dark) darkGround to darkAccent else lightGround to lightAccent

    companion object {
        /** The theme called [key]; null for none or one this version doesn't know. */
        fun of(key: String?): Appearance3HighContrast? = entries.firstOrNull { it.key == key }
    }
}

/** A full palette from a ground, an ink and an accent, clamped to the high-contrast floors. */
internal fun appearance3HighContrastPalette(ground: Int, ink: Int, accentSeed: Int, dark: Boolean): Map<String, Int> {
    val t = Appearance3Tokens
    val surface = appearance3Mix(ground, ink, 0.05)
    val surface2 = appearance3Mix(ground, ink, 0.09)
    val surface3 = appearance3Mix(ground, ink, 0.13)
    val accent = appearance3EnsureContrast(accentSeed, ground, APPEARANCE3_HC_TEXT, 0.05)
    val onAccent = appearance3EnsureContrast(if (dark) ground else 0xFFFFFF, accent, APPEARANCE3_HC_TEXT, 0.05)
    val danger = if (dark) 0xFF6B6B else 0xA0001C
    val success = if (dark) 0x5CFF8F else 0x005C22
    val warning = if (dark) 0xFFD24D else 0x6B4400
    val palette = mapOf(
        t.BACKGROUND to ground,
        t.SURFACE to surface,
        t.SURFACE_2 to surface2,
        t.SURFACE_3 to surface3,
        t.WELL to ground,
        t.THUMB to appearance3Mix(ground, ink, 0.3),
        t.SURFACE_ELEVATED to surface,
        t.INPUT to ground,
        t.SIDEBAR to ground,
        t.USER_BUBBLE to accent,
        t.USER_BUBBLE_STROKE to ink,
        t.ON_USER_BUBBLE to onAccent,
        t.TEXT to ink,
        t.TEXT_SECONDARY to appearance3Mix(ink, ground, 0.08),
        t.TEXT_TERTIARY to appearance3Mix(ink, ground, 0.16),
        t.TEXT_MUTED to appearance3Mix(ink, ground, 0.22),
        t.ACCENT to accent,
        t.ON_ACCENT to onAccent,
        t.ACCENT_TEXT to accent,
        t.INVERSE to ink,
        t.ON_INVERSE to ground,
        t.STROKE to appearance3Mix(ink, ground, 0.35),
        t.STROKE_STRONG to appearance3Mix(ink, ground, 0.15),
        t.DANGER to danger,
        t.SUCCESS to success,
        t.WARNING to warning,
    ).mapValues { appearance3Opaque(it.value) } + mapOf(
        // Tints stay faint: text on them still reads against the ground they sit on.
        t.ACCENT_SOFT to appearance3WithAlpha(accent, 0.16),
        t.DANGER_SOFT to appearance3WithAlpha(danger, 0.16),
        t.SUCCESS_SOFT to appearance3WithAlpha(success, 0.16),
        t.WARNING_SOFT to appearance3WithAlpha(warning, 0.16),
    )
    return appearance3ClampContrast(palette, APPEARANCE3_HC_TEXT, APPEARANCE3_HC_OUTLINE)
}
