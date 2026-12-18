package dev.hermeskotlin.core.uicards4

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One component of a ```ui fence: data only. Every property but [type], [children] and [id] stays in [props] as
 * written, so the renderer can learn new components without the parser changing.
 */
class UiCardNode internal constructor(
    val type: String,
    val props: JsonObject,
    val children: List<UiCardNode>,
    val id: String?,
) {
    /** A string property; blank counts as missing. Numbers are read as their text (a model writes `"value": 12`). */
    fun string(key: String): String? =
        (props[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.takeIf { it.isNotBlank() }

    fun double(key: String): Double? = string(key)?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    fun int(key: String): Int? = double(key)?.toInt()

    fun bool(key: String): Boolean? = when (string(key)?.trim()?.lowercase()) {
        "true", "1", "yes", "on" -> true
        "false", "0", "no", "off" -> false
        else -> null
    }

    fun array(key: String): JsonArray? = props[key] as? JsonArray

    /** The text elements of an array property; objects and nulls are skipped. */
    fun strings(key: String): List<String> =
        array(key)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull }.orEmpty()

    /** The event a button names, on itself or in its action object. */
    fun event(): String? = string("event") ?: ((props["action"] as? JsonObject)?.get("event") as? JsonPrimitive)
        ?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    /** `[value, label]` pairs from `options`: plain strings, or objects with value/id and label/text. */
    fun options(): List<Pair<String, String>> = array("options")?.mapNotNull { option ->
        when (option) {
            is JsonPrimitive -> option.takeIf { it !is JsonNull }?.contentOrNull?.let { it to it }
            is JsonObject -> {
                fun f(k: String) = (option[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
                val value = f("value") ?: f("id") ?: f("label") ?: f("text")
                val label = f("label") ?: f("text") ?: value
                if (value != null && label != null) value to label else null
            }
            else -> null
        }
    }.orEmpty().take(UiFenceCards.MAX_OPTIONS)

    /** What a button does: a kind string using the node's own `text`/`url`, or an action object. */
    fun action(): UiCardAction? = when (val raw = props["action"]) {
        null -> if (event() != null) UiCardAction.Send(null) else null
        is JsonPrimitive -> if (raw.isString) kindAction(raw.content, string("text"), string("url")) else null
        is JsonObject -> actionObject(raw)
        else -> null
    }

    private fun actionObject(obj: JsonObject): UiCardAction? {
        fun s(k: String) = (obj[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
        when ((s("kind") ?: s("type"))?.trim()?.lowercase()) {
            "send" -> return UiCardAction.Send(s("text") ?: s("send"))
            "copy" -> return UiCardAction.Copy(s("text") ?: s("copy") ?: string("text"))
            "open" -> return UiFenceCards.safeOpen(s("url") ?: s("open") ?: string("url"))
            null -> Unit
            else -> return null
        }
        if ("send" in obj) return UiCardAction.Send(s("send") ?: s("text"))
        if ("copy" in obj) return UiCardAction.Copy(s("copy") ?: s("text"))
        if ("open" in obj) return UiFenceCards.safeOpen(s("open") ?: s("url"))
        return s("text")?.let { UiCardAction.Send(it) } ?: if (s("event") != null) UiCardAction.Send(null) else null
    }

    private fun kindAction(kind: String, text: String?, url: String?): UiCardAction? = when (kind.trim().lowercase()) {
        "send" -> UiCardAction.Send(text)
        "copy" -> UiCardAction.Copy(text)
        "open" -> UiFenceCards.safeOpen(url)
        else -> null
    }
}

/** A button's action. A send happens only on the user's tap, once. */
sealed interface UiCardAction {
    data class Send(val text: String?) : UiCardAction
    data class Copy(val text: String?) : UiCardAction
    data class Open(val url: String) : UiCardAction
}

sealed interface UiCardParse {
    data class Ok(val root: UiCardNode) : UiCardParse
    data class Error(val reason: String) : UiCardParse
}

/**
 * The ```ui fence: one JSON component tree (or an array, drawn as a stack) the agent writes in its reply, learnt from
 * the bundled skill ([UiCardsSkill]). Anything over the limits, or not JSON, fails and the block stays code.
 */
object UiFenceCards {
    const val FENCE_LANGUAGE = "ui"
    const val MAX_DEPTH = 12
    const val MAX_NODES = 200
    const val MAX_TEXT = 4_000
    const val MAX_SOURCE = 120_000
    const val MAX_TABLE_ROWS = 50
    const val MAX_TABLE_COLUMNS = 8
    const val MAX_CHART_POINTS = 200
    const val MAX_OPTIONS = 24

    /** The components the renderer draws, by their canonical names (after [canonical]). */
    val KNOWN: Set<String> = setOf(
        "card", "stack", "row", "grid", "divider", "text", "heading", "callout", "metric", "badge", "table", "chart",
        "list", "progress", "code", "button", "choice", "slider", "toggle", "checklist",
    )

    fun claims(language: String?): Boolean = language?.trim()?.lowercase() == FENCE_LANGUAGE

    fun parse(code: String): UiCardParse {
        if (code.length > MAX_SOURCE) return UiCardParse.Error("too long")
        val root = runCatching { Json.parseToJsonElement(code) }.getOrNull() ?: return UiCardParse.Error("malformed json")
        return try {
            val node = Parser().root(root)
            if (!drawsSomething(node)) UiCardParse.Error("no known component") else UiCardParse.Ok(node)
        } catch (e: ParseError) {
            UiCardParse.Error(e.reason)
        }
    }

