package dev.hermeskotlin.core.composer3

import kotlinx.serialization.Serializable

/**
 * A prompt kept on this device to put in the composer, or send, with a tap: [label] names it, [text] is what goes.
 * Sent alone, [trigger] (a short phrase, typed or said) goes out as [text] instead, when Settings allows it. [sendNow]
 * sends it at once from the list instead of putting it in the composer; [pinned] shows it as a chip on an empty chat.
 */
@Serializable
data class Composer3SavedPrompt(
    val id: String,
    val label: String,
    val text: String,
    val trigger: String = "",
    val sendNow: Boolean = false,
    val pinned: Boolean = false,
)

/**
 * How a message from the composer goes: [Agent] as it always has, [Plan] as Hermes's `/plan` (a plan written down,
 * nothing changed), [Ask] wrapped in a read-only instruction.
 */
@Serializable
enum class Composer3Mode { Agent, Plan, Ask }

/**
 * One chat's own display settings, over the app's: null follows Settings. Kept on this device, for the 200 chats
 * changed last.
 */
@Serializable
data class Composer3ChatDisplay(
    val showReasoning: Boolean? = null,
    val showToolActivity: Boolean? = null,
    val showUsage: Boolean? = null,
    val showTimestamps: Boolean? = null,
    val showLinkPreviews: Boolean? = null,
    val wrapCode: Boolean? = null,
    /** This chat's text size, times the app's (Settings › Text size); null follows the app (composer4, Composer4TextSize.kt). */
    val textScale: Float? = null,
) {
    val isEmpty: Boolean
        get() = showReasoning == null && showToolActivity == null && showUsage == null && showTimestamps == null &&
            showLinkPreviews == null && wrapCode == null && textScale == null
}

/**
 * The composer and message actions of round 3 (composer3): scheduling from what's typed, saved prompts, modes,
 * per-chat display, slash ranking, swipe to quote and watcher suggestions.
 */
@Serializable
data class Composer3Settings(
    /** A message that reads as a reminder or schedule ("remind me at 6 to…") offers to schedule it. Nothing is made unasked. */
    val scheduleDetect: Boolean = true,
    /** The saved prompts, in the order they're listed. Starts with a few ready-made ones. */
    val savedPrompts: List<Composer3SavedPrompt> = COMPOSER3_BUILT_IN_PROMPTS,
    /** A message that is exactly a saved prompt's trigger phrase goes out as that prompt. */
    val spokenTriggers: Boolean = true,
    /** Each chat's mode other than Agent, by [composer3ChatKey]. */
    val modes: Map<String, Composer3Mode> = emptyMap(),
    /** Each chat's display overrides, by [composer3ChatKey]. */
    val displayOverrides: Map<String, Composer3ChatDisplay> = emptyMap(),
    /** The `/` list starts with the commands used most here. */
    val rankSlash: Boolean = true,
    /** How often each command was run from here, by [composer3SlashKey]. */
    val slashUses: Map<String, Int> = emptyMap(),
    /** On a phone, swiping a message to the right quotes it in the composer. */
    val swipeToQuote: Boolean = true,
    /** Asking again what was asked before in the chat offers to make it a watcher. */
    val suggestWatchers: Boolean = true,
)

/** How many chats keep a mode or display overrides, and how many commands keep a count. */
const val COMPOSER3_MAX_CHATS = 200
const val COMPOSER3_MAX_SLASH = 300
const val COMPOSER3_MAX_PROMPTS = 200
const val COMPOSER3_MAX_PROMPT_CHARS = 8_000

/** A chat's key for its mode and display: its gateway, profile and stored session ([NEW_CHAT] before it has one). */
fun composer3ChatKey(gateway: String, profile: String?, sessionId: String?): String =
    "$gateway|${profile.orEmpty()}|${sessionId ?: COMPOSER3_NEW_CHAT}"

const val COMPOSER3_NEW_CHAT = "new"

/** A command's key for its count: per profile, as the commands differ between profiles. */
fun composer3SlashKey(profile: String?, name: String): String = "${profile.orEmpty()}|${name.removePrefix("/").lowercase()}"

/** [map] with [key] set to [value] (null removes it), newest last, holding at most [max] entries. */
internal fun <V> cappedPut(map: Map<String, V>, key: String, value: V?, max: Int): Map<String, V> {
    val next = LinkedHashMap(map)
    next.remove(key)
    if (value != null) next[key] = value
    while (next.size > max) next.remove(next.keys.first())
    return next
}

fun Composer3Settings.modeFor(key: String): Composer3Mode = modes[key] ?: Composer3Mode.Agent

fun Composer3Settings.withMode(key: String, mode: Composer3Mode): Composer3Settings =
    copy(modes = cappedPut(modes, key, mode.takeIf { it != Composer3Mode.Agent }, COMPOSER3_MAX_CHATS))

/** A new chat's mode carried to the stored session it became, so it stays with that chat. */
fun Composer3Settings.withModeMoved(from: String, to: String): Composer3Settings {
    val mode = modes[from] ?: return this
    return copy(modes = cappedPut(cappedPut(modes, from, null, COMPOSER3_MAX_CHATS), to, mode, COMPOSER3_MAX_CHATS))
}

