package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.admin.McpServerDraft
import io.ktor.http.Url
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * One MCP server read out of pasted text: its name and what Hermes needs to start it (a URL, or a command with its
 * arguments and environment). [dropped] names what the text had that Hermes's add route can't take (headers other
 * than a bearer token, a `cwd`), so the user sees it won't be kept.
 */
data class McpImportEntry(
    val name: String,
    val url: String? = null,
    val command: String? = null,
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val bearerToken: String? = null,
    val dropped: List<String> = emptyList(),
) {
    fun toDraft(nameOverride: String = name): McpServerDraft = McpServerDraft(
        name = nameOverride,
        url = url,
        command = command.takeIf { url == null },
        args = if (url == null) args else emptyList(),
        env = if (url == null) env else emptyMap(),
        auth = "header".takeIf { url != null && bearerToken != null },
        bearerToken = bearerToken.takeIf { url != null },
    )
}

/**
 * Turns what an MCP server's README tells you to copy into server configs: an `mcp.json` block (`mcpServers`, a bare
 * name→config map or one server), a Cursor install link, a `claude mcp add` line, an `npx`/`uvx`/`bunx`/`node`/`docker`
 * command, or a bare URL. Pure, nothing is sent.
 *
 * Adapted from veficos/hermes-mobile's lib/core/mcp_import.dart (MIT, via J.A.R.V.I.R.S), itself a port of Hermes
 * Desktop's lib/mcp-import.ts.
 */
object McpImport {
    private val urlRe = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
    private val stdioCommands = setOf("bunx", "docker", "node", "npx", "uvx", "pnpx", "python", "python3", "uv", "deno")
    private val dockerValueFlags = setOf(
        "--entrypoint", "--env", "--label", "--mount", "--name", "--network", "--platform", "--publish", "--pull", "--user",
        "--volume", "--workdir", "-e", "-l", "-p", "-u", "-v", "-w",
    )
    private val lenient = Json { isLenient = true; ignoreUnknownKeys = true }

    /** The servers in [text]; empty when nothing in it reads as one. */
    fun parse(text: String): List<McpImportEntry> {
        val trimmed = stripFence(text.trim()).trim()
        if (trimmed.isEmpty()) return emptyList()
        fromCursorLink(trimmed)?.let { return listOf(it) }
        fromJson(trimmed)?.let { return it }
        val folded = trimmed.replace(Regex("\\\\\\r?\\n"), " ")
        return folded.lines().map { it.trim().removePrefix("$").trim() }.filter { it.isNotEmpty() }.mapNotNull(::parseLine)
    }

    /** A fenced block's body: the README's ```json … ``` with its language word. */
    private fun stripFence(text: String): String {
        val lines = text.lines()
        if (lines.size >= 2 && lines.first().trimStart().startsWith("```")) {
            val end = lines.indexOfLast { it.trim() == "```" }.takeIf { it > 0 } ?: lines.size
            return lines.subList(1, end).joinToString("\n")
        }
        return text
    }

    private fun parseLine(line: String): McpImportEntry? {
        if (urlRe.matches(line)) return McpImportEntry(nameFromUrl(line), url = line)
        val tokens = tokenize(line) ?: return null
        if (tokens.isEmpty()) return null
        if (tokens.size >= 3 && tokens[0] == "claude" && tokens[1] == "mcp" && tokens[2] == "add") return fromClaudeAdd(tokens)
        return fromCommandLine(tokens)
    }

