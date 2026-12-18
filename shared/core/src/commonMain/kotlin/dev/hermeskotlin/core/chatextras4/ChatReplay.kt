package dev.hermeskotlin.core.chatextras4

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ToolActivity
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * A shareable replay of a chat (chatextras4), made on the device from the transcript it shows: JSON, GitHub-ready
 * Markdown and a standalone HTML page (the 1200x630 PNG card is drawn by the UI). After Hermes HUD's Replay
 * (joeynyc/hermes-hudui backend/services/replay_redactor.py and replay_exporter.py; MIT). Safe Share, on by default,
 * leaves out tool arguments, terminal and tool output and reasoning, and replaces token-like strings, emails, local
 * paths and URLs that carry credentials with markers such as [REDACTED_EMAIL_1].
 */

/** One step of the replay. [type]: `prompt`, `reply`, `tool` or `note`. */
data class ReplayEvent(
    val type: String,
    val title: String,
    val content: String,
    val detail: String? = null,
    val failed: Boolean = false,
    /** Epoch seconds, where the transcript knew it. */
    val at: Double? = null,
)

/** What Safe Share replaced, by kind (`email`, `api_key`…), with how many. */
data class ReplayRedactions(val counts: Map<String, Int>) {
    val total: Int get() = counts.values.sum()
}

data class ChatReplay(
    val title: String,
    val sessionId: String?,
    val model: String?,
    val safeShare: Boolean,
    val events: List<ReplayEvent>,
    val redactions: ReplayRedactions,
    val prompts: Int,
    val replies: Int,
    val toolCalls: Int,
)

object ChatReplays {
    const val SCHEMA = "luna-replay/1"

    /** The notice every export carries. */
    const val SAFE_NOTICE = "Exported with Luna's Safe Share: tool arguments, terminal output and reasoning left out; " +
        "keys, tokens, emails and local paths replaced."
    const val FULL_NOTICE = "Exported from Luna without Safe Share: check it for private details before sharing."

    /** Builds the replay of [messages]; [safeShare] redacts as the file's header says. */
    fun build(title: String, sessionId: String?, model: String?, messages: List<ChatMessage>, safeShare: Boolean = true): ChatReplay {
        val redactor = ReplayRedactor(enabled = safeShare)
        val events = mutableListOf<ReplayEvent>()
        var prompts = 0
        var replies = 0
        var tools = 0
        for (message in messages) {
            when (message) {
                is ChatMessage.User -> {
                    if (message.hidden || message.text.isBlank()) continue
                    prompts++
                    events += ReplayEvent("prompt", "Prompt", redactor.text(message.text), at = message.timestamp)
                }
                is ChatMessage.Assistant -> {
                    if (message.streaming) continue
                    for (tool in message.tools) {
                        tools++
                        events += toolEvent(tool, redactor, safeShare)
                    }
                    if (!safeShare && message.reasoning.isNotBlank()) {
                        events += ReplayEvent("note", "Reasoning", redactor.text(message.reasoning.trim()))
                    }
                    if (message.text.isNotBlank()) {
                        replies++
                        events += ReplayEvent("reply", "Reply", redactor.text(message.text.trim()), at = message.timestamp)
                    }
                    message.error?.takeIf { it.isNotBlank() }?.let {
                        events += ReplayEvent("note", "Error", redactor.text(it), failed = true)
                    }
                }
                else -> Unit
            }
        }
        return ChatReplay(
            title = redactor.text(title.ifBlank { "Hermes chat" }),
            sessionId = sessionId?.takeUnless { safeShare },
            model = model,
            safeShare = safeShare,
            events = events,
            redactions = ReplayRedactions(redactor.counts.toMap()),
            prompts = prompts,
            replies = replies,
            toolCalls = tools,
        )
    }

    private fun toolEvent(tool: ToolActivity, redactor: ReplayRedactor, safeShare: Boolean): ReplayEvent {
        val name = tool.name.take(64)
        val content = if (safeShare) {
            // Only what kind of step it was; the summary of a terminal or file tool can quote what it touched.
            tool.summary?.takeIf { name !in RAW_TOOLS }?.let(redactor::text)?.take(200) ?: "Used $name."
        } else listOfNotNull(tool.summary, tool.input?.let { "Input:\n$it" }, tool.output?.let { "Output:\n${it.take(4_000)}" })
            .joinToString("\n\n").ifBlank { "Used $name." }.let(redactor::text)
        return ReplayEvent("tool", name, content, failed = tool.failed, at = tool.startedAt)
    }

    /** Tools whose summary can carry a command, a path or file content: Safe Share names only the tool. */
    private val RAW_TOOLS = setOf("terminal", "process", "execute_code", "read_file", "write_file", "patch", "search_files")

