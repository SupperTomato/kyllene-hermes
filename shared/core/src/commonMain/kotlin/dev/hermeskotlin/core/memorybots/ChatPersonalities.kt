package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.config.at
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One personality a chat can take on (`/personality <name>`): Hermes's own or one from the profile's config. */
data class ChatPersonality(val name: String, val description: String, val custom: Boolean)

/**
 * The personalities the gateway offers, read from the profile's config as Hermes reads them
 * (hermes_cli/personality.py): its built-in ones, then `personalities` and `agent.personalities` (the latter wins on
 * a name clash), each a prompt or `{description, system_prompt, tone, style}`. The descriptions of the built-in
 * ones are this app's own words.
 */
object ChatPersonalities {
    /** Names that mean "no personality". */
    val NEUTRAL = setOf("", "none", "default", "neutral")

    private val BUILTIN = linkedMapOf(
        "helpful" to "Friendly and helpful.",
        "concise" to "Brief and to the point.",
        "technical" to "Detailed and technically precise.",
        "creative" to "Inventive, offers unusual ideas.",
        "teacher" to "Patient, explains with examples.",
        "kawaii" to "Cute and very enthusiastic.",
        "catgirl" to "A playful anime catgirl, nya.",
        "pirate" to "Talks like a ship's captain.",
        "shakespeare" to "Answers in the Bard's manner.",
        "surfer" to "Laid-back surfer talk.",
        "noir" to "A hard-boiled detective's voice.",
        "uwu" to "Soft, cutesy uwu speech.",
        "philosopher" to "Looks for the why behind things.",
        "hype" to "Loud, pumped-up energy.",
    )

    fun of(config: JsonObject?): List<ChatPersonality> {
        val custom = linkedMapOf<String, ChatPersonality>()
        for (path in listOf("personalities", "agent.personalities")) {
            val block = config?.at(path) as? JsonObject ?: continue
            for ((rawName, value) in block) {
                val name = rawName.trim().lowercase()
                if (name in NEUTRAL) continue
                custom[name] = ChatPersonality(name, describe(value), custom = true)
            }
        }
        val builtins = BUILTIN.filterKeys { it !in custom }.map { (name, words) -> ChatPersonality(name, words, custom = false) }
        return builtins + custom.values
    }

    /** The profile's default personality (`display.personality`), empty when none. */
    fun current(config: JsonObject?): String =
        (config?.at("display.personality") as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()?.takeIf { it !in NEUTRAL }.orEmpty()

    /** The command that puts [name] on the chat, or takes any off for an empty name. */
    fun command(name: String): Pair<String, String> = "personality" to name.trim().ifEmpty { "none" }

    /** A one-line preview: the description, else the start of the prompt (Hermes's describe_personality). */
    private fun describe(value: JsonElement): String {
        val text = when (value) {
            is JsonObject -> (value["description"] as? JsonPrimitive)?.contentOrNull ?: (value["system_prompt"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(" ")
            is JsonPrimitive -> value.contentOrNull.orEmpty()
        }
        val line = text.replace('\n', ' ').trim()
        return if (line.length > 90) line.take(90).trimEnd() + "…" else line
    }
}
