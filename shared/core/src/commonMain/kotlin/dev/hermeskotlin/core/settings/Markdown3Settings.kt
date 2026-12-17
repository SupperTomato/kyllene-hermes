package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * How replies are drawn (round 3, reply text rendering), kept together in [AppSettings.markdown3] so they take one field
 * there. The plain fixes (nested fences, OpenAI citation markers, footnotes, table copy) need no switch; what changes how
 * every reply looks or how fast its text appears is off until the user turns it on.
 */
@Serializable
data class Markdown3Settings(
    /** Streamed reply text flows in at an even pace instead of a chunk at a time; [Markdown3RevealSpeed.Off] shows it as it lands. */
    val revealSpeed: Markdown3RevealSpeed = Markdown3RevealSpeed.Off,
    /** GFM footnotes (`text[^1]` with `[^1]: [Title](url)` at the end) show as source chips that open a Sources list. */
    val footnoteChips: Boolean = true,
    /** Under a finished reply: how sure it sounds, how many sources it gave, whether it used memory, which tools ran. */
    val replyChips: Boolean = false,
    /** `[[Note]]` in a reply opens the note in Obsidian on a tap. */
    val obsidianLinks: Boolean = true,
    /** The Obsidian vault `[[Note]]` links open in; blank: Obsidian's current vault. */
    val obsidianVault: String = "",
    /** The user's own rules turning plain identifiers in replies (`owner/repo#123`, `ENG-42`) into links. Display only. */
    val autoLinkRules: List<Markdown3LinkRule> = emptyList(),
    /** The user's own messages are drawn as Markdown, and the composer styles Markdown as it's typed. Looks only. */
    val markdownInPrompts: Boolean = false,
)

/** How fast streamed reply text is let out. Whatever the speed, text that arrived never waits longer than [maxHoldMs]. */
@Serializable
enum class Markdown3RevealSpeed(val minCharsPerSecond: Float, val maxHoldMs: Long) {
    Off(0f, 0L),
    Slow(30f, 1_500L),
    Standard(60f, 1_000L),
    Fast(120f, 500L),
}

/**
 * One auto-link rule: each match of [pattern] (a regular expression) in a reply's prose becomes a link to [url], where
 * `$0` is the whole match and `$1`… its groups. Only `https://` targets are used, so a rule can't make a link that
 * sends anything anywhere but a web page the user taps.
 */
@Serializable
data class Markdown3LinkRule(val pattern: String, val url: String)
