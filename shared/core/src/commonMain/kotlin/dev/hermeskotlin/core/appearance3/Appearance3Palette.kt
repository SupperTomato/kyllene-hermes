package dev.hermeskotlin.core.appearance3

/**
 * The design system's colour tokens by their names (`ThemeToken.name` in designsystem/Tokens.kt), so palettes built
 * here — from a skin, a VS Code theme, the palette editor or a high-contrast theme — can be handed to the theme
 * without this module knowing about Compose. A palette maps a token's name to an `0xAARRGGBB` colour.
 */
object Appearance3Tokens {
    const val BACKGROUND = "background"
    const val SURFACE = "surface"
    const val SURFACE_2 = "surface_2"
    const val SURFACE_3 = "surface_3"
    const val WELL = "well"
    const val THUMB = "thumb"
    const val SURFACE_ELEVATED = "surface_elevated"
    const val INPUT = "input"
    const val SIDEBAR = "sidebar"
    const val USER_BUBBLE = "user_bubble"
    const val USER_BUBBLE_STROKE = "user_bubble_stroke"
    const val ON_USER_BUBBLE = "on_user_bubble"
    const val TEXT = "text"
    const val TEXT_SECONDARY = "text_secondary"
    const val TEXT_TERTIARY = "text_tertiary"
    const val TEXT_MUTED = "text_muted"
    const val ACCENT = "accent"
    const val ON_ACCENT = "on_accent"
    const val ACCENT_TEXT = "accent_text"
    const val ACCENT_SOFT = "accent_soft"
    const val INVERSE = "inverse"
    const val ON_INVERSE = "on_inverse"
    const val STROKE = "stroke"
    const val STROKE_STRONG = "stroke_strong"
    const val DANGER = "danger"
    const val SUCCESS = "success"
    const val WARNING = "warning"
    const val DANGER_SOFT = "danger_soft"
    const val SUCCESS_SOFT = "success_soft"
    const val WARNING_SOFT = "warning_soft"

    /** Every colour token the theme has. */
    val all = listOf(
        BACKGROUND, SURFACE, SURFACE_2, SURFACE_3, WELL, THUMB, SURFACE_ELEVATED, INPUT, SIDEBAR,
        USER_BUBBLE, USER_BUBBLE_STROKE, ON_USER_BUBBLE, TEXT, TEXT_SECONDARY, TEXT_TERTIARY, TEXT_MUTED,
        ACCENT, ON_ACCENT, ACCENT_TEXT, ACCENT_SOFT, INVERSE, ON_INVERSE, STROKE, STROKE_STRONG,
        DANGER, SUCCESS, WARNING, DANGER_SOFT, SUCCESS_SOFT, WARNING_SOFT,
    )

    /**
     * The colours the palette editor offers, each a role a person recognises (hermex's list: background, surface,
     * card, bubble, text, muted, accent, action, border, highlight…); the rest follow from them ([appearance3Derive]).
     */
    val editable = listOf(
        BACKGROUND, SURFACE, SURFACE_2, SURFACE_ELEVATED, USER_BUBBLE, ON_USER_BUBBLE, TEXT, TEXT_SECONDARY, TEXT_TERTIARY,
        ACCENT, ON_ACCENT, ACCENT_TEXT, STROKE, DANGER, SUCCESS, WARNING,
    )

    /** Tokens drawn as text or icons, which a theme keeps readable on its grounds. */
    val foregrounds = listOf(TEXT, TEXT_SECONDARY, TEXT_TERTIARY, TEXT_MUTED, ACCENT_TEXT, DANGER, SUCCESS, WARNING)

    /** Tokens text is drawn on. */
    val grounds = listOf(BACKGROUND, SURFACE, SURFACE_2, SURFACE_3, SURFACE_ELEVATED, INPUT, SIDEBAR)

    /** Outlines, kept visible on the grounds by a high-contrast theme. */
    val outlines = listOf(STROKE, STROKE_STRONG, USER_BUBBLE_STROKE)
}

/** An opaque [rgb] as a palette colour. */
fun appearance3Opaque(rgb: Int): Int = (0xFF shl 24) or (rgb and 0xFFFFFF)

/** [rgb] at [alpha] (0..1) as a palette colour. */
fun appearance3WithAlpha(rgb: Int, alpha: Double): Int = ((alpha * 255 + 0.5).toInt().coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)

/** The opaque colour of a palette entry. */
fun appearance3Rgb(argb: Int): Int = argb and 0xFFFFFF

/**
 * Hermes Desktop's theme colours (`DesktopThemeColors`, apps/desktop/src/themes/types.ts): what a skin, a VS Code
 * theme and Desktop's built-in themes are converted to, and the shape [appearance3TokensFromDesktop] maps onto ours.
 * Opaque `0xRRGGBB` each.
 */
data class Appearance3DesktopColors(
    val background: Int,
    val foreground: Int,
    val card: Int,
    val muted: Int,
    val mutedForeground: Int,
    val popover: Int,
    val primary: Int,
    val primaryForeground: Int,
    val border: Int,
    val input: Int,
    val destructive: Int,
    val sidebarBackground: Int? = null,
    val userBubble: Int? = null,
    val userBubbleBorder: Int? = null,
)

/** Desktop's own light/dark test: a ground darker than 0.4 (naive luminance) is a dark theme. */
fun appearance3IsDark(background: Int): Boolean = naiveLuminance(background) < 0.4

/**
 * Desktop's colours as our tokens. Grounds step up from the background toward the foreground as ours do (surface →
 * surface 2 → surface 3); text keeps Desktop's foreground and muted foreground with two steps between; the accent is
 * Desktop's primary, with its text form stepped until it reads at 4.5:1 on the lightest ground; success and warning,
 * which Desktop's model doesn't carry, are ours for the light or dark side.
 */
