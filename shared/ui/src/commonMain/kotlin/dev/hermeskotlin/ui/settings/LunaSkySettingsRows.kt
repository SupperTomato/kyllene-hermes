package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Sunrise
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.components.MoonPhase
import dev.hermeskotlin.designsystem.components.MoonPhaseName
import dev.hermeskotlin.designsystem.components.lunaNowMillis
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.luna_accent_aurora
import dev.hermeskotlin.ui.resources.luna_accent_gold
import dev.hermeskotlin.ui.resources.luna_accent_periwinkle
import dev.hermeskotlin.ui.resources.luna_accent_rose
import dev.hermeskotlin.ui.resources.luna_accent_silver
import dev.hermeskotlin.ui.resources.luna_moon_first_quarter
import dev.hermeskotlin.ui.resources.luna_moon_full
import dev.hermeskotlin.ui.resources.luna_moon_last_quarter
import dev.hermeskotlin.ui.resources.luna_moon_new
import dev.hermeskotlin.ui.resources.luna_moon_waning_crescent
import dev.hermeskotlin.ui.resources.luna_moon_waning_gibbous
import dev.hermeskotlin.ui.resources.luna_moon_waxing_crescent
import dev.hermeskotlin.ui.resources.luna_moon_waxing_gibbous
import dev.hermeskotlin.ui.resources.luna_real_moon
import dev.hermeskotlin.ui.resources.luna_real_moon_detail
import dev.hermeskotlin.ui.resources.luna_sky_glow
import dev.hermeskotlin.ui.resources.luna_sky_glow_detail
import dev.hermeskotlin.ui.resources.luna_sky_stars
import dev.hermeskotlin.ui.resources.luna_sky_stars_detail
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Appearance › Sky: stars on the home screen, the moonlight glow behind the top of each screen, and whether
 * Hermes's moon follows tonight's real phase (named in the row). Called from the appearance section, after the accent
 * and style rows; each row brings the rule above it.
 */
@Composable
internal fun LunaSkySettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.luna_sky_stars),
        detail = stringResource(Res.string.luna_sky_stars_detail),
        checked = settings.lunaSkyStars,
        onCheckedChange = { on -> onUpdate { it.copy(lunaSkyStars = on) } },
        icon = Lucide.Sparkles,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.luna_sky_glow),
        detail = stringResource(Res.string.luna_sky_glow_detail),
        checked = settings.lunaSkyGlow,
        onCheckedChange = { on -> onUpdate { it.copy(lunaSkyGlow = on) } },
        icon = Lucide.Sunrise,
    )
    Divider()
    // Tonight's real phase, named, whatever the switch says: it tells what turning it on shows.
    val tonight = remember { MoonPhase.at(lunaNowMillis()) }
    SwitchRow(
        title = stringResource(Res.string.luna_real_moon),
        detail = stringResource(Res.string.luna_real_moon_detail, lunaMoonPhaseName(tonight.name)),
        checked = settings.lunaRealMoon,
        onCheckedChange = { on -> onUpdate { it.copy(lunaRealMoon = on) } },
        icon = Lucide.Moon,
    )
}

/** A moon phase's name in the app's language ("Waxing crescent"), for the Today card and the voice screen. */
@Composable
fun lunaMoonPhaseName(name: MoonPhaseName): String = stringResource(
    when (name) {
        MoonPhaseName.New -> Res.string.luna_moon_new
        MoonPhaseName.WaxingCrescent -> Res.string.luna_moon_waxing_crescent
        MoonPhaseName.FirstQuarter -> Res.string.luna_moon_first_quarter
        MoonPhaseName.WaxingGibbous -> Res.string.luna_moon_waxing_gibbous
        MoonPhaseName.Full -> Res.string.luna_moon_full
        MoonPhaseName.WaningGibbous -> Res.string.luna_moon_waning_gibbous
        MoonPhaseName.LastQuarter -> Res.string.luna_moon_last_quarter
        MoonPhaseName.WaningCrescent -> Res.string.luna_moon_waning_crescent
    },
)

/**
 * The name of one of Luna's accents in the app's language (Gold, Silver, Rose, Aurora, Periwinkle); null for the
 * others, which Settings names itself. For the accent picker to use (it shows the stored English name until then).
 */
@Composable
fun lunaAccentName(palette: AccentPalette): String? = when (palette) {
    AccentPalette.Gold -> stringResource(Res.string.luna_accent_gold)
    AccentPalette.Silver -> stringResource(Res.string.luna_accent_silver)
    AccentPalette.Rose -> stringResource(Res.string.luna_accent_rose)
    AccentPalette.Aurora -> stringResource(Res.string.luna_accent_aurora)
    AccentPalette.Periwinkle -> stringResource(Res.string.luna_accent_periwinkle)
    else -> null
}
