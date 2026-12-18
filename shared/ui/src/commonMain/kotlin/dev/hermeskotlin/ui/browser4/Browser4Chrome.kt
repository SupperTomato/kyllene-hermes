package dev.hermeskotlin.ui.browser4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*

/*
 * The browser pane's own pieces of chrome (polish7): the grip on the docked pane's edge, the live cue, and the pane's
 * tonal action. Looks only; what they do is the caller's.
 */

/** The pane's outer margin: the chat's own gutter on a phone, so the bar's edge lines up with the messages. */
internal val Browser4Gutter = 16.dp

/** One corner radius for the pane's header and its picture's frame. */
@Composable
internal fun browser4Shape() = RoundedCornerShape(Theme[radii][radiusLarge])

/** How wide the docked pane's edge is: a wider strip under a mouse, which drags it with the resize pointer. */
@Composable
internal fun browser4GripWidth(): Dp = 16.dp

/**
 * The docked pane: the pane, and over its start edge a strip with the dividing line and a grip across it. [edge] goes
 * over that strip (the drag handle where the pane can be resized; under a mouse it shows the resize pointer);
 * [resizable] false (a book fold keeps the pane to its page) draws the line without the grip. The strip lies over
 * the pane's own gutter, so the pane's margins stay even on both sides.
 */
@Composable
internal fun Browser4SideFrame(
    modifier: Modifier = Modifier,
    resizable: Boolean = true,
    edge: @Composable BoxScope.(Modifier) -> Unit = {},
    pane: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        Box(Modifier.fillMaxSize(), content = pane)
        val grip = browser4GripWidth()
        Box(Modifier.align(Alignment.CenterStart).width(grip).fillMaxHeight()) {
            Box(Modifier.align(Alignment.CenterStart).width(1.dp).fillMaxHeight().background(Theme[colors][stroke]))
            if (resizable) {
                // The grip: a short pill straddling the line, as a split view's handle shows.
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = (-2).dp).width(5.dp).height(40.dp).clip(CircleShape)
                        .background(Theme[colors][textSecondary].fade(0.75f)),
                )
            }
            edge(Modifier.width(grip).fillMaxHeight())
        }
    }
}

/** Live: a small green dot, the pane's own cue (Take over keeps the accent). */
@Composable
internal fun Browser4LiveDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).clip(CircleShape).background(Theme[colors][success]))
}

/**
 * What the page's frame says above it: view only until Take over, or in your hands ([inControl], in the accent, as the
 * accent border round the page is).
 */
@Composable
internal fun Browser4ModeLabel(words: String, icon: ImageVector, inControl: Boolean, modifier: Modifier = Modifier) {
    val tint = Theme[colors][if (inControl) accentText else textSecondary]
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
        Text(
            words,
            style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The pane's one action (Take over, Hand back, Dock): a flat pill in the accent, clearly the action without the
 * primary button's lit gold sphere and glow, a full touch target tall and padded evenly on both sides.
 */
@Composable
internal fun Browser4ActionButton(
    words: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val shape = CircleShape
    val live = enabled && !loading
    val ink = Theme[colors][onAccent]
    UnstyledButton(
        onClick = onClick,
        enabled = live,
        modifier = modifier
            .handCursor(live)
            .defaultMinSize(minHeight = if (LocalDesktopLayout.current) 32.dp else MinTouchTarget)
            .clip(shape)
            .background(Theme[colors][accent])
            .alpha(if (enabled) 1f else 0.5f),
        indication = rememberHoverIndication(ink, ring = ink, shape = shape),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            when {
                loading -> Spinner(Modifier.size(16.dp), color = ink)
                icon != null -> UnstyledIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
            }
            Text(
                words,
                style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A thin upright rule between a header's quiet buttons and its ✕, so the two don't read as a pair. */
@Composable
internal fun RowScope.Browser4ButtonRule() {
    Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(20.dp).background(Theme[colors][stroke]).align(Alignment.CenterVertically))
}

/**
 * Behind a pane over the top of the chat (the phone's sheet and bar, table-top's upright half): the sky carried on up
 * from the chat's. The ground is the sky's top colour, and the chat's own ground ([chatHeight] tall, as the chat screen
 * paints it) is laid just below, out of sight, so only its glows reach up into the pane, as they would if the sky went
 * on. Both sides of the join are then the same colour, with no step.
 */
@Composable
internal fun Browser4SheetBackdrop(chatHeight: Dp, modifier: Modifier = Modifier) {
    val sky = Theme[colors][skyGlow].alpha > 0f
    Box(modifier.clipToBounds().background(Theme[colors][if (sky) skyTop else background])) {
        Box(
            Modifier.fillMaxWidth()
                .layout { measurable, constraints ->
                    val tall = chatHeight.roundToPx().coerceAtLeast(1)
                    val placeable = measurable.measure(constraints.copy(minHeight = tall, maxHeight = tall))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, constraints.maxHeight) }
                }
                .background(Theme[colors][background])
                .halo(),
        )
    }
}
