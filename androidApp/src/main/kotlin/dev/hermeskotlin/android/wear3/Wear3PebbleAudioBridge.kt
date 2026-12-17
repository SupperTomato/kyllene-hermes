package dev.hermeskotlin.android.wear3

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.pebble.PebbleOutbox
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.SpeechInputSource
import dev.hermeskotlin.core.settings.Wear3PebbleSpeech
import dev.hermeskotlin.core.voice.VoiceNotesInbox
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import dev.hermeskotlin.core.voice.wav
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.wearlink.PebbleKeys
import dev.hermeskotlin.wearlink.PebbleLink
import dev.hermeskotlin.wearlink.PebbleTypes
import dev.hermeskotlin.wearlink.WatchAsk
import dev.hermeskotlin.wearlink.Wear3Adpcm
import dev.hermeskotlin.wearlink.Wear3PebbleAudio
import dev.hermeskotlin.wearlink.Wear3PebbleIncoming
import dev.hermeskotlin.wearlink.Wear3PebbleKeys
import dev.hermeskotlin.wearlink.Wear3PebbleMemo
import dev.hermeskotlin.wearlink.Wear3PebbleSpeakerPcm
import dev.hermeskotlin.wearlink.WearPaths
import dev.hermeskotlin.wearlink.wear3CleanSpeech
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.TransmissionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone's side of Pebble audio (wear3): memos recorded on the watch (R3-26-2), questions recorded there to be
 * written down here (R3-26-3), and the reply's own voice for the watch's speaker (R3-14-15). Memos land in the notes
 * inbox; they're written down at once only by an engine on this phone or the user's own Wyoming server, never sent to
 * the gateway unasked: with the gateway as the engine, a notification says so and the inbox writes it down when asked.
 */
