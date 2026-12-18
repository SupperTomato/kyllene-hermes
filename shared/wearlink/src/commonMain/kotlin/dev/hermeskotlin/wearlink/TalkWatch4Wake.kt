package dev.hermeskotlin.wearlink

import kotlinx.serialization.Serializable

/*
 * The wake phrase on the watch (upstream PR #661, talkwatch4). The phone sets it (Settings › Voice › Wake phrase on the
 * watch, off by default) and sends its phrases with its status ([PhoneStatus.wake]); the watch listens with its own
 * on-device recognizer only, in a short window when Luna comes to the front or the screen turns on over it, and (a
 * second opt-in on the watch) out of view, in the same window at screen-on. A phrase heard there asks the phone first
 * ([WakeClaim]) so one utterance starts voice once across the two. All new: an older phone sends no settings and
 * answers no claim, and the watch then doesn't listen.
 */

/** The wake phrase's Data Layer paths, under [WearPaths.PREFIX]. */
object WatchWakePaths {
    /** Watch → phone: the watch heard its wake phrase and asks to start ([WakeClaim]). */
    const val CLAIM = "/luna/tw4/wake/claim"

    /** Phone → watch: the answer to a [WakeClaim] ([WakeGrant]). */
    const val GRANT = "/luna/tw4/wake/grant"
}

/** The watch's wake phrase as the phone sets it: [on] or off, and the [phrases] listened for (the phone's own). */
@Serializable
data class WatchWakeSettings(val on: Boolean = false, val phrases: List<String> = emptyList())

/** The watch heard its wake phrase ([id] names this hearing); [background]: with Luna out of view on the watch. */
@Serializable
data class WakeClaim(val id: String, val background: Boolean = false)

/** The phone's answer to wake claim [id]: [granted], or not (it heard the phrase itself, or its own voice is on). */
@Serializable
data class WakeGrant(val id: String, val granted: Boolean)

/**
 * How what a recognizer heard is matched against the wake phrases, on the watch as the phone matches them
 * (ui WakePhrases): a phrase at the start of what was said, after at most [LEAD] letters of greeting ("hey", "ok"),
 * case, accents, spaces and punctuation aside. A phrase later in a sentence doesn't count.
 */
object WatchWakeWords {
    const val LEAD = 8

    fun heard(said: String, phrases: List<String>): Boolean {
        val heard = normalize(said)
        if (heard.isEmpty()) return false
        return phrases.any { phrase ->
            val wanted = normalize(phrase)
            wanted.isNotEmpty() && heard.indexOf(wanted) in 0..LEAD
        }
    }

    /** Lower case, accents off, only letters and digits left. */
    fun normalize(text: String): String = buildString {
        for (c in text.lowercase()) {
            val plain = ACCENTS[c] ?: c
            if (plain.isLetterOrDigit()) append(plain)
        }
    }

    private val ACCENTS: Map<Char, Char> = buildMap {
        "àáâãäåā".forEach { put(it, 'a') }
        "çćč".forEach { put(it, 'c') }
        "èéêëēė".forEach { put(it, 'e') }
        "ìíîïī".forEach { put(it, 'i') }
        "ñń".forEach { put(it, 'n') }
        "òóôõöøōő".forEach { put(it, 'o') }
        "ùúûüūű".forEach { put(it, 'u') }
        "ýÿ".forEach { put(it, 'y') }
        "śš".forEach { put(it, 's') }
        "źżž".forEach { put(it, 'z') }
    }
}
