package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.BookOpen
import dev.hermeskotlin.ui.resources.port_reading_mode
import dev.hermeskotlin.ui.resources.port_reading_mode_detail
import com.composables.icons.lucide.Smartphone
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.port_cover_compact
import dev.hermeskotlin.ui.resources.port_cover_compact_detail
import dev.hermeskotlin.core.settings.AppMarkStore
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.ui.LocalAppMarkPicture
import dev.hermeskotlin.ui.LocalAppMarkStore
import dev.hermeskotlin.ui.bots.rememberBotPhotoPicker
import dev.hermeskotlin.ui.chat.AppMark
import dev.hermeskotlin.ui.resources.common_change
import dev.hermeskotlin.ui.resources.common_choose_photo
import dev.hermeskotlin.ui.resources.common_remove
import dev.hermeskotlin.ui.resources.port_app_mark
import dev.hermeskotlin.ui.resources.port_app_mark_detail
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Pipette
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.DarkStyle
import dev.hermeskotlin.designsystem.accentHex
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.Tooltip
import dev.hermeskotlin.designsystem.parseAccentHex
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.SYSTEM_ACCENT_SETTING
import dev.hermeskotlin.ui.platformSystemAccent
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.common_cancel
import dev.hermeskotlin.ui.resources.port_accent_custom
import dev.hermeskotlin.ui.resources.port_accent_custom_apply
import dev.hermeskotlin.ui.resources.port_accent_custom_detail
import dev.hermeskotlin.ui.resources.port_accent_custom_title
import dev.hermeskotlin.ui.resources.port_accent_hex
import dev.hermeskotlin.ui.resources.port_accent_hue
import dev.hermeskotlin.ui.resources.port_accent_saturation
import dev.hermeskotlin.ui.resources.port_accent_brightness
import dev.hermeskotlin.ui.resources.port_accent_system
import dev.hermeskotlin.ui.resources.port_accent_system_detail
import dev.hermeskotlin.ui.resources.port_accent_system_none
import dev.hermeskotlin.ui.resources.port_dark_style
import dev.hermeskotlin.ui.resources.port_dark_style_detail
import dev.hermeskotlin.ui.resources.port_dark_style_graphite
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Appearance rows beside the accent presets: the system's accent, a custom colour picked by hue, saturation and
 * brightness, and the dark theme's style. Called from Settings › Appearance right under the accent swatches.
 */
@Composable
internal fun PortAppearanceRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val system = platformSystemAccent()
    var picking by remember { mutableStateOf(false) }
    val customColor = parseAccentHex(settings.accent)
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port_accent_system),
        detail = stringResource(if (system != null) Res.string.port_accent_system_detail else Res.string.port_accent_system_none),
        checked = settings.accent == SYSTEM_ACCENT_SETTING,
        enabled = system != null || settings.accent == SYSTEM_ACCENT_SETTING,
        onCheckedChange = { on -> onUpdate { it.copy(accent = if (on) SYSTEM_ACCENT_SETTING else AccentPalette.Blue.name) } },
        icon = Lucide.Palette,
    )
    Divider()
    PortField(stringResource(Res.string.port_accent_custom), stringResource(Res.string.port_accent_custom_detail)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (customColor != null) {
                Box(Modifier.size(30.dp).background(customColor, CircleShape).border(2.dp, Theme[colors][strokeStrong], CircleShape))
                Text(accentHex(customColor), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            Button(
                stringResource(Res.string.port_accent_custom),
                onClick = { picking = true },
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.Pipette,
            )
        }
    }
    Divider()
    PortField(stringResource(Res.string.port_dark_style), stringResource(Res.string.port_dark_style_detail)) {
        DarkStylePicker(DarkStyle.of(settings.darkStyle), rememberAppAccentForSwatch(settings.accent, system)) { style ->
            onUpdate { it.copy(darkStyle = style.key) }
        }
    }
    if (LocalAppMarkStore.current != null) {
        Divider()
        PortAppMarkRow()
    }
    if (!isDesktop) {
        Divider()
        SwitchRow(
            title = stringResource(Res.string.port_cover_compact),
            detail = stringResource(Res.string.port_cover_compact_detail),
            checked = settings.compactCoverScreen,
            onCheckedChange = { on -> onUpdate { it.copy(compactCoverScreen = on) } },
            icon = Lucide.Smartphone,
        )
    }
    CustomAccentDialog(
        visible = picking,
        initial = customColor ?: system ?: AccentPalette.named(settings.accent).light.accent,
        onDismiss = { picking = false },
        onPick = { color ->
            picking = false
            onUpdate { it.copy(accent = accentHex(color)) }
        },
    )
}

