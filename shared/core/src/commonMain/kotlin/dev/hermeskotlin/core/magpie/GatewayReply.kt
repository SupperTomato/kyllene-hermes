package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The Gateway tab's replies: `/gateway-status` (the Magpie server, its health checks, addresses and settings),
// `/gateway` (the whole gateway's month), `/key` (Hermes's Magpie key: use, spend, tiers) and `/key-access` (what
// that key may use). Named MagpieGateway… so they don't read as Hermes's own gateway. No reply carries a secret.

/** `/gateway-status`: the Magpie server as it reports itself, with health checks. */
@Serializable
data class MagpieGatewayStatusReply(
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    val up: Boolean = false,
    @SerialName("latency_ms") val latencyMs: Double = 0.0,
    val server: MagpieGatewayServer? = null,
    val hub: MagpieGatewayHub? = null,
    val load: MagpieGatewayLoad = MagpieGatewayLoad(),
    val today: MagpieGatewayToday = MagpieGatewayToday(),
    val api: MagpieGatewayAddress? = null,
    val update: MagpieGatewayUpdate = MagpieGatewayUpdate(),
    val vendors: List<MagpieGatewayVendor> = emptyList(),
    @SerialName("vendors_watched") val vendorsWatched: Int = 0,
    val gateway: MagpieGatewayHost = MagpieGatewayHost(),
    val settings: MagpieGatewaySettings? = null,
    val dashboard: MagpieGatewayAddress? = null,
    val checks: List<MagpieGatewayCheck> = emptyList(),
) {
    /** Whether the reply has anything to show beside errors. */
    val hasStatus: Boolean get() = server != null || checks.isNotEmpty()

    /** The checks worst first. */
    val sortedChecks: List<MagpieGatewayCheck> get() = checks.sortedBy { it.rank }

    /** Checks that fail or warn. */
    val failing: Int get() = checks.count { it.tone == "bad" || it.tone == "warn" }

    /** The version Magpie runs. */
    val version: String get() = server?.version?.ifBlank { null } ?: update.current
}

@Serializable
data class MagpieGatewayServer(
    val name: String = "",
    val version: String = "",
    val models: Int = 0,
    val apis: Int = 0,
    val hub: Boolean = false,
)

@Serializable
data class MagpieGatewayHub(val servers: Int = 0, val names: List<String> = emptyList())

@Serializable
data class MagpieGatewayLoad(
    @SerialName("in_flight") val inFlight: Int = 0,
    val tools: Int = 0,
    val waiting: Int = 0,
)

@Serializable
data class MagpieGatewayToday(
    val calls: Long = 0,
    val errors: Long = 0,
    val cost: Double? = null,
    val tokens: Long = 0,
) {
    val failedShare: Double? get() = if (calls > 0) errors.toDouble() / calls else null
}

@Serializable
data class MagpieGatewayAddress(val host: String = "", val port: Int = 0) {
    /** `host:port`, or null without a host. */
    val text: String? get() = host.takeIf { it.isNotBlank() }?.let { if (port > 0) "$it:$port" else it }
}

@Serializable
data class MagpieGatewayUpdate(
    val current: String = "",
    val latest: String = "",
    val channel: String = "",
    val available: Boolean = false,
    val notes: String = "",
)

/** A provider's public status page. */
@Serializable
data class MagpieGatewayVendor(
    val vendor: String = "",
    val name: String = "",
    /** `ok`, `none`, `minor`, `degraded`, `partial`, `major`. */
    val level: String = "",
    val page: String = "",
)

/** Where Magpie's own gateway listens and what it serves. */
@Serializable
data class MagpieGatewayHost(
    val address: MagpieGatewayAddress? = null,
    /** Called over the network. */
    val mode: Boolean = false,
    val served: Int = 0,
    val agents: Int = 0,
)

@Serializable
data class MagpieGatewaySettings(
    val lan: Boolean = false,
    @SerialName("auto_restart") val autoRestart: Boolean = false,
    @SerialName("update_every_min") val updateEveryMin: Int = 0,
    val masking: Boolean = false,
    @SerialName("masking_personal") val maskingPersonal: Boolean = false,
    @SerialName("masking_model") val maskingModel: Boolean = false,
    @SerialName("keep_awake") val keepAwake: Boolean = false,
    @SerialName("session_reads") val sessionReads: Boolean = false,
    val currency: String = "",
)

/** A health check: what could quietly go wrong around Magpie, with a one-line fix. */
@Serializable
data class MagpieGatewayCheck(
    val id: String = "",
    /** `good`, `info`, `warn`, `bad`. */
    val tone: String = "",
    val title: String = "",
    val detail: String = "",
    /** Magpie's dashboard view that fixes it. */
    val view: String = "",
    /** A status page. */
    val url: String = "",
    /** Raised as a page alert, in this tone. */
    val alert: String? = null,
) {
    val rank: Int get() = when (tone) { "bad" -> 0; "warn" -> 1; "info" -> 2; "good" -> 3; else -> 2 }
    val fine: Boolean get() = tone == "good"
}

/** Magpie's dashboard at [view] (`settings`, `groups`…), or null without a dashboard address. */
fun magpieGatewayDashLink(base: String, view: String = ""): String? {
    val root = base.trim().trimEnd('/').takeIf { it.isNotEmpty() } ?: return null
    return if (view.isBlank()) "$root/" else "$root/?view=$view"
}

/** `/gateway`: the whole gateway over the last 30 days, with Hermes's client and key rows. */
@Serializable
data class MagpieGatewayTotalsReply(
    val totals: MagpieGatewayTotals? = null,
    val clients: List<MagpieGatewayUse> = emptyList(),
    val keys: List<MagpieGatewayUse> = emptyList(),
) {
    /** Hermes's row: its client, else its key. */
    val hermes: MagpieGatewayUse? get() = clients.firstOrNull { it.hermes } ?: keys.firstOrNull { it.hermes }
}

