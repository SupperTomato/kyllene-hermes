package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.log10
import kotlin.math.max

// The Catalogue tab: every chat model Magpie offers (`/catalog`), Magpie-wide use and speed per model
// (`/catalog-meta`), and the image, video, embedding and speech models beyond chat (`/catalog-extra`).

/**
 * `/catalog` as sent: each model a row of [cols] (`id`, `name`, `owner`, `ctx`, `out`, `in`, `reasoning`, `levels`,
 * `tools`, `voice`, `price`); a name or owner the id implies is null, flags 0/1, and input kinds and reasoning levels
 * indexes into [lists]. [models] reads them.
 */
@Serializable
data class CatalogueReply(
    val total: Int = 0,
    @SerialName("hermes_model") val hermesModel: String = "",
    val cols: List<String> = emptyList(),
    val lists: List<List<String>> = emptyList(),
    val rows: List<JsonElement> = emptyList(),
) {
    fun models(): List<CatalogueModel> {
        val at = cols.withIndex().associate { (i, c) -> c to i }
        fun JsonArray.cell(name: String): JsonElement? = at[name]?.let { getOrNull(it) }
        fun JsonArray.list(name: String): List<String> = (cell(name) as? JsonPrimitive)?.intOrNull?.let { lists.getOrNull(it) }.orEmpty()
        fun JsonArray.flag(name: String): Boolean = (cell(name) as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.playgroundNumber()?.let { n -> n != 0.0 }) } ?: false
        return rows.mapNotNull { row ->
            val r = row as? JsonArray ?: return@mapNotNull null
            val id = r.cell("id").playgroundText().ifBlank { return@mapNotNull null }
            CatalogueModel(
                id = id,
                name = r.cell("name").playgroundText().ifBlank { id },
                owner = r.cell("owner").playgroundText().ifBlank { id.substringBefore('/') },
                context = r.cell("ctx").playgroundNumber()?.toLong()?.takeIf { it > 0 },
                maxOutput = r.cell("out").playgroundNumber()?.toLong()?.takeIf { it > 0 },
                input = r.list("in"),
                reasoning = r.flag("reasoning"),
                levels = r.list("levels"),
                tools = r.flag("tools"),
                voice = r.cell("voice").playgroundText(),
                price = (r.cell("price") as? JsonArray)?.map { it.playgroundNumber() },
            )
        }
    }
}

/**
 * One chat model: [context] window and [maxOutput] in tokens, the kinds of [input] it takes (`text`, `image`, `pdf`,
 * `audio`, `video`), whether it reasons (at which [levels]) and calls tools, a [voice] kind for voice models, and
 * Magpie's [price] per 1M tokens: input, output, cache read, cache write (null: no price listed).
 */
data class CatalogueModel(
    val id: String,
    val name: String = id,
    val owner: String = id.substringBefore('/'),
    val context: Long? = null,
    val maxOutput: Long? = null,
    val input: List<String> = emptyList(),
    val reasoning: Boolean = false,
    val levels: List<String> = emptyList(),
    val tools: Boolean = false,
    val voice: String = "",
    val price: List<Double?>? = null,
) {
    fun price(index: Int): Double? = price?.getOrNull(index)
    val priceIn: Double? get() = price(0)
    val priceOut: Double? get() = price(1)
    val priceCacheRead: Double? get() = price(2)
    val caps: List<CatalogueCap> get() = CatalogueCap.entries.filter { it.test(this) }
}

/** What a model can do beyond text, the catalogue's filters. */
enum class CatalogueCap(val test: (CatalogueModel) -> Boolean) {
    Vision({ "image" in it.input }),
    Tools({ it.tools }),
    Reasoning({ it.reasoning }),
    Pdf({ "pdf" in it.input }),
    Audio({ "audio" in it.input }),
    Video({ "video" in it.input }),
}

/** `/catalog-meta`: per model id, its use at Magpie in 30 days, Hermes's own and Magpie's measured speed. */
@Serializable
data class CatalogueMetaReply(val models: Map<String, CatalogueUse> = emptyMap()) {
    fun of(id: String): CatalogueUse = models[id] ?: CatalogueUse()
}

@Serializable
data class CatalogueUse(
    /** Requests at Magpie, all clients, 30 days. */
    val calls: Long = 0,
    /** True when [calls] are summed over every provider serving the model, not this exact id. */
    val across: Boolean = false,
    /** Hermes's own requests, 30 days. */
    val hermes: Long = 0,
    /** Output tokens per second, as Magpie measured. */
    val tps: Double? = null,
    @SerialName("ttft_ms") val ttftMs: Double? = null,
    /** How many requests [tps] and [ttftMs] were measured over. */
    val n: Long = 0,
)

/** `/catalog-extra`: models for images, video, embeddings, speech and transcription, per kind. */
@Serializable
data class CatalogueExtraReply(val kinds: Map<String, CatalogueKind> = emptyMap()) {
    fun of(kind: CatalogueKindId): CatalogueKind = kinds[kind.key] ?: CatalogueKind()
    val distinct: Int get() = CatalogueKindId.entries.sumOf { of(it).distinct }
}

