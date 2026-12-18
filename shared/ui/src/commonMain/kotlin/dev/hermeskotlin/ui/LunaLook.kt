package dev.hermeskotlin.ui

import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.DarkStyle
import dev.hermeskotlin.designsystem.components.LunaSky

/**
 * The scheme a light theme is drawn in: Dawn when the picked dark style is Moonlight (Luna's default), the plain light
 * scheme for the older styles, as before Luna.
 */
fun lunaLightScheme(settings: AppSettings): ColorScheme = DarkStyle.of(settings.darkStyle).lightScheme

/** Settings › Appearance › Sky, for the design system (designsystem `LocalLunaSky`). */
fun lunaSkyOf(settings: AppSettings): LunaSky =
    LunaSky(stars = settings.lunaSkyStars, glow = settings.lunaSkyGlow, realMoon = settings.lunaRealMoon)