fun Composer3Settings.displayFor(key: String): Composer3ChatDisplay = displayOverrides[key] ?: Composer3ChatDisplay()

fun Composer3Settings.withDisplay(key: String, display: Composer3ChatDisplay): Composer3Settings =
    copy(displayOverrides = cappedPut(displayOverrides, key, display.takeUnless { it.isEmpty }, COMPOSER3_MAX_CHATS))

/** One more use of command [name] on [profile]. */
fun Composer3Settings.withSlashUse(profile: String?, name: String): Composer3Settings {
    if (name.isBlank()) return this
    val key = composer3SlashKey(profile, name)
    return copy(slashUses = cappedPut(slashUses, key, (slashUses[key] ?: 0) + 1, COMPOSER3_MAX_SLASH))
}

fun Composer3Settings.slashUseCount(profile: String?, name: String): Int = slashUses[composer3SlashKey(profile, name)] ?: 0

/** The saved prompt whose trigger phrase [text] is, as said or typed (case, punctuation and spacing aside). */
fun Composer3Settings.triggered(text: String): Composer3SavedPrompt? {
    if (!spokenTriggers) return null
    val said = normalizePhrase(text)
    if (said.isEmpty()) return null
    return savedPrompts.firstOrNull { it.trigger.isNotBlank() && normalizePhrase(it.trigger) == said && it.text.isNotBlank() }
}

/** [text] lower-cased, with punctuation dropped and spaces collapsed, for matching spoken phrases. */
fun normalizePhrase(text: String): String =
    text.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

/** [prompt] added or, by its id, replaced; at most [COMPOSER3_MAX_PROMPTS], each cut to [COMPOSER3_MAX_PROMPT_CHARS]. */
fun Composer3Settings.withPrompt(prompt: Composer3SavedPrompt): Composer3Settings {
    val clean = prompt.copy(label = prompt.label.trim().take(80), text = prompt.text.take(COMPOSER3_MAX_PROMPT_CHARS), trigger = prompt.trigger.trim().take(80))
    val at = savedPrompts.indexOfFirst { it.id == clean.id }
    val next = if (at >= 0) savedPrompts.toMutableList().also { it[at] = clean } else savedPrompts + clean
    return copy(savedPrompts = next.take(COMPOSER3_MAX_PROMPTS))
}

fun Composer3Settings.withoutPrompt(id: String): Composer3Settings = copy(savedPrompts = savedPrompts.filterNot { it.id == id })

/** Prompt [id] moved one place up ([by] -1) or down (+1). */
fun Composer3Settings.withPromptMoved(id: String, by: Int): Composer3Settings {
    val at = savedPrompts.indexOfFirst { it.id == id }
    val to = at + by
    if (at < 0 || to !in savedPrompts.indices) return this
    val next = savedPrompts.toMutableList()
    next.add(to, next.removeAt(at))
    return copy(savedPrompts = next)
}

/** The ready-made prompts back, after the user's own, without repeating one still there. */
fun Composer3Settings.withBuiltInsRestored(): Composer3Settings =
    copy(savedPrompts = (savedPrompts + COMPOSER3_BUILT_IN_PROMPTS.filter { b -> savedPrompts.none { it.id == b.id } }).take(COMPOSER3_MAX_PROMPTS))

/** Saved prompts whose label, text or trigger hold every word of [query]. */
fun List<Composer3SavedPrompt>.matching(query: String): List<Composer3SavedPrompt> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return this
    return filter { p -> val hay = "${p.label} ${p.text} ${p.trigger}".lowercase(); words.all { it in hay } }
}

/**
 * The ready-made prompts: a few everyday asks and the round-3 sources' host and delegation templates (hermes-mobile
 * companion's host checks, a structured coding brief), all editable.
 */
val COMPOSER3_BUILT_IN_PROMPTS: List<Composer3SavedPrompt> = listOf(
    Composer3SavedPrompt("builtin-summarize", "Summarize", "Summarize this conversation so far in a few short bullet points."),
    Composer3SavedPrompt("builtin-next", "Next actions", "What are the next actions from here? List them in order, each with who does it."),
    Composer3SavedPrompt(
        "builtin-health", "Host health",
        "Check this machine's health: uptime, load, memory, disk use per filesystem and any failed systemd units. " +
            "Read only: don't change anything. Report what needs attention first.",
    ),
    Composer3SavedPrompt(
        "builtin-errors", "Recent gateway errors",
        "Look through the Hermes gateway's recent logs for errors and warnings. Group them, say how often each happened " +
            "and which ones matter. Read only.",
    ),
    Composer3SavedPrompt(
        "builtin-disk", "Disk cleanup targets",
        "Find the biggest folders and files that could be cleaned up on this machine (caches, old logs, build outputs). " +
            "List them with sizes. Don't delete anything.",
    ),
    Composer3SavedPrompt(
        "builtin-brief", "Coding task brief",
        "Goal: \nScope (files or folders): \nDon't touch: \nHow to verify: \nReport back with: what changed, the test results, anything left open.",
    ),
)
