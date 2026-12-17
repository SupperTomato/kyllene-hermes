package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// The Traffic tab's replies: `/usage-traffic?days=` (this period against the one before, who carried it, tokens and
// what the cache saved), `/usage-heatmap?days=` (weekday × hour) and, for the daily chart's split by model or
// provider, the `hermes.stack` part of `/summary`.

/** `/usage-traffic?days=7|14|30`. */
@Serializable
data class TrafficReply(
    val days: Int = 30,
    val range: TrafficRange = TrafficRange(),
    val current: TrafficPeriod = TrafficPeriod(),
    val previous: TrafficPeriod = TrafficPeriod(),
    val models: List<TrafficShare> = emptyList(),
    val providers: List<TrafficShare> = emptyList(),
    val savings: TrafficSavings? = null,
) {
    /** Whether the period before had any traffic to compare with. */
    val comparable: Boolean get() = previous.totals.calls > 0

    /** The days of this period that had traffic. */
    val activeDays: List<TrafficDay> get() = current.series.filter { it.calls > 0 }
}

/** The two periods' first and last days (ISO dates). */
@Serializable
data class TrafficRange(
    val start: String = "",
    val end: String = "",
    @SerialName("prev_start") val prevStart: String = "",
    @SerialName("prev_end") val prevEnd: String = "",
)

@Serializable
data class TrafficPeriod(
    val totals: TrafficTotals = TrafficTotals(),
    val series: List<TrafficDay> = emptyList(),
)

@Serializable
data class TrafficTotals(
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val input: Long = 0,
    val output: Long = 0,
    @SerialName("cache_read") val cacheRead: Long = 0,
    @SerialName("cache_write") val cacheWrite: Long = 0,
    val reasoning: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
    @SerialName("cache_hit") val cacheHit: Double? = null,
    @SerialName("ttft_ms") val ttftMs: Double? = null,
    val tps: Double? = null,
) {
    /** Every token of the period: the reply's own total, else prompt and output added up. */
    val allTokens: Long get() = if (tokens > 0) tokens else input + cacheRead + cacheWrite + output

    /** The share of requests that failed, null without requests. */
    val errorRate: Double? get() = if (calls > 0) errors.toDouble() / calls else null
}

/** One day of a period. */
@Serializable
data class TrafficDay(
    val time: String = "",
    val label: String = "",
    val calls: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
    val errors: Long = 0,
)

/** A model's or provider's traffic this period and the one before. */
@Serializable
data class TrafficShare(
    val id: String = "",
    val name: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val cost: Double = 0.0,
    val tokens: Long = 0,
    @SerialName("prev_calls") val prevCalls: Long = 0,
    @SerialName("prev_cost") val prevCost: Double = 0.0,
    @SerialName("prev_tokens") val prevTokens: Long = 0,
) {
    /** Every other one together, as the reply folds the tail. */
    val isOther: Boolean get() = id == TRAFFIC_OTHER
    val label: String get() = name.ifBlank { id }
}

/** What the prompt cache saved, at Magpie's per-token prices. */
@Serializable
data class TrafficSavings(
    val net: Double = 0.0,
    @SerialName("write_extra") val writeExtra: Double = 0.0,
    val cost: Double = 0.0,
    @SerialName("without_cache") val withoutCache: Double = 0.0,
    @SerialName("cache_read") val cacheRead: Long = 0,
    @SerialName("priced_share") val pricedShare: Double? = null,
    @SerialName("by_model") val byModel: List<TrafficSaved> = emptyList(),
) {
    /** Models that saved at least 1% of the top one, then the rest (folded into one line rather than empty bars). */
    fun split(): Pair<List<TrafficSaved>, List<TrafficSaved>> {
        val top = byModel.maxOfOrNull { it.saved }?.coerceAtLeast(1e-9) ?: return emptyList<TrafficSaved>() to emptyList()
        return byModel.partition { it.saved >= top / 100 }
    }
}

@Serializable
data class TrafficSaved(
    val model: String = "",
    val name: String = "",
    val saved: Double = 0.0,
    @SerialName("cache_read") val cacheRead: Long = 0,
) {
    val label: String get() = name.ifBlank { model }
}

/** What the Traffic tab counts: requests, tokens or cost. */
enum class TrafficMetric {
    Requests, Tokens, Cost;

    fun now(share: TrafficShare): Double = when (this) {
        Requests -> share.calls.toDouble()
        Tokens -> share.tokens.toDouble()
        Cost -> share.cost
    }

    fun before(share: TrafficShare): Double = when (this) {
        Requests -> share.prevCalls.toDouble()
        Tokens -> share.prevTokens.toDouble()
        Cost -> share.prevCost
    }

