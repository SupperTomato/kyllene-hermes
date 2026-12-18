@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.ReplyDataCard
import dev.hermeskotlin.core.uicards4.OpenUiLang
import dev.hermeskotlin.core.uicards4.OpenUiLang.Value.Block
import dev.hermeskotlin.core.uicards4.OpenUiLang.Value.Bool
import dev.hermeskotlin.core.uicards4.OpenUiLang.Value.Num
import dev.hermeskotlin.core.uicards4.OpenUiLang.Value.Record
import dev.hermeskotlin.core.uicards4.UiFenceCards
import dev.hermeskotlin.core.uicards4.UiTone
import dev.hermeskotlin.core.uicards4.items
import dev.hermeskotlin.core.uicards4.text
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal class OpenUiActions(
    val send: ((String) -> Unit)?,
    val saved: JsonObject = JsonObject(emptyMap()),
    val save: ((String, JsonElement) -> Unit)? = null,
)

@Composable
internal fun OpenUiView(block: Block, actions: OpenUiActions, form: OpenUiFormState? = null) {
    val words = block.string(0)
    when (block.name) {
        "Stack" -> OpenUiColumn(block.children(0), actions, form, when (block.string(1)) { "s" -> 6; "l" -> 16; else -> ReplyCardGap.value.toInt() })
        "Row" -> FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = when (block.string(1)) {
                "between" -> Arrangement.SpaceBetween
                "end" -> Arrangement.spacedBy(8.dp, Alignment.End)
                else -> Arrangement.spacedBy(8.dp)
            },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) { block.children(0).forEach { OpenUiView(it, actions, form) } }
        "Grid" -> {
            val columns = (block.number(1)?.toInt() ?: 2).coerceIn(1, 4)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val fit = (maxWidth.value / 110).toInt().coerceIn(1, columns)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    block.children(0).chunked(fit).forEach { cells ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            cells.forEach { Box(Modifier.weight(1f)) { OpenUiView(it, actions, form) } }
                            repeat(fit - cells.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        "Card" -> OpenUiPanel(block.string(1)) { OpenUiColumn(block.children(0), actions, form) }
        "Collapsible" -> {
            var open by rememberSaveable { mutableStateOf(block.flag(2)) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(words, { open = !open }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                if (open) OpenUiColumn(block.children(1), actions, form)
            }
        }
        "Separator" -> Spacer(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
        "Heading" -> Column {
            Text(words, style = Theme[typography][heading], color = Theme[colors][text])
            if (block.string(1).isNotEmpty()) OpenUiCaption(block.string(1))
        }
        "Text" -> when (block.string(1)) {
            "title" -> Text(words, style = Theme[typography][heading], color = Theme[colors][text])
            "strong" -> Text(words, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
            "muted", "small" -> OpenUiCaption(words)
            else -> OpenUiText(words)
        }
        "Badge" -> Box(Modifier.background(Theme[colors][surface2], RoundedCornerShape(Theme[radii][radiusSmall])).padding(horizontal = 8.dp, vertical = 3.dp)) {
            Text(words, style = Theme[typography][caption], color = openUiTone(block.string(1)))
        }
        "Link" -> {
            val open = UiFenceCards.safeOpen(block.string(1))?.url?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
            val uri = LocalUriHandler.current
            if (open == null) OpenUiText(words) else Button(words, { runCatching { uri.openUri(open) } }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
        "Callout" -> OpenUiPanel(words) {
            Text(block.string(1), style = Theme[typography][label], color = openUiTone(words))
            if (block.string(2).isNotEmpty()) OpenUiText(block.string(2))
        }
        "Stat" -> Column {
            OpenUiCaption(words)
            Text(block.string(1), style = Theme[typography][heading], color = Theme[colors][text])
            val change = block.string(2)
            if (change.isNotBlank()) {
                val down = change.trim().first() in "-−"
                val flat = change.trim().removeSuffix("%").trim().replace(',', '.').toDoubleOrNull() == 0.0
                val marker = if (flat) "–" else if (down) "▼" else "▲"
                Text("$marker $change", style = Theme[typography][caption], color = openUiTone(if (flat) null else if (down) "danger" else "success"))
            }
        }
        "Table" -> OpenUiTable(block)
        "Checklist" -> OpenUiChecklist(block, actions)
        "KeyValue" -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            block[0].items().filterIsInstance<Record>().take(50).forEach { OpenUiPair(it["label"].text(), it["value"].text()) }
        }
        "LineChart", "BarChart", "DonutChart", "BarList", "Sparkline" -> OpenUiChart(block)
        "Button", "FollowUps" -> OpenUiButtons(block, actions)
        "Form" -> OpenUiForm(block, actions)
        "Input", "Select", "Choice", "Slider" -> if (form != null) OpenUiField(block, form) else Unit
    }
}

@Composable
private fun OpenUiColumn(blocks: List<Block>, actions: OpenUiActions, form: OpenUiFormState?, gap: Int = ReplyCardInnerGap.value.toInt()) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap.dp)) {
        blocks.forEach { OpenUiView(it, actions, form) }
    }
}

@Composable
private fun OpenUiPanel(tone: String, content: @Composable ColumnScope.() -> Unit) {
    val marked = UiFenceCards.tone(tone) != UiTone.Neutral
    val ink = openUiTone(tone)
    Surface(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().drawBehind {
                if (marked) drawRect(ink, topLeft = Offset(3.dp.toPx(), 9.dp.toPx()), size = Size(3.dp.toPx(), (size.height - 18.dp.toPx()).coerceAtLeast(0f)))
            }.padding(ReplyCardPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
internal fun OpenUiText(words: String, modifier: Modifier = Modifier) =
    Text(words, modifier = modifier, style = Theme[typography][bodySmall], color = Theme[colors][text])

@Composable
internal fun OpenUiCaption(words: String, modifier: Modifier = Modifier) =
    Text(words, modifier = modifier, style = Theme[typography][caption], color = Theme[colors][textSecondary])

@Composable
private fun OpenUiPair(left: String, right: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OpenUiCaption(left, Modifier.weight(1f))
        OpenUiText(right, Modifier.weight(1f))
    }
}

@Composable
private fun OpenUiTable(block: Block) {
    val headers = block[0].items().map { it.text() }.take(8)
    if (headers.isEmpty()) return
    val rows = block[1].items().take(50)
    // Fixed minimum cell width keeps text readable on the cover screen; wide tables scroll within the card.
    val width = 90.dp * headers.size
    Column(Modifier.fillMaxWidth().openUiHorizontalScroll()) {
        (listOf(headers) + rows.map { row -> row.items().map { it.text() } }).forEachIndexed { index, cells ->
            Row(Modifier.width(width).background(if (index == 0) Theme[colors][surface2] else Theme[colors][surface])) {
                headers.indices.forEach { i ->
                    val modifier = Modifier.weight(1f).padding(6.dp)
                    if (index == 0) OpenUiCaption(cells[i], modifier) else OpenUiText(cells.getOrNull(i).orEmpty(), modifier)
                }
            }
        }
    }
}

@Composable
private fun Modifier.openUiHorizontalScroll(): Modifier = horizontalScroll(rememberScrollState())

@Composable
internal fun openUiTone(tone: String?) = when (UiFenceCards.tone(tone)) {
    UiTone.Neutral -> Theme[colors][textSecondary]
    UiTone.Good -> Theme[colors][success]
    UiTone.Warn -> Theme[colors][warning]
    UiTone.Bad -> Theme[colors][danger]
    UiTone.Info -> Theme[colors][accentText]
}

@Composable
private fun OpenUiButtons(block: Block, actions: OpenUiActions) {
    var sent by rememberSaveable { mutableStateOf(false) }
    val send = actions.send
    val buttons = if (block.name == "Button") listOf(block.string(0) to block.string(1)) else block[0].items().take(12).map { it.text() to it.text() }
    val variant = if (UiFenceCards.tone(block.string(2)) == UiTone.Bad) ButtonVariant.Danger else ButtonVariant.Secondary
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        buttons.filter { it.first.isNotBlank() }.forEach { (caption, message) ->
            Button(caption, {
                if (!sent && send != null && message.isNotBlank()) {
                    sent = true
                    send(message)
                }
            }, enabled = !sent && send != null && message.isNotBlank(), variant = variant, size = ButtonSize.Small)
        }
    }
}

@Composable
private fun OpenUiChecklist(block: Block, actions: OpenUiActions) {
    val items = block[0].items().filterIsInstance<Record>().distinctBy { it["label"].text() }.take(50)
    val stateKey = "checklist:${block.string(1).ifBlank { "checklist" }}"
    val saved = actions.saved[stateKey] as? JsonObject
    val captions = items.map { it["label"].text() }
    var chosen by rememberSaveable { mutableStateOf(ArrayList(items.mapIndexedNotNull { index, item ->
        val caption = captions[index]
        val done = (saved?.get(caption) as? JsonPrimitive)?.booleanOrNull ?: ((item["done"] as? Bool)?.checked == true)
        caption.takeIf { done }
    })) }
    val checkShape = RoundedCornerShape(Theme[radii][radiusXSmall])
    val checkInk = Theme[colors][accentText]
    val checkFill = Theme[colors][accentSoft]
    val checkEdge = Theme[colors][strokeStrong]
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { index, item ->
            val caption = captions[index]
            val checked = caption in chosen
            Row(
                Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).toggleable(checked, role = Role.Checkbox) {
                    chosen = if (checked) ArrayList(chosen - caption) else ArrayList(chosen + caption)
                    actions.save?.invoke(stateKey, JsonObject(captions.associateWith { JsonPrimitive(it in chosen) }))
                }.padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(18.dp)
                        .then(if (checked) Modifier.background(checkFill, checkShape) else Modifier)
                        .border(1.dp, if (checked) checkInk else checkEdge, checkShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) UnstyledIcon(Lucide.Check, contentDescription = null, modifier = Modifier.size(13.dp), tint = checkInk)
                }
                OpenUiText(caption, Modifier.weight(1f))
                val note = item["note"].text()
                if (note.isNotEmpty()) OpenUiCaption(note, Modifier.widthIn(max = 88.dp))
            }
        }
    }
}

@Composable
private fun OpenUiChart(block: Block) {
    fun numbers(value: OpenUiLang.Value) = value.items().mapNotNull { (it as? Num)?.number }.take(100)
    when (block.name) {
        "Sparkline" -> {
            val points = numbers(block[0])
            if (points.isEmpty()) return
            val tone = block.string(1).ifBlank {
                when { points.last() > points.first() -> "success"; points.last() < points.first() -> "danger"; else -> "info" }
            }
            val ink = openUiTone(tone)
            Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                val pad = 2.dp.toPx()
                val low = points.min()
                val range = (points.max() - low).takeIf { it > 0 } ?: 1.0
                val path = Path()
                points.forEachIndexed { i, point ->
                    val x = pad + (size.width - 2 * pad).coerceAtLeast(0f) * i / (points.size - 1).coerceAtLeast(1)
                    val y = size.height - pad - ((point - low) / range).toFloat() * (size.height - 2 * pad)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    if (points.size == 1) drawCircle(ink, pad, Offset(x, y))
                }
                drawPath(path, ink, style = Stroke(pad))
            }
        }
        "BarList" -> {
            val entries = block[0].items().filterIsInstance<Record>().take(30)
            val maximum = entries.maxOfOrNull { (it["value"] as Num).number }?.coerceAtLeast(1e-100) ?: return
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                entries.forEach { entry ->
                    OpenUiPair(entry["label"].text(), entry["note"].text().ifBlank { entry["value"].text() })
                    val fraction = ((entry["value"] as Num).number / maximum).coerceIn(0.0, 1.0).toFloat()
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Theme[colors][surface3])) {
                        Spacer(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Theme[colors][accent]))
                    }
                }
            }
        }
        else -> {
            val labels: List<String>
            val series: List<ReplyDataCard.Series>
            val kind = when (block.name) {
                "DonutChart" -> {
                    val entries = block[0].items().filterIsInstance<Record>().take(30)
                    labels = entries.map { it["label"].text() }
                    series = listOf(ReplyDataCard.Series("", entries.map { (it["value"] as Num).number }))
                    ReplyDataCard.ChartKind.Donut
                }
                else -> {
                    labels = block[0].items().map { it.text() }.take(100)
                    series = block[1].items().filterIsInstance<Record>().take(8).map {
                        ReplyDataCard.Series(it["name"].text(), numbers(it["values"]).take(labels.size))
                    }
                    if (block.name == "BarChart") ReplyDataCard.ChartKind.Bar
                    else if (block.flag(2)) ReplyDataCard.ChartKind.Area else ReplyDataCard.ChartKind.Line
                }
            }
            if (labels.isEmpty() || series.none { it.values.isNotEmpty() }) return
            if (block.name == "BarChart" && block.flag(2)) OpenUiStackedBars(labels, series)
            else ChartView(ReplyDataCard.Chart(kind, "", labels, series, ""))
            if (block.name == "DonutChart" && block.string(1).isNotBlank()) OpenUiCaption(block.string(1))
        }
    }
}

