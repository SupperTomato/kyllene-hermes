package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// The Context tab's reply, `/context?days=1|7|30`: how big each agent's prompts get, how fast sessions grow, how
// full the model's window gets, compactions and cache share, with Hermes's own chats picked out.

@Serializable
data class ContextReply(
    val days: Int = 7,
    val agents: List<ContextAgent> = emptyList(),
    val sessions: List<ContextSession> = emptyList(),
    /** Sessions in the range; [sessions] lists Hermes's and the biggest of the rest. */
    @SerialName("total_sessions") val totalSessions: Int = 0,
    val hermes: ContextHermes = ContextHermes(),
) {
    /** Hermes's own sessions (matched to its chats). */
    val mine: List<ContextSession> get() = sessions.filter { it.hermes != null }

    /** The agent Magpie files Hermes's requests under. */
    val hermesAgent: ContextAgent? get() = agents.firstOrNull { it.agent == hermes.agent && hermes.agent.isNotEmpty() }
}

/** Which agent Hermes's requests come under, and how many sessions and chats of its were seen. */
@Serializable
data class ContextHermes(val agent: String = "", val sessions: Int = 0, val chats: Int = 0)

@Serializable
data class ContextAgent(
    val agent: String = "",
    val requests: Long = 0,
    val sessions: Int = 0,
    val errors: Long = 0,
    /** Prompt size, typical and 90th percentile (tokens). */
    val median: Double = 0.0,
    val p90: Double = 0.0,
    /** The fixed start of every request: system prompt, tools, memory (tokens). */
    val baseline: Double = 0.0,
    val window: Double = 0.0,
    val cache: Double? = null,
    /** What a request adds to the one before it (median, tokens). */
    val growth: Double = 0.0,
    @SerialName("peak_fill") val peakFill: Double? = null,
    val compacts: Int = 0,
    val mcp: Double = 0.0,
    /** Magpie's score out of 100. */
    val score: Int = 0,
    /** What its prompts hold, by kind, as shares. */
    val shares: Map<String, Double> = emptyMap(),
    val scores: List<ContextScore> = emptyList(),
    val tags: List<ContextTag> = emptyList(),
    val models: List<String> = emptyList(),
    val clients: List<String> = emptyList(),
    val latest: String = "",
)

@Serializable
data class ContextScore(val key: String = "", val points: Int = 0, val most: Int = 0)

/** A trait Magpie noticed ("cache-friendly", "heavy-start"…) with the number behind it and its tone. */
@Serializable
data class ContextTag(val key: String = "", val tone: String = "", val value: Double = 0.0)

@Serializable
data class ContextSession(
    val id: String = "",
    val agent: String = "",
    val model: String = "",
    val first: String = "",
    val last: String = "",
    val requests: Long = 0,
    /** The biggest prompt (tokens) and the model's window. */
    val peak: Double = 0.0,
    val window: Double = 0.0,
    /** [peak] against [window], null when the window isn't known. */
    val fill: Double? = null,
    /** The last request's prompt (tokens). */
    val latest: Double = 0.0,
    val compacts: Int = 0,
    val growth: Double = 0.0,
    val cache: Double? = null,
    /** What the latest prompt held: `[kind, tokens]` pairs. */
    val parts: List<JsonArray> = emptyList(),
    /** Prompt size request by request: `[index or time, tokens]`. */
    val points: List<JsonArray> = emptyList(),
    val hermes: ContextChat? = null,
) {
    /** [parts] read as kind to tokens, unreadable ones dropped. */
    val partList: List<Pair<String, Double>>
        get() = parts.mapNotNull { pair ->
            val kind = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val tokens = (pair.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            kind to tokens
        }

    /** The prompt sizes of [points], in order. */
    val curve: List<Double>
        get() = points.mapNotNull { (it.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: (it.getOrNull(0) as? JsonPrimitive)?.doubleOrNull }

    /** The model without Magpie's `group/` prefix. */
    val modelLabel: String get() = model.removePrefix("group/")
}

/** The Hermes chat a session belongs to. */
@Serializable
data class ContextChat(val chat: String = "", val title: String = "")

/** How the sessions list sorts. */
enum class ContextSort { Biggest, Growing, Latest }

/** Whose sessions the list shows. */
enum class ContextWho { All, Hermes, Others }

/** [sessions] of [who], sorted by [sort]. */
@OptIn(ExperimentalTime::class)
fun contextSessions(sessions: List<ContextSession>, who: ContextWho, sort: ContextSort): List<ContextSession> {
    val picked = sessions.filter {
        when (who) {
            ContextWho.All -> true
            ContextWho.Hermes -> it.hermes != null
            ContextWho.Others -> it.hermes == null
        }
    }
    return when (sort) {
        ContextSort.Biggest -> picked.sortedByDescending { it.peak }
        ContextSort.Growing -> picked.sortedByDescending { it.growth }
        ContextSort.Latest -> picked.sortedByDescending {
            runCatching { Instant.parse(it.last).toEpochMilliseconds() }.getOrNull() ?: 0L
        }
    }
}

/** A score's grade: 85+ excellent, 70+ good, 50+ fair, else it needs care. */
enum class ContextGrade { Excellent, Good, Fair, NeedsCare }

fun contextGrade(score: Int): ContextGrade = when {
    score >= 85 -> ContextGrade.Excellent
    score >= 70 -> ContextGrade.Good
    score >= 50 -> ContextGrade.Fair
    else -> ContextGrade.NeedsCare
}

/**
 * Shares of a whole, biggest first, parts under 2% folded into one ("other", key [CONTEXT_OTHER]) so no sliver is
 * unreadable. Each as (kind, value, fraction of the whole).
 */
fun contextParts(items: List<Pair<String, Double>>): List<Triple<String, Double, Double>> {
    val total = items.sumOf { it.second }.takeIf { it > 0 } ?: return emptyList()
    val (big, small) = items.filter { it.second > 0 }.partition { it.second / total >= 0.02 }
    val out = big.sortedByDescending { it.second }.map { Triple(it.first, it.second, it.second / total) }
    val rest = small.sumOf { it.second }
    return if (rest > 0) out + Triple(CONTEXT_OTHER, rest, rest / total) else out
}

const val CONTEXT_OTHER = "other"

/** Hermes's sessions summed up for its card. */
data class ContextMine(
    val biggest: ContextSession?,
    val growth: Double,
    val compacts: Int,
    val cache: Double?,
)

fun contextMine(mine: List<ContextSession>): ContextMine {
    val growing = mine.filter { it.requests > 2 }
    val cached = mine.mapNotNull { it.cache }
    return ContextMine(
        biggest = mine.maxByOrNull { it.peak },
        growth = if (growing.isEmpty()) 0.0 else growing.sumOf { it.growth } / growing.size,
        compacts = mine.sumOf { it.compacts },
        cache = if (cached.isEmpty()) null else cached.sum() / cached.size,
    )
}
