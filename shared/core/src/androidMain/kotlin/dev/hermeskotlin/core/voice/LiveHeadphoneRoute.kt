package dev.hermeskotlin.core.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.voice.VoiceHeadsetRouting.LiveOutput

/**
 * Where a live call's audio goes when headphones are in ([VoiceHeadsetRouting.liveOutput]), and its hang-up when that
 * output goes ([VoiceHeadsetRouting.liveLost]).
 *
 * A call headset and the speaker keep the call's own routing (`MODE_IN_COMMUNICATION`). Earphones that take no call
 * (music-only Bluetooth, such as audio glasses on A2DP; Android lists only communication devices for call routing)
 * used to hear nothing while the call played out loud: there the audio mode and the communication device are left
 * alone, the call's voice plays as media ([playout]), which Android sends where media goes, and the phone's microphone
 * listens. Once routed to earphones or a headset, losing them ([onLost], on the main thread) hangs the call up rather
 * than letting Android move it to the speaker.
 */
class LiveHeadphoneRoute(
    context: Context,
    /** Whether any of these communication device types is one the call routes to as a headset (the live call's own list). */
    private val isCallHeadset: (List<Int>) -> Boolean = { types -> types.any { it in VoiceHeadsetPorts.HEADSETS_WITH_MIC } },
) {
    private val appContext = context.applicationContext
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var lost: (() -> Unit)? = null

    /** Where the call's audio was put; null before [route] and after [unroute]. */
    var output: LiveOutput? = null
        private set

    private val watch = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = check()
    }

    private val becomingNoisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && output != null && output != LiveOutput.Speaker) lose()
        }
    }

    /**
     * Picks the call's output before its audio starts and watches it; [onLost] hangs the call up. The caller routes a
     * [LiveOutput.Headset] or [LiveOutput.Speaker] call as it always has; [LiveOutput.Earphones] is left unrouted.
     */
    fun route(onLost: () -> Unit): LiveOutput {
        lost = onLost
        // Before Android 12 there's no communication device to read: the call routes as it always has.
        if (android.os.Build.VERSION.SDK_INT < 31) return LiveOutput.Speaker.also { output = it }
        val to = VoiceHeadsetRouting.liveOutput(callHeadset(), VoiceHeadsetPorts.of(audioManager))
        output = to
        if (to != LiveOutput.Speaker) {
            runCatching { audioManager.registerAudioDeviceCallback(watch, Handler(Looper.getMainLooper())) }
            runCatching {
                ContextCompat.registerReceiver(appContext, becomingNoisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
            }
        }
        return to
    }

    /** How the call's voice plays: as media on [LiveOutput.Earphones]; null keeps WebRTC's call usage, which follows the routing. */
    fun playout(): AudioAttributes? = if (output == LiveOutput.Earphones) spokenReplyAttributes() else null

    /** Stops watching; true when the call's routing was the call's own and needs putting back. */
    fun unroute(): Boolean {
        val was = output ?: return true
        output = null
        lost = null
        if (was != LiveOutput.Speaker) {
            runCatching { audioManager.unregisterAudioDeviceCallback(watch) }
            runCatching { appContext.unregisterReceiver(becomingNoisy) }
        }
        return was != LiveOutput.Earphones
    }

    private fun check() {
        val was = output ?: return
        if (VoiceHeadsetRouting.liveLost(was, callHeadset(), VoiceHeadsetPorts.of(audioManager))) lose()
    }

    /** A headset, hearing aid or the like the call can route to as its communication device (Android 12+). */
    private fun callHeadset(): Boolean = android.os.Build.VERSION.SDK_INT >= 31 &&
        isCallHeadset(runCatching { audioManager.availableCommunicationDevices.map { it.type } }.getOrDefault(emptyList()))

    private fun lose() {
        val then = lost ?: return
        lost = null
        then()
    }
}
