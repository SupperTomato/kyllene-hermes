package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

// The Agents tab's replies: `agents?days=` (every app calling Magpie, the coding agents it manages, their sessions,
// every caller key), `agents/app?id=&days=` (one app) and `agents/session?key=` (one session's conversation).

/** `agents?days=1|7|30`: every app that called Magpie in the range, and what goes with them. */
@Serializable
data class AgentsReply(
    val days: Int = 7,
    @SerialName("dashboard_url") val dashboardUrl: String = "",
    /** Set when Hermes's requests are counted under a shared client name ("OpenAI") with other apps. */
    @SerialName("hermes_note") val hermesNote: String = "",
    val totals: AgentsTotals = AgentsTotals(),
    val apps: List<AgentsApp> = emptyList(),
    val keys: List<AgentsKey> = emptyList(),
    /** The coding agents Magpie found on its computer. */
    val agents: List<AgentsCodingAgent> = emptyList(),
    val sessions: List<AgentsSession> = emptyList(),
    @SerialName("session_info") val sessionInfo: AgentsSessionInfo = AgentsSessionInfo(),
)

@Serializable
data class AgentsTotals(
    val calls: Long = 0,
    val cost: Double = 0.0,
    val tokens: Long = 0,
    val keys: Int = 0,
    @SerialName("keys_used") val keysUsed: Int = 0,
)

/** One app (client name) calling Magpie. */
@Serializable
data class AgentsApp(
    val id: String = "",
    val name: String = "",
    val last: String = "",
    val hermes: Boolean = false,
    /** Hermes's own client name, not one it shares with other apps. */
    @SerialName("hermes_exact") val hermesExact: Boolean = false,
    val calls: Long = 0,
    val errors: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
    val sessions: Int? = null,
) {
    val errorRate: Double get() = if (calls > 0) errors.toDouble() / calls else 0.0
    val displayName: String get() = name.ifBlank { id }
}

@Serializable
data class AgentsKeyPeriod(val calls: Long = 0, val cost: Double = 0.0)

/** A caller key: its name and masked form only, what it spent today, this month, ever, and in the range. */
@Serializable
data class AgentsKey(
    val id: String = "",
    val name: String = "",
    val masked: String = "",
    val lan: Boolean = false,
    val hermes: Boolean = false,
    val today: Double? = null,
    val month: Double? = null,
    val total: Double? = null,
    /** Its use in the range; null when it wasn't used (or that couldn't be read). */
    val period: AgentsKeyPeriod? = null,
)

/** Which model Magpie sends one of a coding agent's request kinds ("model", "opus", "small"…) to. */
@Serializable
data class AgentsRoute(val role: String = "", val model: String = "")

/** A coding agent Magpie found where it runs, with its command-line tool's version. */
@Serializable
data class AgentsCodingAgent(
    val id: String = "",
    val name: String = "",
    /** How it signs in: `sub`, `chatgpt`, `providers:N`, or empty. */
    val source: String = "",
    val version: String = "",
    val latest: String = "",
    val update: Boolean = false,
    val routes: List<AgentsRoute> = emptyList(),
) {
    val displayName: String get() = name.ifBlank { id }

    /** The number of providers in a `providers:N` source, else null. */
    val sourceProviders: Int? get() = source.removePrefix("providers:").takeIf { source.startsWith("providers:") }?.toIntOrNull()
}

@Serializable
data class AgentsModelUse(val model: String = "", val cost: Double = 0.0, val tokens: Long = 0)

@Serializable
data class AgentsVia(val provider: String = "", val effort: String = "", val calls: Long = 0)

/** A session Magpie captured (no conversation text; that's read on demand). */
@Serializable
data class AgentsSession(
    /** `<agent>:<session id>`. */
    val key: String = "",
    val agent: String = "",
    /** The session id's first characters, to tell untitled sessions apart. */
    val short: String = "",
    val app: String = "",
    /** Requests through Magpie; null when not counted. */
    val calls: Long? = null,
    val errors: Long? = null,
    val tokens: Long? = null,
    val cost: Double = 0.0,
    val title: String = "",
    @SerialName("hermes_chat") val hermesChat: Boolean = false,
    val hermes: Boolean = false,
    val project: String = "",
    val start: String = "",
    val last: String = "",
    val minutes: Double? = null,
    val models: List<AgentsModelUse> = emptyList(),
    val via: List<AgentsVia> = emptyList(),
    /** Whether Magpie kept its conversation text. */
    val transcript: Boolean = false,
)

