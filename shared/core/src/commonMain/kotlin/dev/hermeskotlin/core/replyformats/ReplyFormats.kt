package dev.hermeskotlin.core.replyformats

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Reply formats designed with the agent (round 4, replies4). A format names a layout the app draws natively and the
 * fields it shows; a reply that holds a ```luna-format block naming an approved format is drawn as that format's card,
 * its source a tap away (Show original). The user designs one from a reply ("Design a format…" in its menu): the agent
 * answers with a ```luna-format-draft block, drawn as a preview with Approve. Approved formats are kept per gateway and
 * profile ([key]) in the app's settings, and the kyllene-reply-cards plugin, when the gateway has it, tells the agent
 * about them on every turn. Everything is drawn from parsed, checked data; a block that doesn't fit stays code.
 */
@Serializable
data class ReplyFormatSpec(
    /** Lower-case letters, digits and dashes, 1-32 long: what a reply's block names. */
    val id: String,
    val name: String,
    val layout: ReplyFormatLayout,
    /** When to use it, in the agent's words: the plugin hands it to the agent. */
    val description: String = "",
    /** The fields it shows, in order: a comparison's columns (the first pinned), a card's rows, a ticket's extras. */
    val fields: List<ReplyFormatField> = emptyList(),
    /** Example data in the layout's shape, as JSON: drawn as the preview. */
    val sample: String = "",
    /** The gateway and profile it belongs to ([ReplyFormats.key]); empty for the built-in ones. */
    val key: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class ReplyFormatField(val key: String, val label: String)

@Serializable
enum class ReplyFormatLayout {
    /** A trip as tickets: legs with their line, times, platform and stops (transit). */
    Tickets,

    /** Options side by side as a table whose first column stays put and whose columns sort (flights). */
    Compare,

    /** One thing's fields as a card of labelled values. */
    Fields,
}

/** What a ```luna-format block holds once checked against its format, ready to draw. */
sealed interface ReplyFormatCard {
    val spec: ReplyFormatSpec
    val title: String
    val summary: String

    data class Stop(val name: String, val time: String)

    data class Leg(
        val mode: String,
        val line: String,
        val from: String,
        val to: String,
        val depart: String,
        val arrive: String,
        val platform: String,
        val duration: String,
        val stops: List<Stop>,
        val note: String,
        /** The format's own fields this leg has, labelled. */
        val extras: List<Pair<String, String>>,
    )

    data class Tickets(override val spec: ReplyFormatSpec, override val title: String, override val summary: String, val legs: List<Leg>) : ReplyFormatCard

    data class Compare(
        override val spec: ReplyFormatSpec,
        override val title: String,
        override val summary: String,
        val columns: List<ReplyFormatField>,
        val rows: List<List<String>>,
    ) : ReplyFormatCard {
        /** The rows as a Markdown table, for the reply renderer's table (sorting and the pinned column come with it). */
        fun markdownTable(): String = buildString {
            fun cell(s: String) = s.replace("\\", "\\\\").replace("|", "\\|").replace("\n", " ").trim().ifEmpty { "—" }
            append(columns.joinToString(" | ", "| ", " |") { cell(it.label) }).append('\n')
            append(columns.joinToString(" | ", "| ", " |") { "---" })
            for (row in rows) append('\n').append(row.joinToString(" | ", "| ", " |") { cell(it) })
        }
    }

    data class Fields(override val spec: ReplyFormatSpec, override val title: String, override val summary: String, val rows: List<Pair<String, String>>) : ReplyFormatCard
}

object ReplyFormats {
    const val LANGUAGE = "luna-format"
    const val DRAFT_LANGUAGE = "luna-format-draft"
    const val MAX_SOURCE = 24_000
    const val MAX_FORMATS = 40
    private const val MAX_ITEMS = 60
    private const val MAX_FIELDS = 12
    private const val MAX_TEXT = 400
    private val ID = Regex("^[a-z0-9][a-z0-9-]{0,31}$")
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** Where a format is kept: the gateway's address and the profile (null: the one the gateway starts with). */
    fun key(gateway: String, profile: String?): String = gateway + (profile?.takeIf { it.isNotBlank() }?.let { "#$it" } ?: "")

    /** The profile part of a [key] (null: the gateway's own), and the gateway's address. */
    fun splitKey(key: String): Pair<String, String?> = key.substringBefore('#') to key.substringAfter('#', "").ifEmpty { null }

    /** The formats that come with the app, approved from the start; each can be turned off. */
    val BUILT_IN: List<ReplyFormatSpec> = listOf(
        ReplyFormatSpec(
            id = "transit",
            name = "Transit trip",
            layout = ReplyFormatLayout.Tickets,
            description = "Directions by public transport: each leg with its line, stops and times.",
            sample = """{"format":"transit","title":"Central → Airport","summary":"52 min · 1 change","legs":[{"mode":"walk","from":"Home","to":"Central","duration":"6 min"},{"mode":"train","line":"S1","from":"Central","to":"Docks","depart":"08:12","arrive":"08:24","platform":"3","stops":["Park","Market"]},{"mode":"bus","line":"88","from":"Docks","to":"Airport","depart":"08:31","arrive":"09:04","stops":[{"name":"Harbour","time":"08:40"}],"note":"Every 10 min"}]}""",
        ),
        ReplyFormatSpec(
            id = "flights",
            name = "Flight comparison",
            layout = ReplyFormatLayout.Compare,
            description = "Flight options side by side: airline, times, length, stops and price.",
            fields = listOf(
                ReplyFormatField("flight", "Flight"),
                ReplyFormatField("depart", "Departs"),
                ReplyFormatField("arrive", "Arrives"),
                ReplyFormatField("duration", "Time"),
                ReplyFormatField("stops", "Stops"),
                ReplyFormatField("price", "Price"),
            ),
            sample = """{"format":"flights","title":"Lisbon → Oslo, 12 Mar","items":[{"flight":"FX 210","depart":"07:05","arrive":"12:40","duration":"4h 35m","stops":"0","price":"€182"},{"flight":"FX 488","depart":"10:20","arrive":"17:55","duration":"6h 35m","stops":"1","price":"€139"},{"flight":"FX 902","depart":"18:45","arrive":"00:10","duration":"4h 25m","stops":"0","price":"€205"}]}""",
        ),
    )

    // ── Formats ──────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * The formats a chat on [key] may draw: the built-in ones not in [disabledBuiltIns] and the approved ones kept for
     * that gateway and profile, a user's format of the same id winning.
     */
    fun available(formats: List<ReplyFormatSpec>, disabledBuiltIns: List<String>, key: String?): List<ReplyFormatSpec> {
        val own = formats.filter { it.enabled && (key == null || it.key == key) }
        val ids = own.map { it.id }.toSet()
        return own + BUILT_IN.filter { it.id !in disabledBuiltIns && it.id !in ids }
    }

    /** [formats] with [spec] in place of the one of its id and key (or added), at most [MAX_FORMATS] kept per key. */
    fun approve(formats: List<ReplyFormatSpec>, spec: ReplyFormatSpec): List<ReplyFormatSpec> {
        val others = formats.filterNot { it.id == spec.id && it.key == spec.key }
        val sameKey = others.count { it.key == spec.key }
        // Past the most a profile keeps, the oldest of its formats makes room.
        val kept = if (sameKey >= MAX_FORMATS) others - others.first { it.key == spec.key } else others
        return kept + spec.copy(enabled = true)
    }

    /** A draft the agent wrote (```luna-format-draft): a checked spec, its sample in it, or null. */
    fun parseDraft(code: String): ReplyFormatSpec? = runCatching {
        if (code.isBlank() || code.length > MAX_SOURCE) return null
        val o = json.parseToJsonElement(code.trim()) as? JsonObject ?: return null
        val id = o.str("id").lowercase().replace(Regex("[^a-z0-9-]"), "-").trim('-').take(32)
        if (!ID.matches(id)) return null
        val layout = layoutOf(o.str("layout")) ?: return null
        val fields = (o["fields"] as? JsonArray).orEmpty().mapNotNull { f ->
            when (f) {
                is JsonObject -> f.str("key").takeIf { it.isNotEmpty() }?.let { k -> ReplyFormatField(k.take(40), f.str("label").ifEmpty { k }.take(60)) }
                is JsonPrimitive -> f.contentOrNull?.takeIf { it.isNotBlank() }?.let { k -> ReplyFormatField(k.take(40), k.take(60)) }
                else -> null
            }
        }.distinctBy { it.key }.take(MAX_FIELDS)
        val sample = when (val s = o["sample"]) {
            is JsonObject -> buildJsonObject { put("format", id); s.forEach { (k, v) -> if (k != "format") put(k, v) } }.toString()
            is JsonPrimitive -> s.contentOrNull.orEmpty()
            else -> ""
        }
        val spec = ReplyFormatSpec(
            id = id,
            name = o.str("name").ifEmpty { id }.take(60),
            layout = layout,
            description = o.str("description").take(MAX_TEXT),
            fields = fields,
            sample = sample.take(MAX_SOURCE),
        )
        // A draft whose own sample doesn't draw would make a format that never does.
        if (spec.sample.isNotEmpty() && card(spec, spec.sample) == null) return null
        spec
    }.getOrNull()

    private fun layoutOf(name: String): ReplyFormatLayout? = when (name.lowercase().trim()) {
        "tickets", "ticket", "transit", "timeline", "itinerary", "legs" -> ReplyFormatLayout.Tickets
        "compare", "comparison", "table", "flights" -> ReplyFormatLayout.Compare
        "fields", "card", "details" -> ReplyFormatLayout.Fields
        else -> null
    }

    // ── Replies ──────────────────────────────────────────────────────────────────────────────────────────────────

    /** The format a ```luna-format block names, or null when it isn't one (it stays code). Cheap, no checking. */
    fun formatOf(language: String?, code: String): String? {
        if (language?.lowercase()?.trim() != LANGUAGE || code.length > MAX_SOURCE || code.isBlank()) return null
        val o = runCatching { json.parseToJsonElement(code.trim()) as? JsonObject }.getOrNull() ?: return null
        return o.str("format").lowercase().takeIf { ID.matches(it) }
    }

    /** [code] (a block's JSON) checked against [spec]'s layout and drawn as its card's data, or null. */
    fun card(spec: ReplyFormatSpec, code: String): ReplyFormatCard? = runCatching {
        if (code.length > MAX_SOURCE) return null
        val o = json.parseToJsonElement(code.trim()) as? JsonObject ?: return null
        val title = o.str("title").take(MAX_TEXT)
        val summary = o.str("summary").take(MAX_TEXT)
        when (spec.layout) {
            ReplyFormatLayout.Tickets -> {
                val legs = (o["legs"] as? JsonArray ?: o["steps"] as? JsonArray).orEmpty().take(MAX_ITEMS).mapNotNull { (it as? JsonObject)?.let { leg -> leg(spec, leg) } }
                if (legs.isEmpty()) null else ReplyFormatCard.Tickets(spec, title, summary, legs)
            }
            ReplyFormatLayout.Compare -> {
                val items = (o["items"] as? JsonArray ?: o["options"] as? JsonArray ?: o["rows"] as? JsonArray).orEmpty().take(MAX_ITEMS).mapNotNull { it as? JsonObject }
                if (items.isEmpty()) return null
                val columns = spec.fields.ifEmpty {
                    items.flatMap { it.keys }.distinct().filter { k -> items.any { text(it[k]) != null } }.take(MAX_FIELDS).map { ReplyFormatField(it, it.replaceFirstChar { c -> c.uppercase() }) }
                }
                if (columns.isEmpty()) return null
                val rows = items.map { item -> columns.map { c -> text(item[c.key]).orEmpty().take(MAX_TEXT) } }
                // A comparison with nothing in any of its columns is not this format.
                if (rows.all { r -> r.all { it.isEmpty() } }) null else ReplyFormatCard.Compare(spec, title, summary, columns, rows)
            }
            ReplyFormatLayout.Fields -> {
                val source = (o["fields"] as? JsonObject) ?: o
                val wanted = spec.fields.ifEmpty { source.keys.filter { it !in setOf("format", "title", "summary") }.map { ReplyFormatField(it, it.replaceFirstChar { c -> c.uppercase() }) } }
                val rows = wanted.take(MAX_ITEMS).mapNotNull { f -> text(source[f.key])?.takeIf { it.isNotBlank() }?.let { f.label to it.take(MAX_TEXT) } }
                if (rows.isEmpty()) null else ReplyFormatCard.Fields(spec, title, summary, rows)
            }
        }
    }.getOrNull()

    private val LEG_KEYS = setOf("mode", "line", "from", "to", "depart", "arrive", "platform", "duration", "stops", "note")

    private fun leg(spec: ReplyFormatSpec, o: JsonObject): ReplyFormatCard.Leg? {
        val from = o.str("from")
        val to = o.str("to")
        if (from.isEmpty() && to.isEmpty()) return null
        val stops = (o["stops"] as? JsonArray).orEmpty().take(MAX_ITEMS).mapNotNull { s ->
            when (s) {
                is JsonPrimitive -> s.contentOrNull?.takeIf { it.isNotBlank() }?.let { ReplyFormatCard.Stop(it.take(80), "") }
                is JsonObject -> s.str("name").takeIf { it.isNotEmpty() }?.let { ReplyFormatCard.Stop(it.take(80), s.str("time").take(20)) }
                else -> null
            }
        }
        val extras = spec.fields.filter { it.key !in LEG_KEYS }.mapNotNull { f -> text(o[f.key])?.takeIf { it.isNotBlank() }?.let { f.label to it.take(MAX_TEXT) } }
        return ReplyFormatCard.Leg(
            mode = o.str("mode").lowercase().take(20),
            line = o.str("line").take(40),
            from = from.take(80),
            to = to.take(80),
            depart = o.str("depart").take(20),
            arrive = o.str("arrive").take(20),
            platform = o.str("platform").take(20),
            duration = o.str("duration").take(20),
            stops = stops,
            note = o.str("note").take(MAX_TEXT),
            extras = extras,
        )
    }

    // ── Asking the agent ─────────────────────────────────────────────────────────────────────────────────────────

    /**
     * The prompt "Design a format…" sends (or puts in the composer): the user's [wish] for how [reply] should look,
     * and the draft block's exact shape. English, as the app's other prompts to the agent are.
     */
    fun draftPrompt(reply: String, wish: String): String {
        val excerpt = reply.trim().let { if (it.length > 2_000) it.take(2_000) + "…" else it }
        return buildString {
            append("Design a reply format for the Luna app from the reply quoted below. ")
            if (wish.isNotBlank()) append("How I want it to look: ").append(wish.trim()).append(' ')
            append("\n\nAnswer with a short note and one ```").append(DRAFT_LANGUAGE).append(" block holding JSON:\n")
            append("""{"id": "short-kebab-id", "name": "Short name", "layout": "tickets" | "compare" | "fields", "description": "when to use it", "fields": [{"key": "price", "label": "Price"}], "sample": {data in the layout's shape, taken from the reply}}""")
            append("\n\nLayouts:\n")
            append("- tickets (a trip): {\"title\", \"summary\", \"legs\": [{\"mode\": \"walk|bus|tram|train|metro|ferry|flight\", \"line\", \"from\", \"to\", \"depart\", \"arrive\", \"platform\", \"duration\", \"stops\": [\"name\" or {\"name\", \"time\"}], \"note\"}]}; extra leg fields go in \"fields\".\n")
            append("- compare (options side by side, a table whose first field stays pinned and whose columns sort): {\"title\", \"summary\", \"items\": [{field key: value}]}.\n")
            append("- fields (one thing's details): {\"title\", \"summary\", field key: value}.\n")
            append("Keep values short text. Once I approve it, answer matching questions with a ```").append(LANGUAGE)
            append(" block: the sample's shape with \"format\": \"<id>\" in it.\n\nThe reply:\n<<<\n").append(excerpt).append("\n>>>")
        }
    }

    /** What the plugin keeps for a profile and tells the agent: each format's id, name, layout, use, fields and sample. */
    fun pluginPayload(formats: List<ReplyFormatSpec>): String = buildJsonObject {
        put("formats", buildJsonArray {
            for (f in formats.filter { it.enabled }.take(MAX_FORMATS)) add(buildJsonObject {
                put("id", f.id)
                put("name", f.name)
                put("layout", f.layout.name.lowercase())
                put("description", f.description)
                put("fields", buildJsonArray { f.fields.forEach { add(buildJsonObject { put("key", it.key); put("label", it.label) }) } })
                put("sample", f.sample)
            })
        })
    }.toString()

    // ── Reading ──────────────────────────────────────────────────────────────────────────────────────────────────

    private fun JsonObject.str(k: String): String = text(this[k])?.trim().orEmpty()

    private fun text(v: JsonElement?): String? = when (v) {
        is JsonPrimitive -> v.contentOrNull
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.takeIf { it.isNotEmpty() }?.joinToString(", ")
        else -> null
    }
}