@Composable
private fun rememberAppAccentForSwatch(accent: String, system: Color?): AccentPalette =
    remember(accent, system) { dev.hermeskotlin.ui.appAccentPalette(accent, system) }

/** A label with its control underneath, as Settings' own fields. */
@Composable
private fun PortField(title: String, detail: String?, control: @Composable () -> Unit) {
    if (!settingShown(title, detail)) return
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body], color = Theme[colors][textColor])
            if (detail != null) Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        control()
    }
}

/** One swatch per dark style: its ground, with its accent (its own, or the picked one) as a dot in the middle. */
@Composable
private fun DarkStylePicker(selected: DarkStyle, palette: AccentPalette, onSelect: (DarkStyle) -> Unit) {
    val graphite = stringResource(Res.string.port_dark_style_graphite)
    FlowRow(Modifier.selectableGroup()) {
        DarkStyle.entries.forEach { style ->
            val isSelected = style == selected
            val name = if (style == DarkStyle.Graphite) graphite else style.name
            val accentDot = style.accentFor(palette)
            Tooltip(name) {
                Box(
                    Modifier
                        .size(MinTouchTarget)
                        .clip(CircleShape)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(style) })
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .border(2.dp, if (isSelected) accentDot else Color.Transparent, CircleShape)
                            .padding(4.dp)
                            .background(style.ground, CircleShape)
                            .border(1.dp, Theme[colors][stroke], CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(10.dp).background(accentDot, CircleShape))
                    }
                }
            }
        }
    }
}

/** Picks any colour by hue, saturation and brightness, or by its `#RRGGBB`, with a preview of the accent. */
@Composable
internal fun CustomAccentDialog(visible: Boolean, initial: Color, onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    val start = remember(visible, initial) { colorToHsv(initial) }
    var hue by remember(visible, initial) { mutableFloatStateOf(start[0]) }
    var saturation by remember(visible, initial) { mutableFloatStateOf(start[1]) }
    var brightness by remember(visible, initial) { mutableFloatStateOf(start[2]) }
    val color = Color.hsv(hue, saturation, brightness)
    val hex = rememberTextFieldState(accentHex(initial))
    // The hex field follows the sliders, and a whole hex typed in moves them.
    LaunchedEffect(color) {
        val typed = parseAccentHex(hex.text.toString())
        if (typed == null || !sameAccentColor(typed, color)) hex.setTextAndPlaceCursorAtEnd(accentHex(color))
    }
    LaunchedEffect(hex) {
        snapshotFlow { hex.text.toString() }.collect { typed ->
            val parsed = parseAccentHex(typed) ?: return@collect
            if (sameAccentColor(parsed, Color.hsv(hue, saturation, brightness))) return@collect
            val hsv = colorToHsv(parsed)
            hue = hsv[0]; saturation = hsv[1]; brightness = hsv[2]
        }
    }
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.port_accent_custom_title),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.port_accent_custom_apply), onClick = { onPick(color) })
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])).background(color),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    accentHex(color),
                    style = Theme[typography][body],
                    color = if (color.luminance() > 0.45f) Color(0xFF0A0A0C) else Color.White,
                )
            }
            val hues = remember { List(7) { Color.hsv(it * 60f % 360f, 1f, 1f) } }
            GradientSlider(stringResource(Res.string.port_accent_hue), hue / 360f, Brush.horizontalGradient(hues)) { hue = (it * 360f).coerceIn(0f, 359.9f) }
            GradientSlider(
                stringResource(Res.string.port_accent_saturation), saturation,
                Brush.horizontalGradient(listOf(Color.hsv(hue, 0f, brightness), Color.hsv(hue, 1f, brightness))),
            ) { saturation = it }
            GradientSlider(
                stringResource(Res.string.port_accent_brightness), brightness,
                Brush.horizontalGradient(listOf(Color.Black, Color.hsv(hue, saturation, 1f))),
            ) { brightness = it }
            TextField(state = hex, label = stringResource(Res.string.port_accent_hex))
        }
    }
}

