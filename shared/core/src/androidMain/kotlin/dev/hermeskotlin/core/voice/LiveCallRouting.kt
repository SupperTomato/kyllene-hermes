package dev.hermeskotlin.core.voice

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Where a live call's audio goes ([LiveHeadphones.output]), and its hang-up when earphones it was put on go
 * ([LiveHeadphones.lost]).
 *
 * - [LiveOutput.Headset] and [LiveOutput.Speaker]: `MODE_IN_COMMUNICATION` with the headset, or the phone's speaker,
 *   as the communication device (on Android 12+; the speakerphone before).
 * - [LiveOutput.Earphones]: earphones that aren't a communication device (music-only Bluetooth earbuds or glasses, a
 *   hearing aid). The audio mode and the communication device are left alone, and the voice plays with [playout]'s
 *   media usage, which Android sends where media goes: the earphones. The microphone is the phone's own.
 *
 * Once on earphones, losing them ([onLost], on the main thread) hangs the call up rather than letting it play out of the
 * speaker: Android's device callback, and its `ACTION_AUDIO_BECOMING_NOISY` warning first.
 */
class LiveCallRouting(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var previousMode = AudioManager.MODE_NORMAL
    private var lost: (() -> Unit)? = null

    /** Where the call's audio was put; null before [route] and after [unroute]. */
    var output: LiveOutput? = null
        private set

    private val watch = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = check()
    }

    private val becomingNoisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && output == LiveOutput.Earphones) lose()
        }
    }

    /** Routes the call, before its audio starts; [onLost] hangs it up. */
    @Suppress("DEPRECATION")
    fun route(onLost: () -> Unit): LiveOutput {
        lost = onLost
        val to = LiveHeadphones.output(ports())
        output = to
        if (to != LiveOutput.Earphones) {
            previousMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val headset = devices.firstOrNull { it.type in CALL_HEADSETS }.takeIf { to == LiveOutput.Headset }
                val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                val set = (headset ?: speaker)?.let { setDevice(it) } == true
                // A headset Android refused right after listing it: the speaker, as before.
                if (!set && headset != null && speaker != null) setDevice(speaker)
            } else {
                audioManager.isSpeakerphoneOn = to == LiveOutput.Speaker
            }
        } else {
            runCatching { audioManager.registerAudioDeviceCallback(watch, Handler(Looper.getMainLooper())) }
            runCatching {
                ContextCompat.registerReceiver(
                    appContext, becomingNoisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED,
                )
            }
        }
        return to
    }

    /**
     * How the call's voice plays: as media on [LiveOutput.Earphones], so it goes where media goes; null keeps WebRTC's
     * own voice-communication usage, which follows the call routing.
     */
    fun playout(): AudioAttributes? = if (output == LiveOutput.Earphones) {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    } else null

    /** Puts the routing back as it was; the call has ended. */
    @Suppress("DEPRECATION")
    fun unroute() {
        val was = output ?: return
        output = null
        lost = null
        if (was == LiveOutput.Earphones) {
            runCatching { audioManager.unregisterAudioDeviceCallback(watch) }
            runCatching { appContext.unregisterReceiver(becomingNoisy) }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.clearCommunicationDevice()
        else audioManager.isSpeakerphoneOn = false
        audioManager.mode = previousMode
    }

    private fun setDevice(device: AudioDeviceInfo): Boolean = try {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && audioManager.setCommunicationDevice(device)
    } catch (_: IllegalArgumentException) {
        // Android can invalidate the device between listing it and requesting it.
        false
    }

    private fun check() {
        val was = output ?: return
        if (LiveHeadphones.lost(was, ports())) lose()
    }

    private fun lose() {
        val then = lost ?: return
        lost = null
        then()
    }

    /** What's connected now. */
    @Suppress("DEPRECATION")
    private fun ports(): LivePorts {
        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type } }.getOrDefault(emptyList())
        val callHeadset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.availableCommunicationDevices.any { it.type in CALL_HEADSETS } }.getOrDefault(false)
        } else audioManager.isWiredHeadsetOn || audioManager.isBluetoothScoOn
        return LivePorts(callHeadset = callHeadset, privateOutput = outputs.any { it in PRIVATE_OUTPUTS })
    }

    internal companion object {
        /** What a live call takes as a headset to route to. */
        val CALL_HEADSETS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID,
        )

        /** Outputs that aren't the phone itself. */
        @SuppressLint("InlinedApi") // A device only reports the types its Android knows.
        val PRIVATE_OUTPUTS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
        )
    }
}