    fun of(day: TrafficDay): Double = when (this) {
        Requests -> day.calls.toDouble()
        Tokens -> day.tokens.toDouble()
        Cost -> day.cost
    }

    /** This metric's place in a `[calls, tokens, cost, errors]` cell of the heatmap or the summary's stack. */
    val index: Int get() = ordinal
}

/** The id the replies give the folded tail ("every other one together"). */
const val TRAFFIC_OTHER = "__other__"

/** The relative change from [before] to [now] (0.25 for a quarter more), null without a base. */
fun trafficChange(now: Double?, before: Double?): Double? =
    if (now == null || before == null || before == 0.0 || now.isNaN() || before.isNaN()) null else (now - before) / before

/** [values] added up day by day, for a running total. */
fun trafficRunning(values: List<Double>): List<Double> {
    var sum = 0.0
    return values.map { sum += it; sum }
}

// The heatmap.

/** `/usage-heatmap?days=7|30`: per weekday (Monday first) and hour, `[calls, tokens, cost, errors]`. */
@Serializable
data class TrafficHeatReply(
    val days: Int = 30,
    val method: String = "",
    val requests: Long = 0,
    val covered: Long = 0,
    val weekdays: List<Int> = emptyList(),
    val cells: List<List<List<Double>>> = emptyList(),
) {
    /** Whether the reply has the whole week of 24 hours. */
    val complete: Boolean get() = cells.size == 7 && cells.all { it.size == 24 }

    /** The grid of [metric], weekday by hour (7 × 24), missing cells as 0. */
    fun grid(metric: TrafficMetric): List<List<Double>> =
        List(7) { d -> List(24) { h -> cells.getOrNull(d)?.getOrNull(h)?.getOrNull(metric.index) ?: 0.0 } }

    /** Counted from Magpie's request rows rather than its hourly buckets. */
    val fromRows: Boolean get() = method == "rows"
}

/** What the heatmap says in words: the busiest hour, the busiest weekday, the weekdays worth drawing, quiet hours. */
data class TrafficHeatSummary(
    val peakDay: Int?,
    val peakHour: Int?,
    val peak: Double,
    val busiestDay: Int?,
    val shownDays: List<Int>,
    val quietHours: Int,
)

/** Sums up [grid]: with traffic on three weekdays or fewer, only those rows are worth drawing. */
fun trafficHeatSummary(grid: List<List<Double>>): TrafficHeatSummary {
    var peakDay: Int? = null
    var peakHour: Int? = null
    var peak = 0.0
    grid.forEachIndexed { d, row ->
        row.forEachIndexed { h, v -> if (v > 0 && v > peak) { peak = v; peakDay = d; peakHour = h } }
    }
    val rows = grid.map { it.sum() }
    val cols = List(24) { h -> grid.sumOf { it.getOrElse(h) { 0.0 } } }
    val active = rows.indices.filter { rows[it] > 0 }
    val shown = if (active.size <= 3) active else grid.indices.toList()
    val busiest = rows.indices.maxByOrNull { rows[it] }?.takeIf { rows[it] > 0 }
    return TrafficHeatSummary(peakDay, peakHour, peak, busiest, shown, cols.count { it <= 0 })
}

// The summary's daily split.

/** The part of `/summary` the daily chart splits by: `hermes.stack.model|provider`. */
@Serializable
data class TrafficSummary(val hermes: TrafficSummaryHermes? = null)

@Serializable
data class TrafficSummaryHermes(val stack: TrafficStacks? = null)

@Serializable
data class TrafficStacks(val model: TrafficStack? = null, val provider: TrafficStack? = null)

/** Per day (oldest first, the summary's own range), each key's `[calls, tokens, cost]`. */
@Serializable
data class TrafficStack(
    val keys: List<TrafficStackKey> = emptyList(),
    val days: List<JsonObject> = emptyList(),
) {
    /**
     * The last [count] days, each as [metric]'s value per key in [keys]' order; days the stack lacks count as zero
     * (the newest day last, as in a period's series).
     */
    fun parts(metric: TrafficMetric, count: Int): List<List<Double>> {
        val tail = days.takeLast(count)
        val pad = (count - tail.size).coerceAtLeast(0)
        return List(pad) { List(keys.size) { 0.0 } } + tail.map { day ->
            keys.map { key -> ((day[key.id] as? JsonArray)?.getOrNull(metric.index) as? JsonPrimitive)?.doubleOrNull ?: 0.0 }
        }
    }
}

@Serializable
data class TrafficStackKey(val id: String = "", val name: String = "") {
    val label: String get() = name.ifBlank { id }
}
