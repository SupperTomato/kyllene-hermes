package dev.hermeskotlin.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.composeunstyled.theme.ThemeComposableV2
import com.composeunstyled.theme.ThemeToken

/**
 * What the user changed of the theme's look (Settings › Appearance): the [font] the text is drawn in (null keeps Geist;
 * code keeps Geist Mono), and colours laid over the built-in palette, [light] over the light scheme and [dark] over every
 * dark one (graphite, the dark styles, pure black). A token's name (`ThemeToken.name`) → colour. [key] names the look,
 * so a theme is built once per look; the default look is the theme as it ships.
 */
class HermesLook(
    val key: String,
    val font: FontFamily? = null,
    val light: Map<String, Color> = emptyMap(),
    val dark: Map<String, Color> = emptyMap(),
) {
    val isDefault: Boolean get() = key.isEmpty() && font == null && light.isEmpty() && dark.isEmpty()

    companion object {
        val Default = HermesLook("")
    }
}

/** The colour tokens by name, for a look's overrides. */
private val colorTokensByName: Map<String, ThemeToken<Color>> = listOf(
    background, surface, surface2, surface3, well, thumb, surfaceElevated, input, sidebar, userBubble, userBubbleStroke,
    onUserBubble, text, textSecondary, textTertiary, textMuted, accent, onAccent, accentText, accentSoft, inverse,
    onInverse, stroke, strokeStrong, danger, success, warning, dangerSoft, successSoft, warningSoft,
).associateBy { it.name }

/** [base] with [overrides] (by token name) laid over it; names that aren't colour tokens are skipped. */
internal fun lookColors(base: Map<ThemeToken<Color>, Color>, overrides: Map<String, Color>): Map<ThemeToken<Color>, Color> {
    if (overrides.isEmpty()) return base
    val out = base.toMutableMap()
    overrides.forEach { (name, color) -> colorTokensByName[name]?.let { out[it] = color } }
    return out
}

/** Themes built for a look, a handful at a time: the palette editor's live preview makes a new one per change. */
private val lookThemes = mutableMapOf<String, ThemeComposableV2>()

private const val MAX_LOOK_THEMES = 8

/** The app theme in [accent] with the user's [look] over it; the shipped theme when the look is the default. */
fun hermesTheme(accent: AccentPalette, look: HermesLook): ThemeComposableV2 {
    if (look.isDefault) return hermesTheme(accent)
    val key = accent.name + "|" + look.key
    lookThemes[key]?.let { return it }
    // The map keeps insertion order: past the cap, the oldest look goes.
    if (lookThemes.size >= MAX_LOOK_THEMES) lookThemes.remove(lookThemes.keys.first())
    return buildHermesTheme(accent, look).also { lookThemes[key] = it }
}

/**
 * A font family from files on disk: each path drawn at the weights it lists (a variable font lists several and is
 * drawn at each through its weight axis). Android and the desktop load files their own way.
 */
expect fun hermesFontFamilyFromFiles(files: List<Pair<String, List<Int>>>): FontFamily

/** [FontWeight] for a CSS-style weight number. */
internal fun lookWeight(weight: Int): FontWeight = FontWeight(weight.coerceIn(1, 1000))

/**
 * The colours the shipped theme gives [accent]'s light scheme ([dark] false) or its dark one in [darkStyle] (pure
 * black when [pureBlack]), by token name: what the palette editor shows for a colour the user hasn't set.
 */
fun hermesBaseColors(accent: AccentPalette, dark: Boolean, darkStyle: DarkStyle = DarkStyle.Graphite, pureBlack: Boolean = false): Map<String, Color> {
    val tokens = when {
        !dark -> lightColors(accent.light)
        pureBlack -> pureBlackColors(accent.black)
        else -> darkStyle.colorsFor(accent.dark) ?: darkColors(accent.dark)
    }
    return tokens.mapKeys { it.key.name }
}
