package dev.hermeskotlin.core.wear

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock

/**
 * One utterance starts voice once across the phone and the watch (upstream PR #661, talkwatch4). Both may hear the same
 * wake phrase: whichever asks first within [windowMs] has it. The watch asks through its claim ([watchClaims]); the
 * phone's own wake phrase asks [phoneHeard] before it starts. A watch isn't granted while a voice chat is on (or
 * starting) on the phone.
 */
@OptIn(ExperimentalAtomicApi::class)
class WakeClaims(
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val windowMs: Long = WINDOW_MS,
) {
    private data class Last(val phoneAt: Long? = null, val watchAt: Long? = null)

    private val last = AtomicReference(Last())

    private fun recent(at: Long?, time: Long) = at != null && time - at in 0 until windowMs

    /** The watch heard its phrase: granted unless the phone heard it just now, or its voice is on ([phoneVoiceOn]). */
    fun watchClaims(phoneVoiceOn: Boolean): Boolean {
        if (phoneVoiceOn) return false
        while (true) {
            val was = last.load()
            val time = now()
            if (recent(was.phoneAt, time) || recent(was.watchAt, time)) return false
            if (last.compareAndSet(was, was.copy(watchAt = time))) return true
        }
    }

    /** The phone heard its phrase: it starts unless the watch was granted the same words just now. */
    fun phoneHeard(): Boolean {
        while (true) {
            val was = last.load()
            val time = now()
            if (recent(was.watchAt, time)) return false
            if (last.compareAndSet(was, was.copy(phoneAt = time))) return true
        }
    }

    companion object {
        /** How close together two hearings count as one utterance. */
        const val WINDOW_MS = 5_000L
    }
}

/** The app's one [WakeClaims], shared by the phone's wake phrase and the watch's claims. */
object WakeOneStart {
    val claims = WakeClaims()
}