fun appearance3TokensFromDesktop(c: Appearance3DesktopColors): Map<String, Int> {
    val dark = appearance3IsDark(c.background)
    val bg = c.background
    val fg = c.foreground
    val surface3 = appearance3Mix(bg, fg, if (dark) 0.10 else 0.07)
    val sidebar = c.sidebarBackground ?: c.card
    val accentText = appearance3EnsureContrast(c.primary, surface3, 4.5, 0.05)
    val bubble = c.userBubble ?: c.primary
    val onBubble = if (c.userBubble == null) c.primaryForeground else readableTextOn(bubble, fg)
    val success = if (dark) 0x3FB950 else 0x1A7F37
    val warning = if (dark) 0xF5A524 else 0xB76E00
    val t = Appearance3Tokens
    return mapOf(
        t.BACKGROUND to bg,
        t.SURFACE to c.card,
        t.SURFACE_2 to c.muted,
        t.SURFACE_3 to surface3,
        t.WELL to if (dark) appearance3Mix(bg, 0x000000, 0.25) else appearance3Mix(bg, fg, 0.03),
        t.THUMB to appearance3Mix(bg, fg, if (dark) 0.16 else 0.12),
        t.SURFACE_ELEVATED to c.popover,
        t.INPUT to c.card,
        t.SIDEBAR to sidebar,
        t.USER_BUBBLE to bubble,
        t.USER_BUBBLE_STROKE to (c.userBubbleBorder ?: bubble),
        t.ON_USER_BUBBLE to onBubble,
        t.TEXT to fg,
        t.TEXT_SECONDARY to appearance3Mix(fg, c.mutedForeground, 0.4),
        t.TEXT_TERTIARY to c.mutedForeground,
        t.TEXT_MUTED to appearance3Mix(c.mutedForeground, bg, 0.2),
        t.ACCENT to c.primary,
        t.ON_ACCENT to c.primaryForeground,
        t.ACCENT_TEXT to accentText,
        t.INVERSE to fg,
        t.ON_INVERSE to bg,
        t.STROKE to c.border,
        t.STROKE_STRONG to appearance3Mix(c.border, fg, 0.25),
        t.DANGER to c.destructive,
        t.SUCCESS to success,
        t.WARNING to warning,
    ).mapValues { appearance3Opaque(it.value) } + mapOf(
        t.ACCENT_SOFT to appearance3WithAlpha(accentText, if (dark) 0.14 else 0.10),
        t.DANGER_SOFT to appearance3WithAlpha(c.destructive, if (dark) 0.14 else 0.09),
        t.SUCCESS_SOFT to appearance3WithAlpha(success, if (dark) 0.13 else 0.10),
        t.WARNING_SOFT to appearance3WithAlpha(warning, if (dark) 0.13 else 0.10),
    )
}

/** [preferred] when it reads at 4.5:1 on [fill], else Desktop's ink for it. */
private fun readableTextOn(fill: Int, preferred: Int): Int =
    if (appearance3Contrast(preferred, fill) >= 4.5) preferred else appearance3ReadableInk(fill)

/**
 * [palette] with every text and icon colour stepped until it reads at [minText] on the darkest-contrasting ground, and
 * (when [minOutline] > 0) every outline until it shows at [minOutline] on the background. Fills' own inks (on the accent,
 * on the bubble) are checked against their fill. Desktop clamps imported themes' accents at 4.5:1; diaktor's
 * high-contrast skins hold text at 7:1 and outlines at 4.6:1.
 */
fun appearance3ClampContrast(palette: Map<String, Int>, minText: Double, minOutline: Double = 0.0): Map<String, Int> {
    val t = Appearance3Tokens
    val grounds = t.grounds.mapNotNull { palette[it]?.let(::appearance3Rgb) }
    if (grounds.isEmpty()) return palette
    val out = palette.toMutableMap()
    fun clampOnAll(color: Int, min: Double, on: List<Int>): Int {
        var c = color
        // A few rounds: stepping for one ground can only help the others of the same polarity.
        repeat(3) { on.forEach { g -> c = appearance3EnsureContrast(c, g, min, 0.05) } }
        return c
    }
    for (token in t.foregrounds) {
        val value = palette[token] ?: continue
        out[token] = appearance3Opaque(clampOnAll(appearance3Rgb(value), minText, grounds))
    }
    fun ink(token: String, fill: String) {
        val inkColor = palette[token] ?: return
        val fillColor = palette[fill] ?: return
        out[token] = appearance3Opaque(appearance3EnsureContrast(appearance3Rgb(inkColor), appearance3Rgb(fillColor), minText, 0.05))
    }
    ink(t.ON_ACCENT, t.ACCENT)
    ink(t.ON_USER_BUBBLE, t.USER_BUBBLE)
    ink(t.ON_INVERSE, t.INVERSE)
    if (minOutline > 0) {
        val bg = palette[t.BACKGROUND]?.let(::appearance3Rgb) ?: return out
        for (token in t.outlines) {
            val value = palette[token] ?: continue
            out[token] = appearance3Opaque(appearance3EnsureContrast(appearance3Rgb(value), bg, minOutline, 0.05))
        }
    }
    return out
}

/** The lowest contrast any text colour of [palette] has on any of its grounds (soft tints left out). */
fun appearance3WorstTextContrast(palette: Map<String, Int>): Double {
    val t = Appearance3Tokens
    val grounds = t.grounds.mapNotNull { palette[it]?.let(::appearance3Rgb) }
    return t.foregrounds.mapNotNull { palette[it]?.let(::appearance3Rgb) }
        .flatMap { fg -> grounds.map { appearance3Contrast(fg, it) } }
        .minOrNull() ?: 21.0
}
