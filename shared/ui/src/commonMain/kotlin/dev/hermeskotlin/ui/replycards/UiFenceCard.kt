@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.ReplyDataCard
import dev.hermeskotlin.core.uicards4.UiFenceCards
import dev.hermeskotlin.core.uicards4.UiTone
import dev.hermeskotlin.core.uicards4.UiCardAction
import dev.hermeskotlin.core.uicards4.UiCardNode
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.designsystem.components.CodeView
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.dangerSoft
import dev.hermeskotlin.designsystem.heading
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.successSoft
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.surface3
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textMuted
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.warningSoft
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.round

/**
 * Draws a `ui` fence the model wrote as native Compose: cards, text, metrics, tables, charts and the small
 * form controls whose values a Send button carries back to the agent.
 */
@Composable
internal fun UiFenceCard(block: UiCardNode, modifier: Modifier = Modifier) {
    val blockHash = remember(block) { uiCardContentHash(block) }
    val values = remember(block) { mutableStateMapOf<String, String>() }
    val host = LocalReplyCardsHost.current
    val send = host?.takeUnless { it.running || it.questionOpen }?.send
    var sent by rememberSaveable(blockHash) { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    CompositionLocalProvider(LocalUiCardCanSend provides (!sent && send != null)) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ReplyCardGap)) {
            UiCardNodeView(
                node = block,
                path = "root",
                blockHash = blockHash,
                values = values,
                onAction = { node, action ->
                    when (action) {
                        is UiCardAction.Send -> if (!sent && send != null) {
                            sent = true
                            send(UiFenceCards.sendText(action, node, values.toList()))
                        }
                        is UiCardAction.Copy -> action.text?.takeIf { it.isNotBlank() }?.let { words ->
                            scope.launch { clipboard.setClipEntry(plainTextClipEntry(words)) }
                        }
                        is UiCardAction.Open -> { runCatching { uriHandler.openUri(action.url) } }
                    }
                },
            )
        }
    }
}

private val LocalUiCardCanSend = compositionLocalOf { false }

/** The card's content as one hash, so a form keeps its values while scrolling and starts fresh when the model redraws it. */
private fun uiCardContentHash(node: UiCardNode): Int {
    var hash = 31 * node.type.hashCode() + node.id.hashCode()
    hash = 31 * hash + node.props.toString().hashCode()
    node.children.forEach { hash = 31 * hash + uiCardContentHash(it) }
    return hash
}

@Composable
private fun UiCardNodeView(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
    onAction: (UiCardNode, UiCardAction) -> Unit,
) {
    when (UiFenceCards.canonical(node.type)) {
        "card", "stack" -> UiCardStack(node, path, blockHash, values, onAction)
        "row" -> UiCardRow(node, path, blockHash, values, onAction)
        "grid" -> UiCardGrid(node, path, blockHash, values, onAction)
        "divider" -> Box(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
        "text" -> UiCardText(node)
        "heading" -> UiCardHeading(node)
        "callout" -> UiCardCallout(node)
        "metric" -> UiCardMetric(node)
        "badge" -> UiCardBadge(node)
        "table" -> UiCardTable(node)
        "chart" -> UiCardChart(node)
        "list" -> UiCardList(node)
        "progress" -> UiCardProgress(node)
        "code" -> UiCardCode(node)
        "button" -> UiCardButton(node, onAction)
        "choice" -> UiCardChoice(node, path, blockHash, values)
        "slider" -> UiCardSlider(node, path, blockHash, values)
        "toggle" -> UiCardToggle(node, path, blockHash, values)
        "checklist" -> UiCardChecklist(node, path, blockHash, values)
        else -> UiCardChildren(node, path, blockHash, values, onAction)
    }
}

@Composable
private fun UiCardStack(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
    onAction: (UiCardNode, UiCardAction) -> Unit,
) {
    val title = node.string("title")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ReplyCardGap)) {
        if (title != null) {
            Text(title, style = Theme[typography][heading], color = Theme[colors][textColor])
        }
        node.children.forEachIndexed { index, child ->
            UiCardNodeView(child, "$path/$index", blockHash, values, onAction)
        }
    }
}

@Composable
private fun UiCardRow(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
    onAction: (UiCardNode, UiCardAction) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        node.children.forEachIndexed { index, child ->
            UiCardNodeView(child, "$path/$index", blockHash, values, onAction)
        }
    }
}

