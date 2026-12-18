package dev.hermeskotlin.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import dev.hermeskotlin.designsystem.accentStroke
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.fade
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.lift
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.textSecondary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.hermeskotlin.designsystem.LocalDesktopLayout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.rememberHoverIndication
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.thumb
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well

/**
 * Equal-width options in a recessed track (radius 14); the selected one sits on a thumb that is plainly the brightest
 * thing in the track: a firm accent tint with an accent hairline at Night, white with an accent hairline on a soft
 * shadow at Dawn, its label in the text colour and semibold, the others in the quieter secondary text. Each option is a
 * full-height touch target, with an optional [optionIcon] before its label.
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    optionLabel: (T) -> String,
    modifier: Modifier = Modifier,
    optionIcon: (T) -> ImageVector? = { null },
    /** A count beside the label, in mono, such as how many each tab holds. */
    optionBadge: (T) -> String? = { null },
    /** Off, the options are dimmed and say so to accessibility services, and a tap does nothing. */
    enabled: Boolean = true,
) {
    val track = Theme[colors][surface3]
    val night = Theme[colors][background].luminanceBelowHalf()
    val shadowColor = Theme[colors][lift]
    val badges = LocalDensity.current.fontScale <= 1.3f
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .height(IntrinsicSize.Min)
            // The track is drawn 3dp in from the touch area's top and bottom.
            .drawBehind {
                val inset = 3.dp.toPx()
                val h = size.height - inset * 2
                val corner = CornerRadius(minOf(14.dp.toPx(), h / 2))
                drawRoundRect(track, topLeft = Offset(0f, inset), size = Size(size.width, h), cornerRadius = corner)
            }
            .padding(horizontal = 3.dp)
            // Left and Right step to the next option on the desktop, as a radio group's arrows do.
            .then(
                if (LocalDesktopLayout.current && enabled) {
                    Modifier.onPreviewKeyEvent { event ->
                        val step = when {
                            event.type != KeyEventType.KeyDown -> 0
                            event.key == Key.DirectionRight -> 1
                            event.key == Key.DirectionLeft -> -1
                            else -> 0
                        }
                        val at = options.indexOf(selected)
                        val next = options.getOrNull(at + step)
                        (step != 0 && next != null).also { if (it) onSelect(next!!) }
                    }
                } else Modifier,
            )
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val interaction = remember { MutableInteractionSource() }
            // At Night the theme's own thumb (a faint accent tint) read dimmer than the options beside it.
            val fill by animateColorAsState(if (!isSelected) Color.Transparent else if (night) Theme[colors][accent].fade(SELECTED_NIGHT_FILL) else Theme[colors][thumb])
            val edge by animateColorAsState(if (!isSelected) Color.Transparent else Theme[colors][accent].fade(if (night) SELECTED_NIGHT_EDGE else SELECTED_DAWN_EDGE))
            val picked = Theme[colors][text]
            val content = (if (isSelected) picked else Theme[colors][textSecondary]).let { if (enabled) it else it.copy(alpha = it.alpha * 0.5f) }
            val thumbShape = RoundedCornerShape(11.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .handCursor(enabled && !isSelected)
                    .selectable(selected = isSelected, enabled = enabled, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = { onSelect(option) }),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(vertical = 6.dp, horizontal = 1.dp)
                        .then(if (isSelected && !night) Modifier.dropShadow(thumbShape, Shadow(radius = 3.dp, color = shadowColor, offset = DpOffset(0.dp, 1.dp))) else Modifier)
                        .clip(thumbShape)
                        .background(fill, thumbShape)
                        .border(1.dp, edge, thumbShape)
                        .indication(interaction, rememberHoverIndication(Theme[colors][text], thumbShape))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    optionIcon(option)?.let { UnstyledIcon(it, contentDescription = null, tint = content, modifier = Modifier.size(13.dp)) }
                    Text(
                        optionLabel(option),
                        style = Theme[typography][label].copy(fontSize = 13.sp, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium),
                        color = content,
                        // Large text wraps to a second line rather than cutting the label off; the track grows.
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // A large font leaves the label too little room beside it, and the count is extra.
                    optionBadge(option)?.takeIf { badges }?.let {
                        Text(
                            it,
                            style = Theme[typography][code].copy(fontSize = 11.sp),
                            color = if (isSelected) Theme[colors][textTertiary] else Theme[colors][textMuted],
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** How much of the accent the selected option's thumb is filled with at Night, and its hairline. */
private const val SELECTED_NIGHT_FILL = 0.28f
private const val SELECTED_NIGHT_EDGE = 0.75f
private const val SELECTED_DAWN_EDGE = 0.85f
