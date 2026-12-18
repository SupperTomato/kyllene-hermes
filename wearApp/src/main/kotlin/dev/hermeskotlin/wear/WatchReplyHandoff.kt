package dev.hermeskotlin.wear

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dev.hermeskotlin.wearlink.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/*
 * The watch's side of reading each reply on one device (upstream PR #660, talkwatch4). The phone may offer the watch a
 * reply to read ([PhoneReplyStart]); the watch takes it only when free (no turn of its own, its microphone not in use,
 * no call, nothing else being read), with Read aloud on and something to play through, from the gateway it talks to,
 * and, when picked for its earphones, with earphones still connected. Taken, it says so ([PhoneReplyAck]) and plays the
 * clips that follow; stopped here (Stop, a new ask, earphones gone), the phone is told and makes no more. The watch says
 * what it can play through ([WatchOutput]) when its link starts and when that changes; an older phone ignores it.
 */

/** Earphones or a headset connected to the watch now. */
internal fun watchEarphonesConnected(context: Context): Boolean {
    val audio = context.getSystemService(AudioManager::class.java) ?: return false
    return runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in watchEarphoneTypes() } }.getOrDefault(false)
}

private fun watchEarphoneTypes(): Set<Int> = buildSet {
    add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
    add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
    add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
    add(AudioDeviceInfo.TYPE_USB_HEADSET)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
}

/** What the watch is doing that a phone reply must not cut into. */
internal data class WatchFree(val turnRunning: Boolean, val speaking: Boolean, val micInUse: Boolean, val onCall: Boolean) {
    val free: Boolean get() = !turnRunning && !speaking && !micInUse && !onCall
}

/** Whether the watch takes the phone's reply [start]: pure, so the rule is tested alone. */
internal fun takesPhoneReply(start: PhoneReplyStart, free: WatchFree, readAloud: Boolean, canPlay: Boolean, earphones: Boolean, gateway: String?): Boolean =
    free.free && readAloud && canPlay && start.count > 0 && gateway != null && start.gateway == gateway && (!start.earphonesOnly || earphones)

/**
 * The phone's replies read here. Main thread only. [send] reaches Luna on the phone ([WatchLink]); [state] says what the
 * watch is doing now; [gateway] is the phone's gateway the watch talks to; [readAloud] the watch's Read aloud switch.
 */
internal class WatchReplyHandoff(
    private val context: Context,
    private val speech: SpeechOut,
    private val scope: CoroutineScope,
    private val send: suspend (path: String, data: ByteArray) -> String?,
    private val state: () -> WatchFree,
    private val gateway: () -> String?,
    private val readAloud: StateFlow<Boolean>,
) {
    private val main = Dispatchers.Main.immediate

    /** The phone reply read here now, and whether only through earphones. */
    private var current: PhoneReplyStart? = null
    private var sounded = false
    private var lastOutput: WatchOutput? = null

    init {
        scope.launch(main) {
            speech.speaking.collect { speaking ->
                val reading = current ?: return@collect
                if (speaking) sounded = true
                else if (sounded) {
                    // Played to its end: the phone's turn ends there.
                    current = null
                    sounded = false
                    tell(PhoneReplyStop(reading.replyId, finished = true))
                }
            }
        }
        // Read aloud turned on or off on the watch, and the first report as the link starts.
        scope.launch(main) { readAloud.collect { report() } }
        runCatching {
            context.getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(
                object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = report()
                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = report()
                },
                Handler(Looper.getMainLooper()),
            )
        }
    }

    /** What the watch can play through now, told to the phone when it changed (or [force]d: a new phone, a new link). */
    fun report(force: Boolean = false) {
        val now = WatchOutput(earphones = watchEarphonesConnected(context), canPlay = speech.canPlay() && readAloud.value)
        if (!force && now == lastOutput) return
        lastOutput = now
        scope.launch(main) { if (send(TalkWatch4Paths.OUTPUT, WearJson.encode(now)) != null) lastOutput = null }
    }

    /** The phone offers [start]: taken (acked) or refused (stopped back). */
    fun onStart(start: PhoneReplyStart) {
        val takes = takesPhoneReply(start, state(), readAloud.value, speech.canPlay(), watchEarphonesConnected(context), gateway())
        if (!takes) {
            // Said no: the phone hears nothing went, and asks what the watch can play through again.
            tell(PhoneReplyStop(start.replyId))
            report(force = true)
            return
        }
        current?.let { tell(PhoneReplyStop(it.replyId)) }
        current = start
        sounded = false
        speech.expect(start.replyId)
        scope.launch(main) { send(TalkWatch4Paths.PHONE_REPLY_ACK, WearJson.encode(PhoneReplyAck(start.replyId))) }
    }

    /** The phone stopped [stop]'s reply (Skip, End, a newer one): what plays stops. */
    fun onStop(stop: PhoneReplyStop) {
        if (current?.replyId != stop.replyId) return
        current = null
        sounded = false
        speech.stop()
    }

    /** A clip of a phone reply; dropped unless it's the one taken (and, picked for earphones, they're still there). */
    fun onClip(clip: WearPaths.SpeechClip, bytes: ByteArray) {
        val reading = current ?: return
        if (clip.askId != reading.replyId) return
        if (reading.earphonesOnly && !watchEarphonesConnected(context)) return stop()
        speech.clip(clip.askId, clip.index, clip.count, clip.mimeType, bytes)
    }

    /** Stopped here (Stop, a new ask, earphones gone): what plays stops and the phone makes no more. */
    fun stop() {
        val reading = current ?: return
        current = null
        sounded = false
        speech.stop()
        tell(PhoneReplyStop(reading.replyId))
    }

    /** A phone reply is being read here. */
    val reading: Boolean get() = current != null

    private fun tell(stop: PhoneReplyStop) {
        scope.launch(main) { send(TalkWatch4Paths.PHONE_REPLY_STOP, WearJson.encode(stop)) }
    }
}
