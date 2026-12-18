package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.MermaidDiagram
import dev.hermeskotlin.core.replycards.MermaidDiagram.Shape
import dev.hermeskotlin.core.replycards.MermaidLayout
import dev.hermeskotlin.designsystem.*
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The theme's colours a diagram is drawn in; read from the tokens, so palettes and high contrast follow. */
internal class DiagramInk(
    val text: Color,
    val muted: Color,
    val line: Color,
    val fill: Color,
    val ground: Color,
    val accent: Color,
    val series: List<Color>,
)

@Composable
internal fun rememberDiagramInk(): DiagramInk {
    val ink = Theme[colors][text]
    val quiet = Theme[colors][textTertiary]
    val lines = Theme[colors][textSecondary]
    val boxFill = Theme[colors][surface2]
    val ground = Theme[colors][background]
    val tint = Theme[colors][accent]
    // Luna's chart palette: the accent, then the category tints (periwinkle, mint, rose, lilac, amber, sky).
    val series = listOf(tint) + dev.hermeskotlin.designsystem.lunaSeriesTints.map { Theme[colors][it] }
    return remember(ink, quiet, lines, boxFill, ground, tint, series) {
        // Seven theme colours, then the same seven lighter, so fourteen slices or series stay apart.
        DiagramInk(ink, quiet, lines, boxFill, ground, tint, series + series.map { it.copy(alpha = 0.55f) })
    }
}

/** A diagram drawn at its natural size, shrunk to fit [maxWidth] down to 60 %, then scrolled sideways. */
@Composable
internal fun MermaidDrawing(diagram: MermaidDiagram, fit: Boolean = true) {
    val measurer = rememberTextMeasurer()
    val ink = rememberDiagramInk()
    val style = Theme[typography][caption].copy(color = ink.text, textAlign = TextAlign.Center)
    val density = LocalDensity.current
    val picture = remember(diagram, style, ink, density) {
        with(density) { diagramPicture(diagram, measurer, style, ink, 8.dp.toPx(), 140.dp.toPx()) }
    }
    BoxWithConstraints {
        val natural = with(density) { Size(picture.width, picture.height) }
        val room = with(density) { maxWidth.toPx() }
        val scale = if (fit && natural.width > room) max(0.6f, room / natural.width) else 1f
        val w = with(density) { (natural.width * scale).toDp() }
        val h = with(density) { (natural.height * scale).toDp() }
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Canvas(Modifier.size(w, h)) {
                drawContext.transform.scale(scale, scale, Offset.Zero)
                picture.draw(this)
            }
        }
    }
}

/** A diagram measured and placed once, drawn on every frame from that. */
internal class DiagramPicture(val width: Float, val height: Float, val draw: DrawScope.() -> Unit)

private fun measure(measurer: TextMeasurer, text: String, style: TextStyle, maxWidth: Float): TextLayoutResult =
    measurer.measure(text, style, constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)))

internal fun diagramPicture(diagram: MermaidDiagram, measurer: TextMeasurer, style: TextStyle, ink: DiagramInk, pad: Float, labelWidth: Float): DiagramPicture =
    when (diagram) {
        is MermaidDiagram.Flow -> flowPicture(diagram, measurer, style, ink, pad, labelWidth)
        is MermaidDiagram.Sequence -> sequencePicture(diagram, measurer, style, ink, pad, labelWidth)
        is MermaidDiagram.Pie -> piePicture(diagram, measurer, style, ink, pad)
    }

