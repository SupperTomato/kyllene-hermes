package dev.hermeskotlin.designsystem

import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.buildThemeV2

// Body text sits a hair tighter than the default, as the design's -0.005em does.
// Content: every string takes its base direction from its own first strong character, so Arabic reads
// right to left — ordered and start-aligned — while English sentences are untouched.
private val baseText = TextStyle(fontFamily = Geist, letterSpacing = (-0.005).em, textDirection = TextDirection.Content)

/** Dark with true black backgrounds, for OLED screens. */
val PureBlack = ColorScheme("pure_black")

/**
 * The app theme in Herald blue. Light/dark follow the system unless a [ColorScheme] is passed:
 * `HermesTheme(ColorScheme.Dark) { ... }`, [PureBlack], or Luna's [MoonlightNight] and [MoonlightDawn].
 * [hermesTheme] gives it in another accent. The colors are in ThemeColors.kt, MoonlightColors.kt and DarkStyles.kt.
 */
val HermesTheme = buildHermesTheme(AccentPalette.Blue)

private val accentThemes = AccentPalette.all.associateWith { if (it == AccentPalette.Blue) HermesTheme else buildHermesTheme(it) }

/** Themes built for a custom or system accent, by its name (the colour's hex), built once each. */
private val customAccentThemes = mutableMapOf<String, com.composeunstyled.theme.ThemeComposableV2>()

/** The app theme with the [accent] picked in Settings: a preset's, or one built for a custom colour. */
fun hermesTheme(accent: AccentPalette) = accentThemes[accent]
    ?: customAccentThemes.getOrPut(accent.name) { buildHermesTheme(accent) }

internal fun buildHermesTheme(palette: AccentPalette, look: HermesLook = HermesLook.Default) = buildThemeV2 {
    name = "HermesTheme" + palette.name.takeIf { palette != AccentPalette.Blue }.orEmpty() + look.key.takeIf { it.isNotEmpty() }?.let { "-$it" }.orEmpty()
    // The user's typeface, when there is one (HermesLook.kt); code keeps Geist Mono.
    val lookText = look.font?.let { baseText.copy(fontFamily = it) } ?: baseText
    colorSchemeTransitionSpec = tween(180)

    properties[radii] = mapOf(
        radiusXSmall to 9.dp,
        radiusSmall to 12.dp,
        radiusMedium to 16.dp,
        radiusLarge to 22.dp,
        radiusXLarge to 28.dp,
        radiusSheet to 36.dp,
        radiusFull to 999.dp,
    )

    // Sora for display, titles and headings; Geist for the rest; Geist Mono for code. A typeface the user picked
    // replaces both Sora and Geist.
    val titles = lookText.copy(fontFamily = look.font ?: Sora, fontWeight = FontWeight.SemiBold)
    properties[typography] = mapOf(
        display to titles.copy(fontSize = 34.sp, lineHeight = 37.sp, letterSpacing = (-0.025).em),
        pageTitle to titles.copy(fontSize = 32.sp, lineHeight = 35.sp, letterSpacing = (-0.022).em),
        title to titles.copy(fontSize = 22.sp, lineHeight = 27.sp, letterSpacing = (-0.015).em),
        heading to titles.copy(fontSize = 18.sp, lineHeight = 22.sp, letterSpacing = (-0.01).em),
        wordmark to titles.copy(fontSize = 22.sp, lineHeight = 26.sp, letterSpacing = (-0.015).em),
        body to lookText.copy(fontSize = 15.sp, lineHeight = 23.sp),
        bodySmall to lookText.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
        label to lookText.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
        caption to lookText.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
        code to TextStyle(fontFamily = GeistMono, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, textDirection = TextDirection.Ltr),
        eyebrow to lookText.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.01.em),
    )

    // Selection keeps a stronger tint than accent soft, which is too faint behind selected text.
    colorScheme(ColorScheme.Light) {
        val light = lookColors(withLunaExtras(lightColors(palette.light), dark = false), look.light)
        properties[colors] = light
        defaultContentColor = light.getValue(text)
        defaultIndication = rememberHoverIndication(light.getValue(text), light.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(light.getValue(accent), light.getValue(accent).copy(alpha = 0.25f))
    }

    colorScheme(ColorScheme.Dark) {
        val dark = lookColors(withLunaExtras(darkColors(palette.dark), dark = true), look.dark)
        properties[colors] = dark
        defaultContentColor = dark.getValue(text)
        defaultIndication = rememberHoverIndication(dark.getValue(text), dark.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(dark.getValue(accentText), dark.getValue(accentText).copy(alpha = 0.35f))
    }

    // Moonlight, Ayu, Gruvbox, Olympus and the other dark styles (DarkStyles.kt).
    darkStyleSchemes(palette, look.dark)

    // Moonlight's light side.
    colorScheme(MoonlightDawn) {
        val dawn = lookColors(moonlightDawnColors(palette.dawn), look.light)
        properties[colors] = dawn
        defaultContentColor = dawn.getValue(text)
        defaultIndication = rememberHoverIndication(dawn.getValue(text), dawn.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(dawn.getValue(accentLow), dawn.getValue(accent).copy(alpha = 0.3f))
    }

    colorScheme(PureBlack) {
        val black = lookColors(withLunaExtras(pureBlackColors(palette.black), dark = true), look.dark)
        properties[colors] = black
        defaultContentColor = black.getValue(text)
        defaultIndication = rememberHoverIndication(black.getValue(text), black.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(black.getValue(accentText), black.getValue(accentText).copy(alpha = 0.35f))
    }

    defaultTextStyle = lookText.copy(fontSize = 15.sp, lineHeight = 23.sp)
}
