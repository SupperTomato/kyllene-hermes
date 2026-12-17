package dev.hermeskotlin.ui.appearance3

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Store
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.ColorScheme
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3Tokens
import dev.hermeskotlin.core.appearance3.appearance3Contrast
import dev.hermeskotlin.core.appearance3.appearance3Derive
import dev.hermeskotlin.core.appearance3.appearance3DesktopThemePalette
import dev.hermeskotlin.core.appearance3.appearance3DesktopThemes
import dev.hermeskotlin.core.appearance3.appearance3Hex
import dev.hermeskotlin.core.appearance3.appearance3ParseHex
import dev.hermeskotlin.core.appearance3.appearance3ParsePalette
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Appearance3SavedTheme
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.settings.appearance3Snapshot
import dev.hermeskotlin.core.settings.withAppearance3Theme
import dev.hermeskotlin.designsystem.DarkStyle
import dev.hermeskotlin.designsystem.HermesLook
import dev.hermeskotlin.designsystem.LocalAccentPalette
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.hermesBaseColors
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.onUserBubble
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.userBubble
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.random.Random

/** Each editable colour's name in Settings. */
private val TOKEN_LABELS: Map<String, StringResource> = mapOf(
    Appearance3Tokens.BACKGROUND to Res.string.a3_token_background,
    Appearance3Tokens.SURFACE to Res.string.a3_token_surface,
    Appearance3Tokens.SURFACE_2 to Res.string.a3_token_card,
    Appearance3Tokens.SURFACE_ELEVATED to Res.string.a3_token_raised,
    Appearance3Tokens.USER_BUBBLE to Res.string.a3_token_bubble,
    Appearance3Tokens.ON_USER_BUBBLE to Res.string.a3_token_on_bubble,
    Appearance3Tokens.TEXT to Res.string.a3_token_text,
    Appearance3Tokens.TEXT_SECONDARY to Res.string.a3_token_text_secondary,
    Appearance3Tokens.TEXT_TERTIARY to Res.string.a3_token_muted,
    Appearance3Tokens.ACCENT to Res.string.a3_token_accent,
    Appearance3Tokens.ON_ACCENT to Res.string.a3_token_on_accent,
    Appearance3Tokens.ACCENT_TEXT to Res.string.a3_token_highlight,
    Appearance3Tokens.STROKE to Res.string.a3_token_border,
    Appearance3Tokens.DANGER to Res.string.a3_token_danger,
    Appearance3Tokens.SUCCESS to Res.string.a3_token_success,
    Appearance3Tokens.WARNING to Res.string.a3_token_warning,
)

/**
 * The palette editor (hermex's AppearanceSettingsScreen): every role's colour by its hex value, the light and the dark
 * colours kept apart, with a live preview; a Desktop theme or a VS Code theme as a starting point; and whole
 * appearances saved by name to apply, rename or delete later. The colours are drawn only while "Use these colours" is on.
 */
