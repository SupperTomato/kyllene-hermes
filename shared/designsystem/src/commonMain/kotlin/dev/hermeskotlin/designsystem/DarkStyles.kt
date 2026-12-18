package dev.hermeskotlin.designsystem

import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.ColorSchemedThemeBuilder
import com.composeunstyled.theme.ThemeBuilderV2
import com.composeunstyled.theme.ThemeToken

/**
 * The dark styles. [Moonlight] is Luna's own and the default: the night sky with glass cards, drawn in the picked
 * accent, with Dawn ([MoonlightDawn]) as its light side. Graphite (with the plain light scheme as its light side) is the
 * look before Luna. Ayu, Gruvbox, Kanagawa, Vesper and Hyperliquid are editor and app schemes that bring their own
 * accent and ignore the one picked in Settings; Olympus is dusk indigo grounds under the user's own accent (its gold
 * is [AccentPalette.Olympus], a preset to pick).
 */
enum class DarkStyle(val key: String, val scheme: ColorScheme?) {
    Moonlight("moonlight", MoonlightNight),
    Graphite("graphite", null),
    Olympus("olympus", ColorScheme("dark_olympus")),
    Ayu("ayu", ColorScheme("dark_ayu")),
    Gruvbox("gruvbox", ColorScheme("dark_gruvbox")),
    Kanagawa("kanagawa", ColorScheme("dark_kanagawa")),
    Vesper("vesper", ColorScheme("dark_vesper")),
    Hyperliquid("hyperliquid", ColorScheme("dark_hyperliquid")),
    ;

    /** Its ground, for a swatch. */
    val ground: Color get() = (colorsFor(AccentPalette.Gold) ?: darkColors(AccentPalette.Gold.dark)).getValue(background)

    /** Its accent, for a swatch: its own, or (Moonlight, graphite, Olympus) the one in [palette]. */
    fun accentFor(palette: AccentPalette): Color = (colorsFor(palette) ?: darkColors(palette.dark)).getValue(accent)

    /** The light scheme that goes with it: Dawn for Moonlight, the plain light scheme for the others. */
    val lightScheme: ColorScheme get() = if (this == Moonlight) MoonlightDawn else ColorScheme.Light

    /** Its every colour token in [palette] (graphite's are the plain dark scheme's: null). */
    internal fun colorsFor(palette: AccentPalette): Map<ThemeToken<Color>, Color>? = when (this) {
        Moonlight -> moonlightNightColors(palette.night)
        Graphite -> null
        Olympus -> withLunaExtras(olympusColors(palette.dark), dark = true)
        Ayu -> withLunaExtras(ayuColors(), dark = true)
        Gruvbox -> withLunaExtras(gruvboxColors(), dark = true)
        Kanagawa -> withLunaExtras(kanagawaColors(), dark = true)
        Vesper -> withLunaExtras(vesperColors(), dark = true)
        Hyperliquid -> withLunaExtras(hyperliquidColors(), dark = true)
    }

    companion object {
        /** The style called [key]; Moonlight, the default, for one this version doesn't know. */
        fun of(key: String?): DarkStyle = entries.firstOrNull { it.key == key } ?: Moonlight
    }
}

/** Adds every [DarkStyle]'s scheme to a theme drawn in [palette]. */
@Composable
internal fun ThemeBuilderV2.darkStyleSchemes(palette: AccentPalette, overrides: Map<String, Color> = emptyMap()) {
    DarkStyle.entries.forEach { style ->
        val scheme = style.scheme ?: return@forEach
        colorScheme(scheme) { ownColors(lookColors(style.colorsFor(palette)!!, overrides)) }
    }
}

/** A scheme that brings its own colours: its text, its accent, and selection tinted from them. */
@Composable
private fun ColorSchemedThemeBuilder.ownColors(palette: Map<ThemeToken<Color>, Color>) {
    properties[colors] = palette
    defaultContentColor = palette.getValue(text)
    defaultIndication = rememberHoverIndication(palette.getValue(text), palette.getValue(accent))
    defaultTextSelectionColors = TextSelectionColors(palette.getValue(accentText), palette.getValue(accentText).copy(alpha = 0.35f))
}

private fun Map<ThemeToken<Color>, Color>.withNeutrals(
    thumbColor: Color, textColor: Color, text2: Color, text4: Color, text5: Color, ground: Color,
    dangerColor: Color, successColor: Color, warningColor: Color,
) = this + mapOf(
    thumb to thumbColor,
    text to textColor,
    textSecondary to text2,
    textTertiary to text4,
    textMuted to text5,
    inverse to textColor,
    onInverse to ground,
    danger to dangerColor,
    success to successColor,
    warning to warningColor,
    dangerSoft to dangerColor.copy(alpha = 0.14f),
    successSoft to successColor.copy(alpha = 0.13f),
    warningSoft to warningColor.copy(alpha = 0.13f),
)

private fun ownAccent(fill: Color, on: Color, text: Color = fill, softAlpha: Float = 0.14f) =
    AccentColors(fill, on, text = text, soft = fill.copy(alpha = softAlpha))

