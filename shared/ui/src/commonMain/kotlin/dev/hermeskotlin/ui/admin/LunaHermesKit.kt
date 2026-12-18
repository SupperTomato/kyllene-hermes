package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import dev.hermeskotlin.designsystem.components.handCursor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.SectionLabel
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.dangerSoft
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.successSoft
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.warningSoft
import dev.hermeskotlin.ui.clearOfWindowControls
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.common_back
import org.jetbrains.compose.resources.stringResource

/*
 * The Luna pieces the Hermes pages (Skills & tools, Plugins, Config, Insights & usage, gateway admin) share. Built from
 * the design system's tokens and components only, after the Settings pages (settings/LunaSettings*.kt). Generic enough
 * to move into the design system later: LunaHermesBar (ScreenScaffold's bar with a subtitle and actions),
 * LunaHermesLabel, LunaHermesStat and LunaHermesNotice.
 *
 * Edges, as the design asks: a page's list sits 12dp in; a section label 12dp further (24 from the edge, level with
 * the bar's title on a phone); a card's content 12-14dp inside the card.
 */

/** How far a Hermes page's cards and lists sit in from its edges. */
internal val LunaHermesEdge: Dp = 12.dp

/**
 * The shared rows (Section, NavRow, SwitchRow, IconTile, Field) in their Luna look on a Hermes page: sentence-case
 * group labels over glass cards, round tinted icons, captions of two lines with More.
 */
@Composable
internal fun LunaHermesLook(content: @Composable () -> Unit) {
    CompositionLocalProvider(dev.hermeskotlin.ui.settings.LocalLunaSettingsLook provides true, content = content)
}

/**
 * Back and compact [iconActions] flank the title. [labelledActions] share the full width below the subtitle.
 */
@Composable
internal fun LunaHermesBar(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    labelledActions: (@Composable RowScope.() -> Unit)? = null,
    iconActions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().clearOfWindowControls().padding(top = 4.dp, bottom = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(Lucide.ArrowLeft, contentDescription = stringResource(Res.string.common_back), onClick = onBack, tint = Theme[colors][textSecondary])
            Text(
                title,
                style = Theme[typography][dev.hermeskotlin.designsystem.title],
                color = Theme[colors][text],
                modifier = Modifier.weight(1f).padding(start = 2.dp).semantics { heading() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = iconActions)
        }
        // Under the title, starting where it starts.
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(start = 8.dp + MinTouchTarget, end = 16.dp),
            )
        }
        if (labelledActions != null) {
            LunaHermesActions(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp), alignment = Alignment.End, content = labelledActions)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LunaHermesActions(
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable RowScope.() -> Unit,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, alignment),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** A section's label in sentence case, 12dp inside the list's edge, with an optional [count] after it in gold. */
@Composable
internal fun LunaHermesLabel(words: String, modifier: Modifier = Modifier, count: Int? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = LunaHermesEdge, end = LunaHermesEdge, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionLabel(words, Modifier.weight(1f, fill = false))
        if (count != null) Text(count.toString(), style = Theme[typography][label], color = Theme[colors][accentText], maxLines = 1)
    }
}

/** One glass card holding [content] one under another. */
@Composable
internal fun LunaHermesCard(modifier: Modifier = Modifier, padding: Dp = 0.dp, spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/** A hairline between a card's rows, inset to where their words start. */
@Composable
internal fun LunaHermesDivider(inset: Dp = 14.dp) {
    Box(Modifier.padding(horizontal = inset).fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
}

/**
 * A headline number in Sora, shrinking to fit rather than wrapping mid-number, over what it counts. [big] is the
 * page's one hero figure (a period's cost); the others sit in a strip.
 */
@Composable
internal fun LunaHermesStat(value: String, caption: String, modifier: Modifier = Modifier, big: Boolean = false, captionLines: Int = 2) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(if (big) 4.dp else 2.dp)) {
        val style = Theme[typography][if (big) dev.hermeskotlin.designsystem.display else dev.hermeskotlin.designsystem.title]
        BasicText(
            value,
            style = style.copy(color = Theme[colors][text]),
            maxLines = 1,
            autoSize = if (big) TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 40.sp) else TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 22.sp),
        )
        Text(caption, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = captionLines, overflow = TextOverflow.Ellipsis)
    }
}

/** A link to an admin page with a description of its controls. */
@Composable
internal fun LunaHermesLinkRow(title: String, detail: String?, icon: ImageVector, tone: dev.hermeskotlin.ui.settings.LunaTone, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dev.hermeskotlin.ui.settings.LunaRoundIcon(icon, tone)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][dev.hermeskotlin.designsystem.body], color = Theme[colors][text])
            if (!detail.isNullOrBlank()) {
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
        }
        UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
    }
}

/** How a [LunaHermesNotice] reads: news, a good result, something to look at, or a failure. */
internal enum class LunaHermesTone { Info, Good, Warn, Bad }

/**
 * A short notice in a card's place: [icon] in the tone's colour on its soft fill, the words beside it. Used for a
 * page's warnings and results (a blocked skill, a config issue), never as a coloured rail.
 */
@Composable
internal fun LunaHermesNotice(icon: ImageVector, words: String, tone: LunaHermesTone, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val (fill, ink) = when (tone) {
        LunaHermesTone.Info -> Theme[colors][surface2] to Theme[colors][textSecondary]
        LunaHermesTone.Good -> Theme[colors][successSoft] to Theme[colors][success]
        LunaHermesTone.Warn -> Theme[colors][warningSoft] to Theme[colors][warning]
        LunaHermesTone.Bad -> Theme[colors][dangerSoft] to Theme[colors][danger]
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(fill, RoundedCornerShape(Theme[radii][radiusMedium]))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        Text(words, style = Theme[typography][bodySmall], color = if (tone == LunaHermesTone.Info) Theme[colors][textSecondary] else Theme[colors][text], modifier = Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

/** The tint of [tone] from the Settings pages' set, for a page's tinted icons. */
@Composable
internal fun lunaHermesTint(tone: dev.hermeskotlin.ui.settings.LunaTone): Color = dev.hermeskotlin.ui.settings.lunaToneColor(tone)

/** The chart palette in the design's order: gold first, then the tints. Series [index] wraps round. */
@Composable
internal fun lunaHermesSeries(index: Int): Color {
    val tokens = listOf(dev.hermeskotlin.designsystem.accent) + dev.hermeskotlin.designsystem.lunaSeriesTints
    return Theme[colors][tokens[((index % tokens.size) + tokens.size) % tokens.size]]
}
