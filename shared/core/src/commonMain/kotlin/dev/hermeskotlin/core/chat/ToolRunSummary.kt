package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * How a finished run of tool calls reads, in Hermes Desktop's words: one grey line, "Explored 3 files, ran 2
 * commands", which opens to the calls. Ported from apps/desktop (components/assistant-ui/tool/run-summary.ts,
 * lib/tool-render-class.ts, lib/summarize-command.ts) by way of an Apache-2.0 Android client that ported the same
 * rules (a hermes-agent-android at b001455, data/ToolRuns.kt). Wording is the UI's; this only classifies and counts.
 */

/** The clause a call is counted under, in the fixed order the clauses are said. */
enum class ToolRunCategory { Edit, Explore, Search, Read, Browse, Interact, Analyze, Run, Delegate, Other }

/** One clause of a run's line: [count] things of [category], or the one [target] it acted on. */
sealed interface ToolRunClause {
    data class Counted(val category: ToolRunCategory, val count: Int) : ToolRunClause

    data class Named(val category: ToolRunCategory, val target: String) : ToolRunClause

    /** `skill_view`: loaded [count] skills, or the one named [target]. */
    data class SkillsLoaded(val count: Int, val target: String?) : ToolRunClause

    /** `skills_list`. */
    data object SkillsListed : ToolRunClause
}

data class ToolRunSummary(val clauses: List<ToolRunClause>, val failed: Int)

object ToolRuns {
    private val FILE_EDIT_TOOLS = setOf("edit_file", "patch", "write_file")

    /** Tools whose own card is the point (an edit is the deliverable, a question needs answering): never folded into a run. */
    private val CARD_TOOLS = setOf(
        "clarify", "delegate_task", "image_generate", "manage_catalog", "manage_connections", "set_theme", "setup_beat",
    )

    // Routed by name, so a web search never counts as an explored file.
    private val TOOL_CATEGORY = mapOf(
        "browser_navigate" to ToolRunCategory.Browse,
        "delegate_task" to ToolRunCategory.Delegate,
        "execute_code" to ToolRunCategory.Run,
        "list_files" to ToolRunCategory.Explore,
        "read_file" to ToolRunCategory.Explore,
        "search_files" to ToolRunCategory.Explore,
        "session_search_recall" to ToolRunCategory.Search,
        "terminal" to ToolRunCategory.Run,
        "vision_analyze" to ToolRunCategory.Analyze,
        "web_extract" to ToolRunCategory.Read,
        "web_search" to ToolRunCategory.Search,
    )

    fun isCardTool(name: String): Boolean = name in CARD_TOOLS || name in FILE_EDIT_TOOLS

    fun category(name: String): ToolRunCategory = when {
        name in FILE_EDIT_TOOLS -> ToolRunCategory.Edit
        else -> TOOL_CATEGORY[name] ?: if (name.startsWith("browser_")) ToolRunCategory.Interact else ToolRunCategory.Other
    }

    /**
     * [tools] split where a card tool stands: each card tool alone, the calls between them folded together, in the
     * order they ran. A run that reads, edits, then reads again shows a summary, the edit, then a second summary.
     */
    fun split(tools: List<ToolActivity>): List<List<ToolActivity>> {
        val runs = mutableListOf<List<ToolActivity>>()
        var current = mutableListOf<ToolActivity>()
        for (tool in tools) {
            // A schedule, board or memory receipt is a card of its own too (ToolReceipts.kt).
            if (isCardTool(tool.name) || tool.receipt != null) {
                if (current.isNotEmpty()) runs += current
                current = mutableListOf()
                runs += listOf(tool)
            } else {
                current += tool
            }
        }
        if (current.isNotEmpty()) runs += current
        return runs
    }

