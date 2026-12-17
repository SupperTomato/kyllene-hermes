package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.ceil
import kotlin.math.floor

/**
 * `GET usage-requests`: one page of Magpie's request log for Hermes, with [total] matching rows, the [facets] to
 * filter by and the matching rows' [totals]. Query: `offset`, `limit` (1–100), `model` and `provider` (a facet's
 * id), `q` (search), `status` (`all`, `failed`, `retried`), `days` (1, 7, 30).
 */
@Serializable
data class RequestsReply(
    val total: Long = 0,
    val rows: List<RequestsRow> = emptyList(),
    val facets: RequestsFacets = RequestsFacets(),
    val totals: RequestsTotals = RequestsTotals(),
    /** Magpie's own dashboard, for its routing view; blank when not set. */
    @SerialName("dashboard_url") val dashboardUrl: String = "",
)

@Serializable
data class RequestsRow(
    /** When (ISO 8601, the gateway's wall time). */
    val t: String = "",
    val model: String = "",
    @SerialName("model_name") val modelName: String = "",
    /** The model the client asked for (a group, say). */
    val requested: String = "",
    val served: String = "",
    /** Fresh prompt tokens. */
    @SerialName("in") val input: Long = 0,
    @SerialName("out") val output: Long = 0,
    @SerialName("cache_read") val cacheRead: Long = 0,
    @SerialName("cache_write") val cacheWrite: Long = 0,
    val reasoning: Long = 0,
    val effort: String = "",
    /** Duration. */
    val ms: Long = 0,
    @SerialName("ttft_ms") val ttftMs: Long = 0,
    @SerialName("masking_ms") val maskingMs: Long = 0,
    /** An HTTP status, as a number or text. */
    val status: JsonElement = JsonNull,
    val cost: Double? = null,
    /** Magpie has a price for the model. */
    val priced: Boolean = false,
    @SerialName("served_by") val servedBy: String = "",
    val access: String = "",
    /** The client (agent) and the key it used. */
    val agent: String = "",
    @SerialName("key_name") val keyName: String = "",
    val endpoint: String = "",
    /** Magpie's route id, for the trace; rows without one have [id]. */
    val route: String = "",
    val id: String = "",
    @SerialName("err_type") val errType: String = "",
    val err: String = "",
    val canceled: Boolean = false,
) {
    val statusText: String get() = (status as? JsonPrimitive)?.contentOrNull.orEmpty()
    val statusCode: Int? get() = statusText.trim().toIntOrNull()
    val ok: Boolean get() = requestsStatusOk(statusText)

    /** Stopped by the client before the answer ended: not a failure. */
    val isCanceled: Boolean get() = canceled || statusCode == 499
    val failed: Boolean get() = !ok && !isCanceled

    /** Every prompt token: fresh, read from the cache and written to it. */
    val prompt: Long get() = input + cacheRead + cacheWrite

    /** The share of the prompt read from the cache. */
    val cachedShare: Double get() = if (prompt > 0) cacheRead.toDouble() / prompt else 0.0

    /** The id to quote: the route id, else the row's own. */
    val requestId: String get() = route.ifBlank { id }

    val displayModel: String get() = modelName.ifBlank { model }
}

/** A 2xx status. */
fun requestsStatusOk(status: String): Boolean = status.trim().toIntOrNull()?.let { it in 200..299 } ?: false

@Serializable
data class RequestsFacets(
    val models: List<RequestsFacet> = emptyList(),
    val providers: List<RequestsFacet> = emptyList(),
)

@Serializable
data class RequestsFacet(val id: String = "", val name: String = "", val calls: Long = 0)

@Serializable
data class RequestsTotals(
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val cost: Double = 0.0,
    /** The share of prompt tokens read from the cache; null when unknown. */
    @SerialName("cache_hit") val cacheHit: Double? = null,
)

/** The status filter: all, the ones that answered (checked on the page), failed, retried. */
enum class RequestsStatus(val wire: String) { All("all"), Ok("all"), Failed("failed"), Retried("retried") }

