package dev.hermeskotlin.ui.appearance3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import dev.hermeskotlin.core.appearance3.Appearance3FontStore
import dev.hermeskotlin.core.appearance3.Appearance3GatewaySkin
import dev.hermeskotlin.core.appearance3.Appearance3SkinMode
import dev.hermeskotlin.core.appearance3.Appearance3SkinStore
import dev.hermeskotlin.core.appearance3.Appearance3ThemeLook
import dev.hermeskotlin.core.appearance3.appearance3ThemeLook
import dev.hermeskotlin.core.settings.APPEARANCE3_SYSTEM_FONT
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.HermesLook
import dev.hermeskotlin.designsystem.hermesFontFamilyFromFiles
import org.koin.mp.KoinPlatform

/** The accent and the look the app is drawn in, after the appearance settings ([rememberAppearance3Theme]). */
data class Appearance3AppTheme(val palette: AccentPalette, val look: HermesLook)

/**
 * The app's theme from [settings]: [accent] (the one picked in Settings) unless the gateway's skin gives the accent, and
 * the look — the typeface, and the colours of the skin, the palette editor or a high-contrast theme. With every
 * appearance setting off this is [accent] and the default look: the app as it was.
 */
@Composable
fun rememberAppearance3Theme(settings: AppSettings, accent: AccentPalette): Appearance3AppTheme {
    val a3 = settings.appearance3
    val skin = if (a3.gatewaySkin != Appearance3SkinMode.Off) rememberAppearance3Skin() else null
    // The E Ink look, when picked, replaces every colour (core settings/EInk4Settings.kt).
    val themeLook = remember(a3, skin, settings.eInk4) { dev.hermeskotlin.core.settings.eInk4ThemeLook(settings.eInk4, appearance3ThemeLook(a3, skin)) }
    val font = rememberAppearance3Font(a3.typeface, settings.appearance3Device.galaxyFont)
    return remember(accent, themeLook, font) { appearance3AppTheme(accent, themeLook, font) }
}

/** [rememberAppearance3Theme] without composition: [font] is the typeface already loaded, with its key. */
internal fun appearance3AppTheme(accent: AccentPalette, themeLook: Appearance3ThemeLook, font: Appearance3LoadedFont?): Appearance3AppTheme {
    val palette = themeLook.accent?.let { AccentPalette.custom(Color(0xFF000000 or it.toLong())) } ?: accent
    if (themeLook.light.isEmpty() && themeLook.dark.isEmpty() && font == null) return Appearance3AppTheme(palette, HermesLook.Default)
    val look = HermesLook(
        key = themeLook.key + "|" + font?.key.orEmpty(),
        font = font?.family,
        light = themeLook.light.mapValues { Color(it.value) },
        dark = themeLook.dark.mapValues { Color(it.value) },
    )
    return Appearance3AppTheme(palette, look)
}

/** A typeface ready to draw, with what it was loaded from. */
class Appearance3LoadedFont(val key: String, val family: FontFamily)

/** The gateway's skin, once the app follows it; null until it's known. */
@Composable
private fun rememberAppearance3Skin(): Appearance3GatewaySkin? {
    val store = remember { KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3SkinStore>() } ?: return null
    return store.skin.collectAsState().value
}

/**
 * The typeface to draw in: an installed Galaxy font copied into the app ([galaxyFont], Android) wins, then [typeface]
 * (the device's own font, or a downloaded catalogue family). Null for Geist, and for a family that isn't on this device
 * (picked on another device and synced): it is only downloaded on a tap in Settings.
 */
@Composable
internal fun rememberAppearance3Font(typeface: String, galaxyFont: String): Appearance3LoadedFont? {
    val galaxy = if (galaxyFont.isNotBlank()) appearance3GalaxyFontFile(galaxyFont) else null
    val store = remember { KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3FontStore>() }
    // A download finishing redraws the app in it.
    val downloaded = if (galaxy == null && typeface.isNotBlank() && typeface != APPEARANCE3_SYSTEM_FONT && store != null) {
        store.state(typeface).collectAsState().value
    } else {
        null
    }
    return remember(galaxy, typeface, downloaded) {
        runCatching {
            when {
                galaxy != null -> Appearance3LoadedFont("galaxy:$galaxyFont", hermesFontFamilyFromFiles(listOf(galaxy to APPEARANCE3_STATIC)))
                typeface.isBlank() -> null
                typeface == APPEARANCE3_SYSTEM_FONT -> Appearance3LoadedFont(APPEARANCE3_SYSTEM_FONT, FontFamily.Default)
                else -> store?.installedFiles(typeface)?.let { Appearance3LoadedFont("font:$typeface", hermesFontFamilyFromFiles(it)) }
            }
        }.getOrNull()
    }
}

/** A single static font file, declared at its regular weight: the bolder ones are synthesised from it. */
private val APPEARANCE3_STATIC = listOf(400)

/** The copied Galaxy font [pkg] on this device, as a file path; null where there are none (the desktop) or it isn't copied. */
@Composable
internal expect fun appearance3GalaxyFontFile(pkg: String): String?
