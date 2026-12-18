package dev.hermeskotlin.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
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
    accentHigh, accentLow, accentStroke, accentGlow, navGlass, scrim, moonShade, highlight, cardShadow, lift,
    skyTop, skyMid, skyBottom, skyGlow, skyWash, skyWash2, switchTrackOff, switchThumbOff, switchThumbOn,
    tintPeriwinkle, tintLilac, tintMint, tintRose, tintAmber, tintSky, tintSilver,
).associateBy { it.name }

/**
 * [base] with [overrides] (by token name) laid over it; names that aren't colour tokens are skipped. Luna's tokens that
 * follow an overridden one are worked out again unless the look names them too: a look with its own background has
 * no sky (its ground is flat), its own accent gets its own highlight, shadow, hairline and glow, its own sheet colour
 * is the floating glass, and the switch follows its surfaces and accent. So high contrast and the palette editor keep
 * every part of the app in their colours.
 */
internal fun lookColors(base: Map<ThemeToken<Color>, Color>, overrides: Map<String, Color>): Map<ThemeToken<Color>, Color> {
    if (overrides.isEmpty()) return base
    val out = base.toMutableMap()
    overrides.forEach { (name, color) -> colorTokensByName[name]?.let { out[it] = color } }
    fun follow(from: ThemeToken<Color>, vararg derived: Pair<ThemeToken<Color>, (Color) -> Color>) {
        if (from.name !in overrides) return
        val value = out.getValue(from)
        derived.forEach { (token, make) -> if (token.name !in overrides) out[token] = make(value) }
    }
    follow(
        background,
        skyTop to { it }, skyMid to { it }, skyBottom to { it },
        skyGlow to { Color.Transparent }, skyWash to { Color.Transparent }, skyWash2 to { Color.Transparent },
    )
    follow(
        accent,
        accentHigh to { lerp(it, Color.White, 0.55f) }, accentLow to { lerp(it, Color.Black, 0.22f) },
        accentStroke to { it.copy(alpha = 0.34f) }, accentGlow to { it.copy(alpha = 0.35f) },
    )
    follow(surfaceElevated, navGlass to { it })
    follow(surface3, switchTrackOff to { it.compositeOver(out.getValue(background)) })
    follow(textTertiary, switchThumbOff to { it })
    follow(onAccent, switchThumbOn to { it })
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
 * black when [pureBlack]), by token name: what the palette editor shows for a colour the user hasn't set. The light
 * side of Moonlight is Dawn.
 */
fun hermesBaseColors(accent: AccentPalette, dark: Boolean, darkStyle: DarkStyle = DarkStyle.Graphite, pureBlack: Boolean = false): Map<String, Color> {
    val tokens = when {
        !dark && darkStyle == DarkStyle.Moonlight -> moonlightDawnColors(accent.dawn)
        !dark -> withLunaExtras(lightColors(accent.light), dark = false)
        pureBlack -> withLunaExtras(pureBlackColors(accent.black), dark = true)
        else -> darkStyle.colorsFor(accent) ?: withLunaExtras(darkColors(accent.dark), dark = true)
    }
    return tokens.mapKeys { it.key.name }
}
