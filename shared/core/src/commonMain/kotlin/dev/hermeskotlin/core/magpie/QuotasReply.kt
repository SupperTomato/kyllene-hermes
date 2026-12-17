package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

// The Quotas tab's replies. Its accounts and their windows come from `/summary` (the page's headline reply); `/cards`
// adds pace, forecast, size and reset cards per window; `/quota-history?days=` how each window filled over time;
// `POST /cards/use-reset` spends a reset card.

/** The parts of `/summary` the Quotas tab reads: every account reporting usage, and the provider inventory. */
@Serializable
data class QuotasSummary(
    val accounts: List<QuotasAccount> = emptyList(),
    val inventory: QuotasInventory? = null,
)

@Serializable
data class QuotasInventory(
    val total: Int = 0,
    val on: Int = 0,
    val providers: List<QuotasInventoryProvider> = emptyList(),
)

@Serializable
data class QuotasInventoryProvider(val provider: String = "", val name: String = "", val accounts: Int = 0)

/** One account (a plan of a sign-in, a balance) and its usage windows. */
@Serializable
data class QuotasAccount(
    val id: String = "",
    val provider: String = "",
    val name: String = "",
    val plan: String = "",
    /** `subscription`, `plan` or `balance`. */
    val kind: String = "",
    /** A shortened account label (`ab…`), never the whole address. */
    val user: String = "",
    val serving: Boolean = false,
    val hermes: Boolean = false,
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("last_served_at") val lastServedAt: String? = null,
    val until: String? = null,
    val balance: String? = null,
    val error: String? = null,
    val resets: Int? = null,
    @SerialName("resets_used") val resetsUsed: Int? = null,
    val windows: List<QuotasWindow> = emptyList(),
) {
    /** The account's label without the trailing ellipsis. */
    val userTag: String get() = user.removeSuffix("…")

    /** The group the account is listed under: its provider's name. */
    val groupName: String get() = name.ifBlank { provider }
}

/** A usage window: [used] percent (0..100) of an allowance that [resetsAt] starts again. */
@Serializable
data class QuotasWindow(
    val name: String = "",
    val used: Double? = null,
    @SerialName("resets_at") val resetsAt: String? = null,
    val display: String = "",
    val unit: String = "",
    @SerialName("runs_out_at") val runsOutAt: String? = null,
    val stale: Boolean = false,
    /** A secondary window (a per-model cap beside the plan's own). */
    val aside: Boolean = false,
    /** Words only ([display]), no share used. */
    val text: Boolean = false,
    val unlimited: Boolean = false,
) {
    /** Whether it counts for how full its account is: a main window with a share used. */
    val counted: Boolean get() = !aside && !text && !unlimited && used != null && used.isFinite()
}

/** `/cards`: the extras of each account's windows, and how many windows are ahead of pace or run out early. */
@Serializable
data class QuotasCardsReply(
    val accounts: List<QuotasCards> = emptyList(),
    val totals: QuotasTotals? = null,
)

@Serializable
data class QuotasTotals(
    @SerialName("over_pace") val overPace: Int = 0,
    @SerialName("runs_out") val runsOut: Int = 0,
    @SerialName("reset_cards") val resetCards: Int = 0,
)

@Serializable
data class QuotasCards(
    val id: String = "",
    val windows: List<QuotasWindowExtra> = emptyList(),
    val resets: QuotasResets? = null,
)

/** A window's pace (points used past an even pace), forecast, size and what Magpie routed to it. */
@Serializable
data class QuotasWindowExtra(
    val name: String = "",
    val aside: Boolean = false,
    /** Percent of the window's time gone by. */
    val elapsed: Double? = null,
    val pace: Int? = null,
    val forecast: QuotasForecast? = null,
    val size: QuotasSize? = null,
    val routed: QuotasRouted? = null,
)

/** `lasts`, `runs_out` (at [runsOutAt]) or `used_up`. */
@Serializable
data class QuotasForecast(val kind: String = "", @SerialName("runs_out_at") val runsOutAt: String? = null)

@Serializable
data class QuotasSize(
    val tokens: Double? = null,
    val cost: Double? = null,
    val priced: Boolean = false,
    @SerialName("measured_at_used") val measuredAtUsed: Double? = null,
)

@Serializable
data class QuotasRouted(
    val calls: Long = 0,
    val tokens: Long = 0,
    @SerialName("cache_read") val cacheRead: Long = 0,
    val cost: Double? = null,
    val since: String? = null,
    @SerialName("this_window") val thisWindow: Boolean = false,
)

/** An account's reset cards: how many, when the first runs out, each one, and whether they can be spent from here. */
@Serializable
data class QuotasResets(
    val count: Int = 0,
    val until: String? = null,
    val each: List<QuotasResetCard> = emptyList(),
    val usable: Boolean = false,
    @SerialName("last_used") val lastUsed: QuotasResetUse? = null,
    /** Where they're used instead, when not from here. */
    val where: String = "",
)

