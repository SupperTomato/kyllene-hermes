package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings

/*
 * The wake phrase's round-3 extras (hands-free listening): the renderings the phone's recognizer makes of how this
 * user says the phrase (R3-21-2, after jinsu133/hermes-phone-assistant's WakeTrainer, MIT), heard alongside the typed
 * phrases.
 */

/** What one teaching listen came to. */
sealed interface WakeTaught {
    /** Nothing was heard. */
    data object Nothing : WakeTaught

    /** The phrase was already heard as it was said: nothing to add. [heard] is what the recognizer wrote. */
    data class Already(val heard: String) : WakeTaught

    /** A new rendering, kept: [learned] is the whole list now. */
    data class Learned(val heard: String, val learned: List<String>) : WakeTaught
}

object WakeListening3Phrases {
    /** At most this many learned renderings are kept; the oldest goes first. */
    const val MAX_LEARNED = 8

    /** How many times the setup asks for the phrase. */
    const val TEACH_TIMES = 3

    /** How long one teaching listen waits for the phrase. */
    const val TEACH_WINDOW_MS = 6_000L

    /** The phrases the wake phrase listens for: the typed ones, then what it learnt of how they're said. */
    fun all(settings: AppSettings): List<String> =
        (WakePhrases.parse(settings.wakePhrases) + settings.wakeListening3.wakeLearned)
            .filter { WakePhrases.normalize(it).isNotEmpty() }
            .distinctBy { WakePhrases.normalize(it) }

    /** The resume phrases while the resume phrase is on; none otherwise. */
    fun resume(settings: AppSettings): List<String> =
        if (settings.wakeListening3.wakeResume) WakePhrases.parse(settings.wakeListening3.wakeResumePhrases) else emptyList()

    /**
     * Whether [heard] (what the wake listen matched) was a resume phrase. Asked first: "resume Hermes" also holds
     * "Hermes" near its start, which the plain wake phrase would take.
     */
    fun isResume(heard: String, resume: List<String>): Boolean = resume.isNotEmpty() && WakePhrases.heard(heard, resume)

    /**
     * What a teaching listen that heard [heard] adds to [learned], given the [phrases] already listened for: nothing when
     * nothing was heard or it's already matched; otherwise the recognizer's words, trimmed, kept as one more phrase.
     */
    fun teach(heard: String, phrases: List<String>, learned: List<String>): WakeTaught {
        val words = heard.trim().take(WakePhrases.MAX_PHRASE_CHARS).trim()
        if (WakePhrases.normalize(words).isEmpty()) return WakeTaught.Nothing
        if (WakePhrases.heard(words, phrases + learned)) return WakeTaught.Already(words)
        val kept = (learned.filterNot { WakePhrases.normalize(it) == WakePhrases.normalize(words) } + words).takeLast(MAX_LEARNED)
        return WakeTaught.Learned(words, kept)
    }
}
