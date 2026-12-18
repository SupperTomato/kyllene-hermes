package dev.hermeskotlin.core.voice

/**
 * A player that can play silence on the stream spoken replies play on, from the moment a reply is on its way until its
 * first audio is ready (voice4, ReplyOutputPrimer.kt). On a locked Samsung phone an app that plays no audio stays on
 * the small CPU cores; playing silence moves it to the big ones before the reply is made, so the first word comes in
 * about 1.6 s instead of 6-10 s (measured by radio's author on a Galaxy S23+). The player stops the silence itself as
 * soon as anything real plays; [stopPriming] stops it otherwise (the turn ended without a sound).
 */
interface OutputPriming {
    /** Starts the silence, unless it's already playing; false where it couldn't start. */
    fun primeReply(): Boolean

    /** Stops the silence now, if it plays. */
    fun stopPriming()
}

/** A silent sound to prime the output with: closing it stops it, from any thread, at once. */
fun interface PrimingSilence : AutoCloseable