private fun flowPicture(flow: MermaidDiagram.Flow, measurer: TextMeasurer, style: TextStyle, ink: DiagramInk, pad: Float, labelWidth: Float): DiagramPicture {
    val labels = HashMap<String, TextLayoutResult>()
    flow.nodes.forEach { labels[it.id] = measure(measurer, it.label, style, labelWidth) }
    val placed = MermaidLayout.flow(flow, size = { node ->
        val t = labels.getValue(node.id)
        val w = t.size.width + pad * 2.4f
        val h = t.size.height + pad * 1.6f
        when (node.shape) {
            Shape.Start, Shape.End -> pad * 2.4f to pad * 2.4f
            Shape.Diamond -> w * 1.45f to h * 1.6f
            Shape.Circle -> max(w, h).let { it to it }
            Shape.Hexagon -> w + pad * 2 to h
            else -> w to h
        }
    }, gap = pad * 3, layerGap = pad * 5.5f)
    val edgeLabels = placed.lines.map { line -> line.edge.label.takeIf { it.isNotEmpty() }?.let { measure(measurer, it, style.copy(color = ink.muted), labelWidth) } }
    val margin = pad
    return DiagramPicture(placed.width + margin * 2, placed.height + margin * 2) {
        translate(margin) {
            placed.lines.forEachIndexed { i, line ->
                val effect = if (line.edge.dotted) PathEffect.dashPathEffect(floatArrayOf(6f, 5f)) else null
                val width = if (line.edge.thick) 3f else 1.4f
                val (mx, my) = edgeMiddle(line, pad)
                if (line.edge.from == line.edge.to) {
                    val path = Path().apply {
                        moveTo(line.x1, line.y1)
                        cubicTo(line.x1 + pad * 3, line.y1 - pad * 2, line.x2 + pad * 3, line.y2 + pad * 2, line.x2, line.y2)
                    }
                    drawPath(path, ink.line, style = Stroke(width, pathEffect = effect))
                    if (line.edge.arrow) arrowHead(ink.line, line.x2 + pad, line.y2 + pad / 2, line.x2, line.y2, pad)
                } else if (line.back) {
                    // A way back bows out to the side, so it doesn't lie on the way there.
                    val cx = 2 * mx - (line.x1 + line.x2) / 2
                    val cy = 2 * my - (line.y1 + line.y2) / 2
                    val path = Path().apply { moveTo(line.x1, line.y1); quadraticTo(cx, cy, line.x2, line.y2) }
                    drawPath(path, ink.line, style = Stroke(width, pathEffect = effect))
                    if (line.edge.arrow) arrowHead(ink.line, cx, cy, line.x2, line.y2, pad)
                    if (line.edge.bothEnds) arrowHead(ink.line, cx, cy, line.x1, line.y1, pad)
                } else {
                    drawLine(ink.line, Offset(line.x1, line.y1), Offset(line.x2, line.y2), width, pathEffect = effect)
                    if (line.edge.arrow) arrowHead(ink.line, line.x1, line.y1, line.x2, line.y2, pad)
                    if (line.edge.bothEnds) arrowHead(ink.line, line.x2, line.y2, line.x1, line.y1, pad)
                }
            }
            // Labels after every line, so no line crosses one.
            placed.lines.forEachIndexed { i, line ->
                edgeLabels[i]?.let { t ->
                    val (cx, cy) = edgeMiddle(line, pad)
                    val tl = Offset(cx - t.size.width / 2f, cy - t.size.height / 2f)
                    drawRoundRect(ink.ground, tl - Offset(3f, 1f), Size(t.size.width + 6f, t.size.height + 2f), CornerRadius(4f))
                    drawText(t, topLeft = tl)
                }
            }
            placed.boxes.forEach { box -> nodeShape(box, ink, pad); labels[box.node.id]?.let { t -> if (box.node.label.isNotEmpty()) drawText(t, topLeft = Offset(box.cx - t.size.width / 2f, box.cy - t.size.height / 2f)) } }
        }
    }
}

/** Where an edge's label goes: its middle, or for a way back the top of its bow. */
private fun edgeMiddle(line: MermaidLayout.Line, pad: Float): Pair<Float, Float> {
    val mx = (line.x1 + line.x2) / 2
    val my = (line.y1 + line.y2) / 2
    if (!line.back || line.edge.from == line.edge.to) return mx to my
    val dx = line.x2 - line.x1
    val dy = line.y2 - line.y1
    val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    // Perpendicular, a fixed distance out.
    return (mx - dy / len * pad * 4) to (my + dx / len * pad * 4)
}

private inline fun DrawScope.translate(by: Float, block: DrawScope.() -> Unit) {
    drawContext.transform.translate(by, by)
    block()
    drawContext.transform.translate(-by, -by)
}

