package dev.hermeskotlin.core.wear

import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.wearlink.PhoneReplyStart
import dev.hermeskotlin.wearlink.PhoneReplyStop
import dev.hermeskotlin.wearlink.TalkWatch4Paths
import dev.hermeskotlin.wearlink.WatchOutput
import dev.hermeskotlin.wearlink.WearJson
import dev.hermeskotlin.wearlink.WearPaths
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.random.Random

/*
 * Each reply read on one device, the phone or the paired watch (upstream PR #660, talkwatch4).
 *
 * - Where replies are read stays as it is: a watch ask's on the watch, the phone's own on the phone. A reply is never
 *   read on both: the phone offers the watch a reply first and reads it itself only when the watch can't take it
 *   (SpokenReplyDevices), and once the watch took it, it's never read again on the phone.
 * - Settings › Voice › Read replies where your earphones are (replyByEarphones, off by default until it has run on the
 *   watch): with earphones on only one of the two, that one reads it ([ReplyOutput]); with both or neither, the device
 *   asked keeps it. A device picked for its earphones reads only through them, never on its speaker.
 */

/** The device a voice request was made on, or which reads its reply. */
enum class VoiceDevice { Phone, Watch }

/** Which device reads an automatic reply when Read replies where your earphones are is on. */
object ReplyOutput {
    /** Earphones on only one device take it; with both or neither, [origin] (where it was asked) keeps it. */
    fun choose(origin: VoiceDevice, phoneEarphones: Boolean, watchEarphones: Boolean): VoiceDevice = when {
        phoneEarphones == watchEarphones -> origin
        phoneEarphones -> VoiceDevice.Phone
        else -> VoiceDevice.Watch
    }

    /** Whether the device [choose] picked was picked for its earphones (so it reads only through them). */
    fun forEarphones(phoneEarphones: Boolean, watchEarphones: Boolean): Boolean = phoneEarphones != watchEarphones
}

/**
 * The phone reading aloud a reply asked for on the watch, when [ReplyOutput] picks the phone. Its voice stays one
 * owner's: [free] is false while a voice chat is on.
 */
interface PhoneReplyOutput {
    /** Earphones are connected to the phone now. */
    fun earphones(): Boolean

    /** No voice chat is on on the phone now. */
    fun free(): Boolean

    /**
     * Plays the reply's clips as [next] makes them (null: no more). Stops, and plays nothing more, when the earphones it
     * plays through go (never on to the phone's speaker) or a voice chat starts. [earphonesOnly]: picked for its
     * earphones, so with none connected nothing plays at all. False when nothing could start.
     */
    suspend fun play(earphonesOnly: Boolean, next: suspend (index: Int) -> SpokenAudio?): Boolean
}

/** What the connected watch last said it can play a reply through. */
data class WatchOutputState(val earphones: Boolean, val canPlay: Boolean)

/** How far a reply offered to the watch got. */
enum class WatchDelivery {
    /** Nothing of it reached the watch (not connected, refused, no answer): no clip was sent. */
    NotStarted,

    /** It went to the watch: whatever happens there, it isn't read again on the phone. */
    Started,
}

/**
 * The phone's side of reading a reply on the watch ([TalkWatch4Paths.PHONE_REPLY]): offered first, its clips sent only
 * once the watch took it, one at a time; a new one, a new watch ask, the watch's Stop or cancelling stop it there.
 * Never sent again after a failure: what was uncertain stays unheard rather than read twice.
 */
@OptIn(ExperimentalAtomicApi::class)
class WatchPhoneReplies(private val outbox: WatchOutbox) {
    private val outputs = AtomicReference<Pair<String, WatchOutputState>?>(null)

    private enum class Stage { Asked, Accepted, Ended }

    private class Reading(val replyId: String, val job: Job) {
        val stage = MutableStateFlow(Stage.Asked)
        @kotlin.concurrent.Volatile var endedThere = false
    }

    private val current = AtomicReference<Reading?>(null)

    /** The watch [node] told what it can play through (as its link started, or as that changed). */
    fun output(node: String, output: WatchOutput) {
        outputs.store(node to WatchOutputState(output.earphones, output.canPlay))
    }

    /** What the connected watch last said; null when none has (none paired, or an older watch). */
    fun watchOutput(): WatchOutputState? = outputs.load()?.second

    /** The watch [node] that said it, to send a reply to. */
    fun watchNode(): String? = outputs.load()?.first

    /** The watch took reply [replyId]; a stale one's ack changes nothing. */
    fun accepted(replyId: String) {
        current.load()?.takeIf { it.replyId == replyId }?.stage?.compareAndSet(Stage.Asked, Stage.Accepted)
    }

