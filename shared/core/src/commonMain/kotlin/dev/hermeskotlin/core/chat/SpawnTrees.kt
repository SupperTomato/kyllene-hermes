package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** One gateway call: a method and its parameters to its result (`JsonRpcClient.request`). */
typealias SpawnTreeRpc = suspend (String, JsonObject) -> JsonElement

/**
 * A chat's finished subagent trees, kept on the gateway (`spawn_tree.save` / `.list` / `.load`, the TUI's `/replay`
 * archive under `~/.hermes/spawn-trees/<session>/`), so the subagents of earlier turns, their children, tool calls
 * and summaries come back when the chat is opened again instead of only the ones running now.
 *
 * Saved under the chat's stored id, which outlives a reconnect; read back under it and under the live runtime
 * id too, where the TUI files the trees it saves. A gateway without these methods is asked once, then left alone.
 */
class SpawnTreeArchive(private val maxTrees: Int = MAX_TREES) {
    /** Subagents already in a saved tree (ours or read back), so a later turn doesn't save them again. */
    private val archived = HashSet<String>()
    private var unsupported = false

    /** The subagents of this chat's saved trees, newest tree first; empty when there are none or it can't say. */
    suspend fun restore(client: SpawnTreeRpc, storedId: String?, runtimeId: String?): List<Subagent> {
        if (unsupported) return emptyList()
        val ids = listOfNotNull(storedId, runtimeId).filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return emptyList()
        val entries = ids.flatMap { id ->
            val listed = call(client, "spawn_tree.list", buildJsonObject {
                put("session_id", id)
                put("limit", maxTrees)
            }) ?: return emptyList()
            (listed["entries"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        }
        val paths = entries
            .sortedByDescending { (it["finished_at"] as? JsonPrimitive)?.doubleOrNull ?: 0.0 }
            .mapNotNull { (it["path"] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            .distinct()
            .take(maxTrees)
        val restored = LinkedHashMap<String, Subagent>()
        for (path in paths) {
            val tree = call(client, "spawn_tree.load", buildJsonObject { put("path", path) }) ?: continue
            spawnTreeSubagents(tree).forEach { restored.putIfAbsent(it.id, it) }
        }
        archived += restored.keys
        return restored.values.toList()
    }

    /**
     * Saves the subagents of [subagents] that have finished and aren't in a saved tree yet, as one tree under
     * [storedId]; true when one was saved.
     */
    suspend fun save(client: SpawnTreeRpc, storedId: String, subagents: List<Subagent>, nowSeconds: Double): Boolean {
        if (unsupported || storedId.isBlank()) return false
        val fresh = subagents.filter { !it.status.live && it.id !in archived }
        if (fresh.isEmpty()) return false
        val params = spawnTreeSaveParams(storedId, fresh, nowSeconds)
        call(client, "spawn_tree.save", params) ?: return false
        archived += fresh.map { it.id }
        return true
    }

    private suspend fun call(client: SpawnTreeRpc, method: String, params: JsonObject): JsonObject? = try {
        client(method, params) as? JsonObject
    } catch (e: CancellationException) {
        throw e
    } catch (e: RpcException) {
        if (e.code == METHOD_NOT_FOUND_CODE) unsupported = true
        null
    } catch (_: Exception) {
        null
    }

    companion object {
        /** The most trees read back for a chat: the newest are the ones worth having. */
        const val MAX_TREES = 8
        private const val METHOD_NOT_FOUND_CODE = -32601
    }
}

/** The subagents in one saved tree (its `subagents`, as the TUI or this app wrote them); those with no id are left out. */
fun spawnTreeSubagents(tree: JsonObject): List<Subagent> =
    (tree["subagents"] as? JsonArray).orEmpty().mapNotNull { record ->
        val item = record as? JsonObject ?: return@mapNotNull null
        val id = item.spawnText("id") ?: item.spawnText("subagent_id") ?: return@mapNotNull null
        Subagent(
            id = id,
            parentId = item.spawnText("parentId") ?: item.spawnText("parent_id"),
            goal = item.spawnText("goal").orEmpty(),
            status = when (item.spawnText("status")?.lowercase()) {
                "completed", "ok", "done" -> SubagentStatus.Done
                "failed", "error", "timeout" -> SubagentStatus.Failed
                "interrupted", "cancelled", "canceled" -> SubagentStatus.Interrupted
                // Saved while it still ran: nothing here is watching it any more.
                else -> SubagentStatus.Unwatched
            },
            taskIndex = item.spawnInt("index") ?: item.spawnInt("task_index") ?: 0,
            model = item.spawnText("model"),
            toolCount = item.spawnInt("toolCount") ?: item.spawnInt("tool_count"),
            activity = item.spawnStrings("tools").takeLast(MAX_RESTORED_ACTIVITY),
            summary = item.spawnText("summary"),
            durationSeconds = item.spawnDouble("durationSeconds") ?: item.spawnDouble("duration_seconds"),
            filesWritten = item.spawnStrings("filesWritten").ifEmpty { item.spawnStrings("files_written") },
        )
    }

/**
 * `spawn_tree.save`'s parameters for [subagents], each written in the TUI's shape so its `/replay` reads this
 * app's trees too; labelled with the first two top-level goals, as the TUI labels them.
 */
fun spawnTreeSaveParams(storedId: String, subagents: List<Subagent>, nowSeconds: Double): JsonObject {
    val byId = subagents.associateBy { it.id }
    fun depth(subagent: Subagent): Int {
        var depth = 0
        var parent = subagent.parentId
        while (parent != null && depth < 8) {
            depth++
            parent = byId[parent]?.parentId
        }
        return depth
    }
    val top = subagents.filter { it.parentId == null || it.parentId !in byId }.map { it.goal }.filter { it.isNotBlank() }.take(2)
    val label = (if (top.isEmpty()) "${subagents.size} subagents" else top.joinToString(" · ")).take(120)
    return buildJsonObject {
        put("session_id", storedId)
        put("finished_at", nowSeconds)
        put("started_at", JsonNull)
        put("label", label)
        put("subagents", buildJsonArray {
            subagents.forEach { subagent ->
                add(buildJsonObject {
                    put("id", subagent.id)
                    put("parentId", subagent.parentId?.let(::JsonPrimitive) ?: JsonNull)
                    put("goal", subagent.goal)
                    put("status", when (subagent.status) {
                        SubagentStatus.Done -> "completed"
                        SubagentStatus.Failed -> "failed"
                        SubagentStatus.Interrupted -> "interrupted"
                        SubagentStatus.Queued -> "queued"
                        SubagentStatus.Running, SubagentStatus.Unwatched -> "running"
                    })
                    put("index", subagent.taskIndex)
                    put("depth", depth(subagent))
                    put("taskCount", 1)
                    put("toolCount", subagent.toolCount ?: subagent.activity.size)
                    subagent.model?.let { put("model", it) }
                    subagent.durationSeconds?.let { put("durationSeconds", it) }
                    subagent.summary?.let { put("summary", it) }
                    put("tools", JsonArray(subagent.activity.map(::JsonPrimitive)))
                    put("filesWritten", JsonArray(subagent.filesWritten.map(::JsonPrimitive)))
                    put("notes", JsonArray(emptyList()))
                    put("thinking", JsonArray(emptyList()))
                })
            }
        })
    }
}

/**
 * The chat with [restored] subagents from saved trees added: one the chat already knows (seen live, or listed by
 * the gateway) keeps what it has. They aren't tied to a `delegate_task` call here: the call's tasks claim them by
 * their ids and goals when the rows are drawn.
 */
fun ChatState.withRestoredSubagents(restored: List<Subagent>): ChatState {
    val known = subagents.mapTo(HashSet()) { it.id }
    val added = restored.filter { it.id !in known }
    return if (added.isEmpty()) this else copy(subagents = added + subagents)
}

private const val MAX_RESTORED_ACTIVITY = 24

private fun JsonObject.spawnText(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }

private fun JsonObject.spawnInt(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.spawnDouble(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

private fun JsonObject.spawnStrings(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.ifEmpty { null } }