/** A reset card: its handle [id] (not the vendor's), its place [n] (1 runs out first) and when it runs out. */
@Serializable
data class QuotasResetCard(val id: String = "", val n: Int = 0, val until: String? = null)

@Serializable
data class QuotasResetUse(val at: String? = null, val why: String = "")

/** `POST /cards/use-reset`'s answer: [ok] when the windows started again, [message] in words either way. */
@Serializable
data class QuotasUseResetReply(val ok: Boolean = false, val code: String = "", val message: String = "")

/** `/quota-history`: per account, each window's use over [days] days, from [start] to [now] (epoch seconds). */
@Serializable
data class QuotasHistoryReply(
    val days: Int = 7,
    val start: Long = 0,
    val now: Long = 0,
    val accounts: List<QuotasHistoryAccount> = emptyList(),
    @SerialName("idle_accounts") val idleAccounts: Int = 0,
)

@Serializable
data class QuotasHistoryAccount(
    val id: String = "",
    val name: String = "",
    val plan: String = "",
    val user: String = "",
    val windows: List<QuotasHistoryWindow> = emptyList(),
) {
    val peak: Double get() = windows.maxOfOrNull { it.peak } ?: 0.0
}

/** A window's readings as `[epoch seconds, used %]`, the resets met, and where its current pace leads. */
@Serializable
data class QuotasHistoryWindow(
    val name: String = "",
    val points: List<List<Double>> = emptyList(),
    val peak: Double = 0.0,
    val resets: List<Long> = emptyList(),
    val current: QuotasHistoryCurrent? = null,
) {
    /** The readings as (epoch ms, used %) pairs, malformed ones dropped. */
    val readings: List<Pair<Long, Double>>
        get() = points.mapNotNull { p -> if (p.size >= 2) (p[0] * 1000).toLong() to p[1] else null }
}

@Serializable
data class QuotasHistoryCurrent(
    /** When the window resets, epoch seconds. */
    val reset: Long = 0,
    val used: Double = 0.0,
    val at: Long = 0,
    /** The share used by the reset at the pace so far. */
    val projected: Double? = null,
    @SerialName("runs_out_at") val runsOutAt: Long? = null,
)

// ── helpers ──

const val QUOTAS_WARN = 80.0
const val QUOTAS_CRITICAL = 95.0

/** The fullest main window's share used, or null when none reports one. */
fun QuotasAccount.quotasWorstUsed(): Double? = windows.filter { it.counted }.maxOfOrNull { it.used!! }

/** When the account's next window resets (epoch ms), after [nowMs]. */
fun QuotasAccount.quotasNextReset(nowMs: Long, instant: (String?) -> Long?): Long? =
    windows.mapNotNull { instant(it.resetsAt) }.filter { it > nowMs }.minOrNull()

/** An error, a main window at [warn]% or more, or a window not read lately. */
fun QuotasAccount.quotasNeedsAttention(warn: Double = QUOTAS_WARN): Boolean =
    !error.isNullOrBlank() || (quotasWorstUsed() ?: 0.0) >= warn || windows.any { it.stale }

enum class QuotasFilter { All, Subscriptions, Balances, Attention;

    fun test(a: QuotasAccount, warn: Double = QUOTAS_WARN): Boolean = when (this) {
        All -> true
        Subscriptions -> a.kind == "subscription" || a.kind == "plan"
        Balances -> a.kind == "balance"
        Attention -> a.quotasNeedsAttention(warn)
    }
}

enum class QuotasSort { Usage, Reset, Served, Name }

/** Whether [needle] (lower case) is in the account's name, provider, plan, label, kind, balance or window names. */
fun QuotasAccount.quotasMatches(needle: String): Boolean {
    if (needle.isBlank()) return true
    val hay = (listOf(name, provider, plan, user, kind, balance.orEmpty()) + windows.map { it.name }).joinToString(" ").lowercase()
    return needle.trim().lowercase() in hay
}

/** One provider's accounts, sorted, with what its head shows. */
data class QuotasGroup(
    val name: String,
    val accounts: List<QuotasAccount>,
    /** The fullest main window across them, or null. */
    val worst: Double?,
    val serving: Boolean,
    val hermes: Boolean,
    val problems: Int,
    val nextReset: Long?,
    val lastServed: Long?,
)

/**
 * [accounts] grouped by provider name, Hermes's own first, then by [sort]: fullest, soonest reset, latest served, or
 * name. Within a group the same order. [instant] reads a time the plugin wrote as epoch ms.
 */
