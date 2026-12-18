package dev.hermeskotlin.ui.eink4

import androidx.compose.runtime.ProvidedValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.EInk4Palette
import dev.hermeskotlin.designsystem.components.LocalGlow
import dev.hermeskotlin.designsystem.components.LocalLunaMotion
import dev.hermeskotlin.designsystem.components.LocalLunaSky
import dev.hermeskotlin.designsystem.components.LunaSky

/**
 * What the E Ink look changes beyond its colours (those come through the appearance theme): Luna's decorative motion
 * stops (stars, the moon's ring, shimmers), the glow and the sky's washes go, and layout sizes are drawn a little
 * smaller while text keeps its size ([EInk4Palette.SPACING]). [density] is the window's own; the text size setting
 * still applies. Nothing when the look is off, so the app is exactly as it was.
 */
fun eInk4Locals(settings: AppSettings, density: Density): Array<ProvidedValue<*>> {
    if (!settings.eInk4.enabled) return emptyArray()
    return arrayOf(
        LocalLunaMotion provides false,
        LocalGlow provides false,
        LocalLunaSky provides LunaSky(stars = false, glow = false, realMoon = settings.lunaRealMoon),
        LocalDensity provides eInk4Density(density, settings.textSize.scale),
    )
}

/** [density] with layout sizes at [EInk4Palette.SPACING] and text at [textScale] of the window's own size. */
fun eInk4Density(density: Density, textScale: Float): Density =
    Density(density.density * EInk4Palette.SPACING, density.fontScale * textScale / EInk4Palette.SPACING)