/** Ayu dark: Ayu's navy-black ground, warm off-white text and its gold. */
internal fun ayuColors() = darkColors(
    ownAccent(Color(0xFFE6B450), Color(0xFF0B0E14), text = Color(0xFFFFB454)),
    bg = Color(0xFF0B0E14), surfaceColor = Color(0xFF0F141C), surface2Color = Color(0xFF151B26),
    surface3Color = Color(0xFF1B2230), wellColor = Color(0xFF090C11), sheet = Color(0xFF10161F),
).withNeutrals(
    Color(0xFF28313F), Color(0xFFBFBDB6), Color(0xFFA9A79F), Color(0xFF828C9C), Color(0xFF657078), Color(0xFF0B0E14),
    Color(0xFFF07178), Color(0xFF7FD962), Color(0xFFFFB454),
)

/** Gruvbox dark: bg0 to bg3 as the steps up from the ground, its fg1 text and bright gold-orange. */
internal fun gruvboxColors() = darkColors(
    ownAccent(Color(0xFFFE8019), Color(0xFF282828), text = Color(0xFFFF9D4D)),
    bg = Color(0xFF282828), surfaceColor = Color(0xFF32302F), surface2Color = Color(0xFF3C3836),
    surface3Color = Color(0xFF504945), wellColor = Color(0xFF1D2021), sheet = Color(0xFF302E2C),
).withNeutrals(
    Color(0xFF665C54), Color(0xFFEBDBB2), Color(0xFFD5C4A1), Color(0xFFBDAE93), Color(0xFF928374), Color(0xFF282828),
    Color(0xFFFB4934), Color(0xFFB8BB26), Color(0xFFFABD2F),
)

/** Kanagawa wave: sumi-ink grounds, fujiWhite text and crystal blue. */
internal fun kanagawaColors() = darkColors(
    ownAccent(Color(0xFF7E9CD8), Color(0xFF1F1F28), text = Color(0xFF7FB4CA), softAlpha = 0.16f),
    bg = Color(0xFF1F1F28), surfaceColor = Color(0xFF2A2A37), surface2Color = Color(0xFF363646),
    surface3Color = Color(0xFF40405A), wellColor = Color(0xFF16161D), sheet = Color(0xFF22222B),
).withNeutrals(
    Color(0xFF54546D), Color(0xFFDCD7BA), Color(0xFFC8C093), Color(0xFFA8A49A), Color(0xFF727169), Color(0xFF1F1F28),
    Color(0xFFE46876), Color(0xFF98BB6C), Color(0xFFE6C384),
)

/** Vesper: a near-black ground, white-washed text and peach. */
internal fun vesperColors() = darkColors(
    ownAccent(Color(0xFFFFCFA8), Color(0xFF101010), softAlpha = 0.13f),
    bg = Color(0xFF101010), surfaceColor = Color(0xFF161616), surface2Color = Color(0xFF232323),
    surface3Color = Color(0xFF282828), wellColor = Color(0xFF0A0A0A), sheet = Color(0xFF1A1A1A),
).withNeutrals(
    Color(0xFF343434), Color(0xFFCCCCCC), Color(0xFFA0A0A0), Color(0xFF969696), Color(0xFF65737E), Color(0xFF101010),
    Color(0xFFFF8080), Color(0xFF82D9C2), Color(0xFFFFC799),
)

/** Hyperliquid: navy-black, mint and its own red, from the trading app's tokens. */
internal fun hyperliquidColors() = darkColors(
    ownAccent(Color(0xFF97FCE4), Color(0xFF04060C)),
    bg = Color(0xFF0F121D), surfaceColor = Color(0xFF0F1A1F), surface2Color = Color(0xFF1F2D33),
    surface3Color = Color(0xFF273035), wellColor = Color(0xFF0B0E16), sheet = Color(0xFF131C22),
).withNeutrals(
    Color(0xFF35464E), Color(0xFFF6FEFD), Color(0xFFC2CBCE), Color(0xFF9AA3A4), Color(0xFF7E888A), Color(0xFF0F121D),
    Color(0xFFED7088), Color(0xFF50D2C1), Color(0xFFF3B579),
)

/**
 * Olympus: the dark roles on dusk indigo with lavender-tinted text. It sets grounds and neutrals only; the accent is
 * the user's own, so its gold stays a preset to pick. Each step up is lighter, as in graphite.
 */
internal fun olympusColors(accentColors: AccentColors) = darkColors(
    accentColors,
    bg = Color(0xFF1E1B3A), surfaceColor = Color(0xFF15122B), surface2Color = Color(0xFF1E1B3A),
    surface3Color = Color(0xFF2A2552), wellColor = Color(0xFF100E22), sheet = Color(0xFF181533),
) + mapOf(
    thumb to Color(0xFF312C5E),
    text to Color(0xFFECE8FF),
    textSecondary to Color(0xFFC9BFF0),
    textTertiary to Color(0xFF8F86BD),
    textMuted to Color(0xFF7A72A8),
    inverse to Color(0xFFECE8FF),
    onInverse to Color(0xFF1E1B3A),
    stroke to Color(0xFF3D3770),
    strokeStrong to Color(0xFF5B52A0),
)
