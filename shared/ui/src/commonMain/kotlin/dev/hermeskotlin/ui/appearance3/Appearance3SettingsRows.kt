package dev.hermeskotlin.ui.appearance3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paintbrush
import com.composables.icons.lucide.Smile
import com.composables.icons.lucide.Type
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3HighContrast
import dev.hermeskotlin.core.appearance3.Appearance3SkinMode
import dev.hermeskotlin.core.appearance3.Appearance3SkinStore
import dev.hermeskotlin.core.appearance3.appearance3FontFamily
import dev.hermeskotlin.core.settings.APPEARANCE3_SYSTEM_FONT
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.Tooltip
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Field
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Appearance, round 3: the typeface, the gateway's skin, the palette editor and saved themes, high contrast,
 * blob faces, and on a phone the pet over other apps and the live wallpaper. Called under the accent rows.
 */
@Composable
internal fun Appearance3SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val a3 = settings.appearance3
    var fonts by remember { mutableStateOf(false) }
    var palette by remember { mutableStateOf(false) }
    Divider()
    NavRow(
        title = stringResource(Res.string.a3_typeface),
        detail = appearance3TypefaceLabel(settings),
        icon = Lucide.Type,
        onClick = { fonts = true },
    )
    Divider()
    val skinLabels = mapOf(
        Appearance3SkinMode.Off to stringResource(Res.string.a3_skin_off),
        Appearance3SkinMode.Accent to stringResource(Res.string.a3_skin_accent),
        Appearance3SkinMode.Full to stringResource(Res.string.a3_skin_full),
    )
    Field(stringResource(Res.string.a3_skin), detail = appearance3SkinDetail(a3.gatewaySkin)) {
        SegmentedControl(
            options = Appearance3SkinMode.entries,
            selected = a3.gatewaySkin,
            onSelect = { mode -> onUpdate { it.copy(appearance3 = it.appearance3.copy(gatewaySkin = mode)) } },
            optionLabel = { skinLabels.getValue(it) },
        )
    }
    Divider()
    NavRow(
        title = stringResource(Res.string.a3_palette),
        detail = when {
            a3.customPalette && a3.paletteSource.isNotBlank() -> stringResource(Res.string.a3_palette_on_from, a3.paletteSource)
            a3.customPalette -> stringResource(Res.string.a3_palette_on)
            a3.savedThemes.isNotEmpty() -> stringResource(Res.string.a3_palette_saved_count, a3.savedThemes.size)
            else -> stringResource(Res.string.a3_palette_detail)
        },
        icon = Lucide.Paintbrush,
        onClick = { palette = true },
    )
    Divider()
    Field(stringResource(Res.string.a3_hc), detail = stringResource(Res.string.a3_hc_detail)) {
        Appearance3HighContrastPicker(Appearance3HighContrast.of(a3.highContrast)) { picked ->
            onUpdate { it.copy(appearance3 = it.appearance3.copy(highContrast = picked?.key.orEmpty())) }
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.a3_blob_faces),
        detail = stringResource(Res.string.a3_blob_faces_detail),
        checked = a3.blobFaces,
        onCheckedChange = { on -> onUpdate { it.copy(appearance3 = it.appearance3.copy(blobFaces = on)) } },
        icon = Lucide.Smile,
    )
    // Android: the pet over other apps and the live wallpaper.
    Appearance3PhoneRows(settings, onUpdate)
    Appearance3FontSheet(visible = fonts, settings = settings, onUpdate = onUpdate, onDismiss = { fonts = false })
    Appearance3PaletteSheet(visible = palette, settings = settings, onUpdate = onUpdate, onDismiss = { palette = false })
}

/** What the typeface row says it is. */
@Composable
internal fun appearance3TypefaceLabel(settings: AppSettings): String {
    val galaxy = settings.appearance3Device.galaxyFont
    val typeface = settings.appearance3.typeface
    return when {
        galaxy.isNotBlank() -> stringResource(Res.string.a3_font_galaxy_named, appearance3GalaxyLabel(galaxy))
        typeface.isBlank() -> stringResource(Res.string.a3_font_geist)
        typeface == APPEARANCE3_SYSTEM_FONT -> stringResource(Res.string.a3_font_system)
        else -> appearance3FontFamily(typeface)?.name ?: stringResource(Res.string.a3_font_geist)
    }
}

/** A Galaxy font package's name as people know it (`com.monotype.android.font.samsungone` → Samsungone). */
internal fun appearance3GalaxyLabel(pkg: String): String =
    pkg.removePrefix(APPEARANCE3_GALAXY_PREFIX).replace('_', ' ').replaceFirstChar { it.uppercase() }

/** Galaxy fonts (Settings › Font style) are installed as packages under this name. */
internal const val APPEARANCE3_GALAXY_PREFIX = "com.monotype.android.font."

@Composable
private fun appearance3SkinDetail(mode: Appearance3SkinMode): String {
    if (mode == Appearance3SkinMode.Off) return stringResource(Res.string.a3_skin_detail)
    val store = remember { KoinPlatform.getKoinOrNull()?.getOrNull<Appearance3SkinStore>() }
    val skin = store?.skin?.collectAsState()?.value
    return if (skin != null) stringResource(Res.string.a3_skin_following, skin.name) else stringResource(Res.string.a3_skin_waiting)
}

/** None, then one swatch per high-contrast theme (its dark ground with its accent in the middle). */
@Composable
private fun Appearance3HighContrastPicker(selected: Appearance3HighContrast?, onSelect: (Appearance3HighContrast?) -> Unit) {
    val noneLabel = stringResource(Res.string.a3_hc_none)
    val names = mapOf(
        Appearance3HighContrast.Obsidian to stringResource(Res.string.a3_hc_obsidian),
        Appearance3HighContrast.Cobalt to stringResource(Res.string.a3_hc_cobalt),
        Appearance3HighContrast.Amber to stringResource(Res.string.a3_hc_amber),
        Appearance3HighContrast.Emerald to stringResource(Res.string.a3_hc_emerald),
    )
    FlowRow(Modifier.selectableGroup()) {
        Swatch(noneLabel, selected == null, Theme[colors][stroke], Color.Transparent) { onSelect(null) }
        Appearance3HighContrast.entries.forEach { hc ->
            val (ground, dot) = hc.swatch(dark = true)
            Swatch(names.getValue(hc), selected == hc, Color(0xFF000000 or ground.toLong()), Color(0xFF000000 or dot.toLong())) { onSelect(hc) }
        }
    }
}

@Composable
private fun Swatch(name: String, isSelected: Boolean, ground: Color, dot: Color, onClick: () -> Unit) {
    val ring = Theme[colors][stroke]
    Tooltip(name) {
        Box(
            Modifier
                .size(MinTouchTarget)
                .clip(CircleShape)
                .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
                .semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .border(2.dp, if (isSelected) (if (dot == Color.Transparent) ring else dot) else Color.Transparent, CircleShape)
                    .padding(4.dp)
                    .background(ground, CircleShape)
                    .border(1.dp, ring, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (dot != Color.Transparent) Box(Modifier.size(10.dp).background(dot, CircleShape))
            }
        }
    }
}

/** Android's rows: the pet over other apps and the live wallpaper; nothing on the desktop. */
@Composable
internal expect fun Appearance3PhoneRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit)
