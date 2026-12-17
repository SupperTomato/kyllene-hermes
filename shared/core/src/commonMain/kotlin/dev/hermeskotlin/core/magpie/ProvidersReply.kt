package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// The Providers tab's replies: `/providers` (every provider Magpie can route to, with totals), `/providers/one?id=`
// (one provider's accounts, quota, lanes and latest failures) and `/providers/icons` (logos as SVG shapes).

@Serializable
data class ProvidersReply(
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    val scope: ProvidersScope = ProvidersScope(),
    val totals: ProvidersTotals = ProvidersTotals(),
    val vendors: List<ProvidersVendor> = emptyList(),
    val providers: List<ProvidersProvider> = emptyList(),
    val available: List<ProvidersAvailable> = emptyList(),
)

@Serializable
data class ProvidersScope(val label: String = "Hermes", val exact: Boolean = false)

@Serializable
data class ProvidersTotals(
    val providers: Int = 0,
    val on: Int = 0,
    val off: Int = 0,
    val accounts: Int = 0,
    @SerialName("accounts_on") val accountsOn: Int = 0,
    val keys: Int = 0,
    @SerialName("sign_ins") val signIns: Int = 0,
    val serving: Int = 0,
    @SerialName("in_flight") val inFlight: Int = 0,
    val waiting: Int = 0,
    val models: Int = 0,
    val media: Int = 0,
    @SerialName("hermes_calls") val hermesCalls: Long = 0,
    @SerialName("hermes_cost") val hermesCost: Double = 0.0,
    @SerialName("gateway_calls") val gatewayCalls: Long = 0,
    @SerialName("gateway_cost") val gatewayCost: Double = 0.0,
    @SerialName("gateway_errors") val gatewayErrors: Long = 0,
    val kinds: Map<String, Int> = emptyMap(),
    val available: Int = 0,
)

/** A vendor's status page: [level] `ok`, or what it reports. */
@Serializable
data class ProvidersVendor(val name: String = "", val level: String = "unknown", val read: String? = null) {
    val down: Boolean get() = level.isNotBlank() && level != "ok" && level != "unknown"
}

@Serializable
data class ProvidersProblem(val tone: String = "warn", val text: String = "")

@Serializable
data class ProvidersUse(val calls: Long = 0, val errors: Long = 0, val tokens: Long = 0, val cost: Double = 0.0) {
    /** The share of requests that failed, or null without requests. */
    val failRate: Double? get() = if (calls > 0) errors.toDouble() / calls else null
}

@Serializable
data class ProvidersSpeed(@SerialName("ttft_ms") val ttftMs: Double? = null, val tps: Double? = null)

/** The fullest quota window of a provider's accounts. */
@Serializable
data class ProvidersWorst(
    val name: String = "",
    val used: Double? = null,
    @SerialName("resets_at") val resetsAt: String? = null,
    val account: String? = null,
    val stale: Boolean = false,
    val aside: Boolean = false,
    val unlimited: Boolean = false,
)

@Serializable
data class ProvidersProvider(
    val id: String = "",
    val name: String = "",
    val icon: String? = null,
    /** `subscription`, `key`, `local` or `free`. */
    val kind: String = "",
    val billing: String = "",
    val host: String = "",
    val problems: List<ProvidersProblem> = emptyList(),
    @SerialName("quota_n") val quotaN: Int = 0,
    val balance: String? = null,
    @SerialName("balance_more") val balanceMore: Int = 0,
    /** Models per kind: `chat`, `image`, `video`, `embedding`, `speech`, `transcription`; `none` for usage only. */
    val models: Map<String, Int> = emptyMap(),
    @SerialName("model_ids") val modelIds: List<String> = emptyList(),
    @SerialName("model_ids_more") val modelIdsMore: Int = 0,
    val speed: ProvidersSpeed? = null,
    val gateway: ProvidersUse? = null,
    val hermes: ProvidersUse? = null,
    val sticky: Boolean = false,
    val worst: ProvidersWorst? = null,
    val off: Boolean = false,
    val bridge: Boolean = false,
    val busy: Int = 0,
    val waiting: Int = 0,
    val serving: Boolean = false,
    /** A shortened account label (`ab…`). */
    val user: String = "",
    val plan: String = "",
    val live: Int = 0,
    val plugin: Boolean = false,
    @SerialName("signed_out") val signedOut: Boolean = false,
) {
    val chatModels: Int get() = models["chat"] ?: 0

    /** The kinds of other models it serves, with how many, in the page's order. */
    val mediaModels: List<Pair<String, Int>> get() = PROVIDERS_MEDIA.mapNotNull { k -> models[k]?.takeIf { it > 0 }?.let { k to it } }
}

