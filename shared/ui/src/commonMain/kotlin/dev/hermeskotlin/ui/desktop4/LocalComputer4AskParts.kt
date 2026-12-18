package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.rememberTextMeasurer
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronsDown
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.FilePen
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.TriangleAlert
import com.composables.icons.lucide.UserRound
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.desktop4.LocalComputer4Risk
import dev.hermeskotlin.core.desktop4.LocalComputer4Step
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.dangerSoft
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.LocalDesktopLayout
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.radiusSmall
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.strokeStrong
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import dev.hermeskotlin.designsystem.text as textColor

/* The parts of "Run on this computer?" (LocalComputer4Ask): how it looks only; what runs is decided in LocalComputer4Chat. */

/** [path] with [home] written as `~`, as the user would type it. */
internal fun localComputer4Shown(path: String, home: String?): String {
    val h = home?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return path
    return when {
        path == h -> "~"
        path.startsWith("$h/") -> "~" + path.substring(h.length)
        else -> path
    }
}

/** The host for the Run button: its first label, so a long domain name doesn't push the words off the pill. */
internal fun localComputer4ShortHost(host: String): String = host.substringBefore('.').ifEmpty { host }.let { if (it.length > 24) it.take(23) + "…" else it }

/**
 * [line] as drawn: a word joiner (U+2060, drawn as nothing) after each `-` and `/` inside a word, so a wrap never
 * splits `--flag` or a path at its punctuation and makes it read as something else. Only for drawing.
 */
internal fun localComputer4Unbroken(line: String): String = buildString(line.length + 8) {
    line.forEachIndexed { i, c ->
        append(c)
        if ((c == '-' || c == '/') && i + 1 < line.length && !line[i + 1].isWhitespace()) append('\u2060')
    }
}

private fun LocalComputer4Risk.words(): StringResource = when (this) {
    LocalComputer4Risk.Admin -> Res.string.d4_lc_risk_admin
    LocalComputer4Risk.Deletes -> Res.string.d4_lc_risk_deletes
    LocalComputer4Risk.Disks -> Res.string.d4_lc_risk_disks
    LocalComputer4Risk.System -> Res.string.d4_lc_risk_system
    LocalComputer4Risk.PipesToShell -> Res.string.d4_lc_risk_pipe
    LocalComputer4Risk.Download -> Res.string.d4_lc_risk_download
    LocalComputer4Risk.Pushes -> Res.string.d4_lc_risk_push
    LocalComputer4Risk.Secrets -> Res.string.d4_lc_risk_secrets
    LocalComputer4Risk.OutsideHome -> Res.string.d4_lc_risk_outside
}

/** Where the steps run, seen at once: the computer, as you, and the shell's folder when it's known. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalComputer4Where(host: String, folder: String?, compact: Boolean = false) {
    // The cover screen: the same three facts on one line, leaving the steps the room.
    if (compact) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            UnstyledIcon(Lucide.Monitor, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(13.dp))
            Text(
                listOfNotNull(host, stringResource(Res.string.d4_lc_as_you), folder?.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][textColor],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LocalComputer4Fact(Lucide.Monitor, host, strong = true)
        LocalComputer4Fact(Lucide.UserRound, stringResource(Res.string.d4_lc_as_you), strong = true)
        if (!folder.isNullOrBlank()) LocalComputer4Fact(Lucide.Folder, folder, strong = false, mono = true)
    }
}

@Composable
private fun LocalComputer4Fact(icon: ImageVector, text: String, strong: Boolean, mono: Boolean = false) {
    val ink = Theme[colors][textColor]
    Row(
        Modifier
            .heightIn(min = 26.dp)
            .background(Theme[colors][surface2], CircleShape)
            .border(1.dp, Theme[colors][strokeStrong], CircleShape)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(13.dp))
        Text(
            text,
            style = if (mono) Theme[typography][code].copy(fontSize = 12.sp, lineHeight = 15.sp)
            else Theme[typography][label].copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One step: its header (number, kind, and a risky step's rule as a badge), a write's path and what writing does,
 * the block as written with a red edge when risky, and under it either why it can't be always allowed or the quiet
 * always-allow choice where the question offers it.
 */