    /** The watch refused, stopped or ([finished]) played reply [replyId] to its end. A stale one's changes nothing. */
    fun stopped(replyId: String, finished: Boolean) {
        val reading = current.load()?.takeIf { it.replyId == replyId } ?: return
        val taken = reading.stage.value == Stage.Accepted
        reading.endedThere = true
        reading.stage.value = Stage.Ended
        // Stopped there while its clips are made: no more are. A refusal isn't a cancel: the caller hears nothing went.
        if (!finished && taken) reading.job.cancel()
    }

    /** A new ask on the watch, or its Stop: a phone reply read there stops. */
    fun cancelCurrent() {
        current.load()?.job?.cancel()
    }

    /**
     * Reads a reply of [count] clips made by [next] on the watch [node], for [gateway] (the watch takes it only when it
     * talks to that gateway); [earphonesOnly]: only through its earphones. Waits until the watch says it's done (or a
     * bounded time), so the caller's Stop still reaches it there.
     */
    suspend fun play(node: String, gateway: String, count: Int, earphonesOnly: Boolean, next: suspend (index: Int) -> SpokenAudio?): WatchDelivery {
        if (count <= 0) return WatchDelivery.NotStarted
        val replyId = TalkWatch4Paths.PHONE_REPLY_ID_PREFIX + Random.nextLong().toULong().toString(16)
        val reading = Reading(replyId, currentCoroutineContext().job)
        // One reply read on the watch at a time: the one before stops there first.
        current.exchange(reading)?.job?.cancel()
        try {
            if (!outbox.sendSafely(node, TalkWatch4Paths.PHONE_REPLY, WearJson.encode(PhoneReplyStart(replyId, count, gateway, earphonesOnly)))) {
                forget(node)
                return WatchDelivery.NotStarted
            }
            // Its clips go only once the watch took it, so none comes before the watch knows the reply.
            val answer = withTimeoutOrNull(ACCEPT_MS) { reading.stage.first { it != Stage.Asked } }
            if (answer != Stage.Accepted) {
                // Refused (busy, another gateway, earphones gone) or no answer: nothing went; what it said is asked again.
                forget(node)
                return WatchDelivery.NotStarted
            }
            for (index in 0 until count) {
                val clip = next(index) ?: break
                // A clip that may not have gone is never sent again, nor anything after it.
                if (!outbox.streamSafely(node, WearPaths.speechPath(replyId, index, count, clip.mimeType), clip.bytes)) break
            }
            // Sent isn't played: it stays the caller's until the watch says it's done, bounded should that never come.
            withTimeoutOrNull(PLAY_MS_PER_CLIP * count + PLAY_SLACK_MS) { reading.stage.first { it == Stage.Ended } }
            return WatchDelivery.Started
        } finally {
            // Cut short, or its time up: the watch drops what it still has. Not if it said so itself.
            if (!reading.endedThere) withContext(NonCancellable) {
                outbox.sendSafely(node, TalkWatch4Paths.PHONE_REPLY_STOP, WearJson.encode(PhoneReplyStop(replyId)))
            }
            current.compareAndSet(reading, null)
        }
    }

    private fun forget(node: String) {
        val known = outputs.load() ?: return
        if (known.first == node) outputs.compareAndSet(known, null)
    }

    companion object {
        /** How long the watch has to take a reply; past it nothing of it went there. */
        const val ACCEPT_MS = 8_000L
        private const val PLAY_MS_PER_CLIP = 60_000L
        private const val PLAY_SLACK_MS = 30_000L

        /** A reply read on the watch goes in short pieces, each made and sent while the one before plays. */
        const val CLIP_CHARS = 400
    }
}

/**
 * Who reads a watch ask's reply: the watch, as always, unless Read replies where your earphones are ([byEarphones]) is
 * on, the watch said whether it has earphones ([watchEarphones]; an older one doesn't), and only the phone has them while
 * its voice is free. The second value: the reader was picked for its earphones, so it reads only through them.
 */
internal fun watchAskReader(byEarphones: Boolean, watchEarphones: Boolean?, phone: PhoneReplyOutput?): Pair<VoiceDevice, Boolean> {
    if (!byEarphones || phone == null || watchEarphones == null) return VoiceDevice.Watch to false
    val phoneEarphones = phone.earphones()
    val device = ReplyOutput.choose(VoiceDevice.Watch, phoneEarphones, watchEarphones)
    val forEarphones = ReplyOutput.forEarphones(phoneEarphones, watchEarphones)
    return when {
        device == VoiceDevice.Watch -> VoiceDevice.Watch to forEarphones
        phone.free() -> VoiceDevice.Phone to forEarphones
        // The phone's voice is taken (a voice chat): the watch keeps it, as before.
        else -> VoiceDevice.Watch to false
    }
}
