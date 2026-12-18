package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.Spoken4PrefixRule

/*
 * Spoken prefixes (R4-1-7): a first word that routes a voice message. Reimplemented from what redde's VoiceRouting
 * does (goosehouse-llc/redde @35eafad, FSL-1.1-MIT, no code copied): ordered rules over a finished spoken transcript,
 * never a typed one; the first rule whose word the message starts with wins, the word goes, and the rule's text,
 * model and bot apply.
 */

/** What a spoken message becomes under [rule]: [text] to send (its word gone, the rule's text before it). */
data class Spoken4Routed(val rule: Spoken4PrefixRule, val text: String) {
    /** The model to switch to, or null. */
    val model: String? get() = rule.model.trim().ifEmpty { null }

    /** Its provider; null, the chat's own. */
    val provider: String? get() = rule.provider.trim().ifEmpty { null }

    /** The bot (profile) it goes to, or null. */
    val bot: String? get() = rule.bot.trim().ifEmpty { null }
}

/**
 * The first of [rules] whose word [said] starts with, and what it makes of it; null when none does (send it as said).
 * "Home, turn off the lights" under a rule "home" is "turn off the lights". A word must end where the rule's does
 * ("homework" isn't "home"); case, punctuation and the spaces or hyphens a recognizer puts inside a word don't count.
 * A rule whose word is all that was said still applies, leaving only its own text.
 */
fun spoken4Route(said: String, rules: List<Spoken4PrefixRule>): Spoken4Routed? {
    val text = said.trim()
    if (text.isEmpty()) return null
    for (rule in rules) {
        val rest = spoken4AfterTrigger(text, rule.trigger) ?: continue
        val left = rest.trimStart(*SPOKEN4_JOINERS).trim()
        val prefix = rule.text.trim()
        val out = when {
            prefix.isEmpty() -> left
            left.isEmpty() -> prefix
            else -> "$prefix $left"
        }
        return Spoken4Routed(rule, out)
    }
    return null
}

/** What follows [trigger] at the start of [text], or null when it doesn't start with it. */
internal fun spoken4AfterTrigger(text: String, trigger: String): String? {
    val wanted = trigger.lowercase().filter { it.isLetterOrDigit() }
    if (wanted.isEmpty()) return null
    var i = 0
    // Leading punctuation a recognizer may write ("¿", quotes).
    while (i < text.length && !text[i].isLetterOrDigit()) i++
    var matched = 0
    while (i < text.length && matched < wanted.length) {
        val c = text[i].lowercaseChar()
        when {
            c == wanted[matched] -> matched++
            !c.isLetterOrDigit() -> if (matched == 0) return null
            else -> return null
        }
        i++
    }
    if (matched < wanted.length) return null
    val rest = text.substring(i)
    // A Latin word followed straight on by more letters is another word ("homework").
    val last = wanted.last()
    if (last.isLatinWordChar() && rest.firstOrNull()?.isLatinWordChar() == true) return null
    return rest
}

private fun Char.isLatinWordChar() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this in '\u00C0'..'\u024F'

/** What goes between the word and the rest: "Home, …", "Quick: …", "Home - …". */
private val SPOKEN4_JOINERS = charArrayOf(',', '.', ':', ';', '!', '?', '-', '–', '—', '，', '。', '：', '；', '！', '？', '、', ' ')