/**
 * The Requests tab's filters: the server's ([days], [status], [model], [provider], [q]) and the page's own
 * ([minMs], [minCost], and [status] Ok, which the server can't filter by).
 */
data class RequestsFilter(
    val days: Int = 30,
    val status: RequestsStatus = RequestsStatus.All,
    val model: String = "",
    val provider: String = "",
    val q: String = "",
    val minMs: Long = 0,
    val minCost: Double = 0.0,
) {
    val isDefault: Boolean get() = this == RequestsFilter()

    /** The query of `usage-requests` for page [page] of [limit] rows. */
    fun query(page: Int, limit: Int): Map<String, String> = buildMap {
        put("offset", (page.coerceAtLeast(0) * limit).toString())
        put("limit", limit.toString())
        put("days", days.toString())
        put("status", status.wire)
        if (model.isNotBlank()) put("model", model)
        if (provider.isNotBlank()) put("provider", provider)
        if (q.isNotBlank()) put("q", q.trim())
    }

    /** Whether [row] passes the filters the page applies itself. */
    fun passes(row: RequestsRow): Boolean =
        (status != RequestsStatus.Ok || (row.ok && !row.isCanceled)) && row.ms >= minMs && (row.cost ?: 0.0) >= minCost

    /** Some filter is checked on the page, so fewer rows may show than the server sent. */
    val pageSide: Boolean get() = status == RequestsStatus.Ok || minMs > 0 || minCost > 0
}

/** How the Requests tab orders a page. */
enum class RequestsSort { Newest, Oldest, Cost, Duration, FirstToken, Prompt, Output }

fun requestsSorted(rows: List<RequestsRow>, sort: RequestsSort): List<RequestsRow> = when (sort) {
    RequestsSort.Newest -> rows.sortedByDescending { it.t }
    RequestsSort.Oldest -> rows.sortedBy { it.t }
    RequestsSort.Cost -> rows.sortedByDescending { it.cost ?: -1.0 }
    RequestsSort.Duration -> rows.sortedByDescending { it.ms }
    RequestsSort.FirstToken -> rows.sortedByDescending { it.ttftMs }
    RequestsSort.Prompt -> rows.sortedByDescending { it.prompt }
    RequestsSort.Output -> rows.sortedByDescending { it.output }
}

/**
 * [rows] as CSV, in the columns of the plugin's export (cost left out without [withCost]). A text starting with
 * `=`, `+`, `-` or `@` gets a leading `'`, so a spreadsheet doesn't run it as a formula.
 */