    /**
     * A finished run's line. A category holding one thing names it ("Edited wiring.tsx"); more are counted. A command
     * is always counted: "ran 1 command" is the useful reading once it's over. Skills read as loaded or listed.
     */
    fun summarize(tools: List<ToolActivity>): ToolRunSummary {
        val loaded = tools.filter { it.name == "skill_view" }
        val listed = tools.any { it.name == "skills_list" }
        val byCategory = tools.filterNot { it.name == "skill_view" || it.name == "skills_list" }.groupBy { category(it.name) }
        val skills = buildList {
            if (loaded.isNotEmpty()) add(ToolRunClause.SkillsLoaded(loaded.size, loaded.singleOrNull()?.let(::skillName)))
            if (listed) add(ToolRunClause.SkillsListed)
        }
        val clauses = ToolRunCategory.entries.mapNotNull { category ->
            val group = byCategory[category] ?: return@mapNotNull null
            val count = group.sumOf(::unitCount)
            val target = if (count == 1 && category != ToolRunCategory.Interact && category != ToolRunCategory.Run) target(group.single()) else null
            if (target != null) ToolRunClause.Named(category, target) else ToolRunClause.Counted(category, count)
        }
        return ToolRunSummary(skills + clauses, failed = tools.count { it.failed })
    }

    /** One call is one thing, except `web_extract`, which reads up to five pages. */
    private fun unitCount(tool: ToolActivity): Int =
        if (tool.name != "web_extract") 1 else ((args(tool)?.get("urls") as? JsonArray)?.size?.takeIf { it > 0 } ?: 1)

    /** What a call acted on, as the line names it: a file's name, a query, a page's host. */
    private fun target(tool: ToolActivity): String? {
        val args = args(tool)
        val category = category(tool.name)
        val fallback = tool.detail?.lineSequence()?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        return when (category) {
            ToolRunCategory.Other -> null
            ToolRunCategory.Search -> (args.field("query", "search_term") ?: tool.input.takeIf { args == null } ?: fallback)?.let { "“${compact(it, 48)}”" }
            ToolRunCategory.Read, ToolRunCategory.Browse -> host(args.field("url") ?: firstUrl(args) ?: tool.input.takeIf { args == null } ?: fallback)
            else -> (args.field("path", "file", "filepath")?.let(::basename) ?: args.field("query", "url")
                ?: tool.input?.takeIf { args == null && it.isNotBlank() && '\n' !in it }?.let(::basename) ?: fallback?.let(::basename))
        }?.takeIf { it.isNotBlank() }
    }

    private fun skillName(tool: ToolActivity): String? {
        val args = args(tool)
        return args.field("name") ?: tool.input?.takeIf { args == null && it.isNotBlank() && '\n' !in it }
    }

    /** The call's arguments when [ToolActivity.input] holds them as JSON (more than one), else null. */
    private fun args(tool: ToolActivity): JsonObject? {
        val input = tool.input?.trim() ?: return null
        if (!input.startsWith("{")) return null
        return runCatching { Json.parseToJsonElement(input) as? JsonObject }.getOrNull()
    }

