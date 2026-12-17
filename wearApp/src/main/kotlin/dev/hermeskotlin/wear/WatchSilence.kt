package dev.hermeskotlin.wear

import dev.hermeskotlin.wearlink.LiveSilence
import dev.hermeskotlin.wearlink.liveSilenceSeconds

/**
 * One watch call's silence (Settings › Voice › Watch live call silence, on the phone; sent with the call). The watch
 * holds the call's audio, so it's measured here, with the phone's rule ([LiveSilence]): from the session being ready,
 * back to zero with the voice playing, the person at the microphone or words either side said, held while Hermes works
 * or the link is down. Muted, or waiting for an answer, it runs. Off (an older phone, or the setting off): never.
 *
 * Ported from the kyllene fork's WatchSilence (kyllene/v0.18.0-voice-default-and-cache, b02b7883e, MIT).
 */
internal class WatchSilence(private val now: () -> Long) {
    private var ready = false
    private var silence: LiveSilence? = null

    /** An event from the voice model, by type. */
    fun event(type: String?) {
        when (type) {
            "session.started", "session.created", "session.updated" -> ready = true
            // Words heard or said: sound, though their absence alone is never silence. Both dialects.
            "session.input_transcript.delta", "session.output_transcript.delta",
            "input_transcript.added", "output_transcript.added" -> {
                ready = true
                silence?.activity()
            }
        }
    }

    /**
     * One look at the call ([call], as the phone last told it, and the watch's own [speaking], [micLevel] and [linked]);
     * true once the silence has lasted [WatchCallState.silenceSeconds].
     */
    fun sample(call: WatchCallState?, speaking: Boolean, micLevel: Float, linked: Boolean): Boolean {
        val seconds = liveSilenceSeconds(call?.silenceSeconds) ?: return false
        if (call == null || call.stage != CallStage.Live || !ready) return false
        val clock = silence ?: LiveSilence(seconds, now).also { it.start(); silence = it }
        return clock.sample(playing = speaking, micLevel = micLevel, muted = call.muted, working = call.thinking && !call.waiting, linked = linked)
    }

    /** The setting this call ends at, for saying why. */
    fun seconds(call: WatchCallState?): Int = liveSilenceSeconds(call?.silenceSeconds) ?: 0
}
