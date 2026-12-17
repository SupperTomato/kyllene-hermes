package dev.hermeskotlin.core.replycards

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The agent running Claude Code (`claude -p …`) or Codex (`codex exec …`) through its terminal tool, recognised from
 * the command so the tool row can show a "delegated to" card: the prompt it gave and the CLI's final answer, instead of
 * a raw terminal block. Maintenance commands (`claude mcp list`, `codex login`) are left as ordinary tool calls. Not
 * the gateway's background-process cards, which show a process's live output.
 */
object CliDelegation {
    enum class Cli { ClaudeCode, Codex }

    data class Run(val cli: Cli, val prompt: String, val model: String?)

    data class Outcome(val answer: String, val error: Boolean, val costUsd: Double?, val turns: Int?, val seconds: Double?)

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    /** Terminal tools by Hermes's and common names. */
    fun isTerminalTool(name: String): Boolean {
        val n = name.lowercase()
        return n == "terminal" || n == "shell" || n == "bash" || n == "run_command" || n == "execute_command" || n == "exec" || n == "run_shell_command"
    }

    private val CLAUDE_MAINTENANCE = setOf("mcp", "config", "update", "doctor", "install", "migrate-installer", "setup-token", "login", "logout", "plugin", "agents")
    private val CODEX_RUN = setOf("exec", "e")

