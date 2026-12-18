package dev.hermeskotlin.core.voice

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * When the reply's output is primed with silence ([OutputPriming]): [begin] when a reply is on its way, [firstAudio]
 * as its first real audio is about to play, [end] when the turn is over without one. At most one silence plays at a
 * time; one that has played [maxMs] stops by itself, so a reply that never comes doesn't hold the stream open.
 *
 * The timing is this class's; the silence itself is [openSilence]'s (an AudioTrack on Android, AndroidOutputPrimer).
 * Whether Samsung then moves the process to the big cores can only be measured on the phone. Adapted from radio's
 * OutputPrimer (https://github.com/beejsbj/radio @03b79c3, Apache-2.0).
 */
class ReplyOutputPrimer(
    private val openSilence: () -> PrimingSilence?,
    /** Runs the backstop after a delay; returns what cancels it. */
    private val schedule: (Long, () -> Unit) -> (() -> Unit) = ::scheduleOnReaper,
    private val maxMs: Long = MAX_PRIME_MS,
) {
    private val lock = Any()
    private var silence: PrimingSilence? = null
    private var cancelBackstop: (() -> Unit)? = null
    private var generation = 0L

    /** How many silences were started: what the tests and the log count. */
    @Volatile var started: Int = 0
        private set

    /** A silence is playing now. */
    val priming: Boolean get() = synchronized(lock) { silence != null }

    /** A reply is on its way: the silence starts, unless one plays already. False where none could start. */
    fun begin(): Boolean {
        synchronized(lock) {
            if (silence != null) return true
            val opened = runCatching { openSilence() }.getOrNull() ?: return false
            silence = opened
            started++
            val mine = ++generation
            cancelBackstop = schedule(maxMs) { stop(mine) }
            return true
        }
    }

    /** The reply's first audio is ready: the silence stops before it plays. */
    fun firstAudio() = stop(null)

    /** The turn is over (or the chat): the silence stops. */
    fun end() = stop(null)

    /** Stops the silence; [only] limits it to the silence of that generation (the backstop's own). */
    private fun stop(only: Long?) {
        val closing = synchronized(lock) {
            if (only != null && only != generation) return
            val playing = silence ?: return
            silence = null
            cancelBackstop?.invoke()
            cancelBackstop = null
            playing
        }
        // Outside the lock: closing never waits on the writer, but a stuck one shouldn't hold the next begin either.
        runCatching { closing.close() }
    }

    companion object {
        /** The longest a silence plays: a reply that takes longer than this to start gets no more help. */
        const val MAX_PRIME_MS = 20_000L

        private val REAPER: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "LunaPrimerBackstop").apply { isDaemon = true } }
        }

        private fun scheduleOnReaper(delayMs: Long, action: () -> Unit): () -> Unit {
            val future = REAPER.schedule({ runCatching(action) }, delayMs, TimeUnit.MILLISECONDS)
            return { future.cancel(false) }
        }
    }
}