val PROVIDERS_MEDIA = listOf("image", "video", "embedding", "speech", "transcription")

@Serializable
data class ProvidersAvailable(
    val id: String = "",
    val name: String = "",
    @SerialName("signed_in") val signedIn: Boolean = false,
    val models: Int = 0,
    val icon: String? = null,
)

/** `/providers/one`: one provider's accounts and keys, quota per account, live lanes, status and latest failures. */
@Serializable
data class ProvidersDetail(
    val id: String = "",
    val accounts: List<ProvidersAccount> = emptyList(),
    val quotas: List<ProvidersQuota> = emptyList(),
    val lanes: List<ProvidersLane> = emptyList(),
    val vendor: ProvidersVendor? = null,
    @SerialName("last_served_at") val lastServedAt: String? = null,
    @SerialName("models_fetched_at") val modelsFetchedAt: String? = null,
    @SerialName("recent_errors") val recentErrors: List<ProvidersFailure> = emptyList(),
)

@Serializable
data class ProvidersAccount(val label: String = "", val key: Boolean = false, val on: Boolean = false, val plan: String = "")

@Serializable
data class ProvidersQuota(
    val label: String = "",
    val plan: String = "",
    val serving: Boolean = false,
    val error: String? = null,
    val balance: String? = null,
    @SerialName("last_served_at") val lastServedAt: String? = null,
    val windows: List<ProvidersWorst> = emptyList(),
)

@Serializable
data class ProvidersLane(val busy: Int = 0, val waiting: Int = 0, val limit: Int = 0)

@Serializable
data class ProvidersFailure(
    val t: String? = null,
    /** An HTTP status, or a word (`timeout`); kept as text. */
    val status: JsonElement? = null,
    val model: String = "",
    val text: String = "",
    val app: String = "",
) {
    val statusText: String get() = (status as? JsonPrimitive)?.contentOrNull.orEmpty()
}

/** Identical failures folded into one row: how many, the models they hit, the latest time. */
data class ProvidersFailureGroup(val status: String, val text: String, val count: Int, val models: List<String>, val app: String, val t: String?)

fun List<ProvidersFailure>.providersGrouped(): List<ProvidersFailureGroup> =
    groupBy { it.statusText to it.text }.map { (k, list) ->
        ProvidersFailureGroup(
            status = k.first,
            text = k.second,
            count = list.size,
            models = list.map { it.model }.filter { it.isNotBlank() }.distinct(),
            app = list.first().app,
            t = list.first().t,
        )
    }

/** `/providers/icons`: logos by name as SVG shapes. */
@Serializable
data class ProvidersIconsReply(val icons: Map<String, ProvidersIcon> = emptyMap())

/** An SVG logo: its view box, its elements, and [bg] when the first element is the logo's own square. */
@Serializable
data class ProvidersIcon(val vb: String = "0 0 24 24", val els: List<ProvidersIconElement> = emptyList(), val bg: Boolean = false)

/** One SVG element: [t] `path`, `circle` or `rect`, its attributes [a] as text. */
@Serializable
data class ProvidersIconElement(val t: String = "", val a: Map<String, JsonElement> = emptyMap()) {
    fun attr(name: String): String? = (a[name] as? JsonPrimitive)?.contentOrNull
    fun number(name: String): Float? = attr(name)?.trim()?.toFloatOrNull()
}

