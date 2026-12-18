package dev.hermeskotlin.ui.replycards

import dev.hermeskotlin.designsystem.fade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Code
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.CopyButton
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.ReplyCardsCodeBlock
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The frame every card drawn from a fence sits in: a header with its icon and title, a switch to the block's source
 * and back, Copy (the source), and optionally full screen; the drawing under it. The source is one tap away always.
 */
@Composable
internal fun FenceCardFrame(
    title: String,
    icon: ImageVector,
    source: String,
    language: String?,
    style: TextStyle,
    fullScreen: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var showSource by rememberSaveable(source) { mutableStateOf(false) }
    var big by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .border(1.dp, Theme[colors][stroke], shape),
    ) {
        DisableSelection {
            Row(
                Modifier.fillMaxWidth().background(Theme[colors][surface2].fade(0.5f)).padding(start = ReplyCardPadding, end = 0.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                Text(
                    title,
                    style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][textSecondary],
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (fullScreen != null && !showSource) {
                    IconButton(Lucide.Maximize2, contentDescription = stringResource(Res.string.rcards_full_screen), onClick = { big = true },
                        tint = Theme[colors][textSecondary], iconSize = 18.dp)
                }
                IconButton(
                    if (showSource) Lucide.Eye else Lucide.Code,
                    contentDescription = stringResource(if (showSource) Res.string.rcards_show_drawing else Res.string.rcards_show_source),
                    onClick = { showSource = !showSource },
                    // Full 48dp targets with an 18dp glyph, as every header action has (IconButton's own size).
                    tint = Theme[colors][textSecondary], iconSize = 18.dp,
                )
                CopyButton(source)
            }
        }
        if (showSource) {
            Box(Modifier.padding(horizontal = 6.dp)) { ReplyCardsCodeBlock(source, language, style) }
        } else {
            Box(Modifier.fillMaxWidth().padding(ReplyCardPadding)) { content() }
        }
    }
    if (fullScreen != null && big) {
        Dialog(
            visible = true,
            onDismissRequest = { big = false },
            title = title,
            actions = { Button(stringResource(Res.string.rcards_close), onClick = { big = false }, variant = ButtonVariant.Ghost) },
        ) {
            ZoomBox(Modifier.fillMaxWidth().height(420.dp)) { fullScreen() }
        }
    }
}

/** Pinch (or a wheel with Ctrl on the desktop's touchpad) to zoom, drag to move. */
@Composable
internal fun ZoomBox(modifier: Modifier, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .clip(RoundedCornerShape(Theme[radii][radiusSmall]))
            .background(Theme[colors][background])
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(0.5f, 5f)
                    offset += pan
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)) { content() }
    }
}
