package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.abs
import kotlin.time.Instant

// The plugin's `/summary` reply, which the Overview tab draws: who Hermes is to Magpie, Magpie's state, every
// account's quota windows, Hermes's traffic over 30 days (totals, per day, per model, the newest requests) and its
// model. Plus `/key`, Hermes's Magpie key, for the Overview's key card.

/** `/summary`. [errors] are the reply's own (set from `errors` by the tab, which reads them as words). */
@Serializable
data class OverviewReply(
    val schema: Int = 0,
    @SerialName("fetched_at") val fetchedAt: String? = null,
    @Transient val errors: List<String> = emptyList(),
    val settings: OverviewSettings = OverviewSettings(),
    val identity: OverviewIdentity = OverviewIdentity(),
    val scope: OverviewScope = OverviewScope(),
    val magpie: OverviewMagpie = OverviewMagpie(),
    val accounts: List<OverviewAccount> = emptyList(),
    val inventory: OverviewInventory = OverviewInventory(),
    /** Hermes's traffic; null when it couldn't be read ([sectionErrors] says why). */
    val hermes: OverviewTraffic? = null,
    val model: OverviewModel? = null,
    @SerialName("section_errors") val sectionErrors: JsonObject = JsonObject(emptyMap()),
) {
    /** What went wrong reading [section] (`requests`, say), in Magpie's words. */
    fun sectionError(section: String): String? = (sectionErrors[section] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** The account serving Hermes's traffic: the one marked Hermes's, else the one serving now. */
    val servingAccount: OverviewAccount?
        get() = accounts.firstOrNull { it.hermes } ?: accounts.firstOrNull { it.serving }
}

/** The page's own settings: the model Hermes is set to and the client name it sends. */
@Serializable
data class OverviewSettings(val model: String = "", val client: String = "")

/** Hermes's key as Magpie knows it: [exact] when Hermes has it to itself. */
@Serializable
data class OverviewIdentity(
    @SerialName("key_name") val keyName: String = "",
    val client: String = "",
    val exact: Boolean = false,
    val shared: Boolean = false,
    val stale: Boolean = false,
    val error: String = "",
)

@Serializable
data class OverviewScope(val id: String = "hermes", val kind: String = "hermes", val label: String = "")

/** Magpie itself: whether it answers ([online], else read from [version]) and what it serves. */
@Serializable
data class OverviewMagpie(
    val online: Boolean? = null,
    val version: String = "",
    val models: Int = 0,
    val apis: Int = 0,
    @SerialName("mcp_servers") val mcpServers: List<OverviewMcpServer> = emptyList(),
) {
    val answering: Boolean get() = online ?: version.isNotBlank()
}

@Serializable
data class OverviewMcpServer(val name: String = "", val title: String = "")

/** Magpie's accounts and keys: [on] of [total] switched on. */
@Serializable
data class OverviewInventory(val total: Int = 0, val on: Int = 0)

/** A provider account with its quota windows; [hermes] when it serves Hermes's traffic, [serving] when serving now. */
@Serializable
data class OverviewAccount(
    val id: String = "",
    val provider: String = "",
    val name: String = "",
    val plan: String = "",
    val user: String = "",
    val serving: Boolean = false,
    val hermes: Boolean = false,
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("last_served_at") val lastServedAt: String? = null,
    val balance: String = "",
    val error: String = "",
    val windows: List<OverviewWindow> = emptyList(),
) {
    /** The account's name with its plan: "acme · Pro". */
    val title: String get() = if (plan.isBlank()) name else "$name · $plan"

    /** The fullest window that counts (no secondary, text-only or unlimited ones), percent; null with none. */
    fun worstUsed(includeAside: Boolean = false): Double? =
        windows.filter { it.counts(includeAside) }.mapNotNull { it.used }.maxOrNull()

    /** The soonest reset still to come, after [nowMs], as epoch ms. */
    fun nextReset(nowMs: Long): Long? = windows.mapNotNull { overviewEpochMs(it.resetsAt) }.filter { it > nowMs }.minOrNull()

    /** An error, a window at [warn] percent or more, or a window not read lately. */
    fun needsAttention(warn: Double = OVERVIEW_WARN): Boolean =
        error.isNotBlank() || (worstUsed() ?: 0.0) >= warn || windows.any { it.stale }

    /** The windows the serving card lists: no secondary or text-only ones, three at most. */
    val mainWindows: List<OverviewWindow> get() = windows.filter { !it.aside && !it.text }.take(3)
}

/** A quota window: [used] percent, when it [resetsAt] or [runsOutAt]; [aside] for a secondary one. */
@Serializable
data class OverviewWindow(
    val name: String = "",
    val used: Double? = null,
    @SerialName("resets_at") val resetsAt: String? = null,
    @SerialName("runs_out_at") val runsOutAt: String? = null,
    val display: String = "",
    val stale: Boolean = false,
    val aside: Boolean = false,
    val text: Boolean = false,
    val unlimited: Boolean = false,
    @SerialName("routed_calls") val routedCalls: Long? = null,
) {
    /** Counts for "how full is this account": a share used, not secondary (unless [includeAside]), text or unlimited. */
    fun counts(includeAside: Boolean = false): Boolean = (includeAside || !aside) && !text && !unlimited && used != null
}

/** Hermes's traffic over the [period] (30 days). */
@Serializable
data class OverviewTraffic(
    val period: String = "",
    @SerialName("key_name") val keyName: String = "",
    val totals: OverviewUsage = OverviewUsage(),
    val series: List<OverviewUsage> = emptyList(),
    val stack: OverviewStacks? = null,
    @SerialName("by_model") val byModel: List<OverviewUsage> = emptyList(),
    val recent: List<OverviewRequest> = emptyList(),
)

/**
 * Usage numbers: the totals, one day of the series (with its [time] and [label]) or one model (its [model] id and
 * [name]). Token and cache shares are worked out when the reply leaves them out.
 */
@Serializable
data class OverviewUsage(
    val time: String? = null,
    val label: String = "",
    val model: String = "",
    val name: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val retried: Long = 0,
    val canceled: Long = 0,
    val input: Long = 0,
    val output: Long = 0,
    @SerialName("cache_read") val cacheRead: Long = 0,
    @SerialName("cache_write") val cacheWrite: Long = 0,
    val reasoning: Long = 0,
    val tokens: Long? = null,
    val cost: Double? = null,
    @SerialName("cache_hit") val cacheHit: Double? = null,
    @SerialName("ttft_ms") val ttftMs: Double? = null,
    val tps: Double? = null,
    @SerialName("error_rate") val errorRate: Double? = null,
    @SerialName("avg_cost") val avgCost: Double? = null,
) {
    /** Prompt tokens: fresh, read from cache and written to it. */
    val prompt: Long get() = input + cacheRead + cacheWrite

    /** Every token: as the reply says, else prompt plus output. */
    val allTokens: Long get() = tokens ?: (prompt + output)

    /** The share of prompt tokens read from cache. */
    val cacheShare: Double? get() = cacheHit ?: if (prompt > 0) cacheRead.toDouble() / prompt else null

    /** The share of requests that failed. */
    val failShare: Double? get() = errorRate ?: if (calls > 0) errors.toDouble() / calls else null

    /** The cost of one request on average. */
    val perRequest: Double? get() = avgCost ?: if (calls > 0 && cost != null) cost / calls else null

    /** The display name of a model row. */
    val modelName: String get() = name.ifBlank { model }
}

/** Per-day splits by model and by provider: each day maps a key's id to `[requests, tokens, cost]`. */
@Serializable
data class OverviewStacks(val model: OverviewStack? = null, val provider: OverviewStack? = null)

@Serializable
data class OverviewStack(val keys: List<OverviewStackKey> = emptyList(), val days: List<Map<String, List<Double?>>> = emptyList())

/** A split's key; the id `__other__` gathers the rest. */
@Serializable
data class OverviewStackKey(val id: String = "", val name: String = "") {
    val other: Boolean get() = id == "__other__"
}

/** One of the newest requests. */
@Serializable
data class OverviewRequest(
    val id: String = "",
    val t: String? = null,
    val model: String = "",
    @SerialName("model_name") val modelName: String = "",
    val requested: String = "",
    @SerialName("in") val input: Long = 0,
    val out: Long = 0,
    @SerialName("cache_read") val cacheRead: Long = 0,
    @SerialName("cache_write") val cacheWrite: Long = 0,
    val effort: String = "",
    val ms: Double? = null,
    val status: Int? = null,
    val cost: Double? = null,
    val provider: String = "",
    @SerialName("served_by") val servedBy: String = "",
    val access: String = "",
) {
    val prompt: Long get() = input + cacheRead + cacheWrite
    val ok: Boolean get() = status != null && status in 200..299
    val name: String get() = modelName.ifBlank { model }
}

/** Hermes's model as the catalogue has it: context and output sizes, prices per million tokens. */
@Serializable
data class OverviewModel(
    val id: String = "",
    val name: String = "",
    val owner: String = "",
    val context: Long? = null,
    @SerialName("max_output") val maxOutput: Long? = null,
    val tools: Boolean = false,
    val price: OverviewPrice? = null,
)

@Serializable
data class OverviewPrice(
    val prompt: Double? = null,
    val completion: Double? = null,
    @SerialName("cache_read") val cacheRead: Double? = null,
    @SerialName("cache_write") val cacheWrite: Double? = null,
)

// ── /key ─────────────────────────────────────────────────────────────────────────────────────

/** `/key`: Hermes's Magpie key. */
@Serializable
data class OverviewKeyReply(val key: OverviewKey? = null)

/** Hermes's key: its name, whether Hermes has it to itself ([exact]), its use and its routing [tiers]. */
@Serializable
data class OverviewKey(
    val name: String = "",
    val exact: Boolean = false,
    val shared: Boolean = false,
    val client: String = "",
    val models: Int? = null,
    val tiers: List<OverviewTier> = emptyList(),
    val usage: Map<String, OverviewKeyUsage> = emptyMap(),
    val spend: Map<String, OverviewKeyUsage> = emptyMap(),
    @SerialName("rate_limited") val rateLimited: Boolean = false,
)

@Serializable
data class OverviewKeyUsage(val calls: Long = 0, val errors: Long = 0, val tokens: Long = 0, val cost: Double? = null)

/** A routing tier of the key: which [provider] and [model] it sends to. */
@Serializable
data class OverviewTier(val tier: String = "", val provider: String = "", val model: String = "")

// ── helpers ──────────────────────────────────────────────────────────────────────────────────

/** The desktop page's quota thresholds, percent: a window from [OVERVIEW_WARN] warns, from [OVERVIEW_CRITICAL] alarms. */
const val OVERVIEW_WARN = 80.0
const val OVERVIEW_CRITICAL = 95.0

/** An ISO 8601 time (or epoch seconds or ms) as epoch ms; null when it's none of those. */
fun overviewEpochMs(text: String?): Long? {
    val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    value.toDoubleOrNull()?.let { return (if (it > 100_000_000_000) it else it * 1000).toLong() }
    val iso = if (value.length == 10 && value[4] == '-') value + "T00:00:00Z" else value
    return (runCatching { Instant.parse(iso) }.getOrNull() ?: runCatching { Instant.parse(iso + "Z") }.getOrNull())?.toEpochMilliseconds()
}

/** One row of the quota watchlist: an [account]'s [window]. */
data class OverviewWatchRow(val account: OverviewAccount, val window: OverviewWindow)

/** The watchlist: up to [max] windows in use, Hermes's account first, then the fullest; [inUse] and [over] counted. */
data class OverviewWatchlist(val rows: List<OverviewWatchRow>, val inUse: Int, val over: Int)

fun overviewWatchlist(accounts: List<OverviewAccount>, warn: Double = OVERVIEW_WARN, max: Int = 5): OverviewWatchlist {
    val hot = accounts.flatMap { a -> a.windows.filter { it.counts() && (it.used ?: 0.0) > 0 }.map { OverviewWatchRow(a, it) } }
        .sortedWith(compareByDescending<OverviewWatchRow> { it.account.hermes }.thenByDescending { it.window.used ?: 0.0 })
    return OverviewWatchlist(hot.take(max), hot.size, hot.count { (it.window.used ?: 0.0) >= warn })
}

/** What an alert is about; the UI words it. */
enum class OverviewAlertKind { Offline, Partial, Quota, QuotaFull, QuotaMore, AccountErrors, FailingToday, Stale }

/** How bad an alert is, worst first. */
enum class OverviewAlertTone { Bad, Warn, Info }

/**
 * One alert: its [kind] and [tone]; for a quota, the [account] and [window]; a [count] (accounts, windows, failed
 * requests) of [total]; [detail] text from the reply; the tab it opens ([tab]: `quotas`, `requests`).
 */
data class OverviewAlert(
    val kind: OverviewAlertKind,
    val tone: OverviewAlertTone,
    val account: OverviewAccount? = null,
    val window: OverviewWindow? = null,
    val count: Long = 0,
    val total: Long = 0,
    val detail: String = "",
    val tab: String? = null,
)

/** The page's alerts, most severe first, as the desktop page computes them (no pinned or hidden accounts here). */
fun overviewAlerts(reply: OverviewReply, warn: Double = OVERVIEW_WARN, critical: Double = OVERVIEW_CRITICAL): List<OverviewAlert> {
    val out = mutableListOf<OverviewAlert>()
    if (!reply.magpie.answering) out += OverviewAlert(OverviewAlertKind.Offline, OverviewAlertTone.Bad)
    else if (reply.errors.isNotEmpty()) out += OverviewAlert(OverviewAlertKind.Partial, OverviewAlertTone.Warn, detail = reply.errors.joinToString(" · "))
    val hot = reply.accounts.flatMap { a ->
        a.windows.filter { w -> w.counts() && (w.used!! >= critical || (w.used >= warn && (a.hermes || a.serving))) }.map { OverviewWatchRow(a, it) }
    }.sortedWith(compareByDescending<OverviewWatchRow> { it.account.hermes }.thenByDescending { it.window.used ?: 0.0 })
    for ((a, w) in hot.take(3)) {
        val used = w.used ?: 0.0
        out += OverviewAlert(
            if (used >= 99.5) OverviewAlertKind.QuotaFull else OverviewAlertKind.Quota,
            if (used >= critical) OverviewAlertTone.Bad else OverviewAlertTone.Warn,
            account = a,
            window = w,
            tab = "quotas",
        )
    }
    if (hot.size > 3) out += OverviewAlert(OverviewAlertKind.QuotaMore, OverviewAlertTone.Warn, count = (hot.size - 3).toLong(), tab = "quotas")
    val broken = reply.accounts.count { it.error.isNotBlank() }
    if (broken > 0) out += OverviewAlert(OverviewAlertKind.AccountErrors, OverviewAlertTone.Info, count = broken.toLong(), tab = "quotas")
    val today = reply.hermes?.series?.lastOrNull()
    if (today != null && today.calls >= 10 && today.errors.toDouble() / today.calls >= 0.05) {
        out += OverviewAlert(OverviewAlertKind.FailingToday, OverviewAlertTone.Warn, count = today.errors, total = today.calls, tab = "requests")
    }
    val stale = reply.accounts.count { a -> a.windows.any { it.stale } }
    if (stale > 0) out += OverviewAlert(OverviewAlertKind.Stale, OverviewAlertTone.Info, count = stale.toLong(), tab = "quotas")
    return out.sortedBy { it.tone.ordinal }
}

/** A number the Overview charts: requests, tokens, cost, cache hits, first token, speed, failures, output. */
enum class OverviewMetric(
    /** Summed over days (else averaged over days with traffic). */
    val additive: Boolean,
    /** Lower is better. */
    val invert: Boolean = false,
) {
    Requests(true), Tokens(true), Cost(true), Cache(false), FirstToken(false, invert = true), Speed(false),
    Errors(true, invert = true), Output(true);

    /** This metric of one day (or the totals); null where it isn't known, or for a day without traffic. */
    fun of(day: OverviewUsage): Double? = when (this) {
        Requests -> day.calls.toDouble()
        Tokens -> day.allTokens.toDouble()
        Cost -> day.cost
        Cache -> if (day.calls > 0) day.cacheShare else null
        FirstToken -> if (day.calls > 0) day.ttftMs else null
        Speed -> if (day.calls > 0) day.tps else null
        Errors -> day.errors.toDouble()
        Output -> day.output.toDouble()
    }

    /** The sum (or, for an average, the mean over days with a value) of [days]; null with no values. */
    fun aggregate(days: List<OverviewUsage>): Double? {
        val values = days.mapNotNull { of(it) }.filter { !it.isNaN() }
        if (values.isEmpty()) return null
        return if (additive) values.sum() else values.sum() / values.size
    }
}

/** The change from [before] to [now] as a fraction (+0.25 for a quarter more); null without a base to compare. */
fun overviewChange(now: Double?, before: Double?): Double? {
    if (now == null || before == null || before == 0.0) return null
    return ((now - before) / abs(before)).takeIf { it.isFinite() }
}

/** How many of [values] are something (not zero, not missing). */
fun overviewActiveCount(values: List<Double?>): Int = values.count { it != null && it != 0.0 && !it.isNaN() }

/**
 * The traffic trend for [metric] over the last [days] days: one value per day, split by model when the reply has
 * the split ([keys] then name the parts; each day's [parts] in that order), with the sum now and in the days before.
 */
data class OverviewTrend(
    val labels: List<String>,
    val totals: List<Double>,
    val keys: List<OverviewStackKey>,
    val parts: List<List<Double>>,
    val now: Double?,
    val before: Double?,
) {
    val change: Double? get() = overviewChange(now, before)

    /** Days with any traffic. */
    val activeDays: Int get() = totals.count { it > 0 }

    /** Each key's sum over the span, biggest first and "other" last, for a split when there are few active days. */
    fun split(): List<Pair<OverviewStackKey, Double>> = keys.mapIndexed { i, k -> k to parts.sumOf { it.getOrElse(i) { 0.0 } } }
        .filter { it.second > 0 }
        .sortedWith(compareBy<Pair<OverviewStackKey, Double>> { it.first.other }.thenByDescending { it.second })
}

fun overviewTrend(traffic: OverviewTraffic, metric: OverviewMetric, days: Int = 14): OverviewTrend {
    val series = traffic.series.takeLast(days)
    val offset = traffic.series.size - series.size
    val index = when (metric) {
        OverviewMetric.Requests -> 0
        OverviewMetric.Tokens -> 1
        OverviewMetric.Cost -> 2
        else -> null
    }
    val stack = traffic.stack?.model?.takeIf { index != null && it.keys.isNotEmpty() }
    val parts = if (stack != null && index != null) {
        series.indices.map { i ->
            val day = stack.days.getOrNull(offset + i).orEmpty()
            stack.keys.map { k -> day[k.id]?.getOrNull(index) ?: 0.0 }
        }
    } else emptyList()
    val totals = if (stack != null) parts.map { it.sum() } else series.map { metric.of(it) ?: 0.0 }
    return OverviewTrend(
        labels = series.map { it.label },
        totals = totals,
        keys = stack?.keys.orEmpty(),
        parts = parts,
        now = metric.aggregate(traffic.series.takeLast(days)),
        before = metric.aggregate(traffic.series.dropLast(days).takeLast(days)),
    )
}

/** The models with traffic, busiest first, and the requests among them. */
fun overviewTopModels(traffic: OverviewTraffic, max: Int = 7): Pair<List<OverviewUsage>, Long> {
    val used = traffic.byModel.filter { it.calls > 0 }.sortedByDescending { it.calls }
    return used.take(max) to used.sumOf { it.calls }
}