private fun DrawScope.nodeShape(box: MermaidLayout.Box, ink: DiagramInk, pad: Float) {
    val tl = Offset(box.x, box.y)
    val size = Size(box.width, box.height)
    val stroke = Stroke(1.3f)
    when (box.node.shape) {
        Shape.Start -> drawCircle(ink.text, box.width / 2, Offset(box.cx, box.cy))
        Shape.End -> {
            drawCircle(ink.text, box.width / 2, Offset(box.cx, box.cy), style = stroke)
            drawCircle(ink.text, box.width / 3, Offset(box.cx, box.cy))
        }
        Shape.Circle -> {
            drawCircle(ink.fill, box.width / 2, Offset(box.cx, box.cy))
            drawCircle(ink.accent, box.width / 2, Offset(box.cx, box.cy), style = stroke)
        }
        Shape.Diamond, Shape.Hexagon, Shape.Slant -> {
            val path = Path().apply {
                when (box.node.shape) {
                    Shape.Diamond -> { moveTo(box.cx, box.y); lineTo(box.x + box.width, box.cy); lineTo(box.cx, box.y + box.height); lineTo(box.x, box.cy) }
                    Shape.Hexagon -> {
                        moveTo(box.x + pad, box.y); lineTo(box.x + box.width - pad, box.y); lineTo(box.x + box.width, box.cy)
                        lineTo(box.x + box.width - pad, box.y + box.height); lineTo(box.x + pad, box.y + box.height); lineTo(box.x, box.cy)
                    }
                    else -> { moveTo(box.x + pad, box.y); lineTo(box.x + box.width, box.y); lineTo(box.x + box.width - pad, box.y + box.height); lineTo(box.x, box.y + box.height) }
                }
                close()
            }
            drawPath(path, ink.fill, style = Fill)
            drawPath(path, ink.accent, style = stroke)
        }
        else -> {
            val radius = when (box.node.shape) {
                Shape.Round -> CornerRadius(pad * 1.2f)
                Shape.Stadium -> CornerRadius(box.height / 2)
                Shape.Cylinder -> CornerRadius(pad * 1.6f, pad)
                else -> CornerRadius(3f)
            }
            drawRoundRect(ink.fill, tl, size, radius)
            drawRoundRect(ink.accent, tl, size, radius, style = stroke)
            if (box.node.shape == Shape.Subroutine) {
                drawLine(ink.accent, Offset(box.x + pad / 2, box.y), Offset(box.x + pad / 2, box.y + box.height), 1.2f)
                drawLine(ink.accent, Offset(box.x + box.width - pad / 2, box.y), Offset(box.x + box.width - pad / 2, box.y + box.height), 1.2f)
            }
        }
    }
}

private fun DrawScope.arrowHead(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, pad: Float) {
    val angle = atan2(y2 - y1, x2 - x1)
    val len = pad * 1.1f
    val spread = PI.toFloat() / 7
    val path = Path().apply {
        moveTo(x2, y2)
        lineTo(x2 - len * cos(angle - spread), y2 - len * sin(angle - spread))
        lineTo(x2 - len * cos(angle + spread), y2 - len * sin(angle + spread))
        close()
    }
    drawPath(path, color)
}

private fun sequencePicture(seq: MermaidDiagram.Sequence, measurer: TextMeasurer, style: TextStyle, ink: DiagramInk, pad: Float, labelWidth: Float): DiagramPicture {
    val heads = seq.participants.map { measure(measurer, it.label, style, labelWidth * 0.8f) }
    val texts = seq.steps.map { step ->
        when (step) {
            is MermaidDiagram.MessageStep -> measure(measurer, step.message.text, style, labelWidth * 1.4f)
            is MermaidDiagram.NoteStep -> measure(measurer, step.note.text, style, labelWidth * 1.2f)
        }
    }
    val column = HashMap<String, Int>()
    seq.participants.forEachIndexed { i, p -> column[p.id] = i }
    // Columns wide enough for their heads and for the messages between neighbours.
    val headWidth = heads.map { it.size.width + pad * 3 }
    var colWidth = max(headWidth.maxOrNull() ?: 0f, pad * 10)
    seq.steps.forEachIndexed { i, step ->
        if (step is MermaidDiagram.MessageStep) {
            val a = column[step.message.from] ?: 0
            val b = column[step.message.to] ?: 0
            val span = max(1, kotlin.math.abs(a - b))
            colWidth = max(colWidth, (texts[i].size.width + pad * 3) / span)
        }
    }
    colWidth = min(colWidth, labelWidth * 2)
    val headHeight = (heads.maxOfOrNull { it.size.height } ?: 0) + pad * 1.6f
    val centers = seq.participants.indices.map { colWidth * it + colWidth / 2 }
    var y = headHeight + pad * 2
    val rows = ArrayList<Float>()
    seq.steps.forEachIndexed { i, step ->
        rows += y
        y += texts[i].size.height + pad * (if (step is MermaidDiagram.NoteStep) 3f else 3.2f) + if (step is MermaidDiagram.MessageStep && step.message.from == step.message.to) pad * 2 else 0f
    }
    val bottom = y + pad
    val width = colWidth * seq.participants.size
    val height = bottom + headHeight
    return DiagramPicture(width, height) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))
        centers.forEach { cx -> drawLine(ink.muted, Offset(cx, headHeight), Offset(cx, bottom), 1f, pathEffect = dash) }
        fun head(top: Float) = seq.participants.forEachIndexed { i, _ ->
            val t = heads[i]
            val w = t.size.width + pad * 2
            val tl = Offset(centers[i] - w / 2, top)
            drawRoundRect(ink.fill, tl, Size(w, headHeight), CornerRadius(4f))
            drawRoundRect(ink.accent, tl, Size(w, headHeight), CornerRadius(4f), style = Stroke(1.3f))
            drawText(t, topLeft = Offset(centers[i] - t.size.width / 2f, top + pad * 0.8f))
        }
        head(0f)
        head(bottom)
        seq.steps.forEachIndexed { i, step ->
            val t = texts[i]
            val top = rows[i]
            when (step) {
                is MermaidDiagram.MessageStep -> {
                    val m = step.message
                    val a = centers[column[m.from] ?: 0]
                    val b = centers[column[m.to] ?: 0]
                    val lineY = top + t.size.height + pad * 0.8f
                    val effect = if (m.dashed) dash else null
                    if (a == b) {
                        val path = Path().apply { moveTo(a, lineY); lineTo(a + pad * 4, lineY); lineTo(a + pad * 4, lineY + pad * 2); lineTo(a, lineY + pad * 2) }
                        drawPath(path, ink.line, style = Stroke(1.4f, pathEffect = effect))
                        if (m.arrow) arrowHead(ink.line, a + pad * 4, lineY + pad * 2, a, lineY + pad * 2, pad)
                        drawText(t, topLeft = Offset(a + pad, top))
                    } else {
                        drawLine(ink.line, Offset(a, lineY), Offset(b, lineY), 1.4f, pathEffect = effect)
                        if (m.arrow) arrowHead(ink.line, a, lineY, b, lineY, pad)
                        drawText(t, topLeft = Offset((a + b) / 2 - t.size.width / 2f, top))
                    }
                }
                is MermaidDiagram.NoteStep -> {
                    val cols = step.note.over.mapNotNull { column[it] }.ifEmpty { listOf(0) }
                    val left = centers[cols.min()] - colWidth * 0.4f
                    val right = centers[cols.max()] + colWidth * 0.4f
                    val w = max(right - left, t.size.width + pad * 2f)
                    val cx = (left + right) / 2
                    val rect = Rect(cx - w / 2, top, cx + w / 2, top + t.size.height + pad * 1.4f)
                    drawRoundRect(ink.series[2].copy(alpha = 0.18f), rect.topLeft, rect.size, CornerRadius(3f))
                    drawRoundRect(ink.series[2], rect.topLeft, rect.size, CornerRadius(3f), style = Stroke(1f))
                    drawText(t, topLeft = Offset(cx - t.size.width / 2f, top + pad * 0.7f))
                }
            }
        }
    }
}

