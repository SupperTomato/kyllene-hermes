package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.appearance3.Appearance3SkinMode
import kotlinx.serialization.Serializable

/**
 * The appearance port's settings (round 3), kept together in [AppSettings.appearance3]. Each one, off or empty, leaves
 * the app looking as it did before: Geist, the accent picked in Settings, the built-in palettes.
 */
@Serializable
data class Appearance3Settings(
    /**
     * The app's typeface: blank for Geist (built in), [APPEARANCE3_SYSTEM_FONT] for the device's own font, else a
     * catalogue family's id (`Appearance3Fonts`), downloaded when it's picked. Code keeps Geist Mono whatever this is.
     */
    val typeface: String = "",
    /** How far the colours follow the gateway's Hermes skin. */
    val gatewaySkin: Appearance3SkinMode = Appearance3SkinMode.Off,
    /** The palette editor's colours are drawn ([paletteLight] over the light scheme, [paletteDark] over the dark ones). */
    val customPalette: Boolean = false,
    /** The palette editor's colours for the light scheme: a token's name (`Appearance3Tokens`) → `#RRGGBB`. */
    val paletteLight: Map<String, String> = emptyMap(),
    /** The palette editor's colours for the dark schemes (graphite, the dark styles and pure black alike). */
    val paletteDark: Map<String, String> = emptyMap(),
    /** Where the palette came from when it was imported or applied (a VS Code theme's name and extension); blank when hand-made. */
    val paletteSource: String = "",
    /** Whole appearances saved by name in the palette editor, newest first. */
    val savedThemes: List<Appearance3SavedTheme> = emptyList(),
    /** A high-contrast theme's key (`Appearance3HighContrast`), drawn over everything else; blank for none. */
    val highContrast: String = "",
    /** Bots without a picture get a generated blob face, as Desktop's blobatars, instead of the plain stock shape. */
    val blobFaces: Boolean = false,
)

/** This device's own appearance settings, kept out of backups and settings sync ([AppSettings.appearance3Device]). */
@Serializable
data class Appearance3DeviceSettings(
    /**
     * Android: an installed Samsung Galaxy font (its package, `com.monotype.android.font.…`) copied into the app and used
     * instead of [Appearance3Settings.typeface]; blank for none.
     */
    val galaxyFont: String = "",
    /** Android: the pet floats over other apps in a small window, with a notification to stop it. Off by default. */
    val petOverlay: Boolean = false,
)

/**
 * One saved appearance (hermex's ThemeSnapshot): the mode, both palettes, the accent, the typeface and the text size,
 * as they were when it was saved. [version] lets a newer layout be read by an older app: unknown fields are dropped.
 */
@Serializable
data class Appearance3SavedTheme(
    val id: String,
    val name: String,
    val version: Int = 1,
    val theme: ThemeMode = ThemeMode.System,
    val accent: String = DEFAULT_ACCENT,
    val darkStyle: String = "graphite",
    val pureBlack: Boolean = false,
    val typeface: String = "",
    val textSize: TextSize = TextSize.Default,
    val customPalette: Boolean = false,
    val paletteLight: Map<String, String> = emptyMap(),
    val paletteDark: Map<String, String> = emptyMap(),
    val paletteSource: String = "",
    val highContrast: String = "",
)

/** [Appearance3Settings.typeface] for the device's own font (the phone's, or the desktop's default sans). */
const val APPEARANCE3_SYSTEM_FONT = "system"

/** The whole appearance now, saved as [name] under [id]. */
fun AppSettings.appearance3Snapshot(id: String, name: String): Appearance3SavedTheme = Appearance3SavedTheme(
    id = id,
    name = name.trim(),
    theme = theme,
    accent = accent,
    darkStyle = darkStyle,
    pureBlack = pureBlack,
    typeface = appearance3.typeface,
    textSize = textSize,
    customPalette = appearance3.customPalette,
    paletteLight = appearance3.paletteLight,
    paletteDark = appearance3.paletteDark,
    paletteSource = appearance3.paletteSource,
    highContrast = appearance3.highContrast,
)

/** These settings with [saved]'s appearance applied; nothing else changes. */
fun AppSettings.withAppearance3Theme(saved: Appearance3SavedTheme): AppSettings = copy(
    theme = saved.theme,
    accent = saved.accent,
    darkStyle = saved.darkStyle,
    pureBlack = saved.pureBlack,
    textSize = saved.textSize,
    appearance3 = appearance3.copy(
        typeface = saved.typeface,
        customPalette = saved.customPalette,
        paletteLight = saved.paletteLight,
        paletteDark = saved.paletteDark,
        paletteSource = saved.paletteSource,
        highContrast = saved.highContrast,
    ),
)
