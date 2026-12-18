package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.wear.WatchOutputState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The device a spoken request was said to, which reads what comes back for it. */
enum class SpokenDevice { Phone, Watch }

/**
 * The one place that decides which device reads a reply aloud (upstream PRs #643 and #660): the one the latest spoken
 * request was said to. The phone is the default and the only reader today. A watch's side (talkwatch4) says when a
 * request was spoken on the watch ([spokenOn]) and installs [watchReader]; a reply then goes to the watch, and the phone
 * reads it only when the watch can't take it (not paired, its app too old, or it said no).
 *
 * Talk's own reply, Read background results aloud ([LaterRepliesAloud]) and anything else that reads a spoken request's
 * reply on its own go through [read], so one reply is never read on both.
 */
object SpokenReplyDevices {
    private val _latest = MutableStateFlow(SpokenDevice.Phone)

    /** Where the latest spoken request was said. */
    val latest: StateFlow<SpokenDevice> = _latest.asStateFlow()

    /** A request was spoken on [device] (the phone's own voice says Phone; the watch's relay says Watch). */
    fun spokenOn(device: SpokenDevice) {
        _latest.value = device
    }

    /**
     * Reads one reply on the watch: [chat]'s reply [key] with [text]. True when the watch took it (it reads it there);
     * false to read it on the phone. Null while no watch side is installed. Set by the watch link (talkwatch4).
     */
    @kotlin.concurrent.Volatile
    var watchReader: (suspend (chat: ChatSession, key: String, text: String) -> Boolean)? = null

    /**
     * Read replies where your earphones are (Settings › Voice, off by default; talkwatch4): a phone Talk reply goes to
     * the watch when only the watch has earphones (TalkWatchReply). Set from the setting where the watch link is made.
     */
    @kotlin.concurrent.Volatile
    var byEarphones: Boolean = false

    /** What the paired watch last said it can play through; null with none (or an older one). Set by the watch link. */
    @kotlin.concurrent.Volatile
    var watchOutput: (() -> WatchOutputState?)? = null

    /**
     * Reads [text] of [chat] on the watch through its earphones only (picked for them); true when it went there. Set by
     * the watch link.
     */
    @kotlin.concurrent.Volatile
    var watchEarphonesReader: (suspend (chat: ChatSession, text: String) -> Boolean)? = null

    /** Android Auto is connected (car4, Car4Presence): the phone reads, since its sound is the car's. Set by the app. */
    @kotlin.concurrent.Volatile
    var inCar: () -> Boolean = { false }

    /** Which device should read a reply now, before asking it. */
    fun deviceFor(): SpokenDevice = if (_latest.value == SpokenDevice.Watch && watchReader != null && !inCar()) SpokenDevice.Watch else SpokenDevice.Phone

    /**
     * Reads [chat]'s reply [key] ([text]) on the device that should: the watch where the request was spoken there and
     * it takes it, else the phone ([onPhone]). Returns where it went.
     */
    suspend fun read(chat: ChatSession, key: String, text: String, onPhone: suspend () -> Unit): SpokenDevice {
        if (deviceFor() == SpokenDevice.Watch) {
            val took = try {
                watchReader?.invoke(chat, key, text) == true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (took) return SpokenDevice.Watch
        }
        onPhone()
        return SpokenDevice.Phone
    }

    /** For tests: back to the phone, with no watch side. */
    internal fun reset() {
        _latest.value = SpokenDevice.Phone
        watchReader = null
        byEarphones = false
        watchOutput = null
        watchEarphonesReader = null
        inCar = { false }
    }
}