@Composable
internal fun Appearance3PaletteSheet(
    visible: Boolean,
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val a3 = settings.appearance3
    val appDark = Theme[colors][background].let { (it.red * 0.2126f + it.green * 0.7152f + it.blue * 0.0722f) < 0.4f }
    var dark by remember(visible) { mutableStateOf(appDark) }
    var editing by remember { mutableStateOf<String?>(null) }
    var vscode by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<Appearance3SavedTheme?>(null) }
    var savingNew by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Appearance3SavedTheme?>(null) }
    val accentPalette = LocalAccentPalette.current
    val stored = if (dark) a3.paletteDark else a3.paletteLight
    val side = remember(stored) { appearance3ParsePalette(stored) }
    val base = remember(accentPalette, dark, settings.darkStyle, settings.pureBlack) {
        hermesBaseColors(accentPalette, dark, DarkStyle.of(settings.darkStyle), settings.pureBlack)
    }
    fun setSide(change: (Map<String, String>) -> Map<String, String>) = onUpdate {
        val now = it.appearance3
        it.copy(
            appearance3 = if (dark) now.copy(paletteDark = change(now.paletteDark), customPalette = true)
            else now.copy(paletteLight = change(now.paletteLight), customPalette = true),
        )
    }
    BottomSheet(visible = visible, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.a3_palette), stringResource(Res.string.a3_palette_sheet_detail))
        Column(
            Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SwitchRow(
                title = stringResource(Res.string.a3_palette_use),
                detail = if (a3.paletteSource.isNotBlank()) stringResource(Res.string.a3_palette_from, a3.paletteSource) else null,
                checked = a3.customPalette,
                onCheckedChange = { on -> onUpdate { it.copy(appearance3 = it.appearance3.copy(customPalette = on)) } },
            )
            val sideLabels = mapOf(false to stringResource(Res.string.a3_palette_light), true to stringResource(Res.string.a3_palette_dark))
            SegmentedControl(options = listOf(false, true), selected = dark, onSelect = { dark = it }, optionLabel = { sideLabels.getValue(it) })
            // The preview is drawn in the colours being edited, whether or not they're in use yet.
            val derived = remember(side, dark) { appearance3Derive(side, dark).mapValues { Color(it.value) } }
            val look = remember(derived, dark) {
                if (derived.isEmpty()) HermesLook.Default else HermesLook("p" + derived.hashCode().toUInt().toString(36), light = if (dark) emptyMap() else derived, dark = if (dark) derived else emptyMap())
            }
            hermesTheme(accentPalette, look)(if (dark) ColorScheme.Dark else ColorScheme.Light) { PreviewCard() }
            Text(stringResource(Res.string.a3_palette_tap), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            Appearance3Tokens.editable.forEach { token ->
                val own = side[token]?.let { Color(it) }
                val shown = own ?: base[token] ?: Color.Transparent
                val groundRgb = (side[Appearance3Tokens.BACKGROUND] ?: base[Appearance3Tokens.BACKGROUND]?.toRgb())
                val low = token in Appearance3Tokens.foregrounds && groundRgb != null && appearance3Contrast(shown.toRgb() and 0xFFFFFF, groundRgb and 0xFFFFFF) < 4.5
                TokenRow(stringResource(TOKEN_LABELS.getValue(token)), shown, own != null, low) { editing = token }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    stringResource(Res.string.a3_palette_reset),
                    onClick = { onUpdate { it.copy(appearance3 = it.appearance3.copy(paletteLight = emptyMap(), paletteDark = emptyMap(), paletteSource = "")) } },
                    variant = ButtonVariant.Ghost,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.RotateCcw,
                )
                Button(
                    stringResource(Res.string.a3_vscode_open),
                    onClick = { vscode = true },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Store,
                )
            }
            Text(stringResource(Res.string.a3_palette_desktop), style = Theme[typography][body], color = Theme[colors][textColor])
            Text(stringResource(Res.string.a3_palette_desktop_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                appearance3DesktopThemes.forEach { theme ->
                    Chip(theme.label, selected = a3.paletteSource == "Hermes Desktop · ${theme.label}", onClick = {
                        onUpdate {
                            it.copy(
                                appearance3 = it.appearance3.copy(
                                    customPalette = true,
                                    paletteLight = appearance3DesktopThemePalette(theme, dark = false),
                                    paletteDark = appearance3DesktopThemePalette(theme, dark = true),
                                    paletteSource = "Hermes Desktop · ${theme.label}",
                                ),
                            )
                        }
                    })
                }
            }
            Text(stringResource(Res.string.a3_saved), style = Theme[typography][body], color = Theme[colors][textColor])
            Text(stringResource(Res.string.a3_saved_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            a3.savedThemes.forEach { saved ->
                SavedRow(
                    saved,
                    onApply = { onUpdate { it.withAppearance3Theme(saved) } },
                    onRename = { naming = saved },
                    onDelete = { deleting = saved },
                )
            }
            Button(
                stringResource(Res.string.a3_saved_save),
                onClick = { savingNew = true },
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Save,
            )
        }
    }
    // One colour by its hex.
    editing?.let { token ->
        HexDialog(
            title = stringResource(TOKEN_LABELS.getValue(token)),
            initial = side[token]?.let { appearance3Hex(it) } ?: base[token]?.let { appearance3Hex(it.toRgb()) }.orEmpty(),
            canReset = token in side,
            onDismiss = { editing = null },
            onPick = { hex -> editing = null; setSide { it + (token to hex) } },
            onReset = { editing = null; setSide { it - token } },
        )
    }
    NameDialog(
        visible = savingNew || naming != null,
        title = stringResource(if (naming != null) Res.string.a3_saved_rename else Res.string.a3_saved_save),
        initial = naming?.name ?: "",
        onDismiss = { savingNew = false; naming = null },
        onName = { name ->
            val renamed = naming
            savingNew = false
            naming = null
            onUpdate { now ->
                val list = now.appearance3.savedThemes
                val next = if (renamed != null) list.map { if (it.id == renamed.id) it.copy(name = name) else it }
                else listOf(now.appearance3Snapshot("t" + Random.nextLong().toULong().toString(36), name)) + list
                now.copy(appearance3 = now.appearance3.copy(savedThemes = next))
            }
        },
    )
    deleting?.let { saved ->
        Dialog(
            visible = true,
            onDismissRequest = { deleting = null },
            title = stringResource(Res.string.a3_saved_delete_title, saved.name),
            message = stringResource(Res.string.a3_saved_delete_detail),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { deleting = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.a3_saved_delete), onClick = {
                    deleting = null
                    onUpdate { now -> now.copy(appearance3 = now.appearance3.copy(savedThemes = now.appearance3.savedThemes.filterNot { it.id == saved.id })) }
                }, variant = ButtonVariant.Danger)
            },
        )
    }
    Appearance3VsCodeSheet(visible = vscode, settings = settings, onUpdate = onUpdate, onDismiss = { vscode = false })
}

