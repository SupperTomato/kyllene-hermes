package dev.hermeskotlin.core.voice

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.TimeSource

/**
 * Quiet after a stop (R4-1-19). Once the user has stopped what was being said, what waits to be said (a reply read out
 * by itself, a later result, a line the agent asked to say) waits [HOLD_MS] from the stop, and from the end of each
 * turn of theirs that began before the hold ran out: room for what they stopped it to say. Never past [CAP_MS] from the
 * stop, so a talkative stretch still hears it.
 *
 * Ported from cockpit radio's StopHold (beejsbj/radio @03b79c3, Apache-2.0, app/call/.../StopHold.kt), unchanged in
 * what it decides; times are any monotonic milliseconds.
 */
internal data class StopHold(
    val until: Long = Long.MIN_VALUE,
    val cap: Long = Long.MIN_VALUE,
    val talkingSince: Long? = null,
) {
    fun stopped(at: Long) = copy(until = at + HOLD_MS, cap = at + CAP_MS)

    fun talking(at: Long) = if (talkingSince == null) copy(talkingSince = at) else this

    fun doneTalking(at: Long): StopHold {
        val began = talkingSince ?: return this
        val end = if (began < until) maxOf(until, at + HOLD_MS).coerceAtMost(cap) else until
        return copy(until = end, talkingSince = null)
    }

    fun holding(at: Long) = at < until || (talkingSince?.let { it < until } == true && at < cap)

    companion object {
        const val HOLD_MS = 10_000L
        const val CAP_MS = 60_000L
    }
}

/**
 * The app's one [StopHold], since a stop on one screen quiets what another would say: the voice controllers tell it
 * of stops and of the user's turns, and what's queued waits on [awaitClear] before it plays. Only where Settings ›
 * Voice › Pause after you stop playback is on; the callers check that.
 */
object StopHolds {
    private val state = MutableStateFlow(StopHold())
    private val origin = TimeSource.Monotonic.markNow()
    private fun now() = origin.elapsedNow().inWholeMilliseconds

    fun stopped() {
        val at = now()
        state.update { it.stopped(at) }
    }

    /** The recorder can report speech from its own thread. */
    fun talking() {
        val at = now()
        state.update { it.talking(at) }
    }

    fun doneTalking() {
        val at = now()
        state.update { it.doneTalking(at) }
    }

    fun holding() = state.value.holding(now())

    suspend fun awaitClear() {
        while (holding()) delay(150L)
    }
}