fun quotasGroups(accounts: List<QuotasAccount>, sort: QuotasSort, nowMs: Long, instant: (String?) -> Long?): List<QuotasGroup> {
    fun key(a: QuotasAccount): Double = when (sort) {
        QuotasSort.Usage -> -(a.quotasWorstUsed() ?: -1.0)
        QuotasSort.Reset -> (a.quotasNextReset(nowMs, instant) ?: Long.MAX_VALUE).toDouble()
        QuotasSort.Served -> -(instant(a.lastServedAt) ?: 0L).toDouble()
        QuotasSort.Name -> 0.0
    }
    val order = compareByDescending<QuotasAccount> { it.hermes }.thenBy { key(it) }.thenBy { "${it.name} ${it.plan}".lowercase() }
    val groups = accounts.groupBy { it.groupName }.map { (name, list) ->
        QuotasGroup(
            name = name,
            accounts = list.sortedWith(order),
            worst = list.mapNotNull { it.quotasWorstUsed() }.maxOrNull(),
            serving = list.any { it.serving },
            hermes = list.any { it.hermes },
            problems = list.count { !it.error.isNullOrBlank() },
            nextReset = list.mapNotNull { it.quotasNextReset(nowMs, instant) }.minOrNull(),
            lastServed = list.mapNotNull { instant(it.lastServedAt) }.maxOrNull(),
        )
    }
    fun groupKey(g: QuotasGroup): Double = when (sort) {
        QuotasSort.Usage -> -(g.worst ?: -1.0)
        QuotasSort.Reset -> (g.nextReset ?: Long.MAX_VALUE).toDouble()
        QuotasSort.Served -> -(g.lastServed ?: 0L).toDouble()
        QuotasSort.Name -> 0.0
    }
    return groups.sortedWith(compareByDescending<QuotasGroup> { it.hermes }.thenBy { groupKey(it) }.thenBy { it.name.lowercase() })
}

/**
 * The account's windows paired with their extras from `/cards` by name (repeated names pair in order), keeping
 * aside windows only when [aside].
 */
fun QuotasAccount.quotasPaired(cards: QuotasCards?, aside: Boolean = true): List<Pair<QuotasWindow, QuotasWindowExtra?>> {
    val byName = cards?.windows.orEmpty().groupBy { it.name }
    val seen = mutableMapOf<String, Int>()
    return windows.filter { aside || !it.aside }.map { w ->
        val k = seen[w.name] ?: 0
        seen[w.name] = k + 1
        val list = byName[w.name]
        w to list?.let { it[min(k, it.lastIndex)] }
    }
}

/** A window in use waiting for its reset, for the Next resets list. */
data class QuotasUpcoming(val account: QuotasAccount, val window: QuotasWindow, val at: Long)

/** Main windows at least 1% used that reset after [nowMs], soonest first. */
fun quotasUpcoming(accounts: List<QuotasAccount>, nowMs: Long, instant: (String?) -> Long?): List<QuotasUpcoming> =
    accounts.flatMap { a ->
        a.windows.mapNotNull { w ->
            val at = instant(w.resetsAt)
            if (at != null && at > nowMs && w.counted && w.used!! >= 1) QuotasUpcoming(a, w, at) else null
        }
    }.sortedBy { it.at }

/** The 7, 14 or 31 day line the next resets fit on: wide enough for the fifth soonest. */
fun quotasHorizonDays(upcoming: List<QuotasUpcoming>, nowMs: Long): Int {
    if (upcoming.isEmpty()) return 7
    val far = upcoming[min(upcoming.size, 5) - 1].at - nowMs
    return listOf(7, 14, 31).firstOrNull { it * 86_400_000L >= far } ?: 31
}

/** The account history picks first: the one asked for, else Hermes's, else the one serving, else the fullest. */
fun quotasHistoryPick(history: List<QuotasHistoryAccount>, wanted: String?, accounts: List<QuotasAccount>): QuotasHistoryAccount? {
    val byId = accounts.associateBy { it.id }
    return history.firstOrNull { it.id == wanted }
        ?: history.firstOrNull { byId[it.id]?.hermes == true }
        ?: history.firstOrNull { byId[it.id]?.serving == true }
        ?: history.firstOrNull()
}

/** The body of `POST /cards/use-reset`: always `confirm: true`; [cardId] only for a card other than the first. */
fun quotasUseResetBody(accountId: String, resets: QuotasResets?, cardId: String?): JsonObject = buildJsonObject {
    put("confirm", true)
    put("account_id", accountId)
    val index = resets?.each?.indexOfFirst { it.id == cardId } ?: -1
    put("card_id", if (cardId != null && index > 0) cardId else "")
}

/** A share used as the page writes it: one decimal under 10 (but above 0), whole above. */
fun quotasPct(used: Double): String {
    val v = max(0.0, used)
    return if (v > 0 && v < 10) {
        val tenths = (v * 10).roundToLong()
        "${tenths / 10}.${tenths % 10}%"
    } else "${v.roundToLong()}%"
}
