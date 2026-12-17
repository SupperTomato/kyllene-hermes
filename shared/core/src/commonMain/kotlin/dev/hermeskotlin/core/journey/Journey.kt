package dev.hermeskotlin.core.journey

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * One thing the agent learned: a skill it wrote or a memory it keeps (agent/learning_graph.py).
 * [timestamp] is epoch seconds, when the gateway knows it.
 */
@Serializable
data class JourneyNode(
    val id: String,
    val label: String,
    val kind: String = "skill",
    val timestamp: Long? = null,
    val category: String? = null,
    val useCount: Int = 0,
    val state: String? = null,
    val pinned: Boolean = false,
    /** The memory file a memory comes from (`MEMORY.md`, `USER.md`). */
    val memorySource: String? = null,
) {
    val isMemory: Boolean get() = kind == "memory"

    /** [label] without the bookkeeping comments memory files carry (`<!-- observed: … -->`). */
    val title: String
        get() = label.replace(HTML_COMMENT, " ").replace(WHITESPACE, " ").trim().removeSuffix(":").trim().ifEmpty { label }

    private companion object {
        val HTML_COMMENT = Regex("""<!--.*?(-->|$)""")
        val WHITESPACE = Regex("""\s+""")
    }
}

@Serializable
data class JourneyGraph(val nodes: List<JourneyNode> = emptyList()) {
    val skills: Int get() = nodes.count { !it.isMemory }
    val memories: Int get() = nodes.count { it.isMemory }
}

/** A node's current text: the skill's SKILL.md or the memory chunk. */
@Serializable
data class JourneyNodeDetail(
    val ok: Boolean = true,
    val kind: String? = null,
    val label: String? = null,
    val content: String? = null,
)

/** What a change to a node answered: the gateway's own words ("archived 'x' — restore with: …"). */
@Serializable
data class JourneyChange(val ok: Boolean = true, val message: String? = null)

/**
 * Desktop's star map data (`/api/learning/graph`, `/api/learning/node`): read, and rewritten or deleted through
 * the same route's PUT and DELETE (hermes_cli/web_routers/status.py). A skill is archived rather than deleted,
 * so `hermes curator restore` brings it back; a memory is removed from its file. A refusal (a pinned skill, a
 * memory id gone stale since the graph was read, an empty memory) comes back as a 400 with the reason.
 */
class JourneyApi(private val client: HttpClient) {

    suspend fun graph(url: GatewayUrl, profile: String? = null): ApiResult<JourneyGraph> =
        apiCall {
            client.get(url.resolve("api/learning/graph")) { profile?.let { parameter("profile", it) } }
        }.map { it.body<JourneyGraph>() }

    suspend fun node(url: GatewayUrl, id: String, profile: String? = null): ApiResult<JourneyNodeDetail> =
        apiCall {
            client.get(url.resolve("api/learning/node")) {
                parameter("id", id)
                profile?.let { parameter("profile", it) }
            }
        }.map { it.body<JourneyNodeDetail>() }

    /** Rewrites node [id]: a skill's whole SKILL.md, or a memory chunk's text. */
    suspend fun update(url: GatewayUrl, id: String, content: String, profile: String? = null): ApiResult<JourneyChange> =
        apiCall {
            client.put(url.resolve("api/learning/node")) {
                profile?.let { parameter("profile", it) }
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("id", id)
                    put("content", content)
                    profile?.let { put("profile", it) }
                })
            }
        }.map { it.body<JourneyChange>() }

    /** Deletes a memory, or archives a skill. */
    suspend fun delete(url: GatewayUrl, id: String, profile: String? = null): ApiResult<JourneyChange> =
        apiCall {
            client.delete(url.resolve("api/learning/node")) {
                profile?.let { parameter("profile", it) }
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("id", id)
                    profile?.let { put("profile", it) }
                })
            }
        }.map { it.body<JourneyChange>() }
}
