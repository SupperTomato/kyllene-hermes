package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// The Tools tab's reply (`tools?period=7d`): the MCP servers Hermes reaches through Magpie, their calls per server
// and tool, the latest failures, who made the calls, Magpie's tool hub, how web search is set up, Hermes's own MCP
// config and Magpie's featured servers to add. Read-only: servers are changed in Magpie.

/** The periods the route knows, as it names them. */
enum class ToolsPeriod(val query: String) { Day("24h"), Week("7d"), Month("30d") }

@Serializable
data class ToolsReply(
    val period: String = "",
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    val servers: List<ToolsServer> = emptyList(),
    /** Every MCP call through Magpie in the period; null when Magpie's dashboard gave no statistics. */
    val calls: ToolsCalls? = null,
    val agents: List<ToolsAgent> = emptyList(),
    val failures: List<ToolsFailure> = emptyList(),
    val hub: ToolsHub? = null,
    val catalog: List<ToolsCatalogItem> = emptyList(),
    @SerialName("catalog_total") val catalogTotal: Long = 0,
    /** Hermes's own MCP servers, from its config (names and transport only). */
    val hermes: List<ToolsHermesServer> = emptyList(),
    val search: ToolsSearch? = null,
    @SerialName("fetched_at") val fetchedAt: String? = null,
) {
    /** Whether the reply carries anything to show (a failed read has neither servers nor calls). */
    val hasData: Boolean get() = servers.isNotEmpty() || calls != null

    val busyServers: List<ToolsServer> get() = servers.filter { it.calls > 0 }
    val idleServers: List<ToolsServer> get() = servers.filter { it.calls <= 0 }

    /** The tallest bar of any busy server's series, so every server's bars share one scale. */
    val serverSeriesPeak: Long get() = busyServers.flatMap { it.stats?.series.orEmpty() }.maxOrNull()?.coerceAtLeast(1) ?: 1

    /** Servers built into Magpie (or listed in its own MCP). */
    val builtInCount: Int get() = servers.count { it.where == ToolsServer.MAGPIE || it.inMagpieMcp }

    /**
     * Whether Hermes reaches [server]: through an enabled hub entry, every hub server (or only those its tool filter
     * names); without one, the servers it lists directly.
     */
    fun hermesReaches(server: ToolsServer): Boolean {
        val hubEntry = hermes.firstOrNull { it.hub && it.enabled }
            ?: return hermes.any { it.enabled && it.name == server.name }
        val include = hubEntry.include ?: return server.where == ToolsServer.MAGPIE || server.inMagpieMcp || server.calls > 0
        return include.any { it.substringBefore("__") == server.name }
    }

    /** Every tool with calls, each with the server it belongs to. */
    val toolRows: List<ToolsToolRow>
        get() = servers.flatMap { s -> s.tools.map { ToolsToolRow(it, s.displayName, s.name + "/" + it.name) } }
}

@Serializable
data class ToolsServer(
    val name: String = "",
    val title: String = "",
    /** `magpie` (built in), `local` (a Magpie plugin) or `remote` (hosted by its maker). */
    val where: String = "",
    /** Apps given the server directly, not through the hub. */
    @SerialName("agent_names") val agentNames: List<String> = emptyList(),
    @SerialName("in_magpie_mcp") val inMagpieMcp: Boolean = false,
    /** Unused for 30 days or more. */
    val unused: Boolean = false,
    val stats: ToolsStats? = null,
    val tools: List<ToolsTool> = emptyList(),
    val transport: String = "",
    val host: String = "",
    /** False when it signs in and isn't; null when it doesn't sign in. */
    @SerialName("signed_in") val signedIn: Boolean? = null,
    val off: Boolean = false,
) {
    val displayName: String get() = title.ifBlank { name }
    val calls: Long get() = stats?.calls ?: 0

    val status: ToolsServerStatus
        get() = when {
            off -> ToolsServerStatus.Off
            signedIn == false -> ToolsServerStatus.NotSignedIn
            (stats?.failRate ?: 0.0) > 0.05 -> ToolsServerStatus.Failing
            else -> ToolsServerStatus.Working
        }

    companion object {
        const val MAGPIE = "magpie"
        const val LOCAL = "local"
        const val REMOTE = "remote"
    }
}

enum class ToolsServerStatus { Working, Failing, NotSignedIn, Off }

