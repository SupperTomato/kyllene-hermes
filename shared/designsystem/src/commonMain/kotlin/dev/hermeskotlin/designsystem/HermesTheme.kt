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
 * `HermesTheme(ColorScheme.Dark) { ... }`, or [PureBlack]. [hermesTheme] gives it in another accent.
 * The colors are in ThemeColors.kt.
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
        radiusXSmall to 6.dp,
        radiusSmall to 10.dp,
        radiusMedium to 14.dp,
        radiusLarge to 20.dp,
        radiusXLarge to 26.dp,
        radiusFull to 999.dp,
    )

    // Hierarchy comes from size and color steps, so only 400, 500 and 600 are used.
    properties[typography] = mapOf(
        display to lookText.copy(fontSize = 32.sp, lineHeight = 35.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.03).em),
        title to lookText.copy(fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
        heading to lookText.copy(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        body to lookText.copy(fontSize = 15.sp, lineHeight = 22.5.sp),
        bodySmall to lookText.copy(fontSize = 13.5.sp, lineHeight = 19.5.sp),
        label to lookText.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
        caption to lookText.copy(fontSize = 12.sp, lineHeight = 16.sp),
        code to TextStyle(fontFamily = GeistMono, fontSize = 12.5.sp, lineHeight = 19.5.sp, textDirection = TextDirection.Ltr),
        eyebrow to lookText.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em),
        wordmark to baseText.copy(fontSize = 56.sp, lineHeight = 52.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.08.em),
    )

    // Selection keeps a stronger tint than accent soft, which is too faint behind selected text.
    colorScheme(ColorScheme.Light) {
        val light = lookColors(lightColors(palette.light), look.light)
        properties[colors] = light
        defaultContentColor = light.getValue(text)
        defaultIndication = rememberHoverIndication(light.getValue(text), light.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(light.getValue(accent), light.getValue(accent).copy(alpha = 0.25f))
    }

    colorScheme(ColorScheme.Dark) {
        val dark = lookColors(darkColors(palette.dark), look.dark)
        properties[colors] = dark
        defaultContentColor = dark.getValue(text)
        defaultIndication = rememberHoverIndication(dark.getValue(text), dark.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(dark.getValue(accentText), dark.getValue(accentText).copy(alpha = 0.35f))
    }

    // Ayu, Gruvbox, Olympus and the other dark styles (DarkStyles.kt).
    darkStyleSchemes(palette, look.dark)

    colorScheme(PureBlack) {
        val black = lookColors(pureBlackColors(palette.black), look.dark)
        properties[colors] = black
        defaultContentColor = black.getValue(text)
        defaultIndication = rememberHoverIndication(black.getValue(text), black.getValue(accent))
        defaultTextSelectionColors = TextSelectionColors(black.getValue(accentText), black.getValue(accentText).copy(alpha = 0.35f))
    }

    defaultTextStyle = lookText.copy(fontSize = 15.sp, lineHeight = 22.5.sp)
}