fun requestsCsv(rows: List<RequestsRow>, withCost: Boolean = true): String {
    val columns = buildList<Pair<String, (RequestsRow) -> String>> {
        add("time" to { it.t })
        add("request_id" to { it.requestId })
        add("model" to { it.model })
        add("requested" to { it.requested })
        add("effort" to { it.effort })
        add("provider" to { it.servedBy })
        add("access" to { it.access })
        add("client" to { it.agent })
        add("key" to { it.keyName })
        add("input" to { it.input.toString() })
        add("cache_read" to { it.cacheRead.toString() })
        add("cache_write" to { it.cacheWrite.toString() })
        add("output" to { it.output.toString() })
        add("ttft_ms" to { it.ttftMs.toString() })
        add("duration_ms" to { it.ms.toString() })
        if (withCost) add("cost_usd" to { row -> row.cost?.let { requestsSixDigits(it) }.orEmpty() })
        add("status" to { it.statusText })
        add("error" to { listOf(it.errType, it.err).filter(String::isNotBlank).joinToString(": ") })
    }
    fun cell(text: String): String {
        val safe = if (text.firstOrNull() in setOf('=', '+', '-', '@') && text.toDoubleOrNull() == null) "'$text" else text
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
    return buildString {
        append(columns.joinToString(",") { it.first }).append('\n')
        rows.forEach { row -> append(columns.joinToString(",") { cell(it.second(row)) }).append('\n') }
    }
}

/** [value] with six decimals, without a locale. */
private fun requestsSixDigits(value: Double): String {
    val micros = kotlin.math.round(kotlin.math.abs(value) * 1_000_000).toLong()
    val sign = if (value < 0 && micros != 0L) "-" else ""
    return "$sign${micros / 1_000_000}.${(micros % 1_000_000).toString().padStart(6, '0')}"
}

/** The [q] quantile (0..1) of [values], linearly between neighbours; null for none. */
fun requestsQuantile(values: List<Double>, q: Double): Double? {
    val sorted = values.filter { it.isFinite() }.sorted()
    if (sorted.isEmpty()) return null
    val pos = (sorted.size - 1) * q.coerceIn(0.0, 1.0)
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
}

/** [values] counted into [bins] equal bins from their least to their most; empty for none. */
fun requestsHistogram(values: List<Double>, bins: Int): List<Int> {
    if (values.isEmpty() || bins <= 0) return emptyList()
    val low = values.min()
    val span = values.max() - low
    val counts = IntArray(bins)
    for (v in values) {
        val i = if (span <= 0) 0 else ((v - low) / span * bins).toInt().coerceIn(0, bins - 1)
        counts[i]++
    }
    return counts.toList()
}

/**
 * `GET usage-trace?route=<id>&t=<the request's time>`: the route Magpie took for one request, from its dashboard's
 * routing history. [found] false with a [reason] when the dashboard no longer has it.
 */
@Serializable
data class RequestsTraceReply(
    val found: Boolean = false,
    val reason: String = "",
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    val trace: RequestsTrace = RequestsTrace(),
)

@Serializable
data class RequestsTrace(
    val model: String = "",
    val served: String = "",
    val group: String = "",
    val provider: String = "",
    val ms: Long? = null,
    @SerialName("ttft_ms") val ttftMs: Long? = null,
    @SerialName("masking_ms") val maskingMs: Long? = null,
    val masked: RequestsMasked = RequestsMasked(),
    val tries: List<RequestsTry> = emptyList(),
    val order: List<RequestsCandidate> = emptyList(),
) {
    /** The candidate that served the request: the last try that answered, else the trace's provider. */
    val winner: Int
        get() {
            val okTry = tries.lastOrNull { it.ok }
            val provider = okTry?.provider ?: provider
            return order.indexOfFirst { it.provider == provider }
        }
}

@Serializable
data class RequestsMasked(
    val n: Long = 0,
    val distinct: Long = 0,
    /** Values by kind (`EMAIL`, `PERSON`…). */
    val kinds: Map<String, Long> = emptyMap(),
    /** Values by how they were found (`rule`, `model`, `known`). */
    val by: Map<String, Long> = emptyMap(),
)

@Serializable
data class RequestsTry(
    val provider: String = "",
    val model: String = "",
    val status: JsonElement = JsonNull,
    val ms: Long? = null,
    @SerialName("ttft_ms") val ttftMs: Long? = null,
    /** When it started (ISO 8601). */
    val start: String? = null,
    @SerialName("sent_by") val sentBy: String = "",
    /** Why it failed, as Magpie sorts it (`other` says nothing). */
    val fail: String = "",
    val error: String = "",
) {
    val statusText: String get() = (status as? JsonPrimitive)?.contentOrNull.orEmpty()
    val ok: Boolean get() = requestsStatusOk(statusText)
}

@Serializable
data class RequestsCandidate(
    val rank: Int = 0,
    val provider: String = "",
    val kind: String = "",
    val plan: String = "",
    val name: String = "",
    /** How full its quota window was, in percent. */
    val used: Double? = null,
    /** Above 1: used faster than its window allows. */
    val pace: Double? = null,
)

/** `GET usage-export?days=7|30|90`: the whole log of those days as CSV text (capped). */
@Serializable
data class RequestsExportReply(
    val csv: String = "",
    val rows: Long = 0,
    val total: Long = 0,
    val truncated: Boolean = false,
    val days: Int = 0,
)