    private fun JsonObject?.field(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
        (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun firstUrl(args: JsonObject?): String? =
        (args?.get("urls") as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    private fun host(url: String?): String? {
        val text = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rest = text.substringAfter("://", text)
        return rest.substringBefore('/').substringBefore('?').removePrefix("www.").takeIf { it.isNotEmpty() }
    }

    private fun compact(text: String, max: Int): String {
        val line = text.replace(Regex("""\s+"""), " ").trim()
        return if (line.length <= max) line else line.take(max - 1).trimEnd() + "…"
    }

    /** The last segment of a path, whichever separator it was written with. */
    fun basename(path: String): String {
        val normalized = path.replace('\\', '/').trim()
        return normalized.split('/').lastOrNull { it.isNotEmpty() } ?: normalized
    }
}

/**
 * A command line without its plumbing: `cd <dir> && npm test 2>&1 | tail -20; echo "exit=$?"` reads `npm test`.
 * Segments split on `&&`, `||`, `;` and newlines outside quotes; pipe tails (`| head`, `| tail`, `| wc`…), redirects,
 * setup (`cd`, `export`, `source`…) and exit-status echoes are dropped. One survivor is shown as it is; with more, the
 * first and how many more followed ([more]). Display only: the whole command is still on the call's card.
 */
data class ShellSummary(val command: String, val more: Int) {
    companion object {
        private val SILENT_HEADS = setOf("cd", "pushd", "popd", "export", "set", "unset", "source", ".", "true", "false", ":")
        private val PIPE_TAIL_HEADS = setOf("head", "tail", "wc", "sort", "uniq")
        private val ENV_ASSIGNMENT = Regex("""^[A-Za-z_]\w*=""")
        private val REDIRECT = Regex("""^\d*(?:>>?|<)$""")
        private val FD_DUPLICATE = Regex("""^\d*(?:>&|<&)\d+$""")
        private val INLINE_REDIRECT = Regex("""^\d*(?:>>?|<)\S+$""")
        private val BOUNDARY_ECHO = Regex("""-{2,}|_exit=|(?:^|\s|=)\$[?{]|PIPESTATUS""")

        fun of(raw: String?): ShellSummary {
            val original = raw?.trim().orEmpty()
            if (original.isEmpty()) return ShellSummary("", 0)
            val segments = splitCompound(original)
            if (segments.size <= 1) return ShellSummary(clean(segments.firstOrNull() ?: original).ifEmpty { original }, 0)
            val core = segments.map(::clean).filter { it.isNotEmpty() && head(it) !in SILENT_HEADS && !boundaryEcho(it) }
            return when (core.size) {
                0 -> ShellSummary(original, 0)
                else -> ShellSummary(core[0], core.size - 1)
            }
        }

        private fun splitCompound(input: String): List<String> {
            val segments = mutableListOf<String>()
            val buffer = StringBuilder()
            var quote: Char? = null
            var i = 0
            while (i < input.length) {
                val c = input[i]
                if (quote != null) {
                    buffer.append(c)
                    if (c == quote && input.getOrNull(i - 1) != '\\') quote = null
                    i++
                    continue
                }
                if (c == '"' || c == '\'') {
                    quote = c
                    buffer.append(c)
                    i++
                    continue
                }
                val operator = when {
                    input.startsWith("&&", i) || input.startsWith("||", i) -> 2
                    c == ';' || c == '\n' -> 1
                    else -> 0
                }
                if (operator > 0) {
                    segments += buffer.toString()
                    buffer.clear()
                    i += operator
                    continue
                }
                buffer.append(c)
                i++
            }
            segments += buffer.toString()
            return segments.map { stripPipeTail(it.trim()) }.filter { it.isNotEmpty() }
        }

        private fun words(segment: String): List<String> {
            val words = mutableListOf<String>()
            val buffer = StringBuilder()
            var quote: Char? = null
            segment.forEachIndexed { i, c ->
                if (quote != null) {
                    buffer.append(c)
                    if (c == quote && segment.getOrNull(i - 1) != '\\') quote = null
                    return@forEachIndexed
                }
                if (c == '"' || c == '\'') {
                    quote = c
                    buffer.append(c)
                    return@forEachIndexed
                }
                if (c.isWhitespace()) {
                    if (buffer.isNotEmpty()) {
                        words += buffer.toString()
                        buffer.clear()
                    }
                    return@forEachIndexed
                }
                buffer.append(c)
            }
            if (buffer.isNotEmpty()) words += buffer.toString()
            return words
        }

        private fun commandName(word: String): String = word.substringAfterLast('/').ifEmpty { word }

        private fun head(segment: String): String {
            val tokens = words(segment)
            var index = 0
            while (index < tokens.size && ENV_ASSIGNMENT.containsMatchIn(tokens[index])) index++
            return commandName(tokens.getOrElse(index) { "" })
        }

        private fun stripPipeTail(segment: String): String {
            val words = words(segment)
            val out = mutableListOf<String>()
            for (i in words.indices) {
                if (words[i] == "|" && commandName(words.getOrElse(i + 1) { "" }) in PIPE_TAIL_HEADS) break
                out += words[i]
            }
            return out.joinToString(" ").trim()
        }

        private fun clean(segment: String): String {
            val words = words(segment)
            val out = mutableListOf<String>()
            var i = 0
            while (i < words.size) {
                val word = words[i]
                when {
                    REDIRECT.matches(word) -> i += 2
                    FD_DUPLICATE.matches(word) || INLINE_REDIRECT.matches(word) -> i += 1
                    else -> {
                        out += word
                        i += 1
                    }
                }
            }
            return out.joinToString(" ").trim()
        }

        private fun boundaryEcho(segment: String): Boolean {
            val words = words(segment)
            if (commandName(words.firstOrNull().orEmpty()) != "echo") return false
            return BOUNDARY_ECHO.containsMatchIn(words.drop(1).joinToString(" "))
        }
    }
}
