package dev.hermeskotlin.core.voice

/*
 * Where a live call's audio goes: headphones first. Ported from the kyllene fork's LiveAudioRoute
 * (kyllene/v0.18.0-voice-default-and-cache, 9248f590c, MIT): a call headset as before, else any other private output
 * such as music-only (A2DP) Bluetooth earbuds or glasses, played as media, else the phone's speaker.
 */

/** Where a live call's audio goes. */
enum class LiveOutput {
    /** Call routing to a headset Android can make a call through: its microphone in, its speaker out. */
    Headset,
    /**
     * Earphones Android can't make a call through (music-only Bluetooth earbuds or glasses, a hearing aid, a USB DAC):
     * no call routing, so the voice plays as media, where Android plays media, in them; the phone's microphone listens.
     */
    Earphones,
    /** Nothing private connected: call routing on the phone's speaker. */
    Speaker,
}

/** What's connected, as a live call's route reads it. */
data class LivePorts(
    /** A communication device with a microphone the call can be routed to (a call headset). */
    val callHeadset: Boolean,
    /** Any output that isn't the phone itself: earphones, a headset, a car, a speaker on a cable. */
    val privateOutput: Boolean,
)

object LiveHeadphones {
    /** A live call's output: a call headset, else any other private output, and only then the speaker. */
    fun output(ports: LivePorts): LiveOutput = when {
        ports.callHeadset -> LiveOutput.Headset
        ports.privateOutput -> LiveOutput.Earphones
        else -> LiveOutput.Speaker
    }

    /**
     * Earphones a call was put on have gone ([ports] as they are now): it hangs up, silent, rather than going on out of
     * the phone's speaker as media would. A call headset going is left to Android's call routing (and the picker).
     */
    fun lost(output: LiveOutput, ports: LivePorts): Boolean = output == LiveOutput.Earphones && !ports.privateOutput && !ports.callHeadset
}
