@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import androidx.compose.ui.text.font.FontWeight
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.uicards4.OpenUiLang.Value.Block
import dev.hermeskotlin.core.uicards4.items
import dev.hermeskotlin.core.uicards4.text
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.caption as captionToken
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.floor

internal class OpenUiFormState(
    val values: JsonObject,
    val onEdit: (String, JsonElement) -> Unit,
    val currentInput: MutableMap<String, androidx.compose.foundation.text.input.TextFieldState>,
    val locked: Boolean,
    val errors: Set<String>,
)

@Composable
internal fun OpenUiForm(block: Block, actions: OpenUiActions) {
    val storageKey = "form:${block.string(0)}"
    val saved = actions.saved[storageKey] as? JsonObject
    val specs = remember(block) { openUiFields(block.children(2)).distinctBy { it.string(0) } }
    val start = remember(block, saved) { JsonObject(specs.associate { field ->
        val name = field.string(0)
        name to openUiValue(field, (saved?.get("values") as? JsonObject)?.get(name))
    }) }
    var encoded by rememberSaveable { mutableStateOf(start.toString()) }
    val values = remember(encoded) { runCatching { Json.parseToJsonElement(encoded) as JsonObject }.getOrDefault(start) }
    var sent by rememberSaveable { mutableStateOf((saved?.get("submitted") as? JsonPrimitive)?.booleanOrNull == true) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val errors = if (attempted) specs.filter { it.name in listOf("Input", "Select") && it.flag(3) && openUiAnswer(it, values[it.string(0)]).isBlank() }
        .map { it.string(0) }.toSet() else emptySet()
    val currentInputs = remember { mutableMapOf<String, androidx.compose.foundation.text.input.TextFieldState>() }
    val state = OpenUiFormState(values, { name, value ->
        if (!sent) {
            val current = runCatching { Json.parseToJsonElement(encoded) as JsonObject }.getOrDefault(start)
            encoded = JsonObject(current + (name to value)).toString()
        }
    }, currentInputs, sent, errors)
    val send = actions.send
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(block.string(1), style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text])
        block.children(2).forEach { OpenUiView(it, actions, state) }
        Button(block.string(3).ifBlank { stringResource(Res.string.uicards4_submit) }, {
            attempted = true
            val submitted = JsonObject(values + currentInputs.mapValues { JsonPrimitive(it.value.text.toString().take(2000)) })
            encoded = submitted.toString()
            if (send != null && !sent && specs.none { it.name in listOf("Input", "Select") && it.flag(3) && openUiAnswer(it, submitted[it.string(0)]).isBlank() }) {
                sent = true
                send(openUiFormMessage(block.string(1), specs, submitted))
                actions.save?.invoke(storageKey, buildJsonObject { put("submitted", true); put("values", submitted) })
            }
        }, enabled = !sent && send != null, size = ButtonSize.Small)
    }
}

@Composable
internal fun OpenUiField(field: Block, form: OpenUiFormState) {
    val name = field.string(0)
    val caption = field.string(1)
    val current = form.values[name]
    val problem = if (name in form.errors) stringResource(Res.string.uicards4_required) else null
    when (field.name) {
        "Input" -> {
            val input = rememberTextFieldState((current as? JsonPrimitive)?.content.orEmpty())
            DisposableEffect(input, name) {
                form.currentInput[name] = input
                onDispose { if (form.currentInput[name] == input) form.currentInput.remove(name) }
            }
            val latest by rememberUpdatedState(form.onEdit)
            LaunchedEffect(input) {
                snapshotFlow { input.text.toString().take(2000) }.collect { latest(name, JsonPrimitive(it)) }
            }
            TextField(input, Modifier.fillMaxWidth(), label = caption, placeholder = field.string(2).ifBlank { null }, error = problem, enabled = !form.locked)
        }
        "Select" -> {
            var expanded by remember { mutableStateOf(false) }
            val selected = (current as? JsonPrimitive)?.content.orEmpty()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OpenUiCaption(caption)
                DropdownMenu(expanded, { expanded = it }, maxHeight = 210.dp, items = {
                    field[2].items().take(UiFieldOptionLimit).forEach { option ->
                        MenuAction(option.text(), Lucide.Check) { form.onEdit(name, JsonPrimitive(option.text())) }
                    }
                }) {
                    Button(selected.ifBlank { stringResource(Res.string.uicards4_choose) }, { expanded = true }, enabled = !form.locked,
                        variant = ButtonVariant.Secondary, size = ButtonSize.Small)
                }
                problem?.let { Text(it, style = Theme[typography][captionToken], color = Theme[colors][danger]) }
            }
        }
        "Choice" -> {
            val multiple = field.flag(3)
            val selected = if (multiple) (current as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
                else setOf((current as? JsonPrimitive)?.content.orEmpty())
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OpenUiCaption(caption)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    field[2].items().map { it.text() }.distinct().take(UiFieldOptionLimit).forEach { option ->
                        if (form.locked) {
                            if (option in selected) OpenUiText(option)
                        } else Chip(option, option in selected, onClick = {
                            val value = if (multiple) JsonArray((if (option in selected) selected - option else selected + option).map { JsonPrimitive(it) })
                                else JsonPrimitive(option)
                            form.onEdit(name, value)
                        })
                    }
                }
            }
        }
        "Slider" -> {
            val range = openUiRange(field)
            val value = (current as? JsonPrimitive)?.doubleOrNull ?: range.midpoint
            UiCardRangeSlider(caption, openUiAnswer(field, JsonPrimitive(value)), range.fraction(value), enabled = !form.locked) {
                form.onEdit(name, JsonPrimitive(range.at(it)))
            }
        }
    }
}

