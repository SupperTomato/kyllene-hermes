package dev.hermeskotlin.wearlink

import kotlinx.serialization.Serializable

/*
 * The watch as a push-to-talk remote for the phone's microphone (round 3, R3-12-2). The watch only presses and lets
 * go; the phone's own voice chat records through the phone's or the earbuds' microphone and sends what was said, as its
 * Talk button does. Nothing of the watch's microphone is used.
 */

/** The remote's Data Layer paths. Under [WearPaths.PREFIX], so both apps' listeners take them; older apps ignore them. */
object Wear3PttPaths {
    /** Watch → phone: a [Wear3PttPress], the remote went down: start listening on the phone. */
    const val START = "/herald/ptt/start"

    /** Watch → phone: a [Wear3PttPress], the remote came up: send what the phone heard. */
    const val STOP = "/herald/ptt/stop"

    /** Phone → watch: a [Wear3PttState], what the phone did with the last press. */
    const val STATE = "/herald/ptt/state"
}

/** One press of the remote; [id] names it, so the phone's answer is matched to it. */
@Serializable
data class Wear3PttPress(val id: String)

/** What the phone did with a press. */
@Serializable
enum class Wear3PttPhase {
    /** The phone's microphone is open for what's said now. */
    Recording,

    /** A voice chat is starting on the phone; it listens once it's up. */
    Starting,

    /** What was said is on its way to Hermes. */
    Sending,

    /** Nothing to send: the press came up before anything was recorded, or the voice was elsewhere. */
    Idle,

    /** No voice chat is open on the phone, and Android won't let one start from behind: open it there first. */
    NoVoiceChat,

    /** The phone's voice is in a live call, which listens all the time: the remote has nothing to do. */
    Busy,
}

/** The phone's answer to press [id]. */
@Serializable
data class Wear3PttState(val id: String, val phase: Wear3PttPhase)
