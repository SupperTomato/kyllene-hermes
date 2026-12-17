package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.settings.Appearance3Settings

/**
 * The colours the appearance settings lay over the built-in theme: [light] over the light scheme, [dark] over every
 * dark one (graphite, the dark styles, pure black), each a token's name → `0xAARRGGBB`; and [accent], an accent colour
 * to build the accent palette from instead of the one picked in Settings. Empty maps and a null accent leave the theme
 * as it is. [key] tells two looks apart cheaply, for caching the theme built from one.
 */
data class Appearance3ThemeLook(
    val light: Map<String, Int> = emptyMap(),
    val dark: Map<String, Int> = emptyMap(),
    val accent: Int? = null,
) {
    val key: String = if (light.isEmpty() && dark.isEmpty() && accent == null) "" else
        "${light.hashCode().toUInt().toString(36)}.${dark.hashCode().toUInt().toString(36)}.${accent ?: ""}"

    val isDefault: Boolean get() = key.isEmpty()

    companion object {
        val Default = Appearance3ThemeLook()
    }
}

/**
 * What [settings] and the gateway's [skin] make of the theme. Later layers win, token by token: the skin's colours
 * (when the app follows all of them), then the palette editor's (while it's on), then a high-contrast theme, which sets
 * every colour. With the skin's accent alone, only the accent changes.
 */
fun appearance3ThemeLook(settings: Appearance3Settings, skin: Appearance3GatewaySkin?): Appearance3ThemeLook {
    fun side(dark: Boolean): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        if (settings.gatewaySkin == Appearance3SkinMode.Full && skin != null) appearance3SkinTokens(skin, dark)?.let(out::putAll)
        if (settings.customPalette) out.putAll(appearance3Derive(appearance3ParsePalette(if (dark) settings.paletteDark else settings.paletteLight), dark))
        Appearance3HighContrast.of(settings.highContrast)?.let { out.putAll(it.palette(dark)) }
        return out
    }
    val accent = if (settings.gatewaySkin == Appearance3SkinMode.Accent && skin != null && settings.highContrast.isBlank()) {
        // One accent for both sides: the dark overlay's when it has one, as the TUI prefers on a dark terminal.
        appearance3SkinAccent(skin, dark = true) ?: appearance3SkinAccent(skin, dark = false)
    } else {
        null
    }
    return Appearance3ThemeLook(side(dark = false), side(dark = true), accent)
}

/** A stored palette (token name → `#RRGGBB`) as opaque colours, skipping anything unreadable or unknown. */
fun appearance3ParsePalette(stored: Map<String, String>): Map<String, Int> = stored
    .filterKeys { it in Appearance3Tokens.all }
    .mapNotNull { (token, hex) -> appearance3ParseHex(hex)?.let { token to appearance3Opaque(it) } }
    .toMap()

/** Colours as a stored palette (token name → `#RRGGBB`); tints with their own alpha are left to [appearance3Derive]. */
fun appearance3StorePalette(colors: Map<String, Int>): Map<String, String> = colors
    .filterKeys { it !in DERIVED_TINTS }
    .mapValues { appearance3Hex(appearance3Rgb(it.value)) }

/**
 * [partial] with what follows from it: the soft tints from their colour (the accent's from its text form), the inverse
 * pair from text and background, and the bubble's outline from the bubble, wherever the palette sets the one but not the
 * other. Tokens neither set nor derived keep the theme's own.
 */
fun appearance3Derive(partial: Map<String, Int>, dark: Boolean): Map<String, Int> {
    val t = Appearance3Tokens
    val out = partial.toMutableMap()
    fun tint(token: String, from: String, alpha: Double) {
        if (token in partial) return
        val base = partial[from] ?: return
        out[token] = appearance3WithAlpha(appearance3Rgb(base), alpha)
    }
    if (t.ACCENT_TEXT !in partial) partial[t.ACCENT]?.let { out[t.ACCENT_TEXT] = it }
    out[t.ACCENT_TEXT]?.let { accentText -> if (t.ACCENT_SOFT !in partial) out[t.ACCENT_SOFT] = appearance3WithAlpha(appearance3Rgb(accentText), if (dark) 0.14 else 0.10) }
    tint(t.DANGER_SOFT, t.DANGER, if (dark) 0.14 else 0.09)
    tint(t.SUCCESS_SOFT, t.SUCCESS, if (dark) 0.13 else 0.10)
    tint(t.WARNING_SOFT, t.WARNING, if (dark) 0.13 else 0.10)
    if (t.INVERSE !in partial) partial[t.TEXT]?.let { out[t.INVERSE] = it }
    if (t.ON_INVERSE !in partial) partial[t.BACKGROUND]?.let { out[t.ON_INVERSE] = it }
    if (t.USER_BUBBLE_STROKE !in partial) partial[t.USER_BUBBLE]?.let { out[t.USER_BUBBLE_STROKE] = it }
    return out
}

/** A Desktop theme's colours for one side (its own dark palette, else its only one) as a palette to store. */
fun appearance3DesktopThemePalette(theme: Appearance3DesktopTheme, dark: Boolean): Map<String, String> =
    appearance3StorePalette(appearance3TokensFromDesktop(if (dark) theme.dark ?: theme.light else theme.light))

private val DERIVED_TINTS = setOf(
    Appearance3Tokens.ACCENT_SOFT, Appearance3Tokens.DANGER_SOFT, Appearance3Tokens.SUCCESS_SOFT, Appearance3Tokens.WARNING_SOFT,
)
