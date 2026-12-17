package dev.hermeskotlin.core.voice.handsfree

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlin.coroutines.CoroutineContext

/**
 * Voice Match over a reply: once someone seems to cut in, their voice is checked after [waitMs] of it (or when they
 * stop sooner) off the recorder's thread, and only the enrolled voice holds the reply. One per listen.
 */
class VoiceMatchCutIn(
    private val gate: VoiceMatchGate,
    private val scope: CoroutineScope,
    private val waitMs: Long = VOICE_MATCH_CUT_IN_MS,
    private val context: CoroutineContext = Dispatchers.Default,
) {
    private var since = -1L
    private var job: Deferred<Boolean>? = null

    /** A trip is being checked. */
    val checking: Boolean get() = since >= 0

    /** Someone seemed to cut in at [nowMs]. */
    fun tripped(nowMs: Long) {
        since = nowMs
        job = null
    }

    /**
     * Where the check stands at [nowMs]: true for the enrolled voice (cut in now), false for another (it never cut in),
     * null while there's nothing to say yet. [audio] is everything heard since the trip, as 16-bit PCM; [done] says
     * they've stopped already, so it's checked on what there is.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun verdict(nowMs: Long, audio: () -> ByteArray, done: Boolean): Boolean? {
        if (since < 0) return null
        val running = job
        if (running == null) {
            if (nowMs - since >= waitMs || done) {
                val bytes = audio()
                // A check that fails lets them through, as without Voice Match.
                job = scope.async(context) { runCatching { gate.accepts(VoiceMatchUse.CutIn, voiceMatchSamples(bytes)) }.getOrDefault(true) }
            }
            return null
        }
        if (!running.isCompleted) return null
        val accepted = runCatching { running.getCompleted() }.getOrDefault(true)
        since = -1
        job = null
        return accepted
    }

    fun close() {
        job?.cancel()
        job = null
        since = -1
    }
}