@Serializable
data class AgentsSessionInfo(
    val count: Long = 0,
    @SerialName("median_tokens") val medianTokens: Double? = null,
    @SerialName("p90_tokens") val p90Tokens: Double? = null,
    @SerialName("per_day") val perDay: List<Long> = emptyList(),
    /** Magpie may read no agent's session files, so some are missing. */
    @SerialName("reads_off") val readsOff: Boolean = false,
    val indexing: Boolean = false,
)

// ── agents/app ─────────────────────────────────────────────────────────────────────────────

/** `agents/app?id=&days=`: one app's daily trend, model mix, keys, providers and costliest sessions. */
@Serializable
data class AgentsAppReply(
    val id: String = "",
    val days: Int = 30,
    val series: List<AgentsDay> = emptyList(),
    val models: List<AgentsCount> = emptyList(),
    val keys: List<AgentsCount> = emptyList(),
    val providers: List<AgentsCount> = emptyList(),
    val sessions: List<AgentsAppSession> = emptyList(),
    /** Null when the app's usage couldn't be read. */
    val totals: AgentsAppTotals? = null,
    @SerialName("session_count") val sessionCount: Long? = null,
)

@Serializable
data class AgentsDay(val time: String = "", val label: String = "", val calls: Long = 0, val errors: Long = 0)

/** A model, provider or key with its share of an app's requests. */
@Serializable
data class AgentsCount(val id: String = "", val name: String = "", val calls: Long = 0, val cost: Double = 0.0)

@Serializable
data class AgentsAppTotals(
    val calls: Long = 0,
    val errors: Long = 0,
    val tokens: Long = 0,
    val cost: Double = 0.0,
    @SerialName("cache_hit") val cacheHit: Double? = null,
)

@Serializable
data class AgentsAppSession(
    val key: String = "",
    val short: String = "",
    val last: String = "",
    val title: String = "",
    val tokens: Long = 0,
    val cost: Double = 0.0,
)

// ── agents/session ─────────────────────────────────────────────────────────────────────────

/** `agents/session?key=`: one session's conversation, scrubbed and capped. */
@Serializable
data class AgentsTranscript(
    val key: String = "",
    /** Why there's no conversation, when [parts] is empty. */
    val empty: String = "",
    val parts: List<AgentsPart> = emptyList(),
    /** Only the start of the conversation is given. */
    val cut: Boolean = false,
    val note: String = "",
)

@Serializable
data class AgentsPart(val role: String = "", val text: String = "", val clipped: Boolean = false) {
    val fromUser: Boolean get() = role.contains("user", ignoreCase = true) || role.contains("human", ignoreCase = true)
}

// ── helpers ────────────────────────────────────────────────────────────────────────────────

/** What the Apps list ranks by. */
enum class AgentsMetric { Calls, Tokens, Cost }

fun AgentsApp.metric(metric: AgentsMetric): Double = when (metric) {
    AgentsMetric.Calls -> calls.toDouble()
    AgentsMetric.Tokens -> tokens.toDouble()
    AgentsMetric.Cost -> cost
}

/** The apps that sent anything, highest [metric] first. */
fun AgentsReply.rankedApps(metric: AgentsMetric): List<AgentsApp> =
    apps.filter { it.calls > 0 || it.cost > 0 }.sortedByDescending { it.metric(metric) }

/** The app Hermes's requests are counted under, if any. */
val AgentsReply.hermesApp: AgentsApp? get() = apps.firstOrNull { it.hermes }

/** Hermes's share of every request in the range; null when it sent none or nothing was sent. */
val AgentsReply.hermesShare: Double?
    get() {
        val app = hermesApp ?: return null
        return if (totals.calls > 0) app.calls.toDouble() / totals.calls else null
    }

/** How many apps sent requests in the range. */
val AgentsReply.activeApps: Int get() = apps.count { it.calls > 0 }

val AgentsReply.updatesAvailable: Int get() = agents.count { it.update }

/**
 * The coding agents split in two: those with an update or requests in the range (updates first, then by requests,
 * then name), and the idle rest.
 */