class Wear3PebbleAudioBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val relay: () -> WatchRelay,
    private val inbox: () -> VoiceNotesInbox?,
    private val engines: () -> SpeechEngines?,
    private val gateways: () -> GatewayRepository?,
) {
    private val sender by lazy { DefaultPebbleSender(context) }
    private val sends = Mutex()

    /** What each Pebble said it can do, by node. */
    private val abilities = ConcurrentHashMap<String, Int>()
    private val memos = ConcurrentHashMap<Pair<String, Int>, Wear3PebbleMemo>()
    private val memoAsks = ConcurrentHashMap<Pair<String, Int>, String>()

    /** The reply's voice for each Pebble, by node: its ask, the audio made so far, and whether that's all of it. */
    private class Speech(val askId: String) {
        val audio = ByteArrayOutputStream()
        var done = false
        var announced = false
    }
    private val speech = ConcurrentHashMap<String, Speech>()

    /** The flags the phone's status adds for the watch, from [current] settings and what the watch [node] can do. */
    fun statusFlags(current: AppSettings?): Int {
        val s = current?.wear3 ?: return 0
        var flags = 0
        if (s.pebbleSpeaker) flags = flags or Wear3PebbleAudio.FLAG_SPEAKER
        if (s.pebbleMemos) flags = flags or Wear3PebbleAudio.FLAG_MEMOS
        flags = flags or when (s.pebbleSpeech) {
            Wear3PebbleSpeech.Auto -> Wear3PebbleAudio.FLAG_PHONE_SPEECH
            Wear3PebbleSpeech.Phone -> Wear3PebbleAudio.FLAG_PHONE_SPEECH_ONLY
            Wear3PebbleSpeech.PebbleDictation -> 0
        }
        return flags
    }

    /** Whether the watch [node]'s asks should bring the reply's voice: the speaker is on and it can play. */
    fun speaks(node: String): Boolean =
        settings.settings.value?.wear3?.pebbleSpeaker == true && (abilities[node] ?: 0) and Wear3PebbleAudio.CAN_PLAY != 0

    /**
     * A message from the watch [node]: true when it's audio and taken here. A status request is only looked at (for
     * what the watch can do) and left to the usual handling.
     */
    fun take(node: String, data: PebbleDictionary): Boolean {
        fun item(key: Int) = data[key.toUInt()]
        fun num(key: Int): Int? = when (val v = item(key)) {
            is PebbleDictionaryItem.Int8 -> v.value.toInt()
            is PebbleDictionaryItem.UInt8 -> v.value.toInt()
            is PebbleDictionaryItem.Int16 -> v.value.toInt()
            is PebbleDictionaryItem.UInt16 -> v.value.toInt()
            is PebbleDictionaryItem.Int32 -> v.value
            is PebbleDictionaryItem.UInt32 -> v.value.toInt()
            else -> null
        }
        fun text(key: Int) = (item(key) as? PebbleDictionaryItem.Text)?.value
        fun bytes(key: Int) = (item(key) as? PebbleDictionaryItem.Bytes)?.value
        val type = num(PebbleKeys.TYPE)
        if (type == PebbleTypes.STATUS_REQ) {
            abilities[node] = num(Wear3PebbleKeys.ABILITIES) ?: 0
            return false
        }
        val incoming = Wear3PebbleAudio.decode(type, ::num, ::text, ::bytes) ?: return false
        if (settings.settings.value?.pebble == false) return true
        when (incoming) {
            is Wear3PebbleIncoming.MemoBegin -> begin(node, incoming)
            is Wear3PebbleIncoming.MemoData -> data(node, incoming)
            is Wear3PebbleIncoming.MemoEnd -> end(node, incoming.id)
            is Wear3PebbleIncoming.SpeakerPull -> pull(node, incoming)
        }
        return true
    }

    private fun begin(node: String, begin: Wear3PebbleIncoming.MemoBegin) {
        val key = node to begin.id
        val kept = memos[key]?.takeIf { it.size == begin.bytes && it.crc == begin.crc }
        val memo = kept ?: Wear3PebbleMemo(begin.id, begin.bytes, begin.crc, begin.recordedAt, begin.ask, begin.chatId).also { memos[key] = it }
        begin.askId?.takeIf { begin.ask }?.let { memoAsks[key] = it }
        // From where the phone has it: a transfer cut off goes on from there.
        send(node, Wear3PebbleAudio.memoAck(begin.id, Wear3PebbleAudio.ACK_CONTINUE, memo.received))
    }

    private fun data(node: String, piece: Wear3PebbleIncoming.MemoData) {
        val memo = memos[node to piece.id] ?: return send(node, Wear3PebbleAudio.memoAck(piece.id, Wear3PebbleAudio.ACK_RESTART, 0))
        if (!memo.add(piece.offset, piece.audio)) send(node, Wear3PebbleAudio.memoAck(piece.id, Wear3PebbleAudio.ACK_CONTINUE, memo.received))
    }

    private fun end(node: String, id: Int) {
        val key = node to id
        val memo = memos[key] ?: return send(node, Wear3PebbleAudio.memoAck(id, Wear3PebbleAudio.ACK_RESTART, 0))
        if (!memo.complete) return send(node, Wear3PebbleAudio.memoAck(id, Wear3PebbleAudio.ACK_CONTINUE, memo.received))
        val adpcm = memo.whole()
        if (adpcm == null) {
            // Changed on the way: asked for again from the start.
            memos.remove(key)
            return send(node, Wear3PebbleAudio.memoAck(id, Wear3PebbleAudio.ACK_RESTART, 0))
        }
        memos.remove(key)
        val askId = memoAsks.remove(key)
        val pcm = wear3CleanSpeech(Wear3Adpcm.decode(adpcm))
        val audio = wav(pcmBytes(pcm), Wear3PebbleAudio.MEMO_RATE, 1)
        val millis = pcm.size * 1000L / Wear3PebbleAudio.MEMO_RATE
        scope.launch {
            if (memo.ask && askId != null) {
                // A question: written down by the engine picked (the relay asks it first), sent in the watch's chat.
                relay().ask(node, WatchAsk(id = askId, chatId = memo.chatId, speak = speaks(node), audioType = "audio/wav"), audio)
            } else {
                keepMemo(audio, millis)
            }
            // Only now does the watch let go of its copy.
            send(node, Wear3PebbleAudio.memoAck(id, Wear3PebbleAudio.ACK_STORED, memo.size))
        }
    }

    /** A memo into the notes inbox, written down now where that stays off the gateway. */
    private suspend fun keepMemo(audio: ByteArray, millis: Long) {
        val notes = inbox() ?: return
        notes.load()
        val note = notes.addRecording(audio, "audio/wav", millis)
        val prefs = settings.settings.value ?: AppSettings()
        val local = prefs.speechInputSource != SpeechInputSource.Hermes
        val words = if (local) {
            runCatching { engines()?.transcribe(gateways()?.current()?.gatewayUrl, audio, "audio/wav") }.getOrNull()?.trim()
        } else null
        if (!words.isNullOrEmpty()) notes.setText(note.id, words, transcribed = true)
        notifyMemo(written = !words.isNullOrEmpty())
    }

    private fun notifyMemo(written: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(MEMO_CHANNEL, context.getString(R.string.wear3_memo_channel), NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(context, MEMO_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.wear3_memo_title))
            .setContentText(context.getString(if (written) R.string.wear3_memo_written else R.string.wear3_memo_gateway))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(if (written) R.string.wear3_memo_written else R.string.wear3_memo_gateway)))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(MEMO_NOTIFICATION, notification) }
    }

    /**
     * A clip of the reply's voice for the Pebble [node] (from the relay, on [WearPaths.speechPath]): made into the
     * watch's 8 kHz 8-bit audio and kept for it to pull. False when the speaker isn't on, the watch can't play, or it
     * couldn't be decoded.
     */
    suspend fun stream(node: String, path: String, data: ByteArray): Boolean {
        if (!speaks(node)) return false
        val clip = WearPaths.parseSpeech(path) ?: return false
        val pcm = withContext(Dispatchers.IO) { runCatching { decode(data) }.getOrNull() } ?: return false
        val now = speech[node]?.takeIf { it.askId == clip.askId } ?: Speech(clip.askId).also { speech[node] = it }
        synchronized(now) {
            now.audio.write(pcm)
            if (clip.index == clip.count - 1) now.done = true
        }
        if (!now.announced) {
            now.announced = true
            send(node, Wear3PebbleAudio.speakerReady(clip.askId, if (now.done) now.audio.size() else 0))
        }
        return true
    }

    private fun pull(node: String, pull: Wear3PebbleIncoming.SpeakerPull) {
        val now = speech[node]?.takeIf { it.askId == pull.askId }
        val (piece, total) = if (now == null) {
            // Gone (another reply took its place): nothing more, the end.
            ByteArray(0) to pull.offset.coerceAtLeast(1)
        } else synchronized(now) {
            val all = now.audio.toByteArray()
            val from = pull.offset.coerceAtMost(all.size)
            all.copyOfRange(from, (from + Wear3PebbleAudio.SPEAKER_CHUNK).coerceAtMost(all.size)) to if (now.done) all.size else 0
        }
        send(node, Wear3PebbleAudio.speakerData(pull.askId, pull.offset, piece, total))
    }

    /** A clip in any format Android reads (MP3, Ogg, WAV…) to the watch's audio. */
    private fun decode(clip: ByteArray): ByteArray {
        val file = File.createTempFile("wear3-clip", null, context.cacheDir)
        try {
            file.writeBytes(clip)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.path)
                val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                try {
                    codec.configure(format, null, null, 0)
                    codec.start()
                    var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val out = ByteArrayOutputStream()
                    val info = MediaCodec.BufferInfo()
                    var inputDone = false
                    while (true) {
                        if (!inputDone) {
                            val i = codec.dequeueInputBuffer(10_000)
                            if (i >= 0) {
                                val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                                if (size < 0) {
                                    codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val o = codec.dequeueOutputBuffer(info, 10_000)
                        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else if (o >= 0) {
                            val buffer = codec.getOutputBuffer(o)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val bytes = ByteArray(info.size).also(buffer::get)
                            out.write(bytes)
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        }
                    }
                    val raw = out.toByteArray()
                    val shorts = ShortArray(raw.size / 2)
                    ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                    return Wear3PebbleSpeakerPcm.forWatch(shorts, rate, channels)
                } finally {
                    runCatching { codec.stop() }
                    codec.release()
                }
            } finally {
                extractor.release()
            }
        } finally {
            file.delete()
        }
    }

    /** One message to the watch, bytes and all; tried again a few times while its link is busy. */
    private fun send(node: String, dict: Map<Int, Any>) {
        scope.launch {
            sends.withLock {
                val watch = PebbleOutbox.watchOf(node)
                val message: PebbleDictionary = dict.entries.associate { (key, value) ->
                    key.toUInt() to when (value) {
                        is Int -> PebbleDictionaryItem.Int32(value)
                        is String -> PebbleDictionaryItem.Text(value)
                        is ByteArray -> PebbleDictionaryItem.Bytes(value)
                        else -> PebbleDictionaryItem.Text(value.toString())
                    }
                }
                repeat(SEND_TRIES) {
                    val result = runCatching { sender.sendDataToPebble(PebbleOutbox.APP_UUID, message, listOf(watch))?.get(watch) }.getOrNull()
                    if (result == TransmissionResult.Success) return@withLock
                    if (result == TransmissionResult.FailedDifferentAppOpen || result == TransmissionResult.FailedWatchNotConnected) return@withLock
                    delay(SEND_AGAIN_MS)
                }
                Log.d(TAG, "Audio message to the Pebble didn't go: type ${dict[PebbleKeys.TYPE]}")
            }
        }
    }

    private companion object {
        const val TAG = "Wear3Pebble"
        const val MEMO_CHANNEL = "wear3_pebble_memos"
        const val MEMO_NOTIFICATION = 0x3E4
        const val SEND_TRIES = 4
        const val SEND_AGAIN_MS = 300L

        fun pcmBytes(samples: ShortArray): ByteArray {
            val out = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            out.asShortBuffer().put(samples)
            return out.array()
        }
    }
}
