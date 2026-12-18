package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.AudioLines
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentGlow
import dev.hermeskotlin.designsystem.accentHigh
import dev.hermeskotlin.designsystem.accentLow
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.MoonOrb
import dev.hermeskotlin.designsystem.components.MoonOrbState
import dev.hermeskotlin.designsystem.components.ActionSheet
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.Skeleton
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.components.glow
import dev.hermeskotlin.designsystem.highlight
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.rememberHoverIndication
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import org.jetbrains.compose.resources.stringResource

/*
 * Luna's chat (the mockup's Chat phone): the pieces the chat screen draws that the design system has no component for.
 * Generic ones (the top fade, the gold send orb) could move into the design system later.
 */

/**
 * Fades what scrolls under the chat's top bar: clear up to most of the bar's height, then fully drawn a little below it,
 * so a message passing under the glass bar dissolves into the sky instead of being cut along a hard line. [inset] is the
 * bar's height; 0 draws everything as it is.
 */
internal fun Modifier.lunaChatTopFade(inset: Dp): Modifier = if (inset <= 0.dp) this else this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val end = inset.toPx() + LUNA_FADE_BELOW.toPx()
        val start = inset.toPx()
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = start, endY = end),
            blendMode = BlendMode.DstIn,
        )
    }

/** How far below the top bar the transcript is still fading in. */
private val LUNA_FADE_BELOW = 14.dp

/** The moon in the chat's top bar: tonight's phase at rest, the thinking arc while Hermes works. */
@Composable
internal fun LunaBarOrb(working: Boolean, modifier: Modifier = Modifier) {
    // The arc circles outside the moon: the box leaves it room.
    Box(modifier.size(44.dp), contentAlignment = Alignment.Center) {
        MoonOrb(34.dp, if (working) MoonOrbState.Thinking else MoonOrbState.Idle)
    }
}

/** A reply's small moon beside its speaker's name: thinking while that reply is being written. */
@Composable
internal fun LunaReplyOrb(working: Boolean) {
    MoonOrb(20.dp, if (working) MoonOrbState.Thinking else MoonOrbState.Idle)
}

/** Gold, lit from the top left: the fill of the composer's send orb ([LunaSendDisc]). */
@Composable
internal fun lunaGoldSphere(): Brush {
    val hi = Theme[colors][accentHigh]
    val mid = Theme[colors][accent]
    val lo = Theme[colors][accentLow]
    return remember(hi, mid, lo) {
        object : androidx.compose.ui.graphics.ShaderBrush() {
            override fun createShader(size: androidx.compose.ui.geometry.Size): androidx.compose.ui.graphics.Shader =
                androidx.compose.ui.graphics.RadialGradientShader(
                    center = Offset(size.width * 0.34f, size.height * 0.28f),
                    radius = size.maxDimension * 0.9f,
                    colors = listOf(hi, mid, lo),
                    colorStops = listOf(0f, 0.52f, 1f),
                )
        }
    }
}

/** The size the composer's send orb is drawn at, inside its full touch target. */
internal val LunaOrbSize: Dp = 42.dp

/**
 * The composer's round send: a gold sphere that glows while it can act, a quiet neutral disc while it can't. A press shows
 * on the disc. [content] is the glyph, already tinted (see [lunaOrbTint]).
 */
@Composable
internal fun LunaSendDisc(enabled: Boolean, interaction: MutableInteractionSource, content: @Composable () -> Unit) {
    val glowColor = Theme[colors][accentGlow]
    val tint = lunaOrbTint(enabled)
    Box(
        Modifier
            .size(LunaOrbSize)
            .then(if (enabled) Modifier.glow(CircleShape, Shadow(radius = 14.dp, color = glowColor, offset = DpOffset(0.dp, 4.dp))) else Modifier)
            .clip(CircleShape)
            .then(if (enabled) Modifier.background(lunaGoldSphere(), CircleShape) else Modifier.background(Theme[colors][surface3], CircleShape))
            .indication(interaction, rememberHoverIndication(tint)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The glyph colour on [LunaSendDisc]: dark on the gold, the quiet text colour on the neutral disc. */
@Composable
internal fun lunaOrbTint(enabled: Boolean): Color = if (enabled) Theme[colors][onAccent] else Theme[colors][textTertiary]

/**
 * Voice chat on the composer's orb while there's nothing typed (the mockup's wave on gold): the same place Send takes
 * once there's text.
 */
@Composable
internal fun LunaVoiceOrb(onClick: () -> Unit, enabled: Boolean) {
    val interaction = remember { MutableInteractionSource() }
    val label = stringResource(Res.string.chat_start_voice)
    dev.hermeskotlin.designsystem.components.Tooltip(label) {
        Box(
            Modifier
                .size(MinTouchTarget)
                .handCursor(enabled)
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            LunaSendDisc(enabled, interaction) {
                UnstyledIcon(Lucide.AudioLines, contentDescription = label, tint = lunaOrbTint(enabled), modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** The glass's lit top edge (the design's `hl`), drawn inside [shape]'s top, for floating chrome that isn't [glass]. */
@Composable
internal fun Modifier.lunaTopHighlight(@Suppress("UNUSED_PARAMETER") shape: Shape): Modifier {
    val edge = Theme[colors][highlight]
    if (edge.alpha == 0f) return this
    return drawWithContent {
        drawContent()
        val inset = 22.dp.toPx().coerceAtMost(size.width / 4)
        drawLine(edge, Offset(inset, 1.5f), Offset(size.width - inset, 1.5f), strokeWidth = 1.dp.toPx())
    }
}

/**
 * Widens a row by [by] at its start and draws it that far out, so the first icon's glyph (not its touch target) lines up
 * with the text above; the end stays where it was.
 */
internal fun Modifier.lunaBleedStart(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx().coerceAtLeast(0)
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
    val wider = constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra)
    val placeable = measurable.measure(wider)
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(-extra, 0) }
}

/** The actions for a long press on a sent prompt. The desktop keeps its pointer context menu. */
@Composable
internal fun LunaPromptActions(onDismiss: () -> Unit, items: List<RowMenuItem>) {
    ActionSheet(visible = true, onDismiss = onDismiss) {
        SheetHeader(stringResource(Res.string.chat_message_actions))
        for (item in items) {
            SheetAction(item.label, item.icon, onClick = { onDismiss(); item.run() })
        }
    }
}

/** Reserves the shapes of a prompt and reply while the transcript opens. */
@Composable
internal fun LunaTranscriptSkeleton() {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Skeleton(Modifier.align(Alignment.End).fillMaxWidth(0.75f).height(72.dp), shape)
        Skeleton(Modifier.fillMaxWidth().height(48.dp), shape)
        Skeleton(Modifier.fillMaxWidth(0.85f).height(16.dp), CircleShape)
        Skeleton(Modifier.fillMaxWidth(0.55f).height(16.dp), CircleShape)
    }
}