// ── state, filters and order ──

enum class ProvidersState { Bad, Warn, Serving, Ready, Idle, Off }

enum class ProvidersKind(val id: String) { All("all"), Subscription("subscription"), Key("key"), Local("local"), Free("free") }

enum class ProvidersStatus { All, Attention, Serving, Hermes, Off }

enum class ProvidersSort { Hermes, Gateway, Name, Models, Problems }

/** A provider with its problems (the reply's plus quota pressure) and the state its card shows. */
data class ProvidersItem(val p: ProvidersProvider, val problems: List<ProvidersProblem>, val state: ProvidersState) {
    fun matches(status: ProvidersStatus): Boolean = when (status) {
        ProvidersStatus.All -> true
        ProvidersStatus.Attention -> problems.isNotEmpty() && !p.off
        ProvidersStatus.Serving -> p.serving
        ProvidersStatus.Hermes -> p.hermes != null
        ProvidersStatus.Off -> p.off
    }
}

/**
 * The reply's problems plus the fullest window when it's at [warn]% or more ([quotaText] words it), bad ones first.
 */
fun ProvidersProvider.providersProblems(
    warn: Double = QUOTAS_WARN,
    critical: Double = QUOTAS_CRITICAL,
    quotaText: (ProvidersWorst) -> String = { "${it.name.ifBlank { "Quota" }} ${kotlin.math.round(it.used ?: 0.0).toLong()}% used" },
): List<ProvidersProblem> {
    val out = problems.toMutableList()
    val w = worst
    val used = w?.used
    if (!off && w != null && used != null && used >= warn) out += ProvidersProblem(if (used >= critical) "bad" else "warn", quotaText(w))
    return out.sortedBy { if (it.tone == "bad") 0 else 1 }
}

fun ProvidersProvider.providersState(problems: List<ProvidersProblem>): ProvidersState = when {
    off -> ProvidersState.Off
    problems.isNotEmpty() -> if (problems.first().tone == "bad") ProvidersState.Bad else ProvidersState.Warn
    serving -> ProvidersState.Serving
    gateway != null -> ProvidersState.Ready
    else -> ProvidersState.Idle
}

fun ProvidersProvider.providersItem(quotaText: ((ProvidersWorst) -> String)? = null): ProvidersItem {
    val problems = if (quotaText != null) providersProblems(quotaText = quotaText) else providersProblems()
    return ProvidersItem(this, problems, providersState(problems))
}

/** Whether [needle] is in the provider's name, id, plan, host, billing, model ids or problems. */
fun ProvidersItem.providersMatches(needle: String): Boolean {
    val n = needle.trim().lowercase()
    if (n.isEmpty()) return true
    return (listOf(p.name, p.id, p.plan, p.host, p.billing) + p.modelIds + problems.map { it.text }).any { n in it.lowercase() }
}

/**
 * The providers of [kind] in [status] matching [needle], problems first and switched-off last, then by [sort]
 * (most used first) and name.
 */
fun List<ProvidersItem>.providersFiltered(kind: ProvidersKind, status: ProvidersStatus, sort: ProvidersSort, needle: String): List<ProvidersItem> {
    val by: ((ProvidersItem) -> Double)? = when (sort) {
        ProvidersSort.Hermes -> { x -> (x.p.hermes?.calls ?: 0) * 1e9 + (x.p.gateway?.calls ?: 0) }
        ProvidersSort.Gateway -> { x -> (x.p.gateway?.calls ?: 0).toDouble() }
        ProvidersSort.Models -> { x -> (x.p.chatModels + x.p.mediaModels.sumOf { it.second }).toDouble() }
        ProvidersSort.Problems -> { x -> x.problems.sumOf { if (it.tone == "bad") 10L else 1L } * 1e9 + (x.p.gateway?.calls ?: 0) }
        ProvidersSort.Name -> null
    }
    fun rank(x: ProvidersItem) = if (x.p.off) 2 else if (x.problems.isNotEmpty()) 0 else 1
    var order = compareBy<ProvidersItem> { rank(it) }
    if (by != null) order = order.thenByDescending(by)
    order = order.thenBy { it.p.name.lowercase() }
    return filter { (kind == ProvidersKind.All || it.p.kind == kind.id) && it.matches(status) && it.providersMatches(needle) }.sortedWith(order)
}