@Composable
private fun OpenUiStackedBars(labels: List<String>, series: List<ReplyDataCard.Series>) {
    val inks = rememberDiagramInk().series
    val rows = labels.indices.map { i -> series.map { it.values.getOrNull(i) ?: 0.0 } }
    val high = rows.maxOf { row -> row.sumOf { it.coerceAtLeast(0.0) } }
    val low = rows.minOf { row -> row.sumOf { it.coerceAtMost(0.0) } }
    val span = (high - low).takeIf { it > 0 } ?: 1.0
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(116.dp)) {
            val slot = size.width / rows.size
            fun y(value: Double) = ((high - value) / span).toFloat() * size.height
            rows.forEachIndexed { index, row ->
                var positive = 0.0
                var negative = 0.0
                row.forEachIndexed { s, value ->
                    val base = if (value >= 0) positive else negative
                    val end = base + value
                    if (value >= 0) positive = end else negative = end
                    drawRect(inks[s % inks.size], Offset((index + 0.15f) * slot, y(maxOf(base, end))), Size(slot * 0.7f, kotlin.math.abs(y(base) - y(end))))
                }
            }
        }
        OpenUiCaption(labels.joinToString(" · "))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            series.forEachIndexed { index, set -> Text(set.name, style = Theme[typography][caption], color = inks[index % inks.size]) }
        }
    }
}