@Serializable
data class MagpieGatewayTotals(
    val calls: Long = 0,
    val cost: Double = 0.0,
    val tokens: Long = 0,
    val errors: Long = 0,
    val clients: Int = 0,
    val keys: Int = 0,
    val providers: Int = 0,
    val models: Int = 0,
)

@Serializable
data class MagpieGatewayUse(
    val hermes: Boolean = false,
    val calls: Long = 0,
    val errors: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
)

/** `/key`: Hermes's Magpie key. */
@Serializable
data class MagpieGatewayKeyReply(val key: MagpieGatewayKey? = null)

@Serializable
data class MagpieGatewayKey(
    val name: String = "",
    /** Hermes has the key to itself. */
    val exact: Boolean = false,
    val shared: Boolean = false,
    /** The client name Hermes's requests report on a shared key. */
    val client: String = "",
    @SerialName("read_only") val readOnly: Boolean = false,
    val version: String = "",
    val models: Int? = null,
    val tiers: List<MagpieGatewayTier> = emptyList(),
    @SerialName("top_models") val topModels: List<MagpieGatewayModelUse> = emptyList(),
    val usage: MagpieGatewayKeyUsage = MagpieGatewayKeyUsage(),
    val spend: MagpieGatewayKeySpend = MagpieGatewayKeySpend(),
    @SerialName("held_accounts") val heldAccounts: Int = 0,
    @SerialName("rate_limited") val rateLimited: Boolean? = null,
    /** Magpie's page for the key. A plain link, no secret in it. */
    @SerialName("self_service_url") val selfServiceUrl: String = "",
) {
    /** The 7-day numbers say nothing new: the same as today's or the 30 days'. */
    val weekSameAsOthers: Boolean
        get() = usage.week?.calls == usage.today?.calls || usage.week?.calls == usage.month?.calls

    /** Hermes moved to its own key lately: few requests on it in 30 days. */
    val young: Boolean get() = exact && (usage.month?.calls ?: 0) < 200
}

/** A tier name (`haiku`) on the key that goes straight to a model. */
@Serializable
data class MagpieGatewayTier(val tier: String = "", val provider: String = "", val model: String = "")

@Serializable
data class MagpieGatewayModelUse(
    val id: String = "",
    val calls: Long = 0,
    val errors: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
)

@Serializable
data class MagpieGatewayKeyUsage(
    val today: MagpieGatewayModelUse? = null,
    @SerialName("7d") val week: MagpieGatewayModelUse? = null,
    @SerialName("30d") val month: MagpieGatewayModelUse? = null,
)

@Serializable
data class MagpieGatewayKeySpend(
    val today: MagpieGatewaySpend? = null,
    val month: MagpieGatewaySpend? = null,
    val total: MagpieGatewaySpend? = null,
)

@Serializable
data class MagpieGatewaySpend(val calls: Long = 0, val tokens: Long = 0, val cost: Double = 0.0)

/** The key's most used models: the top [shown] by requests, the rest summed. */
data class MagpieGatewayTopModels(
    val top: List<MagpieGatewayModelUse>,
    val rest: List<MagpieGatewayModelUse>,
    val total: Long,
) {
    val restCalls: Long get() = rest.sumOf { it.calls }
    val restCost: Double get() = rest.sumOf { it.cost }
}

fun magpieGatewayTopModels(rows: List<MagpieGatewayModelUse>, shown: Int = 5): MagpieGatewayTopModels {
    val sorted = rows.sortedByDescending { it.calls }
    return MagpieGatewayTopModels(sorted.take(shown), sorted.drop(shown), sorted.sumOf { it.calls })
}

/** `/key-access`: what Hermes's key may use. */
@Serializable
data class MagpieGatewayAccessReply(
    val found: Boolean = false,
    val models: MagpieGatewayAccessModels = MagpieGatewayAccessModels(),
    val accounts: MagpieGatewayAccessAccounts = MagpieGatewayAccessAccounts(),
    val mcp: MagpieGatewayAccessMcp = MagpieGatewayAccessMcp(),
    /** `all` (chat, image and video) or `chat`. */
    val kinds: String = "",
    val quotas: Boolean = false,
    @SerialName("read_only") val readOnly: Boolean = false,
    val limits: List<MagpieGatewayLimit> = emptyList(),
    val concurrency: Int? = null,
    val sessions: Int? = null,
    val expires: String = "",
) {
    /** No spending, token or rate limit, and not read-only. */
    val unlimited: Boolean get() = limits.isEmpty() && concurrency == null && !readOnly
}

@Serializable
data class MagpieGatewayAccessModels(
    /** `all`, `some`, `none`. */
    val mode: String = "",
    val reachable: Int = 0,
    val groups: Int = 0,
    val providers: Int = 0,
    val picked: List<String> = emptyList(),
    val aliases: Int = 0,
)

@Serializable
data class MagpieGatewayAccessAccounts(
    val mode: String = "",
    val total: Int = 0,
    val providers: Int = 0,
    val held: List<String> = emptyList(),
    @SerialName("kept_out") val keptOut: List<String> = emptyList(),
)

@Serializable
data class MagpieGatewayAccessMcp(
    val mode: String = "",
    val servers: Int = 0,
    val tools: Int = 0,
    val picked: List<String> = emptyList(),
)

/** A spending or token limit per period. */
@Serializable
data class MagpieGatewayLimit(
    val period: String = "",
    val days: Int? = null,
    val hours: Int? = null,
    val cost: Double? = null,
    val tokens: Long? = null,
    @SerialName("used_pct") val usedPct: Double? = null,
)
