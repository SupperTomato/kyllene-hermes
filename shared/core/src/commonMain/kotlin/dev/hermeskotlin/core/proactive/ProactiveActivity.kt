package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/*
 * Activity: what the agent did, one row per turn across every chat, cron run and messaging platform. With the
 * kyllene-proactive gateway plugin each row carries a short summary the gateway wrote as the turn ended; without it the
 * rows are read from the chats themselves (the prompt as the title, the start of the reply as the summary).
 */

/** One turn: when it ended (epoch seconds), what was asked, what came of it, and where. */
data class ProactiveActivityRow(
    val at: Double,
    val title: String,
    val summary: String? = null,
    /** done, failed (the plugin says so), unanswered (no reply came after the prompt), or running. */
    val status: String = "done",
    /** cron, telegram, desktop… as the chat's source says. */
    val source: String? = null,
    val profile: String? = null,
    val sessionId: String,
    val chatTitle: String = "",
)

/** The turns in one chat's [messages], newest last: each prompt and the last reply before the next prompt. */
fun proactiveTurns(chat: SessionSummary, profile: String?, messages: List<SessionMessage>): List<ProactiveActivityRow> {
    val rows = ArrayList<ProactiveActivityRow>()
    var prompt: SessionMessage? = null
    var reply: SessionMessage? = null
    fun close() {
        val ask = prompt
        val answer = reply
        if (ask == null && answer == null) return
        val title = ask?.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
            ?: chat.displayTitle
        rows += ProactiveActivityRow(
            at = answer?.timestamp ?: ask?.timestamp ?: chat.activityAt ?: 0.0,
            title = clip(title.squeezed(), 90),
            summary = answer?.text?.squeezed()?.takeIf { it.isNotBlank() && it.uppercase() != "[SILENT]" }?.let { firstSentence(it) },
            // A prompt with no reply after it: still running, or it ended without words.
            status = if (answer == null) "unanswered" else "done",
            source = chat.source,
            profile = profile,
            sessionId = chat.id,
            chatTitle = chat.displayTitle,
        )
    }
    for (m in messages) {
        when (m.role) {
            "user" -> {
                if (m.text.startsWith("[Cronjob") && prompt == null && reply == null) {
                    prompt = m
                    continue
                }
                close()
                prompt = m
                reply = null
            }
            "assistant" -> if (m.text.isNotBlank()) reply = m
        }
    }
    close()
    return rows
}

private fun firstSentence(text: String): String {
    val end = Regex("[.!?](\\s|$)").find(text)?.range?.first
    return clip(if (end != null && end in 20..200) text.substring(0, end + 1) else text, 160)
}

/** Reads the activity: the plugin's rows when it answers, else rows made from the chats. */
class ProactiveActivityReader(
    private val plugin: suspend (GatewayUrl, Double) -> ApiResult<String>,
    private val chats: ProactiveChats,
    private val messages: ProactiveMessages,
) {
    /** Where the rows came from: the gateway plugin, which writes a summary per turn, or the chats. */
    enum class From { Plugin, Chats }

    data class Result(val rows: List<ProactiveActivityRow>, val from: From)

    suspend fun read(url: GatewayUrl, profiles: List<String?>, sinceSeconds: Double): Result {
        (plugin(url, sinceSeconds) as? ApiResult.Success)?.value?.let(::parsePluginActivity)?.let { rows ->
            return Result(rows.filter { it.at >= sinceSeconds }.sortedByDescending { it.at }, From.Plugin)
        }
        val rows = ArrayList<ProactiveActivityRow>()
        for (profile in profiles.distinct()) {
            val recent = chats.newest(url, profile, CHATS_READ).orEmpty().filter { (it.activityAt ?: 0.0) >= sinceSeconds }
            for (chat in recent.take(CHATS_READ)) {
                val read = messages.newest(url, profile, chat.id, MESSAGES_READ).orEmpty()
                rows += proactiveTurns(chat, profile, read).filter { it.at >= sinceSeconds }
            }
        }
        return Result(rows.sortedByDescending { it.at }, From.Chats)
    }

    companion object {
        const val PLUGIN_ROUTE = "api/plugins/kyllene-proactive/activity"
        private const val CHATS_READ = 15
        private const val MESSAGES_READ = 80

        fun forGateway(client: HttpClient, chats: ProactiveChats, messages: ProactiveMessages) = ProactiveActivityReader(
            plugin = { url, since ->
                try {
                    val response = client.get(url.resolve(PLUGIN_ROUTE)) { parameter("since", since.toLong()) }
                    if (response.status.isSuccess()) ApiResult.Success(response.bodyAsText()) else ApiResult.Failed(response.status.value, "")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ApiResult.Unavailable(e.message.orEmpty())
                }
            },
            chats = chats,
            messages = messages,
        )
    }
}

/** The plugin's `{"tasks": [...]}`; null when the body isn't that. */
internal fun parsePluginActivity(body: String): List<ProactiveActivityRow>? {
    val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
    val tasks = root["tasks"] as? JsonArray ?: return null
    return tasks.mapNotNull { raw ->
        val o = raw as? JsonObject ?: return@mapNotNull null
        val session = o.str("session_id") ?: return@mapNotNull null
        ProactiveActivityRow(
            at = o["at"].num() ?: return@mapNotNull null,
            title = clip(o.str("title") ?: return@mapNotNull null, 90),
            summary = o.str("summary"),
            status = o.str("status") ?: "done",
            source = o.str("source"),
            profile = o.str("profile"),
            sessionId = session,
            chatTitle = o.str("chat_title").orEmpty(),
        )
    }
}