/** A provider's initials for a letter avatar: two letters, or one CJK character. */
fun providersMonogram(name: String): String {
    val words = name.trim().split(Regex("[\\s\\-_.()（）]+")).filter { it.isNotEmpty() }
    val a = words.getOrNull(0) ?: return "?"
    val first = a.first()
    if (first.code in 0x3000..0x9fff) return first.toString()
    val second = words.getOrNull(1)?.first() ?: a.drop(1).firstOrNull { it.isUpperCase() || it.isDigit() }
    return (first.toString() + (second?.toString() ?: "")).uppercase()
}

/** A share of a whole as the page writes it: "<0.1%", "4.2%", "37%". */
fun providersShare(part: Double, whole: Double): String {
    if (whole <= 0 || part.isNaN()) return "—"
    val f = part / whole
    return when {
        f == 0.0 -> "0%"
        f < 0.001 -> "<0.1%"
        f < 0.1 -> {
            val tenths = kotlin.math.round(f * 1000).toLong()
            "${tenths / 10}.${tenths % 10}%"
        }
        else -> "${kotlin.math.round(f * 100).toLong()}%"
    }
}

/** A failure share: "—" without requests, "<1%", "12%". */
fun providersFailPct(use: ProvidersUse?): String {
    val f = use?.failRate ?: return "—"
    return when {
        f == 0.0 -> "0%"
        f < 0.01 -> "<1%"
        else -> "${kotlin.math.round(f * 100).toLong()}%"
    }
}

/** The reply's provider [id], for a detail opened from elsewhere. */
fun ProvidersReply.providersFind(id: String?): ProvidersProvider? = providers.firstOrNull { it.id == id }

/**
 * SVG path data with every number and arc flag spaced out. SVG lets an arc's two flags run into what follows
 * (`a1 1 0 01-2 3` is flags 0 and 1, then -2 3), which a plain number reader takes for one number.
 */
fun providersSvgPath(d: String): String {
    val out = StringBuilder()
    var i = 0
    var cmd = ' '
    var arg = 0
    fun skip() {
        while (i < d.length && (d[i].isWhitespace() || d[i] == ',')) i++
    }
    fun number(): String {
        val start = i
        if (i < d.length && (d[i] == '+' || d[i] == '-')) i++
        var dot = false
        var exp = false
        while (i < d.length) {
            val c = d[i]
            when {
                c.isDigit() -> i++
                c == '.' && !dot && !exp -> { dot = true; i++ }
                (c == 'e' || c == 'E') && !exp && i > start -> {
                    exp = true
                    i++
                    if (i < d.length && (d[i] == '+' || d[i] == '-')) i++
                }
                else -> break
            }
        }
        return d.substring(start, i)
    }
    while (true) {
        skip()
        if (i >= d.length) break
        val c = d[i]
        if (c.isLetter() && c != 'e' && c != 'E') {
            cmd = c
            arg = 0
            if (out.isNotEmpty()) out.append(' ')
            out.append(c)
            i++
            continue
        }
        val token = if ((cmd == 'a' || cmd == 'A') && (arg % 7 == 3 || arg % 7 == 4) && (c == '0' || c == '1')) {
            i++
            c.toString()
        } else number()
        if (token.isEmpty() || token == "-" || token == "+") {
            i++
            continue
        }
        out.append(' ').append(token)
        arg++
    }
    return out.toString()
}
