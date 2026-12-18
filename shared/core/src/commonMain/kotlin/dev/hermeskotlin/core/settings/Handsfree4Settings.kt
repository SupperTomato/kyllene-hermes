package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Hands-free calls, round 4 (handsfree4): one value at the end of [AppSettings] (`handsfree4`). Every switch is off
 * until it's turned on in Settings › Voice › Voice chat, and each says there what it does.
 */
@Serializable
data class Handsfree4Settings(
    /**
     * In a hands-free voice chat, each finished line is checked against the voice print Voice Match keeps on this
     * phone before it's written down or sent: speech in another voice never leaves the phone (Handsfree4Voice.kt).
     * Needs an enrolled voice. Lines are then recorded and checked whole, so the words show once you stop.
     */
    val ownVoiceGate: Boolean = false,
    /**
     * Room asides: after [asideQuietSeconds] with nothing said to Hermes, a line goes only when it calls Hermes by
     * name (or the quick check below says it was for Hermes); one held back can be sent by saying the name alone
     * within 10 seconds. Held lines start no turn and stay out of the chat. Rules on the phone, no model.
     */
    val roomAsides: Boolean = false,
    /**
     * With room asides on, every line without the name is put to the gateway's small task model (one `llm.oneshot`
     * per line, the line and the last reply, a few hundred tokens): "for Hermes" or "for the room". Off.
     */
    val asideJudge: Boolean = false,
    /** How long a call may go with nothing said to Hermes before a line needs the name: seconds. */
    val asideQuietSeconds: Int = HANDSFREE4_ASIDE_QUIET_DEFAULT,
    /**
     * While a voice chat or call is on, Do Not Disturb (priority only) holds other notifications' sounds, and the
     * user's own setting comes back when it ends, when the switch goes off, or at the next start after a crash
     * (Handsfree4CallQuiet). Needs Do Not Disturb access, asked for when it's turned on. Phone only.
     */
    val quietNotificationsInCall: Boolean = false,
    /**
     * While you talk at length in a hands-free voice chat, a soft hummed "mm-hm" now and then, in a pause, so you know
     * it's still listening (Handsfree4Backchannel). The hum is made by the app: no words and no voice engine.
     */
    val backchannel: Boolean = false,
    /**
     * When a voice chat or a live call ends, what was said in it (both sides, the assistant's lines cut short) goes to
     * Hermes as one hidden turn that may only save memories (Handsfree4MemoryReview). One extra agent turn per call.
     */
    val memoryReview: Boolean = false,
)

/** The quiet before a line needs Hermes's name, in seconds, as the hands-free calls of Radio count it. */
const val HANDSFREE4_ASIDE_QUIET_DEFAULT = 30

/** What Settings offers for [Handsfree4Settings.asideQuietSeconds]. */
val HANDSFREE4_ASIDE_QUIET_CHOICES = listOf(15, 30, 60, 120)