@Composable
internal fun LocalComputer4StepView(
    index: Int,
    total: Int,
    step: LocalComputer4Step,
    harm: Boolean,
    reasons: List<LocalComputer4Risk>,
    allowOffered: Boolean,
    allowed: Boolean,
    onAllow: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            UnstyledIcon(
                if (step.isWrite) Lucide.FilePen else Lucide.SquareTerminal,
                contentDescription = null,
                tint = Theme[colors][textSecondary],
                modifier = Modifier.size(15.dp),
            )
            Text(
                stringResource(if (step.isWrite) Res.string.d4_lc_step_write else Res.string.d4_lc_step_command, index + 1, total),
                style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][textColor],
                modifier = Modifier.weight(1f, fill = false),
            )
            if (harm) LocalComputer4RiskBadge(reasons)
        }
        if (step.isWrite) {
            Text(stringResource(Res.string.d4_lc_write_how), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
        LocalComputer4Lines(
            (if (step.isWrite) step.content.trimEnd() else step.script.trimEnd()).take(4000),
            harm,
            path = step.path,
        )
        when {
            harm -> Text(stringResource(Res.string.d4_lc_risky_asks), style = Theme[typography][bodySmall], color = Theme[colors][textColor])
            allowOffered -> LocalComputer4AllowRow(allowed, onAllow)
        }
    }
}

/** A risky step's badge: the rule it hit (or the first two), in the danger colour on its soft fill. */
@Composable
private fun LocalComputer4RiskBadge(reasons: List<LocalComputer4Risk>) {
    val words = if (reasons.isEmpty()) stringResource(Res.string.d4_lc_risk_generic)
    else reasons.take(2).map { stringResource(it.words()) }.joinToString(" · ")
    val ink = Theme[colors][danger]
    Row(
        Modifier.heightIn(min = 22.dp).background(Theme[colors][dangerSoft], CircleShape).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = ink, modifier = Modifier.size(12.dp))
        Text(words, style = Theme[typography][label].copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The block as written, line by line: each line numbered in a gutter, and a line too long for the width wraps with a
 * ↳ mark in the gutter instead of a number, so a wrap never reads as a new line. A risky block has a red edge.
 */
@Composable
private fun LocalComputer4Lines(text: String, harm: Boolean, path: String? = null) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val lines = text.split('\n')
    val digits = lines.size.toString().length
    val style = Theme[typography][code]
    val ink = Theme[colors][textColor]
    val dim = Theme[colors][textTertiary]
    val gutter = (8 * digits + 6).dp
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Theme[colors][well])
            .then(if (harm) Modifier.border(1.dp, Theme[colors][dangerSoft], shape) else Modifier),
    ) {
        // Every block keeps the edge's width, so their gutters line up; a risky one fills it red.
        Box(Modifier.width(4.dp).fillMaxHeight().background(if (harm) Theme[colors][danger] else Color.Transparent))
        Column(Modifier.weight(1f)) {
            // A file's path heads its block, so the path and what goes in it read as one thing.
            if (path != null) {
                Row(
                    Modifier.fillMaxWidth().background(Theme[colors][surface2]).padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UnstyledIcon(Lucide.FilePen, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(13.dp))
                    BasicText(localComputer4Unbroken(path), style = style.copy(color = ink, fontWeight = FontWeight.SemiBold))
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                lines.forEachIndexed { n, line ->
                    var layout by remember(line) { mutableStateOf<TextLayoutResult?>(null) }
                    Row {
                        Box(Modifier.width(gutter)) {
                            BasicText((n + 1).toString(), style = style.copy(color = dim))
                            val wraps = layout?.let { it.lineCount - 1 } ?: 0
                            val density = LocalDensity.current
                            for (k in 1..wraps) {
                                val top = layout!!.getLineTop(k)
                                val height = layout!!.getLineBottom(k) - top
                                val icon = with(density) { (height * 0.62f).toDp() }.coerceAtMost(13.dp)
                                UnstyledIcon(
                                    Lucide.CornerDownRight,
                                    contentDescription = null,
                                    tint = Theme[colors][textSecondary],
                                    modifier = Modifier.offset { IntOffset(0, (top + (height - icon.toPx()) / 2).toInt()) }.size(icon),
                                )
                            }
                        }
                        BasicText(
                            localComputer4Unbroken(line).ifEmpty { " " },
                            style = style.copy(color = ink),
                            onTextLayout = { layout = it },
                            modifier = Modifier.weight(1f).padding(start = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The always-allow choice, kept quiet under its step: a small check box and what it means (saved on Run; this exact
 * command, on this computer, in every linked chat, until cleared in Settings › Desktop).
 */
@Composable
private fun LocalComputer4AllowRow(checked: Boolean, onToggle: () -> Unit) {
    val desktop = LocalDesktopLayout.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (desktop) 32.dp else MinTouchTarget)
            .clip(RoundedCornerShape(Theme[radii][radiusSmall]))
            .handCursor()
            .toggleable(value = checked, role = Role.Checkbox) { onToggle() }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.padding(top = 1.dp).size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (checked) Theme[colors][accent] else Color.Transparent)
                .border(1.5.dp, if (checked) Theme[colors][accent] else Theme[colors][strokeStrong], RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][onAccent], modifier = Modifier.size(13.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.d4_lc_always), style = Theme[typography][label], color = Theme[colors][textColor])
            Text(
                stringResource(Res.string.d4_lc_always_scope, stringResource(Res.string.settings_section_desktop)),
                style = Theme[typography][caption],
                color = Theme[colors][textSecondary],
            )
        }
    }
}

/** Beside the answers: how many of the steps are risky, so Run's reach is plain where it is tapped. */
@Composable
internal fun LocalComputer4RiskySummary(risky: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(15.dp))
        Text(stringResource(Res.string.d4_lc_risky_count, risky, total), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][textColor])
    }
}

