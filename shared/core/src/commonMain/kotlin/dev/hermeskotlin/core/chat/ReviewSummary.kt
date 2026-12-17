package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/*
 * Hermes's background self-improvement review: after a turn it may save to its memory or change its skills, and says
 * so with a `review.summary` event, "💾 Self-improvement review: Memory updated · Skill 'deploy' patched (SKILL.md)"
 * (agent/background_review.py, the `display.review.summary_callback` line). Hermes's `display.memory_notifications`
 * (off / on / verbose) decides whether it is sent and how much it says. The chat shows it as a quiet row listing what
 * changed, each with Open.
 */

/** One thing a review changed. */
data class ReviewChange(val kind: Kind, val text: String, val skill: String? = null, val path: String? = null) {
    enum class Kind { Memory, UserProfile, Skill, Other }
}

/** A parsed `review.summary`: the line as Hermes wrote it, and what changed in it. */
data class ReviewSummary(val text: String, val changes: List<ReviewChange>) {
    /** The kinds of thing that changed, each once, for the row's title. */
    val kinds: Set<ReviewChange.Kind> get() = changes.mapTo(linkedSetOf()) { it.kind }

    companion object {
        private const val PREFIX = "💾 Self-improvement review:"
        private val SKILL_RESULT = Regex("""^(?:📝\s*)?Skill '(.+?)'(?:\s+(\w+))?(?:.*?\(([^()]+)\))?""")
        private val SKILL_QUOTED = Regex("""[Ss]kill\s+['‘“"](.+?)['’”"]""")

        /** The review in a notice's [text], or null when it isn't one. */
        fun parse(text: String): ReviewSummary? {
            val trimmed = text.trim()
            if (!trimmed.startsWith(PREFIX, ignoreCase = true)) return null
            val body = trimmed.substring(PREFIX.length).trim()
            if (body.isEmpty()) return null
            val parts = body.split(" · ").map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
            return ReviewSummary(trimmed, parts.map(::change))
        }

        private fun change(part: String): ReviewChange {
            SKILL_RESULT.find(part)?.let { match ->
                val path = match.groupValues[3].takeIf { it.isNotBlank() && ('/' in it || '.' in it) }
                return ReviewChange(ReviewChange.Kind.Skill, part, skill = match.groupValues[1], path = path)
            }
            val lower = part.lowercase()
            return when {
                lower.startsWith("user profile") || "user profile" in lower -> ReviewChange(ReviewChange.Kind.UserProfile, part)
                lower.startsWith("memory") || "memory" in lower -> ReviewChange(ReviewChange.Kind.Memory, part)
                "skill" in lower -> ReviewChange(ReviewChange.Kind.Skill, part, skill = SKILL_QUOTED.find(part)?.groupValues?.get(1))
                else -> ReviewChange(ReviewChange.Kind.Other, part)
            }
        }
    }
}

/** The review row as a notice: a `review.summary` event's line, once per arrival. */
internal fun ChatState.withReviewSummary(type: String, payload: JsonObject?): ChatState {
    if (type != "review.summary") return this
    val text = payload.string("text")?.trim()?.takeIf { it.isNotEmpty() } ?: return this
    if (messages.lastOrNull().isLiveNotice(text)) return this
    return copy(messages = messages + ChatMessage.Notice("review-$keySeq", text), keySeq = keySeq + 1)
}

/**
 * Where a review's changed files are on the gateway: a skill's SKILL.md by `GET /api/skills/content` (its `path`), and
 * memory's files in the profile's home.
 */
class ReviewFiles(private val client: HttpClient) {

    suspend fun skillPath(url: GatewayUrl, profile: String?, name: String): String? {
        val result = apiCall {
            client.get(url.resolve("api/skills/content")) {
                parameter("name", name)
                profile?.let { parameter("profile", it) }
            }
        }.map { lenient.decodeFromString<JsonObject>(it.bodyAsText()) }
        return (result as? ApiResult.Success)?.value.string("path")?.takeIf { it.isNotBlank() }
    }

    companion object {
        private val lenient = Json { ignoreUnknownKeys = true }

        /**
         * The memory file a [kind] change wrote, in [profile]'s home: `~/.hermes` for the launch profile, else
         * `~/.hermes/profiles/<name>`. Null for a change that isn't to memory.
         */
        fun memoryPath(kind: ReviewChange.Kind, profile: String?): String? {
            val file = when (kind) {
                ReviewChange.Kind.Memory -> "MEMORY.md"
                ReviewChange.Kind.UserProfile -> "USER.md"
                else -> return null
            }
            val home = profile?.takeIf { it.isNotBlank() && it != "default" }?.let { "~/.hermes/profiles/$it" } ?: "~/.hermes"
            return "$home/memories/$file"
        }
    }
}