/** A labelled track drawn with [brush] and a ring at [value] (0..1); tap or drag to move it; screen readers adjust it. */
@Composable
private fun GradientSlider(label: String, value: Float, brush: Brush, onChange: (Float) -> Unit) {
    val ring = Theme[colors][background]
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f, steps = 99)
                    setProgress { target -> onChange(target.coerceIn(0f, 1f)); true }
                }
                .pointerInput(Unit) { detectTapGestures { onChange((it.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ -> onChange((change.position.x / size.width).coerceIn(0f, 1f)) }
                },
        ) {
            val track = size.height * 0.5f
            drawRoundRect(brush, topLeft = Offset(0f, (size.height - track) / 2), size = androidx.compose.ui.geometry.Size(size.width, track),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(track / 2))
            val x = value.coerceIn(0f, 1f) * size.width
            drawCircle(ring, radius = size.height / 2.4f, center = Offset(x, size.height / 2), style = Stroke(width = 4.dp.toPx()))
            drawCircle(Color.White, radius = size.height / 2.4f, center = Offset(x, size.height / 2), style = Stroke(width = 2.dp.toPx()))
        }
    }
}

/** `[hue 0..360, saturation 0..1, value 0..1]` of [color]. */
internal fun colorToHsv(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val saturation = if (max == 0f) 0f else delta / max
    return floatArrayOf(hue, saturation, max)
}

/** Whether two colours are the same to the eight bits a hex keeps. */
internal fun sameAccentColor(a: Color, b: Color): Boolean =
    listOf(a.red - b.red, a.green - b.green, a.blue - b.blue).all { abs(it * 255).roundToInt() == 0 }

/** The app mark on an empty chat: the summit, or a square picture of the user's own, kept on this device. */
@Composable
private fun PortAppMarkRow() {
    val store: AppMarkStore = LocalAppMarkStore.current ?: return
    val picture = store.picture.collectAsStateWithLifecycle().value?.image
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberBotPhotoPicker(onPicked = { error = null; store.set(it) }, onError = { error = it })
    PortField(stringResource(Res.string.port_app_mark), stringResource(Res.string.port_app_mark_detail)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalAppMarkPicture provides picture) { AppMark(40.dp, glow = false) }
            Button(
                stringResource(if (picture != null) Res.string.common_change else Res.string.common_choose_photo),
                onClick = pick,
                variant = ButtonVariant.Secondary,
                leadingIcon = Lucide.Image,
            )
            if (picture != null) Button(stringResource(Res.string.common_remove), onClick = store::clear, variant = ButtonVariant.Ghost)
        }
        error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
    }
}

/** Settings › Chat › Reading mode, first in the section, with its rule under it. */
@Composable
internal fun PortReadingModeRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    SwitchRow(
        title = stringResource(Res.string.port_reading_mode),
        detail = stringResource(Res.string.port_reading_mode_detail),
        checked = settings.readingMode,
        onCheckedChange = { on -> onUpdate { it.copy(readingMode = on) } },
        icon = Lucide.BookOpen,
    )
    Divider()
}
