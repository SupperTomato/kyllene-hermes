package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Lucide
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentGlow
import dev.hermeskotlin.designsystem.accentHigh
import dev.hermeskotlin.designsystem.accentLow
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.highlight
import dev.hermeskotlin.designsystem.lift
import dev.hermeskotlin.designsystem.navGlass
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.rememberHoverIndication
import dev.hermeskotlin.designsystem.sidebar
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.textTertiary

/**
 * One place in a [FloatingDock]: its [icon], the [label] screen readers say, whether it is the [selected] one, whether
 * something new waits there ([unread]: a gold dot), and what a tap does.
 */
@Immutable
class DockItem(
    val icon: ImageVector,
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val unread: Boolean = false,
)

/** How far above the screen's bottom edge (after the system bar's inset) the dock floats. */
val FloatingDockBottomGap = 22.dp

/**
 * Luna's floating bar: a glass pill with the app's places ([items], 52×46 each; the selected one on an accent pill with
 * its glyph in the accent's text colour, an unread dot where something waits) and the Talk button in the middle, a
 * 60dp gold sphere with a wave glyph that glows ([onTalk], said as [talkLabel]). [talkAt] is how many items come
 * before it (the middle by default).
 *
 * The caller places it: centred at the bottom, [FloatingDockBottomGap] above the navigation bar's inset, with the
 * screen's content scrolling under it (leave ~100dp at the end of a list). The shell part wires it up.
 */
@Composable
fun FloatingDock(
    items: List<DockItem>,
    onTalk: () -> Unit,
    talkLabel: String,
    modifier: Modifier = Modifier,
    talkIcon: ImageVector = Lucide.AudioLines,
    talkAt: Int = items.size / 2,
) {
    val shape = CircleShape
    val edge = Theme[colors][highlight]
    Box(modifier) {
        // Clip only the glass frame. The raised Talk button and its glow draw over the frame.
        Box(
            Modifier.matchParentSize()
                .padding(top = TALK_RISE)
                .outerShadow(shape, Shadow(radius = 34.dp, color = Theme[colors][lift], offset = DpOffset(0.dp, 12.dp)))
                .clip(shape)
                .background(Theme[colors][navGlass], shape)
                .border(1.dp, Theme[colors][stroke], shape)
                .drawBehind {
                    drawLine(edge, Offset(size.height / 2, 0.5f), Offset(size.width - size.height / 2, 0.5f), strokeWidth = 1.dp.toPx())
                },
        )
        Row(
            Modifier.height(DOCK_HEIGHT + TALK_RISE).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val talk = Modifier.align(Alignment.Top).padding(horizontal = 6.dp)
            items.forEachIndexed { i, item ->
                if (i == talkAt) TalkMoonButton(onTalk, talkLabel, talkIcon, talk)
                DockPlace(item)
            }
            if (talkAt >= items.size) TalkMoonButton(onTalk, talkLabel, talkIcon, talk)
        }
    }
}

@Composable
private fun DockPlace(item: DockItem) {
    val pill = RoundedCornerShape(23.dp)
    val glyph = if (item.selected) Theme[colors][accentText] else Theme[colors][textTertiary]
    val interaction = remember { MutableInteractionSource() }
    val dot = Theme[colors][accent]
    val ring = Theme[colors][sidebar]
    Box(
        Modifier
            .padding(top = TALK_RISE)
            .size(52.dp, 46.dp)
            .clip(pill)
            .background(if (item.selected) Theme[colors][accentSoft] else androidx.compose.ui.graphics.Color.Transparent, pill)
            .handCursor()
            .clickable(interaction, rememberHoverIndication(glyph, pill), role = Role.Tab, onClick = item.onClick)
            .semantics {
                selected = item.selected
                contentDescription = item.label
            }
            .drawBehind {
                if (item.unread) {
                    val at = Offset(size.width - 14.dp.toPx() - 3.5.dp.toPx(), 11.dp.toPx() + 3.5.dp.toPx())
                    drawCircle(ring, radius = 5.5.dp.toPx(), center = at)
                    drawCircle(dot, radius = 3.5.dp.toPx(), center = at)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        UnstyledIcon(item.icon, contentDescription = null, tint = glyph, modifier = Modifier.size(22.dp))
    }
}

/**
 * The gold Talk sphere (the dock's middle, also usable alone, e.g. as a composer's send orb at a smaller [size]): a
 * radial gold from the accent's highlight at the top left to its shadow, a soft glow under it, and [icon] in the text
 * colour on the accent. [label] is what screen readers say.
 */
@Composable
fun TalkMoonButton(
    onClick: () -> Unit,
    label: String,
    icon: ImageVector = Lucide.AudioLines,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 60.dp,
) {
    val high = Theme[colors][accentHigh]
    val mid = Theme[colors][accent]
    val low = Theme[colors][accentLow]
    val on = Theme[colors][onAccent]
    val glow = Theme[colors][accentGlow]
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(size)
            .then(if (LocalGlow.current) Modifier.dropShadow(CircleShape, Shadow(radius = size * 0.43f, color = glow, offset = DpOffset(0.dp, size * 0.13f))) else Modifier)
            .clip(CircleShape)
            .drawBehind {
                val r = this.size.minDimension / 2
                drawCircle(
                    Brush.radialGradient(
                        0f to high, 0.52f to mid, 1f to low,
                        center = Offset(this.size.width * 0.34f, this.size.height * 0.28f), radius = r * 2 * 0.86f,
                    ),
                )
                // The sphere's shaded underside.
                drawCircle(Brush.verticalGradient(0.7f to low.copy(alpha = 0f), 1f to low.copy(alpha = 0.45f)))
            }
            .handCursor()
            .clickable(interaction, rememberHoverIndication(on, CircleShape), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = on, modifier = Modifier.size(size * 0.42f))
    }
}

private val DOCK_HEIGHT = 60.dp
private val TALK_RISE = 14.dp