@Serializable
data class CatalogueKind(
    val models: List<CatalogueExtraModel> = emptyList(),
    val providers: Int = 0,
    /** Routes: one per provider serving a model. */
    val count: Int = 0,
    /** Distinct models. */
    val distinct: Int = 0,
)

@Serializable
data class CatalogueExtraModel(
    val id: String = "",
    val name: String = "",
    @SerialName("provider_name") val providerName: String = "",
    /** The provider is switched off in Magpie. */
    val off: Boolean = false,
)

enum class CatalogueKindId(val key: String) { Image("image"), Video("video"), Embedding("embedding"), Speech("speech"), Transcription("transcription") }

/** How the catalogue lists its models. */
enum class CatalogueSort { Name, Provider, Context, Input, Output, Popular, Speed }

/** The catalogue's filters: words to find, a provider, capabilities all needed, priced models only. */
data class CatalogueFilter(
    val text: String = "",
    val owner: String? = null,
    val caps: Set<CatalogueCap> = emptySet(),
    val pricedOnly: Boolean = false,
) {
    val active: Boolean get() = text.isNotBlank() || owner != null || caps.isNotEmpty() || pricedOnly
}

object Catalogue {
    const val MAX_COMPARE = 3

    /** The models [filter] lets through, ordered by [sort] (then by name). */
    fun list(models: List<CatalogueModel>, filter: CatalogueFilter, sort: CatalogueSort, meta: CatalogueMetaReply): List<CatalogueModel> {
        val text = filter.text.trim().lowercase()
        val kept = models.filter { m ->
            (filter.owner == null || m.owner == filter.owner) &&
                (!filter.pricedOnly || m.price != null) &&
                filter.caps.all { it.test(m) } &&
                (text.isEmpty() || "${m.id} ${m.name} ${m.owner}".lowercase().contains(text))
        }
        val byName = compareBy<CatalogueModel> { it.name.lowercase() }
        val order: Comparator<CatalogueModel> = when (sort) {
            CatalogueSort.Name -> byName
            CatalogueSort.Provider -> compareBy<CatalogueModel> { "${it.owner} ${it.name}".lowercase() }
            CatalogueSort.Context -> compareByDescending<CatalogueModel> { it.context ?: 0L }.then(byName)
            CatalogueSort.Input -> compareBy<CatalogueModel> { it.priceIn ?: Double.POSITIVE_INFINITY }.then(byName)
            CatalogueSort.Output -> compareBy<CatalogueModel> { it.priceOut ?: Double.POSITIVE_INFINITY }.then(byName)
            CatalogueSort.Popular -> compareByDescending<CatalogueModel> { meta.of(it.id).calls }.then(byName)
            CatalogueSort.Speed -> compareByDescending<CatalogueModel> { meta.of(it.id).tps ?: 0.0 }.then(byName)
        }
        return kept.sortedWith(order)
    }

    /** Each provider with how many models it has, most first. */
    fun owners(models: List<CatalogueModel>): List<Pair<String, Int>> =
        models.groupingBy { it.owner }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }

    /** The capabilities worth a filter: one every model has filters nothing. */
    fun usefulCaps(models: List<CatalogueModel>): List<CatalogueCap> =
        if (models.isEmpty()) CatalogueCap.entries else CatalogueCap.entries.filter { cap -> !models.all(cap.test) }

    /** The highest input and output prices in [models], for the price bars' scale. */
    fun maxPrices(models: List<CatalogueModel>): Pair<Double, Double> =
        max(1e-9, models.maxOfOrNull { it.priceIn ?: 0.0 } ?: 0.0) to max(1e-9, models.maxOfOrNull { it.priceOut ?: 0.0 } ?: 0.0)

    /** A price bar's length (0..1) on a log scale, so $0.10 and $50 per 1M both show; 0 for none or free. */
    fun priceFraction(value: Double?, max: Double): Double =
        if (value == null || !value.isFinite() || value <= 0 || max <= 0) 0.0
        else max(0.03, log10(1 + value * 10) / log10(1 + max * 10)).coerceAtMost(1.0)

    /**
     * The best of a comparison row's [values]: the lowest when [lowest], else the highest; null when fewer than two
     * have a value or all are the same.
     */
    fun best(values: List<Double?>, lowest: Boolean): Double? {
        val nums = values.filterNotNull().filter { it.isFinite() }
        if (nums.size < 2) return null
        val best = if (lowest) nums.min() else nums.max()
        return best.takeUnless { values.all { it == best } }
    }

    /** [compare] with [id] added (at most [MAX_COMPARE]) or, when there, taken out. */
    fun toggle(compare: List<String>, id: String): List<String> = when {
        id in compare -> compare - id
        compare.size >= MAX_COMPARE -> compare
        else -> compare + id
    }
}