    fun json(replay: ChatReplay): String {
        val root = buildJsonObject {
            put("schema", SCHEMA)
            put("notice", if (replay.safeShare) SAFE_NOTICE else FULL_NOTICE)
            put("title", replay.title)
            replay.sessionId?.let { put("session_id", it) }
            replay.model?.let { put("model", it) }
            put("safe_share", replay.safeShare)
            put("counts", buildJsonObject {
                put("prompts", replay.prompts)
                put("replies", replay.replies)
                put("tool_calls", replay.toolCalls)
            })
            put("redactions", buildJsonObject { replay.redactions.counts.toSortedMap().forEach { (k, v) -> put(k, v) } })
            put("events", buildJsonArray {
                replay.events.forEachIndexed { i, e ->
                    add(buildJsonObject {
                        put("index", i + 1)
                        put("type", e.type)
                        put("title", e.title)
                        put("content", e.content)
                        if (e.failed) put("failed", true)
                        e.at?.let { put("at", it) }
                    })
                }
            })
        }
        return PrettyJson.encode(root)
    }

    fun markdown(replay: ChatReplay): String = buildString {
        append("# Hermes replay: ").append(replay.title.oneLine()).append("\n\n")
        append("**Prompts:** ").append(replay.prompts).append(" · **Replies:** ").append(replay.replies)
            .append(" · **Tool calls:** ").append(replay.toolCalls)
        replay.model?.let { append(" · **Model:** ").append(it.oneLine()) }
        append("\n\n")
        for (e in replay.events) {
            when (e.type) {
                "prompt" -> append("### You\n\n").append(e.content.quoted()).append("\n\n")
                "reply" -> append("### Hermes\n\n").append(e.content).append("\n\n")
                "tool" -> append("- ").append(if (e.failed) "✗" else "✓").append(" `").append(e.title.replace("`", "")).append("`: ")
                    .append(e.content.oneLine().take(300)).append("\n\n")
                else -> append("> **").append(e.title).append(":** ").append(e.content.oneLine()).append("\n\n")
            }
        }
        append("---\n\n_").append(if (replay.safeShare) SAFE_NOTICE else FULL_NOTICE)
        if (replay.redactions.total > 0) append(" ").append(replay.redactions.total).append(" item(s) replaced.")
        append("_\n")
    }

    fun html(replay: ChatReplay): String = buildString {
        append("<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        append("<meta name=\"robots\" content=\"noindex\">\n")
        append("<title>Hermes replay: ").append(replay.title.html()).append("</title>\n<style>\n").append(CSS).append("</style>\n</head>\n<body>\n<main>\n")
        append("<header><p class=\"eyebrow\">Hermes replay</p><h1>").append(replay.title.html()).append("</h1>\n")
        append("<p class=\"meta\">").append(replay.prompts).append(" prompts · ").append(replay.replies).append(" replies · ")
            .append(replay.toolCalls).append(" tool calls")
        replay.model?.let { append(" · ").append(it.html()) }
        append("</p></header>\n<ol class=\"events\">\n")
        for (e in replay.events) {
            val css = e.type + if (e.failed) " failed" else ""
            append("<li class=\"").append(css).append("\"><p class=\"who\">")
            append(when (e.type) { "prompt" -> "You"; "reply" -> "Hermes"; else -> e.title.html() })
            append("</p><div class=\"body\">").append(e.content.html().replace("\n", "<br>")).append("</div></li>\n")
        }
        append("</ol>\n<footer>").append((if (replay.safeShare) SAFE_NOTICE else FULL_NOTICE).html())
        if (replay.redactions.total > 0) append(" ").append(replay.redactions.total).append(" item(s) replaced.")
        append("</footer>\n</main>\n</body>\n</html>\n")
    }

    /** A file name for [replay]'s exports: `hermes-replay-<title>.<ext>`. */
    fun fileName(replay: ChatReplay, ext: String): String {
        val slug = replay.title.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
            .replace(Regex("-+"), "-").trim('-').take(48).ifBlank { "chat" }
        return "hermes-replay-$slug.$ext"
    }

