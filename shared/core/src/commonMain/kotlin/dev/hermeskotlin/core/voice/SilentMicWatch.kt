package dev.hermeskotlin.core.voice

/*
 * A Bluetooth headset's microphone (HFP/SCO, LE audio) can open and then send only digital silence, a known glitch:
 * Talk and the voice chat then sit on a dead input until the user gives up. The recorder watches the first seconds
 * after such a microphone opens, and if every sample was zero (or no audio came at all) it records the same utterance
 * again from the phone's own microphone. The idea is HermesHub's (https://github.com/JackoPeru/HermesHub @834aab3,
 * VoiceModeScreen.kt; no licence, so written anew): Luna acts only on true digital silence, never on quiet speech.
 */

/**
 * Watches a headset microphone's first [windowMs]: [frame] each frame's peak sample (absolute, 16-bit) as it comes.
 * [dead] once every frame in the window peaked at [SILENT_PEAK] or under; [alive] from the first frame with anything
 * in it, after which it never decides again. Room hiss on a real microphone is tens of steps; speech hundreds.
 */
class SilentMicWatch(private val windowMs: Long = SILENT_WINDOW_MS) {
    /** A frame had sound in it: the microphone works. */
    var alive = false
        private set

    /** The whole window was digital silence. */
    var dead = false
        private set

    /** Any frame came at all. */
    var anyFrame = false
        private set

    /** One frame, its largest sample by size, [elapsedMs] after the microphone opened; true once it's [dead]. */
    fun frame(peak: Int, elapsedMs: Long): Boolean {
        anyFrame = true
        if (alive || dead) return dead
        if (peak > SILENT_PEAK) {
            alive = true
            return false
        }
        if (elapsedMs >= windowMs) dead = true
        return dead
    }

    /** No audio came at all for [silentForMs] since it opened: dead too, unless a frame with sound came first. */
    fun nothingFor(silentForMs: Long): Boolean {
        if (!alive && !anyFrame && silentForMs >= windowMs) dead = true
        return dead
    }

    companion object {
        /** How long a headset microphone may send only zeros before the phone's takes over (250 frames of 20 ms). */
        const val SILENT_WINDOW_MS = 5_000L

        /** Digital silence: every sample zero, give or take the last bit. */
        const val SILENT_PEAK = 1

        /** The largest sample in [frame] by size. */
        fun peakOf(frame: ShortArray, count: Int = frame.size): Int {
            var peak = 0
            for (i in 0 until count) {
                val s = frame[i].toInt()
                val size = if (s < 0) -s else s
                if (size > peak) peak = size
            }
            return peak
        }
    }
}

/** A recorder that moved from a silent headset microphone to the phone's own ([SilentMicWatch]). */
interface MicFallbackReport {
    /** True once after the recorder switched to the phone's microphone; read, it's false until it switches again. */
    fun takeSwitchedToPhoneMic(): Boolean
}

/** The headset microphone sent only digital silence: the recorder records again from the phone's own. */
class HeadsetMicSilent(val deviceId: Int) : Exception("The headset's microphone isn't sending audio.")