@Composable
private fun UiCardGrid(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
    onAction: (UiCardNode, UiCardAction) -> Unit,
) {
    val columns = (node.int("columns") ?: 2).coerceIn(1, 6)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        node.children.chunked(columns).forEachIndexed { rowIndex, cells ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cells.forEachIndexed { columnIndex, child ->
                    Box(Modifier.weight(1f)) {
                        UiCardNodeView(child, "$path/${rowIndex * columns + columnIndex}", blockHash, values, onAction)
                    }
                }
                repeat(columns - cells.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun UiCardChildren(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
    onAction: (UiCardNode, UiCardAction) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        node.children.forEachIndexed { index, child ->
            UiCardNodeView(child, "$path/$index", blockHash, values, onAction)
        }
    }
}

@Composable
private fun UiCardText(node: UiCardNode) {
    val text = node.string("text") ?: node.string("content") ?: return
    Text(text, style = Theme[typography][bodySmall], color = toneForeground(node.string("tone")))
}

@Composable
private fun UiCardHeading(node: UiCardNode) {
    val text = node.string("text") ?: node.string("title") ?: return
    Text(text, style = Theme[typography][heading], color = toneForeground(node.string("tone")))
}

@Composable
private fun UiCardCallout(node: UiCardNode) {
    val text = node.string("text") ?: node.string("content") ?: return
    val tone = UiFenceCards.tone(node.string("tone"))
    val (fill, foreground) = toneColors(tone)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Theme[radii][radiusMedium]))
            .background(fill)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        node.string("title")?.let {
            Text(it, style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold), color = foreground)
        }
        Text(text, style = Theme[typography][body], color = foreground)
    }
}

@Composable
private fun UiCardMetric(node: UiCardNode) {
    val label = node.string("label")
    val value = node.string("value") ?: return
    val note = node.string("note")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (label != null) {
            Text(label, style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
        Text(value, style = Theme[typography][heading], color = toneForeground(node.string("tone")))
        if (note != null) {
            Text(note, style = Theme[typography][caption], color = Theme[colors][textMuted])
        }
    }
}

@Composable
private fun UiCardBadge(node: UiCardNode) {
    val text = node.string("text") ?: node.string("label") ?: return
    val (fill, foreground) = toneColors(UiFenceCards.tone(node.string("tone")))
    Row {
        Box(Modifier.clip(CircleShape).background(fill).padding(horizontal = 8.dp, vertical = 3.dp)) {
            Text(text, style = Theme[typography][label], color = foreground)
        }
    }
}

@Composable
private fun UiCardTable(node: UiCardNode) {
    val columns = node.strings("columns").take(UiFenceCards.MAX_TABLE_COLUMNS)
    val rows = node.array("rows")
        ?.mapNotNull { it as? JsonArray }
        ?.take(UiFenceCards.MAX_TABLE_ROWS)
        ?: emptyList()
    val width = maxOf(columns.size, rows.maxOfOrNull { it.size.coerceAtMost(UiFenceCards.MAX_TABLE_COLUMNS) } ?: 0)
    if (width == 0) return
    val numeric = List(width) { i -> rows.isNotEmpty() && rows.all { cell ->
        cell.getOrNull(i)?.let { UiFenceCards.cellText(it).trim().trimStart('$', '€', '£').replace(",", "").removeSuffix("%").toDoubleOrNull() } != null
    } }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Theme[radii][radiusMedium]))
            .border(1.dp, Theme[colors][stroke], RoundedCornerShape(Theme[radii][radiusMedium])),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        if (columns.isNotEmpty()) {
            UiCardTableRow(columns, header = true, numeric)
        }
        rows.forEachIndexed { index, row ->
            if (index > 0 || columns.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Theme[colors][stroke]))
            }
            UiCardTableRow(row.take(width).map { UiFenceCards.cellText(it) }, header = false, numeric)
        }
    }
}

@Composable
private fun UiCardTableRow(cells: List<String>, header: Boolean, numeric: List<Boolean>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
        numeric.forEachIndexed { index, alignEnd ->
            Text(
                cells.getOrNull(index).orEmpty(),
                style = if (header) Theme[typography][label] else Theme[typography][bodySmall],
                color = if (header) Theme[colors][textTertiary] else Theme[colors][textColor],
                modifier = Modifier.weight(1f),
                textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
            )
        }
    }
}