/** Why Run waits: the list has more below, until it has been scrolled to its end once. */
@Composable
internal fun LocalComputer4ScrollHint() {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(Lucide.ChevronsDown, contentDescription = null, tint = Theme[colors][textColor], modifier = Modifier.size(15.dp))
        Text(stringResource(Res.string.d4_lc_scroll_hint), style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][textColor])
    }
}

/**
 * Fades the scrolled list at an edge that has more beyond it (to a faint peek, not to nothing) and draws a hairline
 * there, so the cut never looks like the end of the list.
 */
@Composable
internal fun Modifier.localComputer4ScrollFade(scroll: ScrollState): Modifier {
    val line = Theme[colors][strokeStrong]
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val reach = 36.dp.toPx().coerceAtMost(size.height / 3)
            if (scroll.value < scroll.maxValue) {
                drawRect(
                    Brush.verticalGradient(0f to Color.Black, 1f to Color.Black.copy(alpha = 0.22f), startY = size.height - reach, endY = size.height),
                    topLeft = Offset(0f, size.height - reach),
                    size = Size(size.width, reach),
                    blendMode = BlendMode.DstIn,
                )
                drawRect(line, topLeft = Offset(0f, size.height - 1.dp.toPx()), size = Size(size.width, 1.dp.toPx()))
            }
            if (scroll.value > 0) {
                val top = 16.dp.toPx().coerceAtMost(size.height / 4)
                drawRect(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.22f), 1f to Color.Black, startY = 0f, endY = top),
                    size = Size(size.width, top),
                    blendMode = BlendMode.DstIn,
                )
                drawRect(line, size = Size(size.width, 1.dp.toPx()))
            }
        }
}

/**
 * Refuse and Run, the same size: side by side when Run's words fit half the row, else one above the other with Run
 * first and Refuse nearest the thumb; on the cover screen ([compact]) Run drops the computer's name instead.
 */
@Composable
internal fun RowScope.LocalComputer4Answers(
    refuse: String,
    run: String,
    runShort: String,
    compact: Boolean,
    seenAll: Boolean,
    onRefuse: () -> Unit,
    onRun: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val style = Theme[typography][label].copy(fontSize = ButtonSize.Medium.fontSize, fontWeight = FontWeight.SemiBold)
    BoxWithConstraints(Modifier.weight(1f)) {
        val half = (maxWidth - 8.dp) / 2
        val width = with(LocalDensity.current) { measurer.measure(run, style, maxLines = 1).size.width.toDp() }
        val fits = width + ButtonSize.Medium.horizontalPadding * 2 + 4.dp <= half
        val runButton: @Composable (Modifier, String) -> Unit = { modifier, words ->
            Button(words, onClick = onRun, modifier = modifier, enabled = seenAll)
        }
        if (fits || compact) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(refuse, onClick = onRefuse, modifier = Modifier.weight(1f), variant = ButtonVariant.Secondary)
                runButton(Modifier.weight(1f), if (fits) run else runShort)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                runButton(Modifier.fillMaxWidth(), run)
                Button(refuse, onClick = onRefuse, modifier = Modifier.fillMaxWidth(), variant = ButtonVariant.Secondary)
            }
        }
    }
}
