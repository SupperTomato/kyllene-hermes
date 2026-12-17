package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A Kanban board on disk, as `GET /boards` lists it. */
@Serializable
data class KanbanBoard(
    val slug: String = "",
    val name: String? = null,
    val description: String? = null,
    @SerialName("is_current") val current: Boolean = false,
    val archived: Boolean = false,
    val total: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
    @SerialName("project_name") val projectName: String? = null,
    @SerialName("default_workdir") val defaultWorkdir: String? = null,
) {
    val label: String get() = name?.takeIf { it.isNotBlank() } ?: slug
}

@Serializable
data class KanbanBoards(val boards: List<KanbanBoard> = emptyList(), val current: String? = null)

/** `GET /stats`: tasks per status and per assignee, and how long the oldest ready task has waited. */
@Serializable
data class KanbanStats(
    @SerialName("by_status") val byStatus: Map<String, Int> = emptyMap(),
    @SerialName("by_assignee") val byAssignee: Map<String, Map<String, Int>> = emptyMap(),
    @SerialName("oldest_ready_age_seconds") val oldestReadyAgeSeconds: Long? = null,
)

/** A worker process running a task now (`GET /workers/active`). */
@Serializable
data class KanbanWorker(
    @SerialName("run_id") val runId: Long = 0,
    @SerialName("task_id") val taskId: String = "",
    @SerialName("task_title") val taskTitle: String? = null,
    @SerialName("task_assignee") val taskAssignee: String? = null,
    val profile: String? = null,
    @SerialName("worker_pid") val workerPid: Long? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("last_heartbeat_at") val lastHeartbeatAt: Double? = null,
    @SerialName("max_runtime_seconds") val maxRuntimeSeconds: Long? = null,
)

@Serializable
data class KanbanWorkers(val workers: List<KanbanWorker> = emptyList(), val count: Int = 0, @SerialName("checked_at") val checkedAt: Long? = null)

/** One distress signal on a task (stuck, crashed, over its budget…), from `GET /diagnostics`. */
@Serializable
data class KanbanDiagnostic(
    val kind: String? = null,
    val severity: String? = null,
    val title: String? = null,
    val detail: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: Double? = null,
    val count: Int = 1,
    /** Recovery steps; a `cli_hint` one carries the command to run in its payload. */
    val actions: List<KanbanDiagnosticAction> = emptyList(),
) {
    val text: String get() = listOfNotNull(title, kind).firstOrNull { it.isNotBlank() }.orEmpty()
}