private const val UiFieldOptionLimit = 24

internal fun openUiFields(nodes: List<Block>): List<Block> = nodes.flatMap { node ->
    when (node.name) {
        "Input", "Select", "Choice", "Slider" -> listOf(node)
        "Stack", "Grid", "Row", "Card" -> openUiFields(node.children(0))
        "Collapsible" -> openUiFields(node.children(1))
        else -> emptyList()
    }
}

internal fun openUiFormMessage(title: String, fields: List<Block>, values: JsonObject): String = buildString {
    append(title)
    fields.forEach { field ->
        val answer = openUiAnswer(field, values[field.string(0)])
        if (answer.isNotBlank()) append("\n- ${field.string(1)}: $answer")
    }
}

private fun openUiAnswer(field: Block, value: JsonElement?): String = when (field.name) {
    "Slider" -> {
        val number = (value as? JsonPrimitive)?.doubleOrNull ?: openUiRange(field).midpoint
        val shown = if (number == number.toLong().toDouble()) number.toLong().toString() else number.toString()
        listOf(shown, field.string(5)).filter { it.isNotBlank() }.joinToString(" ")
    }
    "Choice" -> if (field.flag(3)) (value as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(", ") else uiFieldText(value)
    else -> uiFieldText(value).trim()
}

private fun openUiValue(field: Block, saved: JsonElement?): JsonElement {
    val options = field[2].items().map { it.text() }.take(UiFieldOptionLimit)
    return when (field.name) {
        "Slider" -> {
            val range = openUiRange(field)
            JsonPrimitive((saved as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }?.coerceIn(range.min, range.max) ?: range.midpoint)
        }
        "Input" -> JsonPrimitive(uiFieldText(saved).take(2000))
        "Choice" -> if (field.flag(3)) JsonArray((saved as? JsonArray).orEmpty().filter { uiFieldText(it) in options })
            else JsonPrimitive(uiFieldText(saved).takeIf { it in options }.orEmpty())
        else -> JsonPrimitive(uiFieldText(saved).takeIf { it in options }.orEmpty())
    }
}

private fun uiFieldText(value: JsonElement?) = (value as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

private data class OpenUiRange(val min: Double, val max: Double, val step: Double) {
    val midpoint get() = at(0.5f)
    fun fraction(value: Double) = if (max == min) 0f else ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
    fun at(fraction: Float): Double {
        val raw = (max - min) * fraction
        val stops = raw / step
        if (!stops.isFinite()) return (min + raw).coerceIn(min, max)
        return (min + floor(stops + 0.5) * step).coerceIn(min, max)
    }
}

private fun openUiRange(field: Block): OpenUiRange {
    val min = field.number(2) ?: 0.0
    val max = (field.number(3) ?: 100.0).coerceAtLeast(min)
    return OpenUiRange(min, max, field.number(4)?.takeIf { it > 0 } ?: 1.0)
}
