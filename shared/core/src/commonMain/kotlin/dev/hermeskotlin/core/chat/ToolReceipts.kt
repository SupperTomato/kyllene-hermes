package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * What a finished schedule, board or memory tool call did, for a small card in place of the grey tool line
 * (chatextras4). A snapshot of the write as the tool reported it, never a request to run anything again. Ported from
 * Talaria's ToolReceipt.kt (0t2/hermes-talaria-android @901281351, app/src/main/java/me/zerot2/talaria/chat; MIT) onto
 * the result shapes of Hermes's own tools (tools/cronjob_tools.py and cron/job_args.py `_format_job`,
 * tools/kanban_tools.py `kanban_create`, tools/memory_tool.py).
 */
sealed interface ToolReceipt {
    /** A cron job [action] ("create", "update", "pause", "resume", "remove") left as it says. */
    data class Job(
        val action: String,
        val id: String,
        val name: String,
        val schedule: String?,
        /** When it runs next, as the gateway wrote it (ISO time); null when paused or removed. */
        val next: String?,
        val delivery: List<String>,
        val paused: Boolean,
        /** The gateway isn't running, so the job won't fire until it is. */
        val offline: Boolean,
    ) : ToolReceipt

    /** A Kanban task created on [board] (null: the default board). [waitingOn]: the task it's gated behind. */
    data class Task(
        val id: String,
        val board: String?,
        val title: String,
        val assignee: String?,
        val status: String?,
        val waitingOn: String?,
    ) : ToolReceipt

    /**
     * A memory change: on the user profile ([user]) or the agent's memory, how many entries were added, patched or
     * removed ([actions]), staged for review ([pending]) or already there ([unchanged]). Never the memory's text.
     */
    data class Memory(val user: Boolean, val actions: Map<String, Int>, val pending: Boolean, val unchanged: Boolean) : ToolReceipt

    /** Steps Hermes asked the user to do (`request_human_task`, the luna-for-me plugin), for the chat's For me list. */
    data class ForMe(val items: List<String>) : ToolReceipt
}

/** The tools a receipt is made for. */
val RECEIPT_TOOLS = setOf("cronjob_manage", "kanban_create", "memory", FOR_ME_TOOL)

/** The luna-for-me plugin's tool (server-patches/port4-chatextras4). */
const val FOR_ME_TOOL = "request_human_task"

/**
 * The receipt of the call [name] given [args] that returned [result]; null for any other tool, a failure, or a result
 * this can't read (that call keeps the plain tool line). Never throws: it runs on every finished call.
 */
fun toolReceipt(name: String, args: Any?, result: Any?): ToolReceipt? =
    if (name !in RECEIPT_TOOLS) null else runCatching { parseReceipt(name, args, result) }.getOrNull()

private val RECEIPT_ID = Regex("[a-zA-Z0-9_-]{1,128}")

private fun parseReceipt(name: String, rawArgs: Any?, rawResult: Any?): ToolReceipt? {
    val data = when (rawResult) {
        is JsonElement -> rawResult.asObject()
        is String -> parseObject(rawResult)
        else -> null
    } ?: return null
    if (data["error"] != null && data["error"] !is JsonNull) return null
    if (name == FOR_ME_TOOL) {
        if (data.flag("ok") != true) return null
        // What the plugin filed (already checked and trimmed there), capped again here.
        val filed = (data["filed"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
            ?.filter { it.isNotEmpty() }?.map { it.take(140) }?.distinct()?.take(10)
        return filed?.takeIf { it.isNotEmpty() }?.let { ToolReceipt.ForMe(it) }
    }
    val args = when (rawArgs) {
        is JsonElement -> rawArgs.asObject()
        is String -> parseObject(rawArgs) ?: if (name == "kanban_create") JsonObject(mapOf("title" to JsonPrimitive(rawArgs))) else null
        else -> null
    } ?: return null
    if (name == "kanban_create") {
        if (data.flag("ok") != true) return null
        val id = data.field("task_id")?.takeIf(RECEIPT_ID::matches) ?: return null
        val board = args.field("board")
        if (board != null && !RECEIPT_ID.matches(board)) return null
        val title = args.field("title") ?: data.field("title") ?: return null
        return ToolReceipt.Task(
            id, board, title.take(200), args.field("assignee") ?: data.field("assignee"),
            data.field("status"), data.field("gated_by").takeIf { data.flag("gated") == true },
        )
    }
    if (data.flag("success") != true) return null
    if (name == "memory") {
        // A staged write also says success. Never put the old or proposed memory text on the card.
        val pending = data.flag("staged") == true || data.flag("proposal_staged") == true || data.field("pending_id") != null
        if (!pending && (data.flag("done") != true || data.containsKey("staged") || data.containsKey("proposal_staged"))) return null
        val target = data.field("target") ?: args.field("target")
        if (target != "user" && target != "memory") return null
        val changes = (args["operations"] as? JsonArray)?.takeIf { it.isNotEmpty() } ?: listOf(args)
        val actions = changes.map {
            val action = (it as? JsonObject)?.field("action")
            if (action != "add" && action != "patch" && action != "replace" && action != "remove") return null
            if (action == "replace") "patch" else action
        }.groupingBy { it }.eachCount()
        return ToolReceipt.Memory(target == "user", actions, pending, data.field("message")?.startsWith("Entry already exists") == true)
    }
    val action = args.field("action") ?: return null
    if (action !in JOB_ACTIONS) return null
    val removed = action == "remove"
    val job = data[if (removed) "removed_job" else "job"] as? JsonObject ?: return null
    val id = (job.field(if (removed) "id" else "job_id") ?: job.field("id"))?.takeIf(RECEIPT_ID::matches) ?: return null
    val delivery = (job["deliver"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        ?: listOfNotNull(job.field("deliver"))
    val paused = action == "pause" || job.flag("enabled") == false || job.field("state") == "paused"
    return ToolReceipt.Job(
        action, id, (job.field("name") ?: id).take(120), job.field("schedule")?.takeUnless { it == "?" },
        job.field("next_run_at").takeUnless { paused || removed }, delivery.take(6), paused,
        offline = data.flag("gateway_running") == false,
    )
}

private val JOB_ACTIONS = setOf("create", "update", "pause", "resume", "remove")

private fun JsonElement?.asObject(): JsonObject? = when (this) {
    is JsonObject -> this
    is JsonPrimitive -> contentOrNull?.let(::parseObject)
    else -> null
}

private fun parseObject(text: String): JsonObject? {
    val trimmed = ToolDetails.unwrapUntrusted(text.trim())
    if (!trimmed.startsWith("{")) return null
    return runCatching { Json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
}

private fun JsonObject.field(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