private fun Color.toRgb(): Int = (((red * 255 + 0.5f).toInt() shl 16) or ((green * 255 + 0.5f).toInt() shl 8) or (blue * 255 + 0.5f).toInt())

/** A small chat in the edited colours: a card with text, a muted line, the user's bubble and an accent button. */
@Composable
private fun PreviewCard() {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Theme[colors][background]).border(1.dp, Theme[colors][stroke], shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Theme[colors][surface]).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(stringResource(Res.string.a3_preview_reply), style = Theme[typography][body], color = Theme[colors][textColor])
            Text(stringResource(Res.string.a3_preview_muted), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            Text(stringResource(Res.string.a3_preview_link), style = Theme[typography][bodySmall], color = Theme[colors][accentText])
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                stringResource(Res.string.a3_preview_bubble),
                style = Theme[typography][body],
                color = Theme[colors][onUserBubble],
                modifier = Modifier.clip(shape).background(Theme[colors][userBubble]).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.a3_preview_button),
                style = Theme[typography][caption],
                color = Theme[colors][onAccent],
                modifier = Modifier.clip(CircleShape).background(Theme[colors][accent]).padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Text(stringResource(Res.string.a3_preview_error), style = Theme[typography][caption], color = Theme[colors][danger])
            Box(Modifier.weight(1f).height(1.dp).background(Theme[colors][stroke]))
            Box(Modifier.size(14.dp).clip(CircleShape).background(Theme[colors][surface2]))
        }
    }
}

@Composable
private fun TokenRow(name: String, shown: Color, own: Boolean, lowContrast: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Row(
        Modifier.fillMaxWidth().clip(shape).handCursor().clickable(onClick = onClick).padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(shape).background(shown).border(1.dp, Theme[colors][stroke], shape))
        Column(Modifier.weight(1f)) {
            Text(name, style = Theme[typography][body], color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (lowContrast) Text(stringResource(Res.string.a3_palette_low_contrast), style = Theme[typography][caption], color = Theme[colors][danger])
        }
        Text(
            appearance3Hex(shown.toRgb()) + if (own) "" else " · " + stringResource(Res.string.a3_palette_theme_value),
            style = Theme[typography][caption],
            color = Theme[colors][if (own) textColor else textTertiary],
        )
    }
}

@Composable
private fun SavedRow(saved: Appearance3SavedTheme, onApply: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val mode = when (saved.theme) {
        ThemeMode.System -> stringResource(Res.string.settings_theme_system)
        ThemeMode.Light -> stringResource(Res.string.settings_theme_light)
        ThemeMode.Dark -> stringResource(Res.string.settings_theme_dark)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(saved.name, style = Theme[typography][body], color = Theme[colors][textColor], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(mode, saved.accent, saved.paletteSource.takeIf { it.isNotBlank() }).joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(stringResource(Res.string.a3_saved_apply), onClick = onApply, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Check)
        IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.a3_saved_rename_named, saved.name), onClick = onRename)
        IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.a3_saved_delete_named, saved.name), onClick = onDelete)
    }
}

@Composable
private fun HexDialog(title: String, initial: String, canReset: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit, onReset: () -> Unit) {
    val field = rememberTextFieldState(initial)
    var typed by remember { mutableStateOf(initial) }
    LaunchedEffect(field) { androidx.compose.runtime.snapshotFlow { field.text.toString() }.collect { typed = it } }
    val parsed = appearance3ParseHex(typed.trim())?.takeIf { typed.trim().removePrefix("#").length == 6 }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = title,
        actions = {
            if (canReset) Button(stringResource(Res.string.a3_palette_reset_one), onClick = onReset, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.a3_palette_apply), onClick = { parsed?.let { onPick(appearance3Hex(it)) } }, enabled = parsed != null)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val shape = RoundedCornerShape(Theme[radii][radiusSmall])
            Box(Modifier.fillMaxWidth().height(40.dp).clip(shape).background(parsed?.let { Color(0xFF000000 or it.toLong()) } ?: Color.Transparent).border(1.dp, Theme[colors][stroke], shape))
            TextField(state = field, label = stringResource(Res.string.a3_palette_hex), error = if (parsed == null && typed.isNotBlank()) stringResource(Res.string.a3_palette_hex_invalid) else null)
        }
    }
}

@Composable
private fun NameDialog(visible: Boolean, title: String, initial: String, onDismiss: () -> Unit, onName: (String) -> Unit) {
    if (!visible) return
    val field = rememberTextFieldState(initial)
    LaunchedEffect(initial) { field.setTextAndPlaceCursorAtEnd(initial) }
    var typed by remember { mutableStateOf(initial) }
    LaunchedEffect(field) { androidx.compose.runtime.snapshotFlow { field.text.toString() }.collect { typed = it } }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = title,
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.a3_saved_name_ok), onClick = { onName(typed.trim().take(60)) }, enabled = typed.isNotBlank())
        },
    ) {
        TextField(state = field, label = stringResource(Res.string.a3_saved_name), autofocus = true)
    }
}
