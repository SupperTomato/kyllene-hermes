package dev.hermeskotlin.core.voice

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Build

/**
 * The recorder's side of [SilentMicWatch] (voice4): while a chained chat holds call routing to a Bluetooth headset,
 * the first seconds of its microphone are watched; one that sends only digital silence (or nothing at all) is recorded
 * again from the phone's own microphone, and passed over for as long as it stays the headset in use. The screen is
 * told once ([takeSwitched]). Quiet speech is never zeros, so it never trips this.
 */
internal class SilentHeadsetMic(context: Context?) {
    private val audioManager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    @Volatile private var switched = false

    /** The headset whose microphone sent silence; the phone's own is used while it's the one calls go to. */
    @Volatile private var silentDevice: Int? = null

    /** A watch over one recording: the headset it watches and the moment it opened. */
    class Run(val watch: SilentMicWatch, val deviceId: Int, val openedAt: Long)

    fun takeSwitched(): Boolean = switched.also { switched = false }

    /**
     * Records with [once] (phone microphone?, watch the headset's?). With [enabled], a headset microphone found silent
     * is recorded again at once from the phone's own; without, everything goes as it always did.
     */
    suspend fun record(enabled: Boolean, once: suspend (Boolean, Boolean) -> Recording): Recording {
        if (!enabled) return once(false, false)
        val current = headsetInUse()
        if (current != null && current == silentDevice) return once(true, false)
        // Another headset, or none: the one found silent before is forgotten.
        if (current != silentDevice) silentDevice = null
        return try {
            once(false, true)
        } catch (silent: HeadsetMicSilent) {
            silentDevice = silent.deviceId
            switched = true
            once(true, false)
        }
    }

    /** A watch for [record], when it listens through a Bluetooth headset's microphone under call routing. */
    fun watchFor(record: AudioRecord, callAudio: Boolean): Run? {
        if (!callAudio) return null
        val routed = runCatching { record.routedDevice }.getOrNull()?.takeIf { isBluetoothMic(it.type) }
        val device = routed?.id ?: headsetInUse() ?: return null
        return Run(SilentMicWatch(), device, System.nanoTime())
    }

    /** One frame read through [read]; a headset microphone that sends nothing at all in its window is silent too. */
    suspend fun readWatched(run: Run?, read: suspend () -> Boolean): Boolean = try {
        read()
    } catch (e: IllegalStateException) {
        if (run != null && run.watch.nothingFor((System.nanoTime() - run.openedAt) / 1_000_000)) throw HeadsetMicSilent(run.deviceId)
        throw e
    }

    /** The frame just read; throws [HeadsetMicSilent] once the window was all digital silence. */
    fun check(run: Run?, frame: ShortArray, elapsedMs: Long) {
        if (run == null || run.watch.alive) return
        if (run.watch.frame(SilentMicWatch.peakOf(frame), elapsedMs)) throw HeadsetMicSilent(run.deviceId)
    }

    /** Points [record] at the phone's own microphone, where the phone says which that is. */
    fun preferPhoneMic(record: AudioRecord) {
        val builtIn = runCatching { audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC } }.getOrNull()
        if (builtIn != null) runCatching { record.setPreferredDevice(builtIn) }
    }

    /** The Bluetooth headset calls go to now, if any. */
    private fun headsetInUse(): Int? {
        val manager = audioManager ?: return null
        if (Build.VERSION.SDK_INT < 31) return null
        return runCatching { manager.communicationDevice }.getOrNull()?.takeIf { isBluetoothMic(it.type) }?.id
    }

    private fun isBluetoothMic(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET)
}
