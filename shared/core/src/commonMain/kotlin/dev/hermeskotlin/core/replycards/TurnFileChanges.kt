package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ToolActivity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The files a turn's write and patch tools changed, for the card under its reply: each file once, with what happened
 * to it (added, modified, deleted, renamed), its added and removed lines over the turn, and the call whose diff to
 * open. Read from the turn's own tool calls (their unified diffs, else their arguments); nothing is asked of the gateway.
 */
object TurnFileChanges {
    enum class Action { Added, Modified, Deleted, Renamed }

    data class FileChange(val path: String, val action: Action, val added: Int, val removed: Int, val toolId: String, val from: String? = null)

    data class Summary(val files: List<FileChange>) {
        val added: Int get() = files.sumOf { it.added }
        val removed: Int get() = files.sumOf { it.removed }
    }

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** Tools that change files on the gateway's machine, by Hermes's names and the common ones of other agents. */
    fun isFileTool(name: String): Boolean {
        val n = name.lowercase()
        return n == "write_file" || n == "patch" || n == "edit_file" || n == "str_replace" || n == "apply_patch" ||
            n == "create_file" || n == "delete_file" || n == "move_file" || n == "multi_edit" || n == "edit" || n == "write" ||
            n.endsWith("_write_file") || n.endsWith("_edit_file")
    }

    /** The summary for [tools] (one turn's calls), or null when none of them changed a file. */
    fun summarize(tools: List<ToolActivity>): Summary? {
        val byPath = LinkedHashMap<String, FileChange>()
        for (tool in tools) {
            if (tool.failed || tool.running || !isFileTool(tool.name)) continue
            val changes = tool.diff?.let { diffChanges(it, tool.id) }?.takeIf { it.isNotEmpty() } ?: argumentChange(tool)?.let(::listOf) ?: continue
            for (change in changes) {
                val before = byPath[change.path]
                byPath[change.path] = if (before == null) change else before.copy(
                    // A file added earlier in the turn and edited after stays added; one deleted at the end is deleted.
                    action = when {
                        change.action == Action.Deleted -> Action.Deleted
                        before.action == Action.Added -> Action.Added
                        else -> change.action
                    },
                    added = before.added + change.added,
                    removed = before.removed + change.removed,
                    toolId = change.toolId,
                )
            }
            if (byPath.size > 300) break
        }
        return if (byPath.isEmpty()) null else Summary(byPath.values.toList())
    }

    /** Each file a unified diff touches, with its counts: `--- a/x` / `+++ b/x` headers, `/dev/null` for added or deleted. */
    fun diffChanges(diff: String, toolId: String): List<FileChange> {
        val out = ArrayList<FileChange>()
        var oldPath: String? = null
        var newPath: String? = null
        var renameFrom: String? = null
        var renameTo: String? = null
        var added = 0
        var removed = 0
        var open = false
        // Lines left in the current hunk, from its `@@ -a,b +c,d @@` header: inside one, `---` is a removed line.
        var oldLeft = 0
        var newLeft = 0
        fun flush() {
            if (open) {
                val path = (renameTo ?: newPath?.takeIf { it != "/dev/null" } ?: oldPath)?.let(::clean)
                if (path != null && path != "/dev/null") {
                    val action = when {
                        renameFrom != null -> Action.Renamed
                        oldPath == "/dev/null" -> Action.Added
                        newPath == "/dev/null" -> Action.Deleted
                        else -> Action.Modified
                    }
                    out += FileChange(path, action, added, removed, toolId, renameFrom?.let(::clean))
                }
            }
            oldPath = null; newPath = null; renameFrom = null; renameTo = null; added = 0; removed = 0; open = false
        }
        for (line in diff.lineSequence()) {
            if (oldLeft > 0 || newLeft > 0) {
                when {
                    line.startsWith("+") -> { added++; newLeft-- }
                    line.startsWith("-") -> { removed++; oldLeft-- }
                    line.startsWith("\\") -> Unit
                    else -> { oldLeft--; newLeft-- }
                }
                continue
            }
            when {
                line.startsWith("diff --git ") -> { flush(); open = true }
                line.startsWith("rename from ") -> { open = true; renameFrom = line.removePrefix("rename from ").trim() }
                line.startsWith("rename to ") -> { open = true; renameTo = line.removePrefix("rename to ").trim() }
                line.startsWith("--- ") -> { if (newPath != null) flush(); open = true; oldPath = line.removePrefix("--- ").substringBefore('\t').trim() }
                line.startsWith("+++ ") -> { open = true; newPath = line.removePrefix("+++ ").substringBefore('\t').trim() }
                line.startsWith("@@") -> {
                    open = true
                    val (o, n) = hunkSizes(line)
                    oldLeft = o
                    newLeft = n
                }
            }
        }
        flush()
        return out
    }

    /** The old and new line counts of a hunk header (`@@ -1,4 +1,6 @@`; a missing count is 1). */
    private fun hunkSizes(header: String): Pair<Int, Int> {
        val parts = header.removePrefix("@@").substringBefore("@@").trim().split(' ')
        fun size(part: String?) = part?.substringAfter(',', "1")?.toIntOrNull()?.coerceIn(0, 1_000_000) ?: 0
        return size(parts.firstOrNull { it.startsWith("-") }) to size(parts.firstOrNull { it.startsWith("+") })
    }

    private fun clean(path: String): String = path.removePrefix("a/").removePrefix("b/").trim()

    /** A write without a diff: the file it names in its arguments, every line of its content added. */
    private fun argumentChange(tool: ToolActivity): FileChange? {
        val input = tool.input?.trim() ?: return null
        if (!input.startsWith("{") || input.length > 2_000_000) return null
        val args = runCatching { json.parseToJsonElement(input) as? JsonObject }.getOrNull() ?: return null
        fun str(vararg keys: String) = keys.firstNotNullOfOrNull { (args[it] as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
        val path = str("path", "file_path", "filename", "file") ?: return null
        val name = tool.name.lowercase()
        val content = str("content", "text", "contents")
        return when {
            name == "delete_file" -> FileChange(path, Action.Deleted, 0, 0, tool.id)
            name == "move_file" -> FileChange(str("destination", "to", "new_path") ?: path, Action.Renamed, 0, 0, tool.id, path)
            content != null -> FileChange(path, if (name == "create_file") Action.Added else Action.Modified, content.count { it == '\n' } + if (content.endsWith("\n")) 0 else 1, 0, tool.id)
            else -> FileChange(path, Action.Modified, 0, 0, tool.id)
        }
    }
}
