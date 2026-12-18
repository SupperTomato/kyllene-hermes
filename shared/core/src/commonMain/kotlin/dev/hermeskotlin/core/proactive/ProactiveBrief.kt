package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.CronJobDraft
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The daily brief behind the Today page: one ordinary gateway cron job answers with one strict JSON object
 * (greeting, headline, summary, sections of items; an MIT-licensed client's contract), which the app shows as cards,
 * groups the way a personal-assistant home does (decisions waiting on the user first, then follow-ups, the schedule
 * and what changed, by life area) and gives to the home-screen widget. Nothing is created on the gateway until the
 * user confirms the job.
 */

/** One item of a brief card. [kind] and [area] are optional: what the item asks of the user, and the part of life it's in. */
data class ProactiveBriefItem(
    val title: String,
    val detail: String? = null,
    /** "16:00", for a timed item today. */
    val time: String? = null,
    /** "Tomorrow", "Overdue", "In 3 days". */
    val `when`: String? = null,
    /** What the agent will do when the user says yes (suggestions). */
    val action: String? = null,
    /** decision, follow_up, schedule or change. */
    val kind: String? = null,
    /** work, home, health, money, people, learning… */
    val area: String? = null,
) {
    val overdue: Boolean get() = `when`?.contains("overdue", ignoreCase = true) == true
    val decision: Boolean get() = kind == "decision"
}

/** One card: its id (today, due, suggestions, coming_up, money, updates) and its items. */
data class ProactiveBriefSection(val id: String, val title: String, val items: List<ProactiveBriefItem>)

/** The day at a glance, as the brief job wrote it at [at] (epoch seconds). */
data class ProactiveBrief(
    val greeting: String? = null,
    val headline: String? = null,
    val summary: String? = null,
    val sections: List<ProactiveBriefSection> = emptyList(),
    val at: Double? = null,
) {
    /** Items asking a decision of the user, from every section: shown first, as \"Needs you\". */
    val decisions: List<ProactiveBriefItem> get() = sections.flatMap { s -> s.items.filter { it.decision } }

    /** The widget's rows: headline, then today's and due items (overdue in the warning colour), at most [max]. */
    fun widgetRows(max: Int = 8): List<ProactiveWidgetRow> = sections
        .filter { it.id in WIDGET_SECTIONS }
        .sortedBy { WIDGET_SECTIONS.indexOf(it.id) }
        .flatMap { s -> s.items.map { ProactiveWidgetRow(listOfNotNull(it.time, it.title).joinToString(" "), it.`when` ?: it.detail, it.overdue) } }
        .take(max)

    companion object {
        /** The order the cards show in; ones the job names otherwise follow. */
        val ORDER = listOf("today", "due", "suggestions", "coming_up", "money", "updates")
        private val WIDGET_SECTIONS = listOf("due", "today", "coming_up")
    }
}

/** Reads the brief job's answer: the first JSON object in it, fences and prose around it ignored; null when there is none. */
fun parseProactiveBrief(answer: String, at: Double? = null): ProactiveBrief? {
    val root = proactiveJsonObject(answer) ?: return null
    val sections = (root["sections"] as? JsonArray).orEmpty().mapNotNull { raw ->
        val s = raw as? JsonObject ?: return@mapNotNull null
        val id = s.str("id") ?: return@mapNotNull null
        val items = (s["items"] as? JsonArray).orEmpty().mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val title = o.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ProactiveBriefItem(
                title = clip(title, 120),
                detail = o.str("detail"),
                time = o.str("time"),
                `when` = o.str("when"),
                action = o.str("action"),
                kind = o.str("kind")?.lowercase()?.replace('-', '_')?.replace(' ', '_'),
                area = o.str("area")?.lowercase(),
            )
        }.take(MAX_ITEMS)
        if (items.isEmpty()) null else ProactiveBriefSection(id, s.str("title") ?: id, items)
    }.sortedBy { ProactiveBrief.ORDER.indexOf(it.id).let { i -> if (i < 0) ProactiveBrief.ORDER.size else i } }
    val brief = ProactiveBrief(root.str("greeting"), root.str("headline"), root.str("summary"), sections, at)
    return brief.takeIf { it.headline != null || it.summary != null || it.sections.isNotEmpty() }
}

private const val MAX_ITEMS = 8

/** The brief job's settings: when it runs (morning, and an evening one that looks ahead to tomorrow). */
data class ProactiveBriefPlan(val morningHour: Int = 7, val evening: Boolean = false, val eveningHour: Int = 18) {
    /** A cron expression for the gateway: `0 7 * * *`, or `0 7,18 * * *` with the evening one. */
    val schedule: String get() = if (evening) "0 $morningHour,$eveningHour * * *" else "0 $morningHour * * *"
}

object ProactiveBriefJob {
    /** The job's name on the gateway, how the app finds it again. New jobs get this one. */
    const val NAME = "Luna: daily brief"

    /** The name jobs made before the app was called Luna carry: still found, edited and shown as [NAME]. */
    const val LEGACY_NAME = "Kyllene: daily brief"

    /** Whether [name] is the brief job's, by either name. */
    fun isBrief(name: String?): Boolean = name == NAME || name == LEGACY_NAME