    /** Splits on whitespace, keeping quoted parts whole (with `\` escapes in double quotes); null on an open quote. */
    internal fun tokenize(line: String): List<String>? {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var sawQuote = false
        var quote: Char? = null
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                quote != null -> when {
                    ch == quote -> quote = null
                    ch == '\\' && quote == '"' && i + 1 < line.length -> current.append(line[++i])
                    else -> current.append(ch)
                }
                ch == '"' || ch == '\'' -> { quote = ch; sawQuote = true }
                ch.isWhitespace() -> if (current.isNotEmpty() || sawQuote) {
                    tokens += current.toString(); current.clear(); sawQuote = false
                }
                else -> current.append(ch)
            }
            i++
        }
        if (quote != null) return null
        if (current.isNotEmpty() || sawQuote) tokens += current.toString()
        return tokens
    }

    private fun fromCommandLine(tokens: List<String>): McpImportEntry? {
        // `env KEY=value npx …` and `KEY=value npx …`, as some READMEs write it.
        val env = linkedMapOf<String, String>()
        var start = if (tokens.firstOrNull() == "env") 1 else 0
        while (start < tokens.size && Regex("^[A-Za-z_][A-Za-z0-9_]*=").containsMatchIn(tokens[start])) {
            val eq = tokens[start].indexOf('=')
            env[tokens[start].substring(0, eq)] = tokens[start].substring(eq + 1)
            start++
        }
        val command = tokens.getOrNull(start) ?: return null
        if (command !in stdioCommands) return null
        val args = tokens.drop(start + 1)
        // A docker line's `-e KEY=value` is the container's environment: it stays in the arguments.
        return McpImportEntry(inferCommandName(command, args), command = command, args = args, env = env)
    }

    /** `claude mcp add NAME [--transport t] [-e K=V]… [-H 'K: V']… [--] CMD ARGS…` or `claude mcp add NAME URL`. */
    private fun fromClaudeAdd(tokens: List<String>): McpImportEntry? {
        var name: String? = null
        var rest: List<String>? = null
        var url: String? = null
        val env = linkedMapOf<String, String>()
        val headers = linkedMapOf<String, String>()
        var i = 3
        while (i < tokens.size) {
            val token = tokens[i]
            when {
                token == "--" -> { rest = tokens.drop(i + 1); break }
                token == "--transport" || token == "-t" || token == "--scope" || token == "-s" -> i++
                token == "--env" || token == "-e" -> {
                    val pair = tokens.getOrNull(++i).orEmpty()
                    val eq = pair.indexOf('=')
                    if (eq > 0) env[pair.substring(0, eq)] = pair.substring(eq + 1)
                }
                token == "--header" || token == "-H" -> {
                    val pair = tokens.getOrNull(++i).orEmpty()
                    val colon = pair.indexOf(':')
                    if (colon > 0) headers[pair.substring(0, colon).trim()] = pair.substring(colon + 1).trim()
                }
                token.startsWith("-") -> Unit
                name == null -> name = token
                url == null && urlRe.matches(token) -> url = token
                else -> { rest = tokens.drop(i); break }
            }
            i++
        }
        if (name == null) return null
        if (url != null && rest.isNullOrEmpty()) return withHeaders(McpImportEntry(name, url = url), headers)
        if (rest.isNullOrEmpty()) return null
        return McpImportEntry(name, command = rest[0], args = rest.drop(1), env = env)
    }

    /** A bearer `Authorization` header becomes the server's token; any other header is named as dropped. */
    private fun withHeaders(entry: McpImportEntry, headers: Map<String, String>): McpImportEntry {
        var token: String? = null
        val dropped = mutableListOf<String>()
        headers.forEach { (k, v) ->
            if (k.equals("Authorization", ignoreCase = true) && v.startsWith("Bearer ", ignoreCase = true)) token = v.substring(7).trim()
            else dropped += "header $k"
        }
        return entry.copy(bearerToken = token, dropped = entry.dropped + dropped)
    }

    /** `cursor://anysphere.cursor-deeplink/mcp/install?name=X&config=<base64 JSON>` */
    @OptIn(ExperimentalEncodingApi::class)
    private fun fromCursorLink(text: String): McpImportEntry? {
        if (!text.startsWith("cursor://", ignoreCase = true)) return null
        val url = runCatching { Url(text) }.getOrNull() ?: return null
        if (!url.host.equals("anysphere.cursor-deeplink", ignoreCase = true) || url.encodedPath != "/mcp/install") return null
        val name = url.parameters["name"]?.takeIf { it.isNotEmpty() } ?: return null
        val encoded = url.parameters["config"]?.takeIf { it.isNotEmpty() } ?: return null
        val config = runCatching { lenient.parseToJsonElement(Base64.decode(encoded).decodeToString()) as? JsonObject }.getOrNull() ?: return null
        return fromConfig(name, config)
    }

    private fun fromJson(text: String): List<McpImportEntry>? {
        val parsed = runCatching { lenient.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        if (isServer(parsed)) return listOfNotNull(fromConfig(inferName(parsed), parsed))
        val map = (parsed["mcpServers"] ?: parsed["mcp_servers"] ?: (parsed["mcp"] as? JsonObject)?.get("servers") ?: parsed["servers"]) as? JsonObject ?: parsed
        if (map.isEmpty()) return null
        val out = map.entries.map { (name, value) ->
            val config = value as? JsonObject ?: return null
            if (!isServer(config)) return null
            fromConfig(name, config) ?: return null
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun isServer(o: JsonObject): Boolean = o.str("url") != null || o.str("command") != null || o.str("serverUrl") != null

    private fun fromConfig(name: String, o: JsonObject): McpImportEntry? {
        val url = o.str("url") ?: o.str("serverUrl")
        val dropped = mutableListOf<String>()
        o.str("cwd")?.let { dropped += "cwd" }
        if (url != null) {
            val headers = (o["headers"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }?.toMap().orEmpty()
            return withHeaders(McpImportEntry(name, url = url, dropped = dropped), headers)
        }
        val command = o.str("command") ?: return null
        val args = (o["args"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        val env = (o["env"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }?.toMap().orEmpty()
        return McpImportEntry(name, command = command, args = args, env = env, dropped = dropped)
    }

    private fun inferName(o: JsonObject): String {
        (o.str("url") ?: o.str("serverUrl"))?.let { return nameFromUrl(it) }
        val command = o.str("command") ?: return "server"
        return inferCommandName(command, (o["args"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content })
    }

    internal fun nameFromUrl(raw: String): String {
        val labels = runCatching { Url(raw).host }.getOrDefault("").split('.').filter { it.isNotEmpty() }.toMutableList()
        while (labels.size > 1 && labels.first() in setOf("api", "mcp", "www")) labels.removeAt(0)
        return labels.firstOrNull() ?: "server"
    }

    private fun cleanupName(base: String): String {
        var s = base.replace(Regex("\\.(cjs|js|mjs|py|ts)$", RegexOption.IGNORE_CASE), "")
        s = s.replaceFirst(Regex("^(mcp-server-|server-|mcp-)"), "")
        s = s.replaceFirst(Regex("(-mcp-server|-mcp|-server)$"), "")
        return s.ifEmpty { base }
    }

    private fun packageBasename(spec: String): String {
        var bare = spec.split("==").first()
        val at = bare.lastIndexOf('@')
        if (at > 0) bare = bare.substring(0, at)
        return cleanupName(bare.split('/').last())
    }

    internal fun inferCommandName(command: String, args: List<String>): String {
        if (command == "docker") {
            var i = if (args.firstOrNull() == "run") 1 else 0
            while (i < args.size) {
                val arg = args[i]
                if (arg.startsWith("-")) {
                    if (arg in dockerValueFlags) i++
                    i++
                    continue
                }
                return cleanupName(arg.split('/').last().split(':').first())
            }
            return "docker"
        }
        if (command == "node") {
            val script = args.firstOrNull { !it.startsWith("-") } ?: return "node"
            return cleanupName(script.split('/', '\\').last())
        }
        var i = 0
        while (i < args.size) {
            val arg = args[i]
            if (arg.startsWith("-")) {
                if (arg == "--from" || arg == "--package" || arg == "-p") i++
                i++
                continue
            }
            return packageBasename(arg)
        }
        return command
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}

/**
 * Which of a server's tools the agent gets (`tools.include` / `tools.exclude` in its config, as `_register_server_tools`
 * reads them): an include list wins, no filter means all. After veficos/hermes-mobile's mcp_tool_filter.dart (MIT).
 */
data class McpToolFilter(val include: Set<String>? = null, val exclude: Set<String> = emptySet()) {
    val includeMode: Boolean get() = !include.isNullOrEmpty()

    fun enabled(tool: String): Boolean = if (includeMode) tool in include.orEmpty() else tool !in exclude

    companion object {
        fun of(tools: JsonElement?): McpToolFilter {
            val o = tools as? JsonObject ?: return McpToolFilter()
            fun names(key: String): Set<String>? = (o[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }?.toSet()
            return McpToolFilter(include = names("include"), exclude = names("exclude").orEmpty())
        }

        /** The filter that gives the agent exactly [on] of [all], written as an include list or an exclude list. */
        fun choosing(all: List<String>, on: Set<String>, asInclude: Boolean): McpToolFilter =
            if (asInclude) McpToolFilter(include = all.filter { it in on }.toSet()) else McpToolFilter(exclude = all.filterNot { it in on }.toSet())
    }
}
