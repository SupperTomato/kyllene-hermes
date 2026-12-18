package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Spoken requests and read-aloud, round 4 (spoken4): one value at the end of [AppSettings] (`spoken4`). Every part is
 * off, or empty, until the user sets it.
 */
@Serializable
data class Spoken4Settings(
    /**
     * Spoken prefixes: a spoken message (a voice chat's turn, or a dictated message sent as dictation left it, never a
     * typed one) that starts with a rule's word loses the word and gets what the rule says (SpokenPrefixes.kt). None
     * until the user adds one.
     */
    val prefixRules: List<Spoken4PrefixRule> = emptyList(),
    /**
     * After you stop what's being said (Skip, Stop), what else waits to be said (a reply read out by itself, a later
     * result, a line the agent asked to say) waits a few seconds, and for the end of what you start saying, at most a
     * minute (StopHold.kt). Changes everyday voice: off until it has run on the phone.
     */
    val stopHold: Boolean = false,
    /**
     * A spoken request that would send, book, buy, delete, post or change something asks for a yes first, on a card and
     * aloud, before it goes to Hermes; a no, or nothing said, sends nothing (GoAheadCheck.kt). Off.
     */
    val goAhead: Boolean = false,
    /** The Listening list's reading speed per bot (its profile; "" the gateway's own), 0.75 to 2; unset, Read aloud's. */
    val listenSpeeds: Map<String, Float> = emptyMap(),
    val queueInsteadOfReading: Boolean = false,
)

/**
 * One spoken prefix: a message said starting with [trigger] (one or more words, case and punctuation aside) loses it,
 * then gets [text] before what's left, switches the chat to [model] (of [provider]; blank, the chat's own provider), and
 * goes to the bot [bot] (its profile name). Blank parts do nothing; a rule with none of them only drops its word.
 */
@Serializable
data class Spoken4PrefixRule(
    val trigger: String,
    val text: String = "",
    val model: String = "",
    val provider: String = "",
    val bot: String = "",
)
