package dev.hermeskotlin.ui.look4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.appearance3.Appearance3Tokens
import dev.hermeskotlin.core.look4.*
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Field
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal val LocalLook4Dark = staticCompositionLocalOf { true }
internal val LocalLook4ThemeStore = staticCompositionLocalOf<SettingsStore?> { null }

private val paletteRenderer = ReplyFenceRenderer { fence ->
    if (fence.streaming) return@ReplyFenceRenderer null
    val spec = look4ParseThemeFence(fence.language, fence.code) ?: return@ReplyFenceRenderer null
    { Look4ReplyPalette(spec) }
}

@Composable
internal fun rememberLook4FenceRenderers(renderers: List<ReplyFenceRenderer>): List<ReplyFenceRenderer> =
    remember(renderers) { listOf(paletteRenderer) + renderers }

@Composable
private fun Look4ReplyPalette(spec: Look4ThemeSpec) {
    val store = LocalLook4ThemeStore.current
    val settings = LocalAppSettings.current
    val active = remember(settings.appearance3, spec) { settings.showsLook4Theme(spec) }
    val paper = settings.eInk4.enabled
    Look4PaletteCard(
        spec = spec,
        eInk = paper,
        dark = LocalLook4Dark.current,
        applied = active,
        onApply = if (store != null && !active && !paper) ({ store.update { it.withLook4Theme(spec) } }) else null,
        onUndo = if (store != null && active && settings.look4.undo != null && !paper) ({
            store.update { if (it.showsLook4Theme(spec)) it.undoLook4Theme() ?: it else it }
        }) else null,
    )
}

@Composable
internal fun Look4PaletteCard(
    spec: Look4ThemeSpec,
    eInk: Boolean,
    dark: Boolean,
    applied: Boolean,
    onApply: (() -> Unit)?,
    onUndo: (() -> Unit)?,
) {
    val preview = remember(spec, dark) { look4PreviewColors(spec, dark) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val inner = RoundedCornerShape(Theme[radii][radiusSmall])
    DisableSelection {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
                .background(Theme[colors][surface]).border(1.dp, Theme[colors][strokeStrong], shape).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(spec.name, style = Theme[typography][body], color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!eInk) {
                fun swatch(token: String) = Color(preview.getValue(token))
                Column(
                    Modifier.fillMaxWidth().clip(inner).background(swatch(Appearance3Tokens.BACKGROUND))
                        .border(1.dp, swatch(Appearance3Tokens.STROKE), inner).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(Res.string.look4_preview), style = Theme[typography][bodySmall], color = swatch(Appearance3Tokens.TEXT))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (role in listOf(Appearance3Tokens.SURFACE, Appearance3Tokens.USER_BUBBLE, Appearance3Tokens.ACCENT)) {
                            Box(Modifier.size(width = 28.dp, height = 14.dp).background(swatch(role), inner)
                                .border(1.dp, lerp(swatch(role), swatch(Appearance3Tokens.TEXT), 0.60f), inner))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(when {
                        eInk -> Res.string.look4_schedule_eink
                        applied -> Res.string.look4_applied
                        else -> Res.string.look4_palette_label
                    }),
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
                if (onUndo != null) Button(stringResource(Res.string.look4_undo), onClick = onUndo, size = ButtonSize.Small, variant = ButtonVariant.Outline)
                if (onApply != null) Button(stringResource(Res.string.common_apply), onClick = onApply, size = ButtonSize.Small)
            }
        }
    }
}

@Composable
internal fun Look4ThemeRequestRow() {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val prompt = stringResource(Res.string.look4_request)
    Field(stringResource(Res.string.look4_request_title), detail = stringResource(Res.string.look4_request_detail)) {
        Button(stringResource(Res.string.app_copy), onClick = {
            scope.launch { clipboard.setClipEntry(plainTextClipEntry(prompt)) }
        }, variant = ButtonVariant.Outline, size = ButtonSize.Small)
    }
}
