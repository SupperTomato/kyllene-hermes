package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Settings › Voice › Live calls, round 3: one value at the end of [AppSettings] (`liveCalls3`). Anything that keeps a
 * paid realtime connection open longer, or opens more of them, is off until it's turned on; standby saves minutes.
 */
@Serializable
data class LiveCalls3Settings(
    /** A live call hangs up after this many minutes, with a spoken warning a minute before; 0 never. */
    val capMinutes: Int = LIVE_CALLS3_CAP_DEFAULT,
    /** What a minute of the live voice costs, for the end-of-call summary; null takes the engine's estimate. */
    val usdPerMinute: Double? = null,
    /** What a request handed over while Hermes still works on the last one does: steered in (default), queued, or stops it. */
    val followUps: RunningSend = RunningSend.Steer,
    /** Each new request becomes its own Hermes task in its own chat, several at once; list, check and cancel by voice. */
    val parallelTasks: Boolean = false,
    /** The call's notification shows the line being spoken now. */
    val captionsInNotification: Boolean = true,
    /** Music playing on the phone pauses while you or Hermes talk and comes back while Hermes works (Android). */
    val gapMusic: Boolean = false,
    /**
     * A chained voice chat checks the gateway, speech-to-text and text-to-speech before it listens. Off by default: the
     * three checks run one after another before every voice chat, up to 10 s each, and a slow one keeps the chat from
     * starting at all.
     */
    val preflight: Boolean = false,
    /** At hang-up the call's words go into the chat as one folded message, which Hermes reads with the next turn. */
    val keepInChat: Boolean = false,
    /** The turns a voice call made are framed in the chat by a thin line before and after. */
    val callMarkers: Boolean = true,
    /** Seconds of quiet while only Hermes works before the paid voice connection is closed until needed; 0 never. */
    val standbySeconds: Int = 0,
    /** A phone call ringing or answered pauses the voice chat or live call until it ends (Android). */
    val pauseForPhoneCalls: Boolean = true,
    /** Pictures, tables, code and links in a call's replies are shown on the call screen. */
    val showVisuals: Boolean = true,
    /** After the silence hang-up's quiet, the voice first asks if you're still there and waits this many seconds more; 0 doesn't ask. */
    val stillThereSeconds: Int = 0,
    /** On the earpiece, the screen goes off at your ear (Android). */
    val proximity: Boolean = true,
    /** A sound when a live call's connection drops and another when it's back. */
    val linkSounds: Boolean = true,
)

const val LIVE_CALLS3_CAP_DEFAULT = 30
val LIVE_CALLS3_CAP_CHOICES = listOf(0, 10, 30, 60, 120)
val LIVE_CALLS3_STANDBY_CHOICES = listOf(0, 8, 15, 30)
val LIVE_CALLS3_STILL_THERE_CHOICES = listOf(0, 10, 20, 30)
