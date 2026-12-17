package dev.hermeskotlin.core.voice

/** Where the clip playing now is: [positionMs] into its [durationMs]. */
data class ClipPosition(val positionMs: Long, val durationMs: Long)

/**
 * A [SpeechPlayer] whose clips can be moved in and sped up, for Read aloud's player (seek bar, 5 s back and forward,
 * reading speed): Android's. A player without it reads on, piece by piece, as it always did.
 */
interface ClipTransport {
    /** The clip playing now; null when none is (or it's still loading). */
    fun clipPosition(): ClipPosition?

    /** Moves the clip playing now to [positionMs]; false when there's none. */
    fun seekClip(positionMs: Long): Boolean

    /** The next clip [SpeechPlayer.play] plays starts [positionMs] in rather than at its start. */
    fun startNextClipAt(positionMs: Long)

    /** Clips play at [speed] (1 is normal, pitch kept) from now on, the one playing too; false when they can't. */
    fun setClipSpeed(speed: Float): Boolean
}
