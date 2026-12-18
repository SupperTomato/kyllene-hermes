package dev.hermeskotlin.core.kanban4

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A task's progress over its children: [done] of [total]. */
@Serializable
data class Kanban4Progress(val done: Int = 0, val total: Int = 0)

/** A card on the board (`_task_dict` in the kanban plugin's dashboard/plugin_api.py, plus the board's rollups). */
@Serializable
data class Kanban4Task(
    val id: String = "",
    val title: String = "",
    val body: String? = null,
    val assignee: String? = null,
    val status: String = "todo",
    val priority: Int = 0,
    val tenant: String? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("completed_at") val completedAt: Long? = null,
    val result: String? = null,
    @SerialName("latest_summary") val latestSummary: String? = null,
    @SerialName("comment_count") val commentCount: Int = 0,
    val progress: Kanban4Progress? = null,
    /** The plugin's distress summary for the card (`warnings`), when it has one. */
    val warnings: JsonObject? = null,
)

@Serializable
data class Kanban4Column(val name: String = "", val tasks: List<Kanban4Task> = emptyList())

/** `GET /board`: the board's lanes in the dashboard's order, its assignees, and the newest event id (the tail's cursor). */
@Serializable
data class Kanban4BoardView(
    val columns: List<Kanban4Column> = emptyList(),
    val tenants: List<String> = emptyList(),
    val assignees: List<String> = emptyList(),
    @SerialName("latest_event_id") val latestEventId: Long = 0,
    val now: Long? = null,
) {
    fun task(id: String): Kanban4Task? = columns.firstNotNullOfOrNull { c -> c.tasks.firstOrNull { it.id == id } }
    fun count(lane: String): Int = columns.firstOrNull { it.name == lane }?.tasks?.size ?: 0
}

@Serializable
data class Kanban4Comment(val id: Long = 0, val author: String? = null, val body: String = "", @SerialName("created_at") val createdAt: Long? = null)

@Serializable
data class Kanban4Event(
    val id: Long = 0,
    @SerialName("task_id") val taskId: String? = null,
    @SerialName("run_id") val runId: Long? = null,
    val kind: String = "",
    val payload: JsonElement? = null,
    @SerialName("created_at") val createdAt: Long? = null,
)

@Serializable
data class Kanban4Run(
    val id: Long = 0,
    val profile: String? = null,
    val status: String = "",
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("ended_at") val endedAt: Long? = null,
    val outcome: String? = null,
    val summary: String? = null,
    val error: String? = null,
)

/** A file attached to a task; [storedPath] is where the gateway keeps it, which the app's viewer opens (bounded). */
@Serializable
data class Kanban4Attachment(
    val id: Long = 0,
    val filename: String = "",
    @SerialName("content_type") val contentType: String? = null,
    val size: Long? = null,
    @SerialName("stored_path") val storedPath: String? = null,
)

/** `GET /tasks/{id}`: the task with its comments, events, runs and files. */
@Serializable
data class Kanban4TaskDetail(
    val task: Kanban4Task = Kanban4Task(),
    val comments: List<Kanban4Comment> = emptyList(),
    val events: List<Kanban4Event> = emptyList(),
    val attachments: List<Kanban4Attachment> = emptyList(),
    val runs: List<Kanban4Run> = emptyList(),
)

/** One message of the `/events` socket: new events and the cursor after them. */
@Serializable
data class Kanban4EventBatch(val events: List<Kanban4Event> = emptyList(), val cursor: Long = 0)

/**
 * The board's workflow, as the plugin's `DEFAULT_WORKFLOW` (hermes_cli/kanban_workflow.py) writes it down: the eight
 * lanes left to right, and where a card may be moved by hand from each. Running, Scheduled and Review take no card
 * by hand (the dispatcher, a wake time and a reviewer put them there).
 */
object Kanban4Workflow {
    val LANES = listOf("triage", "todo", "scheduled", "ready", "running", "blocked", "review", "done")

    private val MANUAL: Map<String, List<String>> = mapOf(
        "triage" to listOf("todo", "ready"),
        "todo" to listOf("triage", "scheduled", "ready"),
        "scheduled" to listOf("triage", "todo", "ready"),
        "ready" to listOf("triage", "todo", "scheduled", "blocked", "review", "done"),
        "running" to listOf("triage", "todo", "scheduled", "ready", "blocked", "review", "done"),
        "blocked" to listOf("triage", "todo", "scheduled", "ready", "done"),
        "review" to listOf("triage", "todo", "ready", "done"),
        "done" to listOf("triage", "todo", "ready"),
    )

    /** The lanes a card in [from] may be moved to by hand, in board order. */
    fun movesFrom(from: String): List<String> = MANUAL[from].orEmpty().sortedBy { LANES.indexOf(it) }

    /** The board's lanes in the workflow's order, an empty lane for each one the gateway left out, and any extra lanes it added after. */
    fun lanes(view: Kanban4BoardView): List<Kanban4Column> {
        val byName = view.columns.associateBy { it.name }
        return LANES.map { byName[it] ?: Kanban4Column(it) } + view.columns.filter { it.name !in LANES }
    }
}

/**
 * [view] with [taskId] moved to [lane] and changed by [change], at the top of its new lane: what the board shows at
 * once while the change goes to the gateway (an optimistic update). Unchanged when the task isn't on the board.
 */
fun kanban4Moved(view: Kanban4BoardView, taskId: String, lane: String, change: (Kanban4Task) -> Kanban4Task = { it }): Kanban4BoardView {
    val task = view.task(taskId) ?: return view
    val moved = change(task.copy(status = lane))
    val columns = view.columns.map { c -> c.copy(tasks = c.tasks.filter { it.id != taskId }) }.toMutableList()
    val at = columns.indexOfFirst { it.name == lane }
    if (at >= 0) columns[at] = columns[at].copy(tasks = listOf(moved) + columns[at].tasks) else columns += Kanban4Column(lane, listOf(moved))
    return view.copy(columns = columns)
}

/** [view] with [taskId] changed in place (an assignee, a priority), its lane kept. */
fun kanban4Changed(view: Kanban4BoardView, taskId: String, change: (Kanban4Task) -> Kanban4Task): Kanban4BoardView =
    view.copy(columns = view.columns.map { c -> c.copy(tasks = c.tasks.map { if (it.id == taskId) change(it) else it }) })

/** How long ago [epochSeconds] was, from [now], as "5 min" / "3 h" / "2 d"; null without a time. */
fun kanban4Age(epochSeconds: Long?, now: Long): String? {
    val at = epochSeconds ?: return null
    val s = (now - at).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s"
        s < 3_600 -> "${s / 60} min"
        s < 86_400 -> "${s / 3_600} h"
        else -> "${s / 86_400} d"
    }
}

/** The warning count on a card (`warnings.count`), 0 when it has none. */
fun kanban4Warnings(task: Kanban4Task): Int =
    (task.warnings?.get("count") as? JsonPrimitive)?.content?.toIntOrNull() ?: if (task.warnings != null) 1 else 0

/** A board slug from a name, as the plugin accepts them: lower case letters, digits and dashes. */
fun kanban4Slug(name: String): String =
    name.lowercase().map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }.joinToString("")
        .replace(Regex("-+"), "-").trim('-').take(48).ifEmpty { "board" }