@Serializable
data class KanbanDiagnosticAction(val kind: String = "", val label: String = "", val payload: JsonObject = JsonObject(emptyMap()), val suggested: Boolean = false) {
    /** The command a `cli_hint` suggests running. */
    val command: String? get() = (payload["command"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
}

@Serializable
data class KanbanTaskDiagnostics(
    @SerialName("task_id") val taskId: String = "",
    @SerialName("task_title") val taskTitle: String? = null,
    @SerialName("task_status") val taskStatus: String? = null,
    @SerialName("task_assignee") val taskAssignee: String? = null,
    val diagnostics: List<KanbanDiagnostic> = emptyList(),
)

@Serializable
data class KanbanDiagnosticsList(val diagnostics: List<KanbanTaskDiagnostics> = emptyList(), val count: Int = 0)

/** A profile that can take tasks, with its task counts per status (`GET /assignees`). */
@Serializable
data class KanbanAssignee(val name: String = "", @SerialName("on_disk") val onDisk: Boolean = false, val counts: Map<String, Int> = emptyMap())

@Serializable
data class KanbanAssignees(val assignees: List<KanbanAssignee> = emptyList())

/** The orchestrator's settings (`GET/PUT /orchestration`): who splits cards and who gets unassigned ones. */
@Serializable
data class KanbanOrchestration(
    @SerialName("orchestrator_profile") val orchestratorProfile: String = "",
    @SerialName("default_assignee") val defaultAssignee: String = "",
    @SerialName("auto_decompose") val autoDecompose: Boolean = true,
    @SerialName("auto_promote_children") val autoPromoteChildren: Boolean = true,
    @SerialName("resolved_orchestrator_profile") val resolvedOrchestratorProfile: String? = null,
    @SerialName("resolved_default_assignee") val resolvedDefaultAssignee: String? = null,
    @SerialName("active_profile") val activeProfile: String? = null,
)

/**
 * The Kanban plugin's fleet routes (`/api/plugins/kanban/…`, plugins/kanban/dashboard/plugin_api.py), past the board
 * itself: every board, the numbers, the workers running now, tasks in trouble, who takes tasks, a dispatch nudge
 * (the dispatcher otherwise ticks every 60 s), and the orchestration settings.
 */
class KanbanFleetApi(client: HttpClient) : AdminRest(client) {

    suspend fun boards(url: GatewayUrl, profile: String?): ApiResult<KanbanBoards> = getJson(url, path("boards"), profile)

    suspend fun stats(url: GatewayUrl, profile: String?, board: String?): ApiResult<KanbanStats> = getJson(url, path("stats"), profile) { board(board) }

    suspend fun workers(url: GatewayUrl, profile: String?, board: String?): ApiResult<KanbanWorkers> = getJson(url, path("workers/active"), profile) { board(board) }

    suspend fun diagnostics(url: GatewayUrl, profile: String?, board: String?): ApiResult<KanbanDiagnosticsList> = getJson(url, path("diagnostics"), profile) { board(board) }

    suspend fun assignees(url: GatewayUrl, profile: String?, board: String?): ApiResult<KanbanAssignees> = getJson(url, path("assignees"), profile) { board(board) }

    /** Starts ready tasks now instead of at the next tick; [dryRun] only says what it would start. */
    suspend fun dispatch(url: GatewayUrl, profile: String?, board: String?, dryRun: Boolean): ApiResult<JsonObject> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, path("dispatch"), profile, null) {
            board(board)
            if (dryRun) parameter("dry_run", true)
        }

    /** Makes [slug] the board the CLI and slash commands use. */
    suspend fun switchBoard(url: GatewayUrl, profile: String?, slug: String): ApiResult<JsonObject> =
        sendJson<JsonObject, JsonObject>(url, Verb.Post, path("boards/${slug.encodeURLPathPart()}/switch"), profile, null)

    suspend fun orchestration(url: GatewayUrl, profile: String?): ApiResult<KanbanOrchestration> = getJson(url, path("orchestration"), profile)

    /** Writes only what's given; an empty profile name clears that override. */
    suspend fun setOrchestration(
        url: GatewayUrl,
        profile: String?,
        orchestratorProfile: String? = null,
        defaultAssignee: String? = null,
        autoDecompose: Boolean? = null,
        autoPromoteChildren: Boolean? = null,
    ): ApiResult<KanbanOrchestration> = sendJson<JsonObject, KanbanOrchestration>(url, Verb.Put, path("orchestration"), profile, buildJsonObject {
        orchestratorProfile?.let { put("orchestrator_profile", it.trim()) }
        defaultAssignee?.let { put("default_assignee", it.trim()) }
        autoDecompose?.let { put("auto_decompose", it) }
        autoPromoteChildren?.let { put("auto_promote_children", it) }
    })

    private fun io.ktor.client.request.HttpRequestBuilder.board(board: String?) {
        board?.takeIf { it.isNotBlank() }?.let { parameter("board", it) }
    }

    companion object {
        const val PLUGIN = "kanban"
        private fun path(route: String) = "api/plugins/$PLUGIN/$route"

        /** What a dispatch answer says, as short lines: the counts it reports, then any lists' lengths. */
        fun dispatchSummary(reply: JsonObject): List<String> = reply.entries.mapNotNull { (key, value) ->
            when (value) {
                is kotlinx.serialization.json.JsonArray -> "$key: ${value.size}"
                is kotlinx.serialization.json.JsonPrimitive -> "$key: ${value.content}"
                else -> null
            }
        }

        /** Severities, worst first, as the plugin orders them. */
        val SEVERITIES = listOf("critical", "error", "warning")
    }
}
