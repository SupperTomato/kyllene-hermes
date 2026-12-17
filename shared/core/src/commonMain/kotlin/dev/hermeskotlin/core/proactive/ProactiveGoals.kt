package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Goals tracked across chats: the user's own and the ones the agent set itself, each with a one-line status the
 * agent keeps up to date (on its weekly check-in, or as work moves), an optional measure ("340 of 1,000"), milestones,
 * and the bot that leads it. They live on the gateway in the kyllene-proactive plugin (its goal_* tools let the agent
 * track and update them); without it the app says what's missing and keeps nothing of its own.
 */

@Serializable
data class ProactiveMilestone(val title: String, val done: Boolean = false)

@Serializable
data class ProactiveGoal(
    val id: String = "",
    val title: String,
    /** user (the owner's own) or agent (one the agent tracks by itself). */
    val owner: String = "user",
    /** The agent's one line on where it stands. */
    val status: String? = null,
    val detail: String? = null,
    /** A measured goal: where it is, where it ends, and in what. */
    val current: Double? = null,
    val target: Double? = null,
    val unit: String? = null,
    val milestones: List<ProactiveMilestone> = emptyList(),
    /** The bot (profile) that leads it; null for the launch one. */
    val lead: String? = null,
    val due: String? = null,
    /** active, done or dropped. */
    val state: String = "active",
    @SerialName("updated_at") val updatedAt: Double? = null,
) {
    val byAgent: Boolean get() = owner == "agent"

    /** 0 to 1 when the goal is measured, or by its milestones; null when neither says. */
    val progress: Double? get() = when {
        current != null && target != null && target > 0 -> (current / target).coerceIn(0.0, 1.0)
        milestones.isNotEmpty() -> milestones.count { it.done }.toDouble() / milestones.size
        else -> null
    }
}

@Serializable
private data class GoalsReply(val goals: List<ProactiveGoal> = emptyList())

@Serializable
private data class GoalReply(val goal: ProactiveGoal? = null)

/** The goals as the gateway has them, or why not. */
sealed interface ProactiveGoalsResult {
    data class Loaded(val goals: List<ProactiveGoal>) : ProactiveGoalsResult

    /** The gateway doesn't have the kyllene-proactive plugin (its route answers 404). */
    data object NoPlugin : ProactiveGoalsResult

    data class Failed(val result: ApiResult<*>) : ProactiveGoalsResult
}

/** The plugin's goal routes: `GET/POST api/plugins/kyllene-proactive/goals`, `PATCH/DELETE …/goals/{id}`. */
class ProactiveGoalsApi(private val client: HttpClient) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun list(url: GatewayUrl): ProactiveGoalsResult {
        val got = apiCall { client.get(url.resolve(ROUTE)) }.map { json.decodeFromString(GoalsReply.serializer(), it.bodyAsText()).goals }
        return when {
            got is ApiResult.Success -> ProactiveGoalsResult.Loaded(got.value)
            got is ApiResult.Failed && (got.status == 404 || got.status == 405) -> ProactiveGoalsResult.NoPlugin
            else -> ProactiveGoalsResult.Failed(got)
        }
    }

    suspend fun create(url: GatewayUrl, goal: ProactiveGoal): ApiResult<ProactiveGoal?> = apiCall {
        client.post(url.resolve(ROUTE)) {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(ProactiveGoal.serializer(), goal))
        }
    }.map { json.decodeFromString(GoalReply.serializer(), it.bodyAsText()).goal }

    suspend fun update(url: GatewayUrl, goal: ProactiveGoal): ApiResult<ProactiveGoal?> = apiCall {
        client.patch(url.resolve("$ROUTE/${goal.id.encodeURLPathPart()}")) {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(ProactiveGoal.serializer(), goal))
        }
    }.map { json.decodeFromString(GoalReply.serializer(), it.bodyAsText()).goal }

    suspend fun delete(url: GatewayUrl, id: String): ApiResult<Unit> = apiCall {
        client.delete(url.resolve("$ROUTE/${id.encodeURLPathPart()}"))
    }.map { }

    companion object {
        const val ROUTE = "api/plugins/kyllene-proactive/goals"
    }
}

/** \"340 of 1,000 km\": a measured goal's numbers, whole numbers without decimals. */
fun proactiveMeasure(goal: ProactiveGoal): String? {
    val current = goal.current ?: return null
    val target = goal.target ?: return null
    fun n(v: Double) = if (v == kotlin.math.floor(v)) v.toLong().toString() else ((v * 10).toLong() / 10.0).toString()
    return listOfNotNull("${n(current)} / ${n(target)}", goal.unit).joinToString(" ")
}
