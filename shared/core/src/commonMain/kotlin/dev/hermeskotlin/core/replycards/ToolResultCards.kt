package dev.hermeskotlin.core.replycards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * A tool result the app can show as something better than its raw JSON, in the tool row: a `ui` part the tool returned
 * (card, facts, table, options, progress, link, or one of the typed data cards), or an MCP result (the gateway's
 * `{"result": …, "structuredContent": …}` wrapper, or a `CallToolResult`'s `content` blocks: text, images, resources).
 */
sealed interface ToolResultCard {
    /** A typed card, drawn as a reply's ```card would be. */
    data class Data(val card: ReplyDataCard) : ToolResultCard

    data class Table(val title: String, val headers: List<String>, val rows: List<List<String>>) : ToolResultCard

    data class Options(val title: String, val options: List<String>) : ToolResultCard

    data class Link(val title: String, val url: String) : ToolResultCard

    /** An MCP tool's answer: its text blocks, pictures (base64), resources, and structured fields flattened to facts. */
    data class Mcp(
        val texts: List<String>,
        val images: List<Image>,
        val resources: List<Resource>,
        val facts: List<Pair<String, String>>,
        val error: Boolean,
    ) : ToolResultCard

    data class Image(val mime: String, val base64: String)

    data class Resource(val uri: String, val text: String)
}

object ToolResultCards {
    /** Largest output read for a card; the gateway clips tool output already. */
    const val MAX_SOURCE = 200_000
    private const val MAX_FACTS = 40
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** The card for [tool]'s [output], or null to show it as text. */
    fun parse(tool: String, output: String?): ToolResultCard? {
        val text = output?.trim() ?: return null
        if (text.length > MAX_SOURCE || !text.startsWith("{")) return null
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        (root["ui"] as? JsonObject)?.let { ui -> uiPart(ui)?.let { return it } }
        return mcp(tool, root)
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }.orEmpty()

    private fun uiPart(ui: JsonObject): ToolResultCard? {
        val type = ui.str("type", "kind").lowercase()
        return when (type) {
            "table" -> {
                val headers = (ui["columns"] as? JsonArray ?: ui["headers"] as? JsonArray)?.map { cell(it) }.orEmpty()
                val rows = (ui["rows"] as? JsonArray)?.take(200)?.mapNotNull { r ->
                    when (r) {
                        is JsonArray -> r.map { cell(it) }
                        is JsonObject -> if (headers.isNotEmpty()) headers.map { h -> cell(r[h]) } else r.values.map { cell(it) }
                        else -> null
                    }
                }.orEmpty()
                if (rows.isEmpty()) null else ToolResultCard.Table(ui.str("title"), headers, rows)
            }
            "options", "choices" -> {
                val options = (ui["options"] as? JsonArray ?: ui["items"] as? JsonArray)?.take(12)?.mapNotNull { o ->
                    (o as? JsonPrimitive)?.contentOrNull ?: (o as? JsonObject)?.str("label", "title", "name")?.takeIf { it.isNotEmpty() }
                }.orEmpty()
                if (options.isEmpty()) null else ToolResultCard.Options(ui.str("title", "question"), options)
            }
            "link" -> ui.str("url", "href").takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { ToolResultCard.Link(ui.str("title", "label").ifEmpty { it }, it) }
            "facts" -> {
                val facts = factsOf(ui["facts"] ?: ui["items"])
                if (facts.isEmpty()) null else ToolResultCard.Data(ReplyDataCard.Card(ui.str("title"), "", "", null, facts))
            }
            else -> ReplyDataCards.fromJson(if (type.isEmpty()) JsonObject(ui + ("type" to JsonPrimitive("card"))) else ui)?.let { ToolResultCard.Data(it) }
        }
    }

    private fun cell(e: JsonElement?): String = when (e) {
        null, is JsonNull -> ""
        is JsonPrimitive -> e.contentOrNull.orEmpty()
        else -> e.toString().take(200)
    }.take(200)

    private fun factsOf(e: JsonElement?): List<Pair<String, String>> = when (e) {
        is JsonObject -> e.entries.take(MAX_FACTS).map { (k, v) -> k to cell(v) }
        is JsonArray -> e.take(MAX_FACTS).mapNotNull { f -> (f as? JsonObject)?.let { it.str("label", "name", "key") to it.str("value") }?.takeIf { it.first.isNotEmpty() } }
        else -> emptyList()
    }

    /** Whether [tool] is an MCP tool by Hermes's naming (`mcp_<server>_<tool>`), or the result has MCP's shape. */
    private fun mcp(tool: String, root: JsonObject): ToolResultCard? {
        val content = root["content"] as? JsonArray
        val structured = root["structuredContent"] ?: root["structured_content"]
        val isMcpName = tool.startsWith("mcp_") || tool.startsWith("mcp__")
        val result = root["result"]
        if (content == null && structured == null && !(isMcpName && result != null)) return null
        val texts = ArrayList<String>()
        val images = ArrayList<ToolResultCard.Image>()
        val resources = ArrayList<ToolResultCard.Resource>()
        content?.take(50)?.forEach { block ->
            val b = block as? JsonObject ?: return@forEach
            when (b.str("type")) {
                "text" -> b.str("text").takeIf { it.isNotEmpty() }?.let(texts::add)
                "image" -> {
                    val data = b.str("data")
                    val mime = b.str("mimeType", "mime_type").ifEmpty { "image/png" }
                    if (data.isNotEmpty() && data.length < 4_000_000 && mime.startsWith("image/")) images += ToolResultCard.Image(mime, data)
                }
                "resource" -> (b["resource"] as? JsonObject)?.let { r -> resources += ToolResultCard.Resource(r.str("uri"), r.str("text").take(2000)) }
                "resource_link" -> resources += ToolResultCard.Resource(b.str("uri"), b.str("name", "title"))
            }
        }
        when (result) {
            is JsonPrimitive -> result.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(texts::add)
            is JsonObject, is JsonArray -> if (structured == null) texts += result.toString().take(4000)
            else -> Unit
        }
        val facts = when (val s = structured ?: (result as? JsonObject)) {
            is JsonObject -> flatten(s)
            else -> emptyList()
        }
        val error = (root["isError"] as? JsonPrimitive)?.booleanOrNull == true || root.containsKey("error") && texts.isEmpty()
        if (root.containsKey("error") && texts.isEmpty()) cell(root["error"]).takeIf { it.isNotEmpty() }?.let(texts::add)
        if (texts.isEmpty() && images.isEmpty() && resources.isEmpty() && facts.isEmpty()) return null
        // If the only text is the structured content's own JSON, the facts say it better.
        if (facts.isNotEmpty() && texts.size == 1 && texts[0].startsWith("{")) texts.clear()
        return ToolResultCard.Mcp(texts.map { it.take(4000) }, images.take(4), resources.take(10), facts, error)
    }

    /** A structured object as `a.b: value` facts, breadth first with a queue (no recursion), capped. */
    fun flatten(root: JsonObject): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val queue = ArrayDeque<Pair<String, JsonElement>>()
        root.entries.forEach { (k, v) -> queue.addLast(k to v) }
        var visited = 0
        while (queue.isNotEmpty() && out.size < MAX_FACTS && visited < 400) {
            visited++
            val (path, value) = queue.removeFirst()
            when (value) {
                is JsonPrimitive -> out += path to cell(value)
                is JsonObject -> if (path.count { it == '.' } < 3) value.entries.take(20).forEach { (k, v) -> queue.addLast("$path.$k" to v) } else out += path to value.toString().take(120)
                is JsonArray -> if (value.all { it is JsonPrimitive }) out += path to value.joinToString(", ") { cell(it) }.take(300)
                else out += path to "${value.size} items"
            }
        }
        return out
    }
}