@Composable
private fun UiCardChart(node: UiCardNode) {
    val series = remember(node) { node.chartSeries() }
    val count = series.maxOfOrNull { it.values.size } ?: return
    val suppliedLabels = node.strings("labels").take(UiFenceCards.MAX_CHART_POINTS)
    val labels = List(count) { suppliedLabels.getOrNull(it).orEmpty() }
    val kind = when (node.string("kind")?.trim()?.lowercase()) {
        "line" -> ReplyDataCard.ChartKind.Line
        "area" -> ReplyDataCard.ChartKind.Area
        "pie" -> ReplyDataCard.ChartKind.Pie
        "donut" -> ReplyDataCard.ChartKind.Donut
        else -> ReplyDataCard.ChartKind.Bar
    }
    ChartView(ReplyDataCard.Chart(kind, "", labels, series.map { ReplyDataCard.Series(it.name.orEmpty(), it.values) }, node.string("unit").orEmpty()))
}

@Composable
private fun UiCardList(node: UiCardNode) {
    val items = node.array("items") ?: node.array("children") ?: return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        items.take(50).forEach { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 5.dp).size(5.dp).clip(CircleShape).background(Theme[colors][accent]))
                when (item) {
                    is JsonObject -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        val title = (item["title"] as? JsonPrimitive)?.contentOrNull
                            ?: (item["text"] as? JsonPrimitive)?.contentOrNull
                        val detail = (item["detail"] as? JsonPrimitive)?.contentOrNull
                            ?: (item["note"] as? JsonPrimitive)?.contentOrNull
                        if (title != null) Text(title, style = Theme[typography][body], color = Theme[colors][textColor])
                        if (detail != null) Text(detail, style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    }
                    else -> Text(UiFenceCards.cellText(item), style = Theme[typography][body], color = Theme[colors][textColor], modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun UiCardProgress(node: UiCardNode) {
    val labelText = node.string("label")
    val value = node.double("value") ?: 0.0
    val max = (node.double("max") ?: 100.0).takeIf { it > 0.0 } ?: 100.0
    val fraction = (value / max).coerceIn(0.0, 1.0).toFloat()
    // Air above and below, so the bar never crowds a table over it or a button under it.
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (labelText != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(labelText, style = Theme[typography][label], color = Theme[colors][textSecondary])
                Text(uiCardNumberText(fraction * 100.0) + "%", style = Theme[typography][caption], color = Theme[colors][textSecondary])
            }
        }
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Theme[colors][dev.hermeskotlin.designsystem.strokeStrong]),
        ) {
            Box(Modifier.fillMaxWidth(fraction).height(8.dp).clip(CircleShape).background(Theme[colors][accent]))
        }
    }
}

@Composable
private fun UiCardCode(node: UiCardNode) {
    val text = node.string("text") ?: node.string("code") ?: return
    CodeView(
        text = text,
        language = node.string("language"),
        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
    )
}

@Composable
private fun UiCardButton(node: UiCardNode, onAction: (UiCardNode, UiCardAction) -> Unit) {
    val action = node.action() ?: return
    // A model may send an empty text (or only whitespace): fall through to its label, event, then the action's
    // own name, so a button is never a blank circle.
    val text = sequenceOf(node.string("text"), node.string("label"), node.event())
        .firstOrNull { !it.isNullOrBlank() }
        ?: when (action) {
            is UiCardAction.Send -> "Send"
            is UiCardAction.Copy -> "Copy"
            is UiCardAction.Open -> "Open"
        }
    val variant = when (UiFenceCards.tone(node.string("tone"))) {
        UiTone.Bad -> ButtonVariant.Danger
        UiTone.Info -> ButtonVariant.Primary
        UiTone.Neutral -> ButtonVariant.Secondary
        else -> ButtonVariant.Outline
    }
    Button(
        text = text,
        onClick = { onAction(node, action) },
        variant = variant,
        size = ButtonSize.Small,
        enabled = action !is UiCardAction.Send || LocalUiCardCanSend.current,
    )
}

@Composable
private fun UiCardChoice(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
) {
    val options = node.options()
    val fieldKey = node.fieldKey(path)
    var selected by rememberSaveable(blockHash, path) {
        mutableStateOf(node.string("value").orEmpty())
    }
    SideEffect { values[fieldKey] = selected }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.string("label")?.let {
            Text(it, style = Theme[typography][label], color = Theme[colors][textSecondary])
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { option ->
                Chip(
                    text = option.second,
                    selected = selected == option.first,
                    onClick = { selected = option.first },
                )
            }
        }
    }
}