    /** [parse] that never throws: null when the block should stay code. */
    fun parseOrNull(code: String): UiCardNode? = runCatching { (parse(code) as? UiCardParse.Ok)?.root }.getOrNull()

    /** Component names the renderer knows, with the aliases a model may write for them. */
    fun canonical(raw: String): String = when (val t = raw.trim().lowercase()) {
        "stack", "column", "vstack", "vertical", "form", "section" -> "stack"
        "row", "hstack", "horizontal" -> "row"
        "divider", "hr", "separator", "rule" -> "divider"
        "text", "paragraph" -> "text"
        "heading", "header", "title" -> "heading"
        "callout", "alert", "note" -> "callout"
        "metric", "kpi", "stat" -> "metric"
        "badge", "tag", "pill" -> "badge"
        "chart", "graph" -> "chart"
        "list", "items" -> "list"
        "progress", "progressbar", "progress-bar" -> "progress"
        "code", "codeblock", "code-block", "pre" -> "code"
        "button", "action" -> "button"
        "choice", "radio", "select", "segmented" -> "choice"
        "slider", "range" -> "slider"
        "toggle", "switch", "checkbox" -> "toggle"
        "checklist", "checks", "multiselect" -> "checklist"
        else -> t
    }

    /** Tones folded to the five the design system tints. */
    fun tone(raw: String?): UiTone = when (raw?.trim()?.lowercase()) {
        "good", "success", "positive", "ok", "pass" -> UiTone.Good
        "warn", "warning", "caution" -> UiTone.Warn
        "bad", "danger", "error", "negative", "fail" -> UiTone.Bad
        "info", "accent", "note" -> UiTone.Info
        else -> UiTone.Neutral
    }

    /**
     * The message a Send posts as the user: the action's own text, else the event name it names, then one
     * `- label: value` line per input on the card the user set, so the agent hears what was chosen.
     */
    fun sendText(action: UiCardAction.Send, button: UiCardNode, fields: List<Pair<String, String>>): String {
        val head = action.text?.takeIf { it.isNotBlank() }
            ?: button.event()
            ?: button.string("text") ?: button.string("label")
            ?: "ok"
        val lines = fields.filter { it.second.isNotBlank() }.map { (label, value) -> "- $label: $value" }
        return (listOf(head) + lines).joinToString("\n")
    }

    /** Only http, https and mailto open, and never with control characters. */
    fun safeOpen(url: String?): UiCardAction.Open? {
        val t = url?.trim().orEmpty()
        val colon = t.indexOf(':')
        if (colon <= 0) return null
        if (t.substring(0, colon).lowercase() !in setOf("http", "https", "mailto")) return null
        if (t.any { it.code < 0x20 || it.code == 0x7F }) return null
        return UiCardAction.Open(t)
    }

    /** A cell's text: strings as they are, numbers as written, nested values as JSON. */
    fun cellText(element: JsonElement): String = when (element) {
        is JsonNull -> ""
        is JsonPrimitive -> element.contentOrNull.orEmpty()
        else -> element.toString()
    }

    private fun drawsSomething(node: UiCardNode): Boolean = canonical(node.type) in KNOWN || node.children.any(::drawsSomething)

    private class ParseError(val reason: String) : RuntimeException(reason)

    private class Parser {
        private var nodes = 0

        fun root(element: JsonElement): UiCardNode = when (element) {
            is JsonObject -> node(element, 1)
            is JsonArray -> {
                count()
                UiCardNode("stack", JsonObject(emptyMap()), element.map { node(element = it as? JsonObject ?: fail("child is not an object"), depth = 2) }, null)
            }
            else -> fail("root must be an object or array")
        }

        private fun node(element: JsonObject, depth: Int): UiCardNode {
            if (depth > MAX_DEPTH) fail("too deep")
            count()
            val type = (element["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
                ?: fail("missing type")
            check(type)
            val id = when (val raw = element["id"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> raw.content.also(::check)
                else -> fail("id must be a string")
            }
            val children = when (val raw = element["children"]) {
                null, is JsonNull -> emptyList()
                is JsonArray -> raw.map { node(it as? JsonObject ?: fail("child is not an object"), depth + 1) }
                else -> fail("children must be an array")
            }
            val props = JsonObject(element.filterKeys { it != "type" && it != "children" && it != "id" })
            checkStrings(props, 0)
            return UiCardNode(type.lowercase(), props, children, id)
        }

        private fun count() {
            if (++nodes > MAX_NODES) fail("too many nodes")
        }

        private fun checkStrings(element: JsonElement, depth: Int) {
            if (depth > MAX_DEPTH * 2) fail("too deep")
            when (element) {
                is JsonPrimitive -> if (element.isString) check(element.content)
                is JsonArray -> element.forEach { checkStrings(it, depth + 1) }
                is JsonObject -> element.values.forEach { checkStrings(it, depth + 1) }
            }
        }

        private fun check(text: String) {
            if (text.length > MAX_TEXT) fail("string too long")
        }

        private fun fail(reason: String): Nothing = throw ParseError(reason)
    }
}

/** The five tones cards are tinted with (both card formats share them). */
enum class UiTone { Neutral, Good, Warn, Bad, Info }
