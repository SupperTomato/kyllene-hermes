package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.WAKE_PHRASES_DEFAULT
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.DeviceDictationUnavailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The wake phrase: say one of a few words ("Hermes") and the normal voice action starts, hands-free. Heard by the
 * device's own speech recognizer (on-device where the phone has it), in the dictation language picked in Settings, in a
 * short window when the app comes on screen and, opted in, in the background while the screen is on. Nothing heard is
 * sent anywhere: the recognizer's words are only matched here. Off by default.
 */

/** The phrases as typed in Settings, and how what the recognizer heard is matched against them. */
object WakePhrases {
    /** What Settings starts with ([WAKE_PHRASES_DEFAULT]). */
    const val DEFAULT = WAKE_PHRASES_DEFAULT

    const val MAX_PHRASES = 8
    const val MAX_PHRASE_CHARS = 40

    /**
     * How far into what was heard a phrase may start, in letters with spaces and punctuation taken out: room for a
     * greeting first ("hey", "ok", "嘿") but not for a phrase said in passing mid-sentence.
     */
    const val LEAD = 8

    /** [typed] as phrases: split on commas (and the CJK ones) or new lines, trimmed, repeats and empty ones dropped. */
    fun parse(typed: String): List<String> = typed.split(',', '，', '、', ';', '；', '\n')
        .map { it.trim().take(MAX_PHRASE_CHARS) }
        .filter { normalize(it).isNotEmpty() }
        .distinctBy { normalize(it) }
        .take(MAX_PHRASES)

    /**
     * Whether [said] starts with one of [phrases] (after at most [LEAD] letters of greeting). Case, accents, spaces and
     * punctuation aside, so a recognizer's "Her mes", "Hermès" or "hermes," still counts, in any script.
     */
    fun heard(said: String, phrases: List<String>): Boolean {
        val heard = normalize(said)
        if (heard.isEmpty()) return false
        return phrases.any { phrase ->
            val wanted = normalize(phrase)
            wanted.isNotEmpty() && heard.indexOf(wanted).let { it in 0..LEAD }
        }
    }

    /** Lower case, accents off, and only letters and digits left. */
    internal fun normalize(text: String): String = buildString {
        for (c in text.lowercase()) {
            val plain = ACCENTS[c] ?: c
            if (plain.isLetterOrDigit()) append(plain)
        }
    }

