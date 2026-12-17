package dev.hermeskotlin.core.voice

/*
 * Music in the gaps during a live call (R3-13-1), ported from Hermes Live's GapMusicPolicy (MIT, mattstyles333
 * @2c5f4ef: FocusMode, GapSignals, GapSettings). Pure: the caller passes the clock and applies the mode.
 */

/** How the call holds the phone's audio focus. */
enum class GapFocusMode {
    /** Other players pause (`AUDIOFOCUS_GAIN_TRANSIENT`). */
    Hold,

    /** Other players go on, quieter (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`). */
    Duck,

    /** No focus: other players play at full volume. */
    Release,
}

/** What the call looks like now, as far as music is concerned. */
data class GapSignals(
    val userSpeaking: Boolean = false,
    val remoteSpeaking: Boolean = false,
    /** A request is with Hermes and hasn't settled. */
    val delegationPending: Boolean = false,
    /** The route is a headset, not the phone's speaker or earpiece. */
    val headset: Boolean = false,
    /** Another call (cellular or VoIP) has the audio: hold nothing. */
    val suspended: Boolean = false,
)

data class GapSettings(
    /** On the speaker, music in the gaps is ducked rather than let back, so less of it reaches the microphone. */
    val duckOnSpeaker: Boolean = true,
    /** Nobody may have spoken for this long before music comes back. */
    val quietBeforeReleaseMs: Long = 1_500L,
    /** Once music is back it stays at least this long before pausing again, unless someone speaks. */
    val minReleasedMs: Long = 4_000L,
)

/**
 * Other players pause while someone talks and come back while Hermes works: only when a request is pending and
 * nobody has spoken for [GapSettings.quietBeforeReleaseMs]. Focus is taken back at once when anyone speaks; anything
 * else that would pause the music again waits [GapSettings.minReleasedMs], so it doesn't flap.
 */
class GapMusicPolicy(private val settings: GapSettings = GapSettings()) {
    /** The focus held now; a call starts by holding it. */
    var mode: GapFocusMode = GapFocusMode.Hold
        private set

    private var lastSpeechAtMs: Long = Long.MIN_VALUE / 2
    private var gapStartedAtMs: Long = Long.MIN_VALUE / 2

    fun update(signals: GapSignals, nowMs: Long): GapFocusMode {
        if (signals.suspended) return set(GapFocusMode.Release, nowMs)
        if (signals.userSpeaking || signals.remoteSpeaking) {
            lastSpeechAtMs = nowMs
            return set(GapFocusMode.Hold, nowMs)
        }
        val gapMode = if (!signals.headset && settings.duckOnSpeaker) GapFocusMode.Duck else GapFocusMode.Release
        if (signals.delegationPending) {
            return if (nowMs >= lastSpeechAtMs + settings.quietBeforeReleaseMs) set(gapMode, nowMs) else set(mode, nowMs)
        }
        if (mode != GapFocusMode.Hold && nowMs < gapStartedAtMs + settings.minReleasedMs) return set(mode, nowMs)
        return set(GapFocusMode.Hold, nowMs)
    }

    private fun set(next: GapFocusMode, nowMs: Long): GapFocusMode {
        if (next != mode && mode == GapFocusMode.Hold) gapStartedAtMs = nowMs
        mode = next
        return next
    }
}

/** The platform's audio focus for a live call's gaps; Android's, set by the app. */
interface GapMusicFocus {
    fun set(mode: GapFocusMode)
}