    /** The delegation [command] (the terminal tool's input: the command itself, or its JSON arguments) starts, or null. */
    fun classify(command: String?): Run? {
        var cmd = command?.trim() ?: return null
        if (cmd.length > 100_000) return null
        if (cmd.startsWith("{")) {
            cmd = runCatching { (json.parseToJsonElement(cmd) as? JsonObject)?.let { (it["command"] as? JsonPrimitive)?.contentOrNull } }.getOrNull() ?: return null
        }
        val words = shellWords(cmd)
        // The CLI may follow `cd x &&`, env assignments, `npx`, `timeout 600`.
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val base = w.substringAfterLast('/')
            if (base == "claude" || w == "@anthropic-ai/claude-code") {
                return claude(words, i + 1)
            }
            if (base == "codex" || w == "@openai/codex") {
                return codex(words, i + 1)
            }
            i++
        }
        return null
    }

    private fun claude(words: List<String>, from: Int): Run? {
        var prompt: String? = null
        var print = false
        var model: String? = null
        var i = from
        while (i < words.size) {
            val w = words[i]
            when {
                w == "&&" || w == ";" || w == "|" || w == "||" -> break
                w == "-p" || w == "--print" -> {
                    print = true
                    words.getOrNull(i + 1)?.takeIf { !it.startsWith("-") && it !in setOf("&&", ";", "|") }?.let { prompt = it; i++ }
                }
                w == "--model" -> { model = words.getOrNull(i + 1); i++ }
                w in setOf("--output-format", "--allowedTools", "--allowed-tools", "--disallowedTools", "--permission-mode", "--max-turns", "--append-system-prompt", "--system-prompt", "--add-dir", "--mcp-config", "--resume", "-r", "--session-id", "--input-format", "--settings", "--agents") -> i++
                w.startsWith("-") -> Unit
                prompt == null && i == from && w in CLAUDE_MAINTENANCE -> return null
                prompt == null -> prompt = w
            }
            i++
        }
        if (!print) return null
        return Run(Cli.ClaudeCode, heredocBody(prompt.orEmpty()), model)
    }

    private fun codex(words: List<String>, from: Int): Run? {
        var i = from
        // Global flags may come before the subcommand.
        var model: String? = null
        while (i < words.size && words[i].startsWith("-")) {
            if (words[i] == "-m" || words[i] == "--model" || words[i] == "-c" || words[i] == "--config" || words[i] == "-C" || words[i] == "--cd") {
                if (words[i] == "-m" || words[i] == "--model") model = words.getOrNull(i + 1)
                i++
            }
            i++
        }
        if (words.getOrNull(i) !in CODEX_RUN) return null
        i++
        var prompt: String? = null
        while (i < words.size) {
            val w = words[i]
            when {
                w == "&&" || w == ";" || w == "|" || w == "||" -> break
                w == "-m" || w == "--model" -> { model = words.getOrNull(i + 1); i++ }
                w in setOf("-c", "--config", "-C", "--cd", "-s", "--sandbox", "-p", "--profile", "-o", "--output-last-message", "--output-schema", "-i", "--image", "--color") -> i++
                w.startsWith("-") -> Unit
                prompt == null -> prompt = w
            }
            i++
        }
        return Run(Cli.Codex, heredocBody(prompt.orEmpty()), model)
    }

    /** `$(cat <<'EOF' … EOF)` as its body; anything else as given. */
    private fun heredocBody(arg: String): String {
        val at = arg.indexOf("<<")
        if (!arg.startsWith("$(") || at < 0) return arg.trim()
        val marker = arg.substring(at + 2).trimStart('-', ' ').substringBefore('\n').trim().trim('\'', '"')
        val body = arg.substringAfter('\n', "")
        val end = body.lines().indexOfFirst { it.trim() == marker }
        return (if (end < 0) body else body.lines().take(end).joinToString("\n")).trim()
    }

    /**
     * A command line split into words as a shell would: quotes ('…', "…" with backslash escapes) kept together, `&&`,
     * `;` and `|` as words of their own. A single pass over the characters.
     */
    fun shellWords(line: String): List<String> {
        val out = ArrayList<String>()
        val word = StringBuilder()
        var hasWord = false
        var i = 0
        var quote = 0.toChar()
        var depth = 0
        fun end() { if (hasWord) { out += word.toString(); word.clear(); hasWord = false } }
        while (i < line.length) {
            val c = line[i]
            when {
                depth > 0 -> {
                    // Inside `$( … )`: kept whole, to the matching parenthesis (counted, not recursed).
                    word.append(c)
                    if (c == '(') depth++ else if (c == ')') depth--
                }
                quote == '\'' -> if (c == '\'') quote = 0.toChar() else word.append(c)
                quote == '"' -> when {
                    c == '\\' && i + 1 < line.length && line[i + 1] in "\"\\$`" -> { word.append(line[i + 1]); i++ }
                    c == '"' -> quote = 0.toChar()
                    c == '$' && line.getOrNull(i + 1) == '(' -> { word.append("$("); depth = 1; i++ }
                    else -> word.append(c)
                }
                c == '\'' || c == '"' -> { quote = c; hasWord = true }
                c == '$' && line.getOrNull(i + 1) == '(' -> { word.append("$("); depth = 1; hasWord = true; i++ }
                c == '\\' && i + 1 < line.length -> { word.append(line[i + 1]); hasWord = true; i++ }
                c.isWhitespace() -> end()
                c == ';' || c == '|' || c == '&' -> {
                    end()
                    val two = line.getOrNull(i + 1) == c
                    out += if (two) "$c$c" else "$c"
                    if (two) i++
                }
                else -> { word.append(c); hasWord = true }
            }
            i++
            if (out.size > 2000) break
        }
        end()
        return out
    }

    /** What the CLI answered, from its [output]: Claude Code's JSON or stream-json result, Codex's `--json` events, else the text. */
    fun outcome(cli: Cli, output: String?): Outcome? {
        val text = output?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val tail = if (text.length > 400_000) text.takeLast(400_000) else text
        // The gateway's terminal tool wraps output as JSON ({"output": …, "exit_code": …}).
        val unwrapped = runCatching {
            (json.parseToJsonElement(tail) as? JsonObject)?.let { o ->
                val inner = (o["output"] as? JsonPrimitive)?.contentOrNull
                if (inner != null) inner to ((o["exit_code"] as? JsonPrimitive)?.intOrNull ?: 0) else null
            }
        }.getOrNull()
        val body = unwrapped?.first ?: tail
        val exitError = (unwrapped?.second ?: 0) != 0
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        when (cli) {
            Cli.ClaudeCode -> {
                for (k in lines.indices.reversed().take(200)) {
                    val line = lines[k]
                    if (!line.startsWith("{") || "\"result\"" !in line) continue
                    val o = runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
                    val result = (o["result"] as? JsonPrimitive)?.contentOrNull ?: continue
                    return Outcome(
                        result.trim(),
                        (o["is_error"] as? JsonPrimitive)?.booleanOrNull == true || exitError,
                        ((o["total_cost_usd"] ?: o["cost_usd"]) as? JsonPrimitive)?.doubleOrNull,
                        (o["num_turns"] as? JsonPrimitive)?.intOrNull,
                        (o["duration_ms"] as? JsonPrimitive)?.doubleOrNull?.div(1000),
                    )
                }
                // A single JSON document over several lines.
                runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()?.let { o ->
                    (o["result"] as? JsonPrimitive)?.contentOrNull?.let { return Outcome(it.trim(), exitError, null, null, null) }
                }
            }
            Cli.Codex -> {
                var last: String? = null
                for (line in lines.takeLast(2000)) {
                    if (!line.startsWith("{")) continue
                    val o = runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
                    val item = o["item"] as? JsonObject ?: (o["msg"] as? JsonObject)
                    val type = (item?.get("type") as? JsonPrimitive)?.contentOrNull
                    if (type == "agent_message" || type == "assistant_message") {
                        last = ((item["text"] ?: item["message"]) as? JsonPrimitive)?.contentOrNull ?: last
                    }
                }
                if (last != null) return Outcome(last.trim(), exitError, null, null, null)
            }
        }
        return Outcome(body.trim().takeLast(6000), exitError, null, null, null)
    }
}