@Composable
private fun UiCardSlider(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
) {
    val min = (node.double("min") ?: 0.0).coerceIn(-1e12, 1e12)
    val max = (node.double("max") ?: 100.0).coerceIn(-1e12, 1e12).takeIf { it > min } ?: (min + 100.0)
    val step = (node.double("step") ?: 1.0).takeIf { it > 0 } ?: 1.0
    val initial = (node.double("value") ?: min).coerceIn(min, max)
    val fieldKey = node.fieldKey(path)
    var value by rememberSaveable(blockHash, path) { mutableStateOf(initial) }
    val shown = uiCardNumberText(value)
    SideEffect { values[fieldKey] = shown }
    UiCardRangeSlider(node.string("label").orEmpty(), shown, ((value - min) / (max - min)).toFloat(), enabled = true) { fraction ->
        val offset = fraction * (max - min)
        val stops = offset / step
        val snapped = if (stops.isFinite()) kotlin.math.floor(stops + 0.5) * step else offset
        value = (min + snapped).coerceIn(min, max)
    }
}

@Composable
private fun UiCardToggle(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
) {
    val fieldKey = node.fieldKey(path)
    var checked by rememberSaveable(blockHash, path) { mutableStateOf(node.bool("value") ?: false) }
    SideEffect { values[fieldKey] = checked.toString() }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { checked = !checked }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            node.string("label") ?: node.string("text") ?: "",
            style = Theme[typography][body],
            color = Theme[colors][textColor],
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked)
    }
}

@Composable
private fun UiCardChecklist(
    node: UiCardNode,
    path: String,
    blockHash: Int,
    values: MutableMap<String, String>,
) {
    val options = node.options()
    val fieldKey = node.fieldKey(path)
    var selected by rememberSaveable(blockHash, path) {
        mutableStateOf(node.strings("values").toCollection(ArrayList()))
    }
    val chosen = selected.toSet()
    SideEffect { values[fieldKey] = chosen.joinToString(", ") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.string("label")?.let {
            Text(it, style = Theme[typography][label], color = Theme[colors][textSecondary])
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { option ->
                Chip(
                    text = option.second,
                    selected = option.first in chosen,
                    onClick = {
                        selected = if (option.first in chosen) {
                            ArrayList(chosen - option.first)
                        } else {
                            ArrayList(chosen + option.first)
                        }
                    },
                )
            }
        }
    }
}

private fun UiCardNode.fieldKey(path: String): String = id?.takeIf { it.isNotBlank() } ?: string("label") ?: path

private data class UiCardSeries(val name: String?, val values: List<Double>)

private fun UiCardNode.chartSeries(): List<UiCardSeries> {
    val fromSeries = array("series")?.mapNotNull { element ->
        when (element) {
            is JsonObject -> {
                val values = (element["values"] as? JsonArray)?.mapNotNull { value ->
                    (value as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() && kotlin.math.abs(it) <= 1e100 }
                }.orEmpty().take(UiFenceCards.MAX_CHART_POINTS)
                val name = (element["name"] as? JsonPrimitive)?.contentOrNull
                if (values.isEmpty()) null else UiCardSeries(name, values)
            }
            is JsonArray -> {
                val values = element.mapNotNull { value ->
                    (value as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() && kotlin.math.abs(it) <= 1e100 }
                }.take(UiFenceCards.MAX_CHART_POINTS)
                if (values.isEmpty()) null else UiCardSeries(null, values)
            }
            else -> null
        }
    }.orEmpty().take(8)
    if (fromSeries.isNotEmpty()) return fromSeries
    val values = array("values")?.mapNotNull { value ->
        (value as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() && kotlin.math.abs(it) <= 1e100 }
    }.orEmpty().take(UiFenceCards.MAX_CHART_POINTS)
    return if (values.isEmpty()) emptyList() else listOf(UiCardSeries(null, values))
}

@Composable
private fun toneForeground(rawTone: String?): Color = when (UiFenceCards.tone(rawTone)) {
    UiTone.Good -> Theme[colors][success]
    UiTone.Warn -> Theme[colors][warning]
    UiTone.Bad -> Theme[colors][danger]
    UiTone.Info -> Theme[colors][accentText]
    else -> Theme[colors][textColor]
}

@Composable
private fun toneColors(tone: UiTone): Pair<Color, Color> = when (tone) {
    UiTone.Good -> Theme[colors][successSoft] to Theme[colors][success]
    UiTone.Warn -> Theme[colors][warningSoft] to Theme[colors][warning]
    UiTone.Bad -> Theme[colors][dangerSoft] to Theme[colors][danger]
    UiTone.Info -> Theme[colors][accentSoft] to Theme[colors][accentText]
    else -> Theme[colors][surface2] to Theme[colors][textSecondary]
}

private fun uiCardNumberText(value: Double): String {
    val rounded = round(value * 1000.0) / 1000.0
    return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
}