@Serializable
data class ToolsStats(
    val calls: Long = 0,
    val failed: Long = 0,
    @SerialName("fail_rate") val failRate: Double = 0.0,
    /** Median and 95th percentile time, in milliseconds. */
    val p50: Double = 0.0,
    val p95: Double = 0.0,
    val last: String = "",
    val series: List<Long> = emptyList(),
    @SerialName("failed_series") val failedSeries: List<Long> = emptyList(),
)

/** The calls of the whole gateway: [ToolsStats] plus the slots' starts and the period before. */
@Serializable
data class ToolsCalls(
    val calls: Long = 0,
    val failed: Long = 0,
    @SerialName("fail_rate") val failRate: Double = 0.0,
    val p50: Double = 0.0,
    val p95: Double = 0.0,
    val last: String = "",
    val series: List<Long> = emptyList(),
    @SerialName("failed_series") val failedSeries: List<Long> = emptyList(),
    /** `hour` or `day`: how long a slot of [series] is. */
    val bucket: String = "",
    /** When each slot of [series] starts (ISO 8601). */
    val starts: List<String> = emptyList(),
    @SerialName("prev_calls") val prevCalls: Long? = null,
) {
    val hourly: Boolean get() = bucket.contains('h')

    /** Each slot as (succeeded, failed). */
    val slots: List<Pair<Long, Long>>
        get() = series.indices.map { i ->
            val failed = failedSeries.getOrElse(i) { 0 }
            (series[i] - failed).coerceAtLeast(0) to failed
        }

    /** The change against the period before, as a fraction (0.25 = a quarter more); null without one. */
    val change: Double? get() = prevCalls?.takeIf { it > 0 }?.let { (calls - it).toDouble() / it }
}

@Serializable
data class ToolsTool(
    val name: String = "",
    val calls: Long = 0,
    val failed: Long = 0,
    @SerialName("fail_rate") val failRate: Double = 0.0,
    val p50: Double = 0.0,
    val p95: Double = 0.0,
    val last: String = "",
    @SerialName("last_error") val lastError: String = "",
    @SerialName("last_error_at") val lastErrorAt: String = "",
)

/** A tool and the server it's on, for the tools list. */
data class ToolsToolRow(val tool: ToolsTool, val server: String, val key: String)

/** How the tools list sorts, most first. */
enum class ToolsSort { Calls, Failed, Median, Last }

/** [rows] whose tool or server name holds [query] (any case), sorted by [sort], most first. */
@OptIn(ExperimentalTime::class)
fun toolsSortedRows(rows: List<ToolsToolRow>, sort: ToolsSort, query: String = ""): List<ToolsToolRow> {
    val needle = query.trim().lowercase()
    val found = if (needle.isEmpty()) rows else rows.filter { "${it.tool.name} ${it.server}".lowercase().contains(needle) }
    val key: (ToolsToolRow) -> Double = when (sort) {
        ToolsSort.Calls -> { r -> r.tool.calls.toDouble() }
        ToolsSort.Failed -> { r -> r.tool.failRate * 1e6 + r.tool.failed }
        ToolsSort.Median -> { r -> r.tool.p50 }
        ToolsSort.Last -> { r -> toolsEpochMillis(r.tool.last).toDouble() }
    }
    return found.sortedByDescending(key)
}

/** [iso] as epoch milliseconds; 0 when it isn't a time. */
@OptIn(ExperimentalTime::class)
fun toolsEpochMillis(iso: String): Long =
    runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrNull()
        ?: runCatching { Instant.parse(iso + "Z").toEpochMilliseconds() }.getOrNull()
        ?: 0L

@Serializable
data class ToolsAgent(
    val agent: String = "",
    val calls: Long = 0,
    @SerialName("hermes_likely") val hermesLikely: Boolean = false,
)

@Serializable
data class ToolsFailure(
    val server: String = "",
    val tool: String = "",
    val error: String = "",
    val count: Long = 1,
    /** When (ISO 8601). */
    val t: String = "",
    val agents: List<String> = emptyList(),
    /** How long the call ran before it failed, in milliseconds. */
    val ms: Double? = null,
    @SerialName("hermes_likely") val hermesLikely: Boolean = false,
)