    val PROMPT = """
You write the owner's daily brief: their at-a-glance summary of the day, shown as cards in the Luna app and its
home-screen widget. Work out from the current time in their time zone whether this is the morning, afternoon or
evening brief.

Use what you remember about them, their open loops and standing orders, and jobs that failed. If you have tools for
their calendar, task list or email, check them read-only for today and the next few days. Never create, change or
send anything.

Answer with ONE JSON object and nothing else: no prose before or after, no code fences. Shape:

{
  "greeting": "Good morning",
  "headline": "One sentence: the single most important thing right now.",
  "summary": "Two or three short sentences about the day ahead.",
  "sections": [
    {"id": "today", "title": "Today", "items": [{"title": "...", "time": "16:00", "detail": "...", "kind": "schedule", "area": "work"}]},
    {"id": "due", "title": "Due soon", "items": [{"title": "...", "when": "Tomorrow", "detail": "...", "kind": "follow_up"}]},
    {"id": "suggestions", "title": "Suggestions", "items": [{"title": "...", "detail": "why it matters", "action": "what you will do if they say yes"}]},
    {"id": "coming_up", "title": "Coming up", "items": [{"title": "...", "when": "In 3 days"}]},
    {"id": "updates", "title": "What changed", "items": [{"title": "...", "detail": "...", "kind": "change"}]}
  ]
}

Rules:
- The evening brief looks ahead to tomorrow instead of recapping today.
- kind is one of: decision (waiting on the owner to decide), follow_up, schedule, change. area is a short word for
  the part of life (work, home, health, money, people, learning). Both may be left out.
- today: timed items first, in time order (24-hour "HH:MM"), then untimed things due today.
- due: overdue and due in the next three days. Say "Overdue" in "when" for overdue items.
- suggestions: at most three concrete next steps, each with an "action" you could actually take.
- coming_up: dates beyond three days, nearest first.
- Leave out any section that would be empty. At most six items per section. Titles under 60 characters.
- Plain words: no Markdown, no emoji, no internal ids. Never invent tasks, times or numbers. If there is little to go
  on, still return a short, honest brief ("A quiet day").
""".trimIndent()

    fun draft(plan: ProactiveBriefPlan, model: ProactiveModel): CronJobDraft =
        CronJobDraft(name = NAME, prompt = PROMPT, schedule = plan.schedule, deliver = "local", model = model.model, provider = model.provider)

    /** The brief job among [jobs], if the user made one: one named as Luna names it first, else an older one. */
    fun find(jobs: List<CronJob>): CronJob? = jobs.firstOrNull { it.name == NAME } ?: jobs.firstOrNull { it.name == LEGACY_NAME }
}

/** Reads the newest brief: the brief job's latest finished run, its last reply parsed. */
class ProactiveBriefReader(private val cron: CronApi, private val messages: ProactiveMessages) {
    suspend fun job(url: GatewayUrl): ApiResult<CronJob?> = cron.jobs(url).map { ProactiveBriefJob.find(it) }

    /** The newest brief of [job]'s runs that parses; null when none has run yet or none answered in the contract. */
    suspend fun latest(url: GatewayUrl, job: CronJob): ProactiveBrief? {
        val runs = (cron.runs(url, job.id, limit = RUNS_READ, profile = job.profile) as? ApiResult.Success)?.value.orEmpty()
        for (run in runs.sortedByDescending { it.activityAt ?: 0.0 }) {
            val rows = messages.newest(url, job.profile, run.id, 20).orEmpty()
            val reply = rows.lastOrNull { it.role == "assistant" && it.text.isNotBlank() } ?: continue
            parseProactiveBrief(reply.text, reply.timestamp ?: run.activityAt)?.let { return it }
        }
        return null
    }

    private companion object {
        const val RUNS_READ = 3
    }
}

/** The first whole JSON object in [text]: as it is, inside a code fence, or after some prose. */
internal fun proactiveJsonObject(text: String): JsonObject? {
    val trimmed = text.trim()
    runCatching { Json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()?.let { return it }
    var start = trimmed.indexOf('{')
    while (start >= 0) {
        val end = matchingBrace(trimmed, start)
        if (end > start) runCatching { Json.parseToJsonElement(trimmed.substring(start, end + 1)) as? JsonObject }.getOrNull()?.let { return it }
        start = trimmed.indexOf('{', start + 1)
    }
    return null
}

/** The first whole JSON array in [text], as [proactiveJsonObject] finds an object. */
internal fun proactiveJsonArray(text: String): JsonArray? {
    val trimmed = text.trim()
    runCatching { Json.parseToJsonElement(trimmed) }.getOrNull()?.let { element ->
        if (element is JsonArray) return element
        (element as? JsonObject)?.values?.firstOrNull { it is JsonArray }?.let { return it as JsonArray }
    }
    proactiveJsonObject(trimmed)?.values?.firstOrNull { it is JsonArray }?.let { return it as JsonArray }
    val start = trimmed.indexOf('[')
    if (start < 0) return null
    val end = matchingBrace(trimmed, start)
    return if (end > start) runCatching { Json.parseToJsonElement(trimmed.substring(start, end + 1)) as? JsonArray }.getOrNull() else null
}

private fun matchingBrace(text: String, start: Int): Int {
    val open = text[start]
    val close = if (open == '{') '}' else ']'
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until text.length) {
        val c = text[i]
        if (inString) {
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = false
            }
            continue
        }
        when (c) {
            '"' -> inString = true
            open -> depth++
            close -> if (--depth == 0) return i
        }
    }
    return -1
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.content?.toDoubleOrNull()
