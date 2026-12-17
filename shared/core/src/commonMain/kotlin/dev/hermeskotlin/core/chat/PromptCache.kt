package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.JsonObject
import kotlin.math.max

/*
 * Whether the open chat's provider prompt cache is still warm, as Hermes's CLI, TUI and Desktop status bars show it
 * ("Cache live · 4m" / "Cache cold"). While it's live the next message reuses the cached prompt, so it costs less and
 * starts faster. Hermes works the deadline out (`agent/prompt_cache_clock.py`, after v0.23.5) and sends it as epoch
 * seconds; each client judges it on its own clock. A model switch, a compaction or `/new` sends 0: cold at once.
 * Older gateways never send it, and then nothing is shown: never a guess.
 */

/** What one frame says about the deadline: a new one, unknown now, or nothing. */
internal sealed interface PromptCacheReading {
    data class Until(val epochSeconds: Double) : PromptCacheReading

    data object Unknown : PromptCacheReading

    data object Unchanged : PromptCacheReading
}

/**
 * Reads a `session.usage` or `message.complete` payload, or a `session.info` / resume `info` (each may carry a `usage`
 * view). The top-level `prompt_cache_warm_until` (the session-usage frame's own key) wins; else `usage.cache_warm_until`.
 * Hermes sends the deadline only while the window is known, so a complete usage view (one with `calls`) without it
 * means the window is unknown now, and a partial frame changes nothing: Hermes's own `mergeUsage` rule.
 */
internal fun promptCacheReading(frame: JsonObject?): PromptCacheReading {
    frame.double("prompt_cache_warm_until")?.takeIf { it.isFinite() }?.let { return PromptCacheReading.Until(max(0.0, it)) }
    val usage = frame?.get("usage") as? JsonObject ?: return PromptCacheReading.Unchanged
    usage.double("cache_warm_until")?.takeIf { it.isFinite() }?.let { return PromptCacheReading.Until(max(0.0, it)) }
    return if ("calls" in usage) PromptCacheReading.Unknown else PromptCacheReading.Unchanged
}

internal fun ChatState.withPromptCache(reading: PromptCacheReading): ChatState = when (reading) {
    is PromptCacheReading.Until -> if (promptCacheWarmUntil == reading.epochSeconds) this else copy(promptCacheWarmUntil = reading.epochSeconds)
    PromptCacheReading.Unknown -> if (promptCacheWarmUntil == null) this else copy(promptCacheWarmUntil = null)
    PromptCacheReading.Unchanged -> this
}

/** The events whose payload can move the deadline; `session.info` goes through [withInfo]. */
internal fun ChatState.withPromptCacheEvent(type: String, payload: JsonObject?): ChatState = when (type) {
    "session.usage", "message.complete" -> withPromptCache(promptCacheReading(payload))
    else -> this
}

/** The prompt cache as a pill shows it at [nowSeconds]: live with whole minutes left, or cold; null while unknown. */
sealed interface PromptCacheStatus {
    /** Warm: [minutesLeft] whole minutes to go, 0 in the last one ("under a minute"). */
    data class Live(val minutesLeft: Long, val coldAt: Double) : PromptCacheStatus

    data object Cold : PromptCacheStatus

    companion object {
        fun at(warmUntil: Double?, nowSeconds: Double): PromptCacheStatus? {
            if (warmUntil == null || !warmUntil.isFinite()) return null
            if (nowSeconds >= warmUntil) return Cold
            // Clamped so a deadline far off can't overflow.
            val remaining = (warmUntil - nowSeconds).coerceAtMost(365.0 * 86_400).toLong()
            return Live(remaining / 60, warmUntil)
        }
    }
}