    private fun String.oneLine() = replace(Regex("\\s+"), " ").trim()
    private fun String.quoted() = lineSequence().joinToString("\n") { "> $it" }
    private fun String.html() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private const val CSS = """
:root { color-scheme: dark; }
body { margin: 0; background: #0b1020; color: #e8e6f5; font: 16px/1.55 system-ui, -apple-system, "Segoe UI", sans-serif; }
main { max-width: 760px; margin: 0 auto; padding: 40px 20px 64px; }
.eyebrow { margin: 0; color: #e7c27d; font-size: 12px; letter-spacing: .12em; text-transform: uppercase; }
h1 { margin: 6px 0 4px; font-size: 28px; line-height: 1.25; }
.meta { margin: 0 0 28px; color: #9a98b8; font-size: 14px; }
.events { list-style: none; margin: 0; padding: 0; }
.events li { margin: 0 0 14px; padding: 14px 16px; border-radius: 16px; background: rgba(255,255,255,.04); border: 1px solid rgba(255,255,255,.08); }
.events li.prompt { background: rgba(231,194,125,.12); border-color: rgba(231,194,125,.28); margin-left: 15%; }
.events li.tool, .events li.note { padding: 8px 14px; font-size: 14px; color: #b9b7d4; }
.events li.failed { border-color: rgba(240,120,120,.45); }
.who { margin: 0 0 4px; font-size: 12px; font-weight: 600; color: #9a98b8; text-transform: uppercase; letter-spacing: .06em; }
.body { white-space: normal; overflow-wrap: anywhere; }
footer { margin-top: 32px; color: #9a98b8; font-size: 13px; }
"""
}

/**
 * Safe Share's text pass: each kind of secret-looking string replaced by a numbered marker. A pass that throws (an
 * odd string) leaves that text out entirely rather than shared unredacted.
 */
class ReplayRedactor(private val enabled: Boolean) {
    val counts = mutableMapOf<String, Int>()

    fun text(value: String): String {
        if (!enabled) return value
        return runCatching {
            var out = value
            for ((kind, marker, pattern) in PATTERNS) {
                out = pattern.replace(out) {
                    val n = (counts[kind] ?: 0) + 1
                    counts[kind] = n
                    "[${marker}_$n]"
                }
            }
            out
        }.getOrElse { "[REDACTED]" }
    }

    companion object {
        /** Kind, marker and pattern; the order matters (a URL with a token before the token itself). */
        private val PATTERNS: List<Triple<String, String, Regex>> = listOf(
            Triple("private_key", "REDACTED_PRIVATE_KEY", Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----")),
            Triple("credential_url", "REDACTED_URL", Regex("https?://[^/\\s:@]+:[^/\\s:@]+@\\S+")),
            Triple("token_url", "REDACTED_URL", Regex("https?://\\S+?[?&](?:token|key|secret|auth|signature|access_token|code)=[^\\s&]+\\S*", RegexOption.IGNORE_CASE)),
            Triple("bearer_token", "REDACTED_TOKEN", Regex("\\bBearer\\s+[A-Za-z0-9._~+/=-]{16,}", RegexOption.IGNORE_CASE)),
            Triple("api_key", "REDACTED_KEY", Regex("\\b(?:sk-(?:ant-|proj-)?[A-Za-z0-9_-]{20,}|(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|xox[abprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}|hf_[A-Za-z0-9]{20,})\\b")),
            Triple("jwt", "REDACTED_TOKEN", Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}")),
            Triple("env_value", "REDACTED_SECRET", Regex("\\b[A-Z][A-Z0-9_]{2,}(?:KEY|TOKEN|SECRET|PASSWORD|PASS)\\s*[=:]\\s*[^\\s'\"]{6,}")),
            Triple("email", "REDACTED_EMAIL", Regex("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b")),
            Triple("local_path", "REDACTED_PATH", Regex("(?:~|/Users|/home|/root|/var/folders|/tmp|/private|/mnt|/data/data|/storage/emulated)(?:/[A-Za-z0-9._@+-]++)++/?|\\b[A-Za-z]:\\\\(?:[^\\\\\\s]++\\\\)*+[^\\\\\\s]*+")),
            // A long run of letters and digits mixing cases and digits reads as a key even without a known prefix.
            Triple("token", "REDACTED_TOKEN", Regex("\\b(?=[A-Za-z0-9_-]{32,}\\b)(?=[^\\s]*[0-9])(?=[^\\s]*[a-z])(?=[^\\s]*[A-Z])[A-Za-z0-9_-]{32,}\\b")),
        )
    }
}

/** A small pretty printer for the export, so the JSON reads well on GitHub. */
private object PrettyJson {
    fun encode(element: kotlinx.serialization.json.JsonElement, indent: String = ""): String = when (element) {
        is JsonObject -> if (element.isEmpty()) "{}" else element.entries.joinToString(",\n", "{\n", "\n$indent}") { (k, v) ->
            "$indent  ${JsonPrimitive(k)}: ${encode(v, "$indent  ")}"
        }
        is JsonArray -> if (element.isEmpty()) "[]" else element.joinToString(",\n", "[\n", "\n$indent]") { "$indent  ${encode(it, "$indent  ")}" }
        else -> element.toString()
    }
}
