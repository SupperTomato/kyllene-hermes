package dev.hermeskotlin.core.replycards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Small data blocks a reply (or a tool's `ui` result) can hold, drawn natively: ```chart, ```timeline, ```progress,
 * ```swatch and ```card, whose JSON may also be one of the typed cards (stats, steps, comparison, weather, places,
 * contacts). Each is checked as it's read and anything malformed is null, so the block stays code. Read a line at a
 * time or as JSON (kotlinx's reader, which doesn't recurse on deep nesting), capped in size.
 */
sealed interface ReplyDataCard {
    enum class ChartKind { Bar, HorizontalBar, Line, Area, Pie, Donut }

    data class Series(val name: String, val values: List<Double?>)

    data class Chart(val kind: ChartKind, val title: String, val labels: List<String>, val series: List<Series>, val unit: String) : ReplyDataCard

    data class Event(val date: String, val text: String, val done: Boolean?)

    data class Timeline(val title: String, val events: List<Event>) : ReplyDataCard

    data class Bar(val label: String, val fraction: Double, val shown: String)

    data class Progress(val title: String, val bars: List<Bar>) : ReplyDataCard

    data class Swatch(val name: String, val hex: String, val argb: Long)

    data class Swatches(val swatches: List<Swatch>) : ReplyDataCard

    data class Card(val title: String, val subtitle: String, val body: String, val url: String?, val fields: List<Pair<String, String>>) : ReplyDataCard

    enum class Trend { Up, Down, Flat }

    data class Stat(val label: String, val value: String, val delta: String, val trend: Trend?)

    data class Stats(val title: String, val stats: List<Stat>) : ReplyDataCard

    data class Step(val title: String, val detail: String, val done: Boolean?)

    data class Steps(val title: String, val steps: List<Step>) : ReplyDataCard

    data class Option(val name: String, val summary: String, val pros: List<String>, val cons: List<String>, val picked: Boolean, val facts: List<Pair<String, String>>)

    data class Comparison(val title: String, val options: List<Option>) : ReplyDataCard

    data class Day(val day: String, val high: String, val low: String, val condition: String)

    data class Weather(val place: String, val now: String, val condition: String, val days: List<Day>) : ReplyDataCard

    data class Place(val name: String, val address: String, val note: String, val rating: String)

    data class Places(val title: String, val places: List<Place>) : ReplyDataCard

    data class Person(val name: String, val role: String, val phone: String?, val email: String?, val url: String?)

    data class Contacts(val people: List<Person>) : ReplyDataCard
}

object ReplyDataCards {
    const val MAX_SOURCE = 24_000
    private const val MAX_ITEMS = 60
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** The languages drawn here. */
    val LANGUAGES = setOf("chart", "timeline", "progress", "swatch", "swatches", "card", "cards")

    /** The card a fence of [language] holding [code] describes, or null (it stays code). */
    fun parse(language: String?, code: String): ReplyDataCard? {
        val lang = language?.lowercase()?.trim() ?: return null
        if (lang !in LANGUAGES || code.length > MAX_SOURCE || code.isBlank()) return null
        return runCatching {
            when (lang) {
                "chart" -> chart(obj(code) ?: return null)
                "timeline" -> timeline(code)
                "progress" -> progress(code)
                "swatch", "swatches" -> swatches(code)
                else -> card(code)
            }
        }.getOrNull()
    }

    /** A typed card from a JSON object (a ```card's JSON, or a tool result's `ui` part). */
    fun fromJson(o: JsonObject): ReplyDataCard? = runCatching {
        when (o.str("type")?.lowercase()) {
            "chart" -> chart(o["chart"] as? JsonObject ?: o)
            "stats", "stat", "facts" -> stats(o)
            "steps" -> steps(o)
            "comparison", "compare", "options" -> comparison(o)
            "weather" -> weather(o)
            "place", "places", "map" -> places(o)
            "contact", "contacts" -> contacts(o)
            "timeline" -> (o["events"] as? JsonArray)?.let { arr -> timelineOf(o.str("title").orEmpty(), arr) }
            "progress" -> (o["bars"] as? JsonArray ?: o["items"] as? JsonArray)?.let { arr -> progressOf(o.str("title").orEmpty(), arr) }
            "card", null -> plainCard(o)
            else -> null
        }
    }.getOrNull()

    // ── JSON helpers ─────────────────────────────────────────────────────────────────────────────────────────────

    private fun obj(code: String): JsonObject? {
        val t = code.trim()
        if (!t.startsWith("{")) return null
        return json.parseToJsonElement(t) as? JsonObject
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull?.trim()

    private fun JsonObject.text(vararg keys: String): String = keys.firstNotNullOfOrNull { str(it)?.takeIf { s -> s.isNotEmpty() } }.orEmpty().take(400)

    private fun JsonObject.list(vararg keys: String): List<JsonElement> = keys.firstNotNullOfOrNull { this[it] as? JsonArray }?.take(MAX_ITEMS).orEmpty()

    private fun JsonElement.asText(): String? = (this as? JsonPrimitive)?.contentOrNull?.trim()

    private fun number(e: JsonElement?): Double? {
        val p = e as? JsonPrimitive ?: return null
        return p.doubleOrNull ?: p.contentOrNull?.trim()?.removeSuffix("%")?.replace(",", "")?.toDoubleOrNull()
    }

    private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun facts(e: JsonElement?): List<Pair<String, String>> = when (e) {
        is JsonObject -> e.entries.take(MAX_ITEMS).mapNotNull { (k, v) -> v.asText()?.let { k to it } }
        is JsonArray -> e.take(MAX_ITEMS).mapNotNull { f -> (f as? JsonObject)?.let { it.text("label", "name", "key") to it.text("value") }?.takeIf { it.first.isNotEmpty() } }
        else -> emptyList()
    }

    // ── Charts ───────────────────────────────────────────────────────────────────────────────────────────────────

    private fun chart(o: JsonObject): ReplyDataCard.Chart? {
        val kind = when (o.str("type")?.lowercase()?.replace("-", "")?.replace("_", "")) {
            null, "", "bar", "column" -> ReplyDataCard.ChartKind.Bar
            "hbar", "horizontalbar", "barh" -> ReplyDataCard.ChartKind.HorizontalBar
            "line" -> ReplyDataCard.ChartKind.Line
            "area" -> ReplyDataCard.ChartKind.Area
            "pie" -> ReplyDataCard.ChartKind.Pie
            "donut", "doughnut" -> ReplyDataCard.ChartKind.Donut
            "chart" -> ReplyDataCard.ChartKind.Bar
            else -> return null
        }
        var labels = o.list("labels", "x", "categories").map { it.asText().orEmpty() }
        var series = o.list("series", "datasets").mapNotNull { s ->
            val so = s as? JsonObject ?: return@mapNotNull null
            ReplyDataCard.Series(so.text("name", "label"), so.list("values", "data").map(::number))
        }
        if (series.isEmpty()) {
            // `{"data":[{"label":"A","value":3}]}` or `{"values":[…]}`.
            val data = o.list("data", "values", "points")
            if (data.firstOrNull() is JsonObject) {
                labels = data.map { (it as JsonObject).text("label", "name", "x") }
                series = listOf(ReplyDataCard.Series("", data.map { number((it as JsonObject)["value"] ?: it["y"]) }))
            } else if (data.isNotEmpty()) {
                series = listOf(ReplyDataCard.Series("", data.map(::number)))
            }
        }
        series = series.take(8).map { it.copy(values = it.values.take(MAX_ITEMS)) }
        if (series.isEmpty() || series.all { s -> s.values.all { it == null } }) return null
        val count = series.maxOf { it.values.size }
        if (count == 0) return null
        if (labels.size < count) labels = labels + (labels.size until count).map { (it + 1).toString() }
        if (kind == ReplyDataCard.ChartKind.Pie || kind == ReplyDataCard.ChartKind.Donut) {
            if (series.first().values.any { it != null && it < 0 }) return null
        }
        return ReplyDataCard.Chart(kind, o.text("title"), labels.take(count), series, o.text("unit"))
    }

    // ── Line formats ─────────────────────────────────────────────────────────────────────────────────────────────

    private fun lines(code: String): List<String> = code.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_ITEMS + 1).toList()

    private fun timeline(code: String): ReplyDataCard.Timeline? {
        code.trim().takeIf { it.startsWith("[") }?.let { return timelineOf("", json.parseToJsonElement(it) as? JsonArray ?: return null) }
        code.trim().takeIf { it.startsWith("{") }?.let { o -> (json.parseToJsonElement(o) as? JsonObject)?.let { return (fromJson(JsonObject(it + ("type" to JsonPrimitive("timeline"))))) as? ReplyDataCard.Timeline } }
        val events = ArrayList<ReplyDataCard.Event>()
        var title = ""
        for (raw in lines(code)) {
            var line = raw.removePrefix("- ").removePrefix("* ").trim()
            if (line.startsWith("title:", ignoreCase = true)) { title = line.substringAfter(':').trim(); continue }
            var done: Boolean? = null
            when {
                line.startsWith("[x]", ignoreCase = true) -> { done = true; line = line.substring(3).trim() }
                line.startsWith("[ ]") -> { done = false; line = line.substring(3).trim() }
            }
            val cut = listOf(" · ", " — ", " – ", " - ", ": ", " | ").map { line.indexOf(it) to it }.filter { it.first > 0 }.minByOrNull { it.first }
            if (cut == null) events += ReplyDataCard.Event("", line.take(300), done)
            else events += ReplyDataCard.Event(line.substring(0, cut.first).trim().take(40), line.substring(cut.first + cut.second.length).trim().take(300), done)
            if (line.endsWith("[x]", ignoreCase = true)) events[events.lastIndex] = events.last().copy(text = events.last().text.dropLast(3).trim(), done = true)
        }
        if (events.size < 2 || events.size > MAX_ITEMS) return null
        return ReplyDataCard.Timeline(title, events)
    }

    private fun timelineOf(title: String, arr: JsonArray): ReplyDataCard.Timeline? {
        val events = arr.take(MAX_ITEMS).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            ReplyDataCard.Event(o.text("date", "when", "time"), o.text("title", "text", "event", "label"), o.flag("done"))
        }.filter { it.text.isNotEmpty() }
        return if (events.isEmpty()) null else ReplyDataCard.Timeline(title, events)
    }

    private fun progress(code: String): ReplyDataCard.Progress? {
        code.trim().takeIf { it.startsWith("[") }?.let { return progressOf("", json.parseToJsonElement(it) as? JsonArray ?: return null) }
        val bars = ArrayList<ReplyDataCard.Bar>()
        var title = ""
        for (raw in lines(code)) {
            val line = raw.removePrefix("- ").trim()
            if (line.startsWith("title:", ignoreCase = true)) { title = line.substringAfter(':').trim(); continue }
            val colon = line.lastIndexOf(':')
            if (colon <= 0) return null
            val label = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            bars += bar(label, value) ?: return null
        }
        if (bars.isEmpty() || bars.size > MAX_ITEMS) return null
        return ReplyDataCard.Progress(title, bars)
    }

    private fun bar(label: String, value: String): ReplyDataCard.Bar? {
        val v = value.trim()
        val fraction = when {
            v.endsWith("%") -> v.dropLast(1).trim().toDoubleOrNull()?.div(100)
            '/' in v -> {
                val a = v.substringBefore('/').trim().toDoubleOrNull()
                val b = v.substringAfter('/').trim().toDoubleOrNull()
                if (a == null || b == null || b <= 0) null else a / b
            }
            else -> v.toDoubleOrNull()?.let { if (it > 1) it / 100 else it }
        } ?: return null
        if (fraction.isNaN()) return null
        return ReplyDataCard.Bar(label.take(120), fraction.coerceIn(0.0, 1.0), v)
    }

    private fun progressOf(title: String, arr: JsonArray): ReplyDataCard.Progress? {
        val bars = arr.take(MAX_ITEMS).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val label = o.text("label", "name", "title")
            val value = o.text("value", "progress", "percent")
            val max = o.str("max")
            bar(label, if (max != null) "$value/$max" else value.let { if (it.toDoubleOrNull()?.let { d -> d > 1 } == true) "$it%" else it })
        }
        return if (bars.isEmpty()) null else ReplyDataCard.Progress(title, bars)
    }

    private fun swatches(code: String): ReplyDataCard.Swatches? {
        val out = ArrayList<ReplyDataCard.Swatch>()
        for (raw in lines(code)) {
            val line = raw.removePrefix("- ").trim()
            val hash = line.lastIndexOf('#')
            if (hash < 0) return null
            val hex = line.substring(hash).takeWhile { it == '#' || it.isLetterOrDigit() }
            val argb = hexColor(hex) ?: return null
            val name = line.substring(0, hash).trim().trimEnd(':', '-', '=', '·').trim()
            out += ReplyDataCard.Swatch(name.take(60), hex.uppercase(), argb)
        }
        if (out.isEmpty() || out.size > MAX_ITEMS) return null
        return ReplyDataCard.Swatches(out)
    }

    /** `#RGB`, `#RRGGBB` or `#RRGGBBAA` as ARGB. */
    fun hexColor(hex: String): Long? {
        val h = hex.removePrefix("#")
        if (h.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
        return when (h.length) {
            3 -> (0xFF000000 or (h.map { "$it$it" }.joinToString("").toLong(16)))
            6 -> 0xFF000000 or h.toLong(16)
            8 -> (h.substring(6).toLong(16) shl 24) or h.substring(0, 6).toLong(16)
            else -> null
        }
    }

    // ── Cards ────────────────────────────────────────────────────────────────────────────────────────────────────

    private fun card(code: String): ReplyDataCard? {
        obj(code)?.let { return fromJson(it) }
        var title = ""
        var subtitle = ""
        var url: String? = null
        val body = StringBuilder()
        val fields = ArrayList<Pair<String, String>>()
        var inBody = false
        for (raw in code.lineSequence().take(MAX_ITEMS * 2)) {
            val line = raw.trimEnd()
            if (inBody) { body.append(line).append('\n'); continue }
            if (line.isBlank()) continue
            val colon = line.indexOf(':')
            if (colon <= 0 || colon > 40) return null
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            when (key.lowercase()) {
                "title" -> title = value
                "subtitle" -> subtitle = value
                "url", "link" -> url = value.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                "body", "text", "description" -> { body.append(value).append('\n'); inBody = true }
                // Pictures would need a fetch to show; the card names them instead.
                else -> fields += key to value
            }
        }
        if (title.isEmpty() && fields.isEmpty() && body.isBlank()) return null
        return ReplyDataCard.Card(title.take(200), subtitle.take(200), body.toString().trim().take(4000), url, fields.take(MAX_ITEMS))
    }

    private fun plainCard(o: JsonObject): ReplyDataCard.Card? {
        val title = o.text("title", "name")
        val fields = facts(o["facts"] ?: o["fields"])
        val body = o.text("body", "text", "description", "summary")
        if (title.isEmpty() && fields.isEmpty() && body.isEmpty()) return null
        val url = o.text("url", "link").takeIf { it.startsWith("https://") || it.startsWith("http://") }
        return ReplyDataCard.Card(title, o.text("subtitle"), body, url, fields)
    }

    private fun stats(o: JsonObject): ReplyDataCard.Stats? {
        val stats = o.list("stats", "items", "facts").mapNotNull { e ->
            val s = e as? JsonObject ?: return@mapNotNull null
            val trend = when (s.str("trend")?.lowercase()) {
                "up", "rise", "increase" -> ReplyDataCard.Trend.Up
                "down", "fall", "decrease" -> ReplyDataCard.Trend.Down
                "flat", "same" -> ReplyDataCard.Trend.Flat
                else -> null
            }
            ReplyDataCard.Stat(s.text("label", "name"), s.text("value"), s.text("delta", "change"), trend).takeIf { it.label.isNotEmpty() && it.value.isNotEmpty() }
        }
        return if (stats.isEmpty()) null else ReplyDataCard.Stats(o.text("title"), stats)
    }

    private fun steps(o: JsonObject): ReplyDataCard.Steps? {
        val steps = o.list("steps", "items").mapNotNull { e ->
            when (e) {
                is JsonObject -> ReplyDataCard.Step(e.text("title", "text", "name"), e.text("detail", "description"), e.flag("done"))
                is JsonPrimitive -> e.asText()?.let { ReplyDataCard.Step(it, "", null) }
                else -> null
            }?.takeIf { it.title.isNotEmpty() }
        }
        return if (steps.isEmpty()) null else ReplyDataCard.Steps(o.text("title"), steps)
    }

    private fun comparison(o: JsonObject): ReplyDataCard.Comparison? {
        val options = o.list("options", "items").take(6).mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            ReplyDataCard.Option(
                p.text("name", "title", "label"), p.text("summary", "description"),
                p.list("pros").mapNotNull { it.asText() }, p.list("cons").mapNotNull { it.asText() },
                p.flag("pick") == true || p.flag("picked") == true || p.flag("recommended") == true,
                facts(p["facts"]),
            ).takeIf { it.name.isNotEmpty() }
        }
        return if (options.size < 2) null else ReplyDataCard.Comparison(o.text("title"), options)
    }

    private fun weather(o: JsonObject): ReplyDataCard.Weather? {
        val now = o["now"] as? JsonObject
        val unit = o.text("unit")
        fun temp(v: String) = if (v.isEmpty() || unit.isEmpty() || v.endsWith(unit)) v else "$v$unit"
        val days = o.list("days", "forecast").mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            ReplyDataCard.Day(d.text("day", "date"), temp(d.text("high", "max")), temp(d.text("low", "min")), d.text("condition", "summary"))
        }
        val nowTemp = temp(now?.text("temp", "temperature") ?: o.text("temp", "temperature"))
        val condition = now?.text("condition", "summary") ?: o.text("condition", "summary")
        if (nowTemp.isEmpty() && days.isEmpty()) return null
        return ReplyDataCard.Weather(o.text("place", "location", "title"), nowTemp, condition, days)
    }

    private fun places(o: JsonObject): ReplyDataCard.Places? {
        val places = o.list("places", "items").mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            ReplyDataCard.Place(p.text("name", "title"), p.text("address", "location"), p.text("note", "description"), p.text("rating")).takeIf { it.name.isNotEmpty() }
        }.ifEmpty {
            // One place given flat.
            listOfNotNull(ReplyDataCard.Place(o.text("name"), o.text("address"), o.text("note"), o.text("rating")).takeIf { it.name.isNotEmpty() })
        }
        return if (places.isEmpty()) null else ReplyDataCard.Places(o.text("title"), places)
    }

    private fun contacts(o: JsonObject): ReplyDataCard.Contacts? {
        val people = o.list("people", "contacts", "items").ifEmpty { listOf(o) }.mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            ReplyDataCard.Person(
                p.text("name"), p.text("role", "title"),
                p.text("phone").takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() || c in "+-(). " } },
                p.text("email").takeIf { '@' in it && ' ' !in it },
                p.text("url").takeIf { it.startsWith("https://") || it.startsWith("http://") },
            ).takeIf { it.name.isNotEmpty() }
        }
        return if (people.isEmpty()) null else ReplyDataCard.Contacts(people)
    }
}