private fun piePicture(pie: MermaidDiagram.Pie, measurer: TextMeasurer, style: TextStyle, ink: DiagramInk, pad: Float): DiagramPicture {
    val total = pie.slices.sumOf { it.value }
    val legend = pie.slices.map { s ->
        val percent = (s.value / total * 100)
        val shown = if (pie.showData) "${s.label}  ${trimNumber(s.value)} (${trimNumber(percent, 1)} %)" else "${s.label}  ${trimNumber(percent, 1)} %"
        measure(measurer, shown, style.copy(textAlign = TextAlign.Start), pad * 30)
    }
    val title = pie.title.takeIf { it.isNotEmpty() }?.let { measure(measurer, it, style, pad * 40) }
    val diameter = pad * 18
    val top = (title?.size?.height ?: 0) + if (title != null) pad else 0f
    val legendWidth = legend.maxOfOrNull { it.size.width } ?: 0
    val legendHeight = legend.sumOf { it.size.height + (pad / 2).toInt() }
    val width = diameter + pad * 4 + legendWidth
    val height = top + max(diameter, legendHeight.toFloat())
    return DiagramPicture(width, height) {
        title?.let { drawText(it, topLeft = Offset((width - it.size.width) / 2, 0f)) }
        var start = -90f
        pie.slices.forEachIndexed { i, s ->
            val sweep = (s.value / total * 360).toFloat()
            drawArc(ink.series[i % ink.series.size], start, sweep, useCenter = true, topLeft = Offset(0f, top), size = Size(diameter, diameter))
            drawArc(ink.ground, start, sweep, useCenter = true, topLeft = Offset(0f, top), size = Size(diameter, diameter), style = Stroke(1.5f))
            start += sweep
        }
        var y = top
        legend.forEachIndexed { i, t ->
            drawRoundRect(ink.series[i % ink.series.size], Offset(diameter + pad * 2, y + t.size.height / 2f - pad / 2), Size(pad, pad), CornerRadius(2f))
            drawText(t, topLeft = Offset(diameter + pad * 3.5f, y))
            y += t.size.height + pad / 2
        }
    }
}

/** 12, 12.5, not 12.0 or 12.500000001. */
internal fun trimNumber(value: Double, decimals: Int = 2): String {
    if (value.isNaN() || value.isInfinite()) return value.toString()
    var factor = 1.0
    repeat(decimals) { factor *= 10 }
    val rounded = kotlin.math.round(value * factor) / factor
    val text = if (rounded == kotlin.math.floor(rounded) && kotlin.math.abs(rounded) < 1e15) rounded.toLong().toString() else rounded.toString()
    return text
}