fun AgentsReply.codingAgents(): Pair<List<AgentsCodingAgent>, List<AgentsCodingAgent>> {
    val usage = apps.associate { it.id to it.calls }
    val sorted = agents.sortedWith(
        compareByDescending<AgentsCodingAgent> { it.update }
            .thenByDescending { usage[it.id] ?: 0L }
            .thenBy { it.displayName.lowercase() },
    )
    return sorted.partition { it.update || (usage[it.id] ?: 0L) > 0 }
}

/** Requests in the range by the app with [agentId] (a coding agent's id is its app's). */
fun AgentsReply.requestsOf(agentId: String): Long = apps.firstOrNull { it.id == agentId }?.calls ?: 0L

/** How the Sessions list is ordered. */
enum class AgentsSessionSort { Cost, Recent, Longest }

/** An app among the sessions, with how many of them it has. */
data class AgentsSessionApp(val id: String, val name: String, val count: Int)

/** The apps the sessions belong to, most sessions first. */
fun agentsSessionApps(sessions: List<AgentsSession>): List<AgentsSessionApp> =
    sessions.groupBy { it.agent }
        .map { (id, list) -> AgentsSessionApp(id, list.last().app.ifBlank { id }, list.size) }
        .sortedByDescending { it.count }

/** Titles more than one session has, which then show their short id too. */
fun agentsDuplicateTitles(sessions: List<AgentsSession>): Set<String> =
    sessions.map { it.title }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys

/** The sessions of [app] (all when null) that match [query] (title, id, project, app, models), in [sort] order. */
fun agentsFilterSessions(
    sessions: List<AgentsSession>,
    app: String?,
    query: String,
    sort: AgentsSessionSort,
): List<AgentsSession> {
    val needle = query.trim().lowercase()
    val picked = sessions.filter { s ->
        (app == null || s.agent == app) && (
            needle.isEmpty() ||
                listOf(s.title, s.short, s.project, s.app, s.models.joinToString(" ") { it.model }).joinToString(" ").lowercase().contains(needle)
            )
    }
    return when (sort) {
        AgentsSessionSort.Cost -> picked.sortedByDescending { it.cost }
        AgentsSessionSort.Recent -> picked.sortedByDescending { agentsEpochMillis(it.last) ?: 0L }
        AgentsSessionSort.Longest -> picked.sortedByDescending { it.minutes ?: 0.0 }
    }
}

/** What the caller keys can be ordered by. */
enum class AgentsKeyOrder { Requests, RangeCost, Today, Month, AllTime, Name }

/** [keys] in [order]: names A to Z, numbers highest first (a key without the number last). */
fun agentsSortKeys(keys: List<AgentsKey>, order: AgentsKeyOrder): List<AgentsKey> = when (order) {
    AgentsKeyOrder.Name -> keys.sortedBy { it.name.lowercase() }
    AgentsKeyOrder.Requests -> keys.sortedByDescending { it.period?.calls ?: -1L }
    AgentsKeyOrder.RangeCost -> keys.sortedByDescending { it.period?.cost ?: -1.0 }
    AgentsKeyOrder.Today -> keys.sortedByDescending { it.today ?: -1.0 }
    AgentsKeyOrder.Month -> keys.sortedByDescending { it.month ?: -1.0 }
    AgentsKeyOrder.AllTime -> keys.sortedByDescending { it.total ?: -1.0 }
}

/** A model mix: the [top] models by requests, the rest summed into one last entry (named [otherName]) when any. */
fun agentsModelMix(models: List<AgentsCount>, top: Int = 5, otherName: String = ""): List<AgentsCount> {
    val sorted = models.sortedByDescending { it.calls }
    val rest = sorted.drop(top).sumOf { it.calls }
    return sorted.take(top) + if (rest > 0) listOf(AgentsCount(name = otherName, calls = rest)) else emptyList()
}

/** The two letters standing in for an app's icon: the first letters of its first two words, upper case. */
fun agentsMonogram(name: String): String {
    val words = name.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return words.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
}

/** An ISO time as epoch milliseconds, or null. */
fun agentsEpochMillis(iso: String?): Long? {
    val text = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return (runCatching { Instant.parse(text) }.getOrNull() ?: runCatching { Instant.parse(text + "Z") }.getOrNull())?.toEpochMilliseconds()
}
