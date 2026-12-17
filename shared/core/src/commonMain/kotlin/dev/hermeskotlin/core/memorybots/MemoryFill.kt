package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.config.at
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** One built-in memory file: About you (`USER.md`) or Agent notes (`MEMORY.md`). */
enum class MemoryFile(val fileName: String, val statusKey: String, val limitKey: String, val defaultLimit: Int, val resetTarget: String) {
    User("USER.md", "user", "memory.user_char_limit", 1375, "user"),
    Notes("MEMORY.md", "memory", "memory.memory_char_limit", 2200, "memory"),
}

/**
 * How full one memory file is against its character limit. Hermes counts characters of the entries joined by its
 * separator; the gateway reports the file's size in bytes, which is the same for plain text and a little more for
 * accented or non-Latin text, so the gauge errs towards full.
 */
data class MemoryFill(val file: MemoryFile, val used: Long, val limit: Int) {
    val fraction: Float get() = if (limit <= 0) 0f else (used.toFloat() / limit).coerceIn(0f, 1f)
    val percent: Int get() = (fraction * 100).toInt()
    val left: Long get() = (limit - used).coerceAtLeast(0)
    val nearlyFull: Boolean get() = limit > 0 && used >= limit * NEARLY_FULL
    val full: Boolean get() = limit > 0 && used >= limit

    companion object {
        const val NEARLY_FULL = 0.9

        /** Each file's fill from `GET /api/memory`'s sizes and the profile's config values (`/api/config`). */
        fun of(builtinFiles: Map<String, Long>, config: JsonObject?): List<MemoryFill> = MemoryFile.entries.map { file ->
            val limit = config?.at(file.limitKey)?.let { (it as? JsonPrimitive)?.intOrNull ?: (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }
            MemoryFill(file, builtinFiles[file.statusKey] ?: 0, limit ?: file.defaultLimit)
        }
    }
}

/** The learning switches the Memory page offers, by config key, and what each means when unset (Hermes's defaults). */
enum class LearningSetting(val key: String, val default: Boolean, private val words: Boolean = false) {
    /** Remember things across chats at all (agent notes). */
    Remember("memory.memory_enabled", true),
    /** Keep a profile of the user (About you). */
    AboutYou("memory.user_profile_enabled", true),
    /** Ask before the agent saves a memory (staged writes wait in the list). */
    AskMemory("memory.write_approval", false),
    /** Ask before the agent writes a skill. */
    AskSkills("skills.write_approval", false),
    /** Say in the chat when memory was updated: `off`, `on` or `verbose` (a preview), which counts as on. */
    InChatUpdates("display.memory_notifications", true, words = true),
    ;

    fun isOn(config: JsonObject?): Boolean = config?.at(key)?.asBool() ?: default

    /** The value to write for [on]: a boolean, or `on`/`off` for a setting Hermes keeps as words. */
    fun valueFor(on: Boolean): JsonPrimitive = if (words) JsonPrimitive(if (on) "on" else "off") else JsonPrimitive(on)
}

/** How often the background review looks back over chats to learn from them (`memory.nudge_interval`, in turns; 0 is off). */
object ChatReviews {
    const val KEY = "memory.nudge_interval"
    const val DEFAULT = 10
    val CHOICES = listOf(0, 5, 10, 20)

    fun of(config: JsonObject?): Int =
        (config?.at(KEY) as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: DEFAULT
}

/** The active memory provider (`memory.provider`), empty for the built-in one. */
fun memoryProviderOf(config: JsonObject?): String = (config?.at("memory.provider") as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonElement.asBool(): Boolean? = (this as? JsonPrimitive)?.let { p ->
    p.booleanOrNull ?: when (p.contentOrNull?.trim()?.lowercase()) {
        "true", "on", "yes", "1" -> true
        "false", "off", "no", "0" -> false
        else -> p.longOrNull?.let { it != 0L }
    }
}

/** What a memory tool call in a chat came to, read from its result, for the badge on its row. */
sealed interface MemoryToolOutcome {
    /** Saved; [usage] is the gateway's "45% — 1,000/2,200 chars" when it said. */
    data class Saved(val usage: String?) : MemoryToolOutcome

    /** Staged: it waits for the user as [pendingId]. */
    data class Waiting(val pendingId: String) : MemoryToolOutcome

    /** Refused because the file is full; [usage] as the gateway put it. */
    data class Full(val usage: String?) : MemoryToolOutcome

    /** Refused by a guard: approval declined, a pinned memory, an incognito chat. */
    data class Blocked(val message: String) : MemoryToolOutcome

    companion object {
        /** Null when [result] isn't a memory tool's JSON answer. */
        fun of(toolName: String, result: JsonObject?): MemoryToolOutcome? {
            if (toolName != "memory" || result == null) return null
            fun str(key: String) = (result[key] as? JsonPrimitive)?.contentOrNull
            val success = (result["success"] as? JsonPrimitive)?.booleanOrNull
            val staged = (result["staged"] as? JsonPrimitive)?.booleanOrNull == true
            return when {
                staged && str("pending_id") != null -> Waiting(str("pending_id")!!)
                success == true -> Saved(str("usage"))
                success == false && (str("error").orEmpty().contains("exceed the limit") || str("usage") != null && str("error").orEmpty().contains("chars")) -> Full(str("usage"))
                success == false -> Blocked(str("error").orEmpty())
                else -> null
            }
        }
    }
}
