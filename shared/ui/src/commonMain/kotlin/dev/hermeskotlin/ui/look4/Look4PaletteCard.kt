package dev.hermeskotlin.ui.look4

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paintbrush
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Undo2
import com.composeunstyled.UnstyledIcon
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

/**
 * A theme Hermes sent, as a card: its name over "Theme from Hermes" and whether it's the one showing, then the palette in
 * use on its own background (a reply, your bubble, a button and a link) with its roles named under big swatches, and
 * Apply or Undo with a 48 dp touch target.
 */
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
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    DisableSelection {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).glass(shape).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(Theme[colors][accentSoft], CircleShape), contentAlignment = Alignment.Center) {
                    UnstyledIcon(Lucide.Palette, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(spec.name, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp), color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(if (eInk) Res.string.look4_schedule_eink else Res.string.look4_palette_label),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                    )
                }
                if (applied) Look4AppliedChip()
            }
            if (!eInk) Look4PaletteInUse(preview)
            if (onUndo != null || onApply != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                    if (onUndo != null) {
                        Button(stringResource(Res.string.look4_undo), onClick = onUndo, variant = ButtonVariant.Outline,
                            leadingIcon = Lucide.Undo2, modifier = Modifier.heightIn(min = Look4ButtonHeight))
                    }
                    if (onApply != null) {
                        Button(stringResource(Res.string.common_apply), onClick = onApply, variant = ButtonVariant.Primary,
                            leadingIcon = Lucide.Paintbrush, modifier = Modifier.heightIn(min = Look4ButtonHeight))
                    }
                }
            }
        }
    }
}

/** A thumb's height for the card's buttons. */
private val Look4ButtonHeight = 48.dp

/** "Applied": a tick on the success tint, readable on any card. */
@Composable
private fun Look4AppliedChip() {
    Row(
        // A filled badge, no outline: a state, not a button.
        Modifier.background(Theme[colors][successSoft], CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][success], modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.look4_applied), style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][success])
    }
}

/** The palette drawn in its own colours, as a chat would look, and its roles named under swatches. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Look4PaletteInUse(preview: Map<String, Int>) {
    fun swatch(token: String) = Color(preview.getValue(token))
    val t = Appearance3Tokens
    val inner = RoundedCornerShape(Theme[radii][radiusMedium])
    val bubble = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(inner).background(swatch(t.BACKGROUND))
                .border(1.dp, Theme[colors][strokeStrong], inner).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                Modifier.fillMaxWidth(0.82f).background(swatch(t.SURFACE_2), bubble).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(stringResource(Res.string.p6_look_reply), style = Theme[typography][bodySmall], color = swatch(t.TEXT))
                Text(stringResource(Res.string.p6_look_muted), style = Theme[typography][caption], color = swatch(t.TEXT_TERTIARY))
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Text(
                    stringResource(Res.string.p6_look_mine),
                    style = Theme[typography][bodySmall],
                    color = swatch(t.ON_USER_BUBBLE),
                    modifier = Modifier.background(swatch(t.USER_BUBBLE), bubble).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.p6_look_button),
                    style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
                    color = swatch(t.ON_ACCENT),
                    modifier = Modifier.background(swatch(t.ACCENT), CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
                )
                Text(stringResource(Res.string.p6_look_link), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = swatch(t.ACCENT_TEXT))
            }
        }
        val roles = listOf(
            t.BACKGROUND to Res.string.p6_look_role_background,
            t.SURFACE_2 to Res.string.p6_look_role_surface,
            t.TEXT to Res.string.p6_look_role_text,
            t.ACCENT to Res.string.p6_look_role_accent,
            t.USER_BUBBLE to Res.string.p6_look_role_bubble,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 3,
        ) {
            for ((role, words) in roles) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).background(swatch(role), CircleShape).border(1.5.dp, Theme[colors][textSecondary].fade(0.8f), CircleShape))
                    Text(stringResource(words), style = Theme[typography][caption], color = Theme[colors][text], maxLines = 2)
                }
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
        }, variant = ButtonVariant.Outline, leadingIcon = Lucide.Copy, modifier = Modifier.heightIn(min = Look4ButtonHeight))
    }
}
