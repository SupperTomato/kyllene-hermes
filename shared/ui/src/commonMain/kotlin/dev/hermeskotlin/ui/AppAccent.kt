package dev.hermeskotlin.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.DarkStyle
import dev.hermeskotlin.designsystem.PureBlack

/** The stored accent that follows the system's own (Material You on Android, the desktop's accent on Linux). */
const val SYSTEM_ACCENT_SETTING = "System"

/**
 * The desktop's accent colour, where the host reads it itself (the Linux settings portal); null until it has one, or
 * where there is none. Android reads Material You's in [platformSystemAccent] instead.
 */
object SystemAccent {
    var color by mutableStateOf<Color?>(null)
}

/** The system's accent colour, or null where there is none (Android before 12, a desktop that doesn't say). */
@Composable
internal expect fun platformSystemAccent(): Color?

/**
 * The palette for the stored [accent]: a preset's name, a custom `#RRGGBB`, or [SYSTEM_ACCENT_SETTING], which takes the
 * system's colour and falls back to blue where there is none.
 */
@Composable
fun rememberAppAccent(accent: String): AccentPalette {
    val system = if (accent == SYSTEM_ACCENT_SETTING) platformSystemAccent() else null
    return remember(accent, system) { appAccentPalette(accent, system) }
}

/** [rememberAppAccent] without the platform: [system] is the system's colour, when it has one. */
internal fun appAccentPalette(accent: String, system: Color?): AccentPalette =
    if (accent == SYSTEM_ACCENT_SETTING) system?.let(AccentPalette::custom) ?: AccentPalette.Blue else AccentPalette.named(accent)

/** The scheme a dark theme is drawn in: pure black wins, then the picked dark style, else graphite. */
fun darkStyleScheme(settings: AppSettings): ColorScheme = when {
    settings.pureBlack -> PureBlack
    else -> DarkStyle.of(settings.darkStyle).scheme ?: ColorScheme.Dark
}