    private val ACCENTS: Map<Char, Char> = buildMap {
        "àáâãäåā" .forEach { put(it, 'a') }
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

/** How one listen for the wake phrase ended. */
enum class WakeListen {
    /** A phrase was heard: start the voice action. */
    Heard,

    /** The window passed, or the speaker said something else. */
    NotHeard,

    /** Something else took the microphone (a call, dictation), so the listen let go. */
    Yielded,

    /** No recognizer on this device can listen (none has the language, or there is none). */
    Unavailable,

    /** The recognizer failed (the microphone was busy, the service dropped): worth another go later. */
    Failed,
}

/**
 * Who else wants the microphone: the app's own dictation and voice chats [claim] it, and a wake listen under way lets
 * go at once ([WakePhraseListener]), so the two recognizers don't fight over it.
 */
object WakePhraseMic {
    private val _claims = MutableStateFlow(0)

    /** Counts claims; each new one ends a wake listen. */
    val claims: StateFlow<Int> = _claims.asStateFlow()

    fun claim() = _claims.update { it + 1 }
}

/**
 * Listens for the wake phrase with [dictation] (its own recognizer, not the one dictation uses), matching the words as
 * they come so a phrase starts the action without waiting for the speaker to finish.
 */
class WakePhraseListener(private val dictation: DeviceDictation) {
    /** What the last listen that heard a phrase heard, so the caller can tell which phrase it was. */
    @kotlin.concurrent.Volatile var lastWords: String = ""
        private set

    /**
     * One listen, at most [windowMs] long, for [phrases] in [language] (null: the phone's language). Lets go as soon as
     * [busy] says the microphone is wanted elsewhere, checked every [checkMs], or the microphone is [WakePhraseMic]
     * claimed.
     */
    suspend fun listen(
        phrases: List<String>,
        language: String?,
        windowMs: Long,
        busy: () -> Boolean = { false },
        checkMs: Long = CHECK_MS,
    ): WakeListen {
        if (phrases.isEmpty()) return WakeListen.NotHeard
        if (busy()) return WakeListen.Yielded
        val heard = MutableStateFlow(false)
        return coroutineScope {
            val listening = async {
                try {
                    withTimeoutOrNull(windowMs) {
                        val said = dictation.listen(language, onPartial = { words ->
                            if (!heard.value && WakePhrases.heard(words, phrases)) {
                                heard.value = true
                                lastWords = words
                                // Heard: what comes after it isn't the wake listen's to hear.
                                dictation.finish()
                            }
                        })
                        if (!heard.value && WakePhrases.heard(said, phrases)) {
                            heard.value = true
                            lastWords = said
                        }
                    }
                    if (heard.value) WakeListen.Heard else WakeListen.NotHeard
                } catch (e: CancellationException) {
                    throw e
                } catch (_: DeviceDictationUnavailable) {
                    WakeListen.Unavailable
                } catch (_: Exception) {
                    if (heard.value) WakeListen.Heard else WakeListen.Failed
                }
            }
            val claimed = WakePhraseMic.claims.value
            val watch = launch {
                while (true) {
                    if (busy() || WakePhraseMic.claims.value != claimed) break
                    withTimeoutOrNull(checkMs) { WakePhraseMic.claims.drop(1).first() }
                }
                listening.cancel()
            }
            val result = try {
                listening.await()
            } catch (e: CancellationException) {
                // The listen was let go for someone else; this coroutine itself goes on.
                if (!listening.isCancelled) throw e
                WakeListen.Yielded
            }
            watch.cancel()
            result
        }
    }

    /**
     * Listens again and again while [keepOn] says so, calling [onHeard] for each phrase heard. A failing recognizer is
     * given longer and longer rests (up to [MAX_BACKOFF_MS]); without one that can listen at all, it stops. While
     * [busy], it waits. [pause] rests between listens, so a recognizer that ends at once can't spin.
     */
    suspend fun watch(
        phrases: List<String>,
        language: String?,
        keepOn: () -> Boolean,
        busy: () -> Boolean,
        onHeard: suspend () -> Unit,
        windowMs: Long = STANDBY_WINDOW_MS,
        pause: Long = PAUSE_MS,
    ): WakeListen {
        var backoff = FIRST_BACKOFF_MS
        while (keepOn()) {
            if (busy()) {
                delay(BUSY_WAIT_MS)
                continue
            }
            when (val result = listen(phrases, language, windowMs, busy)) {
                WakeListen.Heard -> {
                    backoff = FIRST_BACKOFF_MS
                    onHeard()
                    // The voice action has the microphone now; the next listen waits for it to be over.
                    delay(HEARD_COOLDOWN_MS)
                }
                WakeListen.Unavailable -> return result
                WakeListen.Failed -> {
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
                }
                WakeListen.Yielded -> delay(BUSY_WAIT_MS)
                WakeListen.NotHeard -> {
                    backoff = FIRST_BACKOFF_MS
                    delay(pause)
                }
            }
        }
        return WakeListen.NotHeard
    }

    companion object {
        /** The window after the app comes on screen (or the screen turns on with it showing). */
        const val SCREEN_WINDOW_MS = 8_000L

        /** One background listen; the recognizer is started again after it. */
        const val STANDBY_WINDOW_MS = 60_000L

        const val CHECK_MS = 300L
        const val PAUSE_MS = 400L
        const val BUSY_WAIT_MS = 2_000L
        const val HEARD_COOLDOWN_MS = 10_000L
        const val FIRST_BACKOFF_MS = 2_000L
        const val MAX_BACKOFF_MS = 60_000L
    }
}
