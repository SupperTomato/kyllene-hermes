package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The Models tab's reply, `/usage-models?days=7|30`: every model that answered, busiest first, with its speed,
// price, providers, Magpie-wide speed, reasoning effort, daily trend and latest failures.

@Serializable
data class ModelsReply(
    val days: Int = 30,
    val models: List<ModelsModel> = emptyList(),
    /** Rarely used models the reply left out. */
    val more: Int = 0,
    val sample: ModelsSample = ModelsSample(),
    /** The trend's day labels, oldest first. */
    val labels: List<String> = emptyList(),
) {
    val totalCalls: Long get() = models.sumOf { it.calls }
    val totalErrors: Long get() = models.sumOf { it.errors }
}

/** How many of the period's requests were read for the timings (the newest [rows] of [of]). */
@Serializable
data class ModelsSample(val rows: Long = 0, val of: Long = 0)

@Serializable
data class ModelsModel(
    val model: String = "",
    val name: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val canceled: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
    @SerialName("cache_hit") val cacheHit: Double? = null,
    @SerialName("ttft_ms") val ttftMs: Double? = null,
    val tps: Double? = null,
    @SerialName("error_rate") val errorRate: Double? = null,
    @SerialName("cost_per_1k") val costPer1k: Double? = null,
    /** Timed requests behind the percentiles. */
    val sample: Int = 0,
    @SerialName("ttft_p50") val ttftP50: Double? = null,
    @SerialName("ttft_p90") val ttftP90: Double? = null,
    @SerialName("ms_p50") val msP50: Double? = null,
    @SerialName("ms_p90") val msP90: Double? = null,
    @SerialName("tps_p50") val tpsP50: Double? = null,
    @SerialName("tps_p90") val tpsP90: Double? = null,
    val efforts: List<ModelsEffort> = emptyList(),
    val providers: List<ModelsProvider> = emptyList(),
    val gateway: List<ModelsGatewaySpeed> = emptyList(),
    val trend: List<Double> = emptyList(),
    @SerialName("recent_errors") val recentErrors: List<ModelsFailure> = emptyList(),
) {
    val label: String get() = name.ifBlank { model }

    /** Time to the first token: the median when known, else the average. */
    val firstToken: Double? get() = (ttftP50 ?: ttftMs)?.takeIf { it.isFinite() }
    val firstTokenIsMedian: Boolean get() = ttftP50 != null

    /** Output speed (tokens per second): the median when known, else the average. */
    val speed: Double? get() = (tpsP50 ?: tps)?.takeIf { it.isFinite() }
    val speedIsMedian: Boolean get() = tpsP50 != null

    /** The failure rate, the reply's own or worked out. */
    val failRate: Double get() = errorRate ?: if (calls > 0) errors.toDouble() / calls else 0.0

    /** Days in the trend with requests. */
    val activeDays: Int get() = trend.count { it > 0 }
}

@Serializable
data class ModelsEffort(val id: String = "", val n: Long = 0)

/** A provider that served the model, with its own timings. */
@Serializable
data class ModelsProvider(
    val id: String = "",
    val name: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    @SerialName("ttft_ms") val ttftMs: Double? = null,
    val tps: Double? = null,
) {
    val label: String get() = name.ifBlank { id }
}

/** Magpie's own speed figures for the model over every client's requests, per provider. */
@Serializable
data class ModelsGatewaySpeed(
    val provider: String = "",
    val variant: String = "",
    @SerialName("ttft_ms") val ttftMs: Double? = null,
    val tps: Double? = null,
    val n: Long = 0,
)

/** One of the model's latest failed requests. */
@Serializable
data class ModelsFailure(
    val t: String = "",
    val status: String = "",
    val type: String = "",
    val provider: String = "",
    val text: String = "",
)

/** What the model list sorts by. */
enum class ModelsSort { Name, Requests, Tokens, Cost, PerThousand, Cache, FirstToken, Speed, Errors }

/** The value [sort] compares for [model], null when it has none (listed last). */
fun ModelsSort.key(model: ModelsModel): Comparable<*>? = when (this) {
    ModelsSort.Name -> model.label.lowercase()
    ModelsSort.Requests -> model.calls
    ModelsSort.Tokens -> model.tokens
    ModelsSort.Cost -> model.cost
    ModelsSort.PerThousand -> model.costPer1k
    ModelsSort.Cache -> model.cacheHit
    ModelsSort.FirstToken -> model.firstToken
    ModelsSort.Speed -> model.speed
    ModelsSort.Errors -> model.failRate
}

/** Which way [this] sorts first: names A to Z, a wait shortest first, everything else biggest first. */
val ModelsSort.ascendingFirst: Boolean get() = this == ModelsSort.Name || this == ModelsSort.FirstToken

/** [models] sorted by [sort], [ascending] or not; models without the value always last. */
fun modelsSorted(models: List<ModelsModel>, sort: ModelsSort, ascending: Boolean): List<ModelsModel> {
    val (known, unknown) = models.partition { sort.key(it) != null }
    @Suppress("UNCHECKED_CAST")
    val cmp = compareBy<ModelsModel> { sort.key(it) as Comparable<Any> }
    return known.sortedWith(if (ascending) cmp else cmp.reversed()) + unknown
}

/** The headline picks: fastest start, fastest output, cheapest, the most failed (models with 3+ timed requests). */
data class ModelsHighlights(
    val mostUsed: ModelsModel?,
    val fastestStart: ModelsModel?,
    val fastestOutput: ModelsModel?,
    val cheapest: ModelsModel?,
    val mostFailed: ModelsModel?,
)

fun modelsHighlights(models: List<ModelsModel>): ModelsHighlights {
    val enough = models.filter { it.sample >= 3 }
    return ModelsHighlights(
        mostUsed = models.maxByOrNull { it.calls },
        fastestStart = enough.filter { (it.firstToken ?: 0.0) > 0 }.minByOrNull { it.firstToken!! },
        fastestOutput = enough.filter { (it.speed ?: 0.0) > 0 }.maxByOrNull { it.speed!! },
        cheapest = enough.filter { (it.costPer1k ?: 0.0) > 0 }.minByOrNull { it.costPer1k!! },
        mostFailed = models.filter { it.errors > 0 }.maxByOrNull { it.errors },
    )
}

/** What the model mix counts. */
enum class ModelsMixMetric {
    Requests, Cost, Tokens;

    fun of(model: ModelsModel): Double = when (this) {
        Requests -> model.calls.toDouble()
        Cost -> model.cost
        Tokens -> model.tokens.toDouble()
    }
}

/** The top [top] models by [metric], then the rest summed: (top models, the rest's count, the rest's value). */
fun modelsMix(models: List<ModelsModel>, metric: ModelsMixMetric, top: Int = 6): Triple<List<ModelsModel>, Int, Double> {
    val ranked = models.sortedByDescending { metric.of(it) }
    val rest = ranked.drop(top)
    return Triple(ranked.take(top), rest.size, rest.sumOf { metric.of(it) })
}
