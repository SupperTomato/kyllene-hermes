package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.random.Random

/**
 * One event the gateway's shell hooks posted to this phone's ntfy topic (`docs/notifications3-gateway.md`): the hook's
 * name, the profile, and the chat or Kanban card it's about. Nothing else crosses ntfy, which sees it in the clear: no
 * reply text, no command, no question. The phone reads those over its own signed-in connection.
 *
 * Measured hook payloads (Hermes `agent/shell_hooks.py`): `on_session_end` with `extra.platform`, `extra.completed`,
 * `extra.interrupted`, `extra.failed`; `on_human_input_request` with `extra.kind` (`approval` or `clarify`) and
 * `extra.request_id`; `kanban_task_completed` / `kanban_task_blocked` with `task_id` and `board`.
 */
data class Notify3HookEvent(
    val kind: Kind,
    val profile: String,
    val sessionId: String = "",
    val platform: String = "",
    val completed: Boolean = true,
    val interrupted: Boolean = false,
    val failed: Boolean = false,
    val requestId: String = "",
    val taskId: String = "",
    val board: String = "",
) {
    enum class Kind { Done, Approval, Question, TaskDone, TaskBlocked }

    val isTask: Boolean get() = kind == Kind.TaskDone || kind == Kind.TaskBlocked

    /**
     * Whether it's one to tell: a turn the app could have run (its own WebSocket chats say `tui`, the gateway's
     * GUI chats `gui`) that ran to its end and wasn't stopped by the user; a request from any chat that isn't a
     * messaging platform's own; a Kanban card that names itself.
     */
    val tellable: Boolean get() = when {
        isTask -> taskId.isNotEmpty()
        sessionId.isEmpty() -> false
        kind == Kind.Done -> completed && !interrupted && platform.lowercase() in APP_PLATFORMS
        else -> platform.lowercase() !in OTHER_PLATFORMS
    }

    /** What tells this event apart from a copy of it (a hook retried, the same reply over the socket). */
    val dedupeKey: String get() = listOf(kind.name, profile, sessionId, requestId, taskId).joinToString("|")

    companion object {
        /** The platforms of chats the app runs: the dashboard socket's `tui` and the session authority's `gui`. */
        val APP_PLATFORMS = setOf("tui", "gui", "desktop", "")

        /** Messaging platforms and runs whose chats aren't the app's. */
        val OTHER_PLATFORMS = setOf(
            "telegram", "cron", "discord", "slack", "whatsapp", "signal", "email", "sms", "matrix", "mattermost", "ntfy",
            "api_server", "webhook", "teams", "line", "irc", "feishu", "dingtalk", "wecom", "weixin", "qqbot",
            "bluebubbles", "google_chat", "kanban",
        )

        private val ID = Regex("^[A-Za-z0-9_.:-]{1,128}$")
        private val PROFILE = Regex("^[A-Za-z0-9_.-]{1,64}$")

        /**
         * The event in [raw], an ntfy message's body; null for anything else (a cron report posted to the same topic,
         * a hook this version doesn't know, ids that don't look like ids). Never throws.
         */
        fun parse(raw: String): Notify3HookEvent? {
            if (raw.length > MAX_BODY || !raw.trimStart().startsWith("{")) return null
            val obj = runCatching { HermesJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
            val extra = obj["extra"] as? JsonObject
            fun JsonObject?.text(key: String) = ((this?.get(key)) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            fun JsonObject?.flag(key: String) = ((this?.get(key)) as? JsonPrimitive)?.booleanOrNull
            val profile = obj.text("profile").ifEmpty { "default" }.takeIf(PROFILE::matches) ?: return null
            val session = obj.text("session_id").takeIf { it.isEmpty() || ID.matches(it) } ?: return null
            val platform = extra.text("platform").ifEmpty { obj.text("platform") }
            return when (obj.text("hook_event_name")) {
                "on_session_end" -> Notify3HookEvent(
                    Kind.Done, profile, session, platform,
                    completed = extra.flag("completed") ?: true,
                    interrupted = extra.flag("interrupted") ?: false,
                    failed = extra.flag("failed") ?: false,
                    requestId = extra.text("turn_id").takeIf { it.isEmpty() || ID.matches(it) }.orEmpty(),
                )
                "on_human_input_request" -> {
                    val kind = when (extra.text("kind")) {
                        "approval" -> Kind.Approval
                        "clarify" -> Kind.Question
                        else -> return null
                    }
                    Notify3HookEvent(kind, profile, session, platform, requestId = extra.text("request_id").takeIf { it.isEmpty() || ID.matches(it) }.orEmpty())
                }
                "kanban_task_completed", "kanban_task_blocked" -> {
                    val task = obj.text("task_id").ifEmpty { extra.text("task_id") }.takeIf(ID::matches) ?: return null
                    Notify3HookEvent(
                        if (obj.text("hook_event_name") == "kanban_task_completed") Kind.TaskDone else Kind.TaskBlocked,
                        profile, session, "kanban", taskId = task,
                        board = obj.text("board").ifEmpty { extra.text("board") }.takeIf { it.isEmpty() || PROFILE.matches(it) }.orEmpty(),
                    )
                }
                else -> null
            }
        }

        /**
         * A new topic for the hooks to post to: `hp-` and 32 random hex digits (128 bits, which is what keeps it
         * private), the shape the app's ntfy client takes.
         */
        fun newTopic(random: Random = Random.Default): String =
            "hp-" + (1..32).map { "0123456789abcdef"[random.nextInt(16)] }.joinToString("")

        /** The ntfy messages hooks post are small; anything bigger isn't one. */
        const val MAX_BODY = 4_096
    }
}

/** Drops a hook event seen in the last [windowMs] (a hook retried, or the socket telling the same news first). */
class Notify3RecentKeys(private val windowMs: Long = 10 * 60_000L, private val max: Int = 200) {
    private val seen = LinkedHashMap<String, Long>()

    /** True the first time [key] is seen in the window, false for a repeat. Main thread only. */
    fun firstTime(key: String, nowMillis: Long): Boolean {
        seen.entries.removeAll { nowMillis - it.value > windowMs }
        if (key in seen) return false
        seen[key] = nowMillis
        while (seen.size > max) seen.remove(seen.keys.first())
        return true
    }
}
