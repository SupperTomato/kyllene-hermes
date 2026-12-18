package dev.hermeskotlin.core.agents4

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.journey.JourneyApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** One memory entry a bot keeps: a chunk of its MEMORY.md (`memory`) or USER.md (`profile`). */
data class RememberedEntry(
    /** The learning graph's node id (`memory:<source>:<index>:<fingerprint>`), which the delete route takes. */
    val id: String,
    /** The bot's profile; null for the gateway's launch profile. */
    val profile: String?,
    /** Its name as the user knows it. */
    val botLabel: String,
    /** `memory` (things it keeps in mind) or `profile` (what it knows about the user). */
    val source: String,
    val title: String,
    val body: String,
)

/** One bot to search, and what it is called. */
data class ForgetTopicBot(val profile: String?, val label: String)

/** A search across the bots' memories: what matched, and the bots that couldn't be read. */
data class ForgetTopicResult(val matches: List<RememberedEntry>, val unreadable: List<String> = emptyList())

/** What a forget did: how many entries went, and the ones the gateway refused (with its reason). */
data class ForgetTopicReport(val removed: Int, val refused: List<Pair<RememberedEntry, String>>)

@Serializable
internal data class GraphNodeWire(val id: String = "", val kind: String = "", val label: String = "", val memorySource: String? = null)

@Serializable
internal data class GraphCardWire(val source: String = "", val title: String = "", val body: String = "", val fingerprint: String = "")

@Serializable
internal data class GraphWire(val nodes: List<GraphNodeWire> = emptyList(), val memory: List<GraphCardWire> = emptyList())

/**
 * Forget a topic across the bots' memories, over the routes Journey already uses: each bot's learning graph
 * (`GET /api/learning/graph?profile=`) lists its memory entries with their text, a search keeps those about the topic,
 * and only the entries the user ticks and then confirms are deleted (`DELETE /api/learning/node`), one by one. A
 * memory id carries its entry's fingerprint, so an earlier delete shifting the positions doesn't hit the wrong entry:
 * the gateway refuses a stale one instead. After redde's ForgetTopicView (FSL-1.1-MIT: behaviour only, no code).
 */
class ForgetTopic(private val client: HttpClient, private val journey: JourneyApi) {

    /** Every memory entry of [bots] that is about [topic]; the most closely matching first. */
    suspend fun search(url: GatewayUrl, bots: List<ForgetTopicBot>, topic: String): ForgetTopicResult {
        val terms = forgetTopicTerms(topic)
        if (terms.isEmpty()) return ForgetTopicResult(emptyList())
        val matches = mutableListOf<Pair<Int, RememberedEntry>>()
        val unreadable = mutableListOf<String>()
        for (bot in bots) {
            when (val entries = entries(url, bot)) {
                is ApiResult.Success -> entries.value.forEach { entry ->
                    val score = forgetTopicScore(entry, terms)
                    if (score > 0) matches += score to entry
                }
                else -> unreadable += bot.label
            }
        }
        return ForgetTopicResult(matches.sortedByDescending { it.first }.map { it.second }, unreadable)
    }

    /** Deletes exactly [entries], each from its own bot's memory; the ones the gateway refuses are reported. */
    suspend fun forget(url: GatewayUrl, entries: List<RememberedEntry>): ForgetTopicReport {
        var removed = 0
        val refused = mutableListOf<Pair<RememberedEntry, String>>()
        for (entry in entries) {
            val result = try {
                journey.delete(url, entry.id, entry.profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiResult.Unavailable(e.message ?: "error")
            }
            when (result) {
                is ApiResult.Success -> if (result.value.ok) removed++ else refused += entry to result.value.message.orEmpty()
                is ApiResult.Failed -> refused += entry to result.message
                is ApiResult.Unavailable -> refused += entry to result.message
                else -> refused += entry to ""
            }
        }
        return ForgetTopicReport(removed, refused)
    }

    /** One bot's memory entries with their text, from its learning graph. */
    suspend fun entries(url: GatewayUrl, bot: ForgetTopicBot): ApiResult<List<RememberedEntry>> = apiCall {
        client.get(url.resolve("api/learning/graph")) { bot.profile?.let { parameter("profile", it) } }
    }.map { response -> forgetTopicEntries(response.body<GraphWire>(), bot) }

    companion object {
        internal fun forgetTopicEntries(wire: GraphWire, bot: ForgetTopicBot): List<RememberedEntry> {
            val byPrint = wire.memory.associateBy { it.fingerprint }
            return wire.nodes.filter { it.kind == "memory" }.mapIndexedNotNull { index, node ->
                // The id's last part is the entry's fingerprint; an older gateway's id has none, so its position counts.
                val print = node.id.split(':').getOrNull(3).orEmpty()
                val card = byPrint[print]?.takeIf { print.isNotEmpty() } ?: wire.memory.getOrNull(index)
                RememberedEntry(
                    id = node.id,
                    profile = bot.profile,
                    botLabel = bot.label,
                    source = node.memorySource ?: card?.source ?: "memory",
                    title = card?.title?.ifBlank { null } ?: node.label,
                    body = card?.body?.ifBlank { null } ?: node.label,
                )
            }
        }

        /** Parses a learning graph's JSON (for tests). */
        internal fun parseGraphForTest(json: String, bot: ForgetTopicBot): List<RememberedEntry> =
            forgetTopicEntries(dev.hermeskotlin.core.network.HermesJson.decodeFromString(GraphWire.serializer(), json), bot)
    }
}

/** The words a topic is searched by: lower-case, two letters or more; a quoted phrase stays one term. */
fun forgetTopicTerms(topic: String): List<String> {
    val phrases = Regex("\"([^\"]+)\"").findAll(topic).map { it.groupValues[1].trim().lowercase() }.filter { it.length >= 2 }.toList()
    val rest = topic.replace(Regex("\"[^\"]*\""), " ")
    val words = rest.lowercase().split(Regex("[^\\p{L}\\p{N}@._+-]+")).filter { it.length >= 2 }
    return (phrases + words).distinct()
}

/**
 * How well [entry] is about [terms]: 0 unless every term is in its title or text (so "dentist appointment" finds the
 * entries about both, not every entry with "appointment"), then more for each time a term is said, double in the title.
 */
fun forgetTopicScore(entry: RememberedEntry, terms: List<String>): Int {
    if (terms.isEmpty()) return 0
    val title = entry.title.lowercase()
    val body = entry.body.lowercase()
    var score = 0
    for (term in terms) {
        val inTitle = title.occurrences(term)
        val inBody = body.occurrences(term)
        if (inTitle + inBody == 0) return 0
        score += inTitle * 2 + inBody
    }
    return score
}

private fun String.occurrences(term: String): Int {
    var count = 0
    var at = indexOf(term)
    while (at >= 0) {
        count++
        at = indexOf(term, at + term.length)
    }
    return count
}
