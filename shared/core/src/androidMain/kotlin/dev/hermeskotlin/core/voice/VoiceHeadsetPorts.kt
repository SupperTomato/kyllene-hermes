package dev.hermeskotlin.core.voice

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** What's connected to the phone, as [VoiceHeadsetRouting] reads it. */
internal object VoiceHeadsetPorts {
    /** Outputs that aren't the phone itself: with one in, a chained chat leaves the speaker's route alone. */
    @SuppressLint("InlinedApi") // A device only reports the types its Android knows.
    val PRIVATE_OUTPUTS = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
    )

    /** Communication devices with a microphone a chat can talk through, as a call picks them. */
    @SuppressLint("InlinedApi")
    val HEADSETS_WITH_MIC = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
    )

    /** Outputs that are earphones whose own microphone a chat would want; a wired headset's is the phone's input anyway. */
    @SuppressLint("InlinedApi")
    val EARPHONES = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_HEARING_AID,
    )

    fun of(audioManager: AudioManager): VoiceHeadsetRouting.Ports {
        val outputs = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type } }.getOrDefault(emptyList())
        return VoiceHeadsetRouting.Ports(
            headsetWithMic = callHeadset(audioManager) != null,
            privateOutput = outputs.any { it in PRIVATE_OUTPUTS },
            earphonesWithoutUsableMic = outputs.any { it in EARPHONES },
        )
    }

    /**
     * The headset a call can be routed to, its microphone and all. Before Android 12 there's no communication device to
     * pick: a Bluetooth headset's microphone isn't reachable, so there's none.
     */
    fun callHeadset(audioManager: AudioManager): AudioDeviceInfo? = if (Build.VERSION.SDK_INT >= 31) {
        runCatching { audioManager.availableCommunicationDevices.firstOrNull { it.type in HEADSETS_WITH_MIC } }.getOrNull()
    } else null
}