@Serializable
data class ToolsHub(
    val on: Boolean = false,
    val path: String = "",
    /** Code mode: an agent can chain several tool calls in one step. */
    val code: Boolean = false,
    /** Past this many tools the hub lists them on demand; 0 when it never does. */
    @SerialName("on_demand_over") val onDemandOver: Long = 0,
    /** Apps that find the hub on their own. */
    @SerialName("finds_itself") val findsItself: List<String> = emptyList(),
    @SerialName("hermes_uses") val hermesUses: Boolean = false,
)

@Serializable
data class ToolsCatalogItem(
    val id: String = "",
    val title: String = "",
    val maker: String = "",
    val kind: String = "",
    val description: String = "",
    val added: Boolean = false,
    @SerialName("needs_key") val needsKey: Boolean = false,
    val homepage: String = "",
    /** Magpie users with it, counted over the last week. */
    val users: Long = 0,
) {
    /** The maker, when it says more than the title. */
    val makerShown: String? get() = maker.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
}

/** Which of the featured servers to show. */
enum class ToolsCatalogFilter { NotAdded, All, Added }

/** [items] that pass [filter] and hold [query] in their title, maker, description or kind. */
fun toolsFilterCatalog(items: List<ToolsCatalogItem>, filter: ToolsCatalogFilter, query: String = ""): List<ToolsCatalogItem> {
    val needle = query.trim().lowercase()
    return items.filter { c ->
        val passes = when (filter) {
            ToolsCatalogFilter.All -> true
            ToolsCatalogFilter.Added -> c.added
            ToolsCatalogFilter.NotAdded -> !c.added
        }
        passes && (needle.isEmpty() || "${c.title} ${c.maker} ${c.description} ${c.kind}".lowercase().contains(needle))
    }
}

@Serializable
data class ToolsHermesServer(
    val name: String = "",
    val transport: String = "",
    /** `magpie`, `remote` or `local`. */
    val via: String = "",
    val hub: Boolean = false,
    val enabled: Boolean = true,
    /** The tools Hermes allows, when it names them; null when it allows every one. */
    val include: List<String>? = null,
    /** How many tools Hermes blocks. */
    val exclude: Long = 0,
)

@Serializable
data class ToolsSearch(
    val hermes: ToolsSearchHermes = ToolsSearchHermes(),
    /** `off` (search APIs only), `named` (a provider picked in Magpie) or `auto`. */
    val mode: String = "auto",
    val provider: String = "",
    val auto: String = "",
    val unused: String = "",
    val failed: ToolsSearchFailed? = null,
    @SerialName("apis_first") val apisFirst: Boolean = false,
    val apis: List<ToolsSearchApi> = emptyList(),
    /** `order`, `all` or `some`: how the search APIs are asked. */
    val mix: String = "order",
    @SerialName("all_models") val allModels: Boolean = false,
    val count: Long = 6,
    val reader: String = "",
    val fetch: Boolean = false,
    val relays: List<String> = emptyList(),
    @SerialName("left_out") val leftOut: Long = 0,
) {
    val apisOn: List<ToolsSearchApi> get() = apis.filter { it.on }
    val apisOff: List<ToolsSearchApi> get() = apis.filter { !it.on }
}

@Serializable
data class ToolsSearchHermes(
    /** `magpie` when Hermes searches through Magpie, its own backend's name otherwise, blank for the default. */
    val backend: String = "",
    @SerialName("cache_min") val cacheMin: Long = 0,
)

@Serializable
data class ToolsSearchFailed(val at: String = "", val instead: String = "", val why: String = "")

@Serializable
data class ToolsSearchApi(
    val name: String = "",
    val on: Boolean = false,
    val ready: Boolean = false,
    /** `set`, `not needed`, `sign-in` or `missing`. Never the key itself. */
    val key: String = "",
)

/** Two letters standing for [text]: "Web Search" → "WS", "github" → "GI"; a leading "Magpie" dropped. */
fun toolsMonogram(text: String): String {
    val words = text.ifBlank { "?" }.replace(Regex("^magpie[\\s-]+", RegexOption.IGNORE_CASE), "")
        .split(Regex("[\\s\\-_/.]+")).filter { it.isNotEmpty() }
    val first = words.firstOrNull() ?: "?"
    val second = words.getOrNull(1)?.take(1) ?: first.drop(1).take(1)
    return (first.take(1) + second).uppercase()
}
