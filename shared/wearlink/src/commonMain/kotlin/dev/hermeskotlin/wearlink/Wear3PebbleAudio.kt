package dev.hermeskotlin.wearlink

import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Pebble audio (round 3, wear3): memos recorded on the watch and moved to the phone later (R3-26-2), questions recorded
 * on the watch and written down on the phone when Pebble's dictation can't be had (R3-26-3), and the reply's own voice
 * played on the watch's speaker (R3-14-15). These ride the same AppMessage link as [PebbleLink]; their keys and types
 * are new, so an older watchapp or phone never sees one it would misread. Byte arrays go as AppMessage byte arrays.
 */

/** The dictionary keys for audio; pebbleApp/package.json's `messageKeys` holds the same numbers. */
object Wear3PebbleKeys {
    /** A piece of audio, as bytes. */
    const val AUDIO = 33
    /** Where [AUDIO] goes in the whole, in bytes. */
    const val AUDIO_OFFSET = 34
    /** How long the whole is, in bytes; 0 while the phone doesn't know yet (speech still being made). */
    const val AUDIO_TOTAL = 35
    /** CRC-32 of a memo's whole audio. */
    const val AUDIO_CRC = 36
    /** A memo's number on the watch. */
    const val MEMO_ID = 37
    /** [Wear3PebbleAudio.MEMO_ASK]: a question to send now rather than a memo to keep. */
    const val MEMO_FLAGS = 38
    /** When a memo was recorded, epoch seconds. */
    const val RECORDED_AT = 39
    /** What the watch can do ([Wear3PebbleAudio.CAN_PLAY], [Wear3PebbleAudio.CAN_RECORD]), in its status request. */
    const val ABILITIES = 40

    val byName: Map<String, Int> = mapOf(
        "AUDIO" to AUDIO, "AUDIO_OFFSET" to AUDIO_OFFSET, "AUDIO_TOTAL" to AUDIO_TOTAL, "AUDIO_CRC" to AUDIO_CRC,
        "MEMO_ID" to MEMO_ID, "MEMO_FLAGS" to MEMO_FLAGS, "RECORDED_AT" to RECORDED_AT, "ABILITIES" to ABILITIES,
    )
}

/** The audio message types. Below 64 the watch sends them, from 64 the phone does. */
object Wear3PebbleTypes {
    /** A memo's audio is coming: [Wear3PebbleKeys.MEMO_ID], its bytes, CRC, recording time and flags. */
    const val MEMO_BEGIN = 10
    /** A piece of a memo's audio at [Wear3PebbleKeys.AUDIO_OFFSET]. */
    const val MEMO_DATA = 11
    /** All of a memo's audio went. */
    const val MEMO_END = 12
    /** The watch's speaker wants the reply's audio from [Wear3PebbleKeys.AUDIO_OFFSET] for [PebbleKeys.ASK_ID]. */
    const val SPEAKER_PULL = 13

    /** How a memo stands on the phone: [PebbleKeys.INDEX] one of [Wear3PebbleAudio.ACK_CONTINUE] and the rest. */
    const val MEMO_ACK = 72
    /** The reply's voice is ready to play on the watch: [PebbleKeys.ASK_ID], and its length so far. */
    const val SPEAKER_READY = 73
    /** A piece of it, at [Wear3PebbleKeys.AUDIO_OFFSET]; an empty one with a total means that's all. */
    const val SPEAKER_DATA = 74
}

/** What the watch sent about audio. */
sealed interface Wear3PebbleIncoming {
    data class MemoBegin(val id: Int, val bytes: Int, val crc: Int, val recordedAt: Long, val ask: Boolean, val chatId: String?, val askId: String? = null) : Wear3PebbleIncoming
    data class MemoData(val id: Int, val offset: Int, val audio: ByteArray) : Wear3PebbleIncoming
    data class MemoEnd(val id: Int) : Wear3PebbleIncoming
    data class SpeakerPull(val askId: String, val offset: Int) : Wear3PebbleIncoming
}

object Wear3PebbleAudio {
    /** Memo flag: a question, sent to Hermes now in the watch's chat, rather than a memo for the notes inbox. */
    const val MEMO_ASK = 1

    /** The watch can play streamed audio on its speaker. */
    const val CAN_PLAY = 1
    /** The watch can record its microphone itself (memos, questions written down on the phone). */
    const val CAN_RECORD = 2

    /** Status flags the phone adds (beside [PebbleLink.FLAG_OFF] and the rest). */
    const val FLAG_SPEAKER = 16
    /** Questions: Pebble's dictation first, the phone writes it down when that fails. */
    const val FLAG_PHONE_SPEECH = 32
    /** Questions: always recorded and written down on the phone. */
    const val FLAG_PHONE_SPEECH_ONLY = 64
    /** The phone takes memos. */
    const val FLAG_MEMOS = 128

    const val ACK_CONTINUE = 0
    const val ACK_STORED = 1
    const val ACK_RESTART = 2

    /** Memo audio: 8 kHz IMA ADPCM, two samples a byte. */
    const val MEMO_RATE = 8_000

    /** The most of a memo the phone takes: two minutes. */
    const val MAX_MEMO_BYTES = 120 * MEMO_RATE / 2 + 4_096

    /** Speaker audio per message, well inside the watch's 2 KB inbox. */
    const val SPEAKER_CHUNK = 1_024

    /** What [type] with these values is, or null when it's none of these (then [PebbleLink.decode] reads it). */
    fun decode(type: Int?, num: (Int) -> Int?, text: (Int) -> String?, bytes: (Int) -> ByteArray?): Wear3PebbleIncoming? = when (type) {
        Wear3PebbleTypes.MEMO_BEGIN -> Wear3PebbleIncoming.MemoBegin(
            id = num(Wear3PebbleKeys.MEMO_ID) ?: return null,
            bytes = num(Wear3PebbleKeys.AUDIO_TOTAL)?.takeIf { it in 1..MAX_MEMO_BYTES } ?: return null,
            crc = num(Wear3PebbleKeys.AUDIO_CRC) ?: 0,
            recordedAt = (num(Wear3PebbleKeys.RECORDED_AT) ?: 0).toLong() and 0xFFFFFFFFL,
            ask = ((num(Wear3PebbleKeys.MEMO_FLAGS) ?: 0) and MEMO_ASK) != 0,
            chatId = text(PebbleKeys.CHAT_ID)?.takeIf { it.isNotEmpty() },
            askId = text(PebbleKeys.ASK_ID)?.takeIf { it.isNotEmpty() },
        )
        Wear3PebbleTypes.MEMO_DATA -> Wear3PebbleIncoming.MemoData(
            id = num(Wear3PebbleKeys.MEMO_ID) ?: return null,
            offset = num(Wear3PebbleKeys.AUDIO_OFFSET)?.takeIf { it >= 0 } ?: return null,
            audio = bytes(Wear3PebbleKeys.AUDIO) ?: return null,
        )
        Wear3PebbleTypes.MEMO_END -> Wear3PebbleIncoming.MemoEnd(num(Wear3PebbleKeys.MEMO_ID) ?: return null)
        Wear3PebbleTypes.SPEAKER_PULL -> Wear3PebbleIncoming.SpeakerPull(
            askId = text(PebbleKeys.ASK_ID)?.takeIf { it.isNotEmpty() } ?: return null,
            offset = num(Wear3PebbleKeys.AUDIO_OFFSET)?.takeIf { it >= 0 } ?: 0,
        )
        else -> null
    }

    /** The phone's [status] with the audio [flags] added; an older watchapp ignores the bits it doesn't know. */
    fun withFlags(status: PebbleDict, flags: Int): PebbleDict {
        if (flags == 0) return status
        val now = (status[PebbleKeys.FLAGS] as? PebbleValue.Num)?.value ?: 0
        // Kyllene's Pebble switch off says nothing more.
        if (now and PebbleLink.FLAG_OFF != 0) return status
        return status + (PebbleKeys.FLAGS to PebbleValue.Num(now or flags))
    }

    /** The phone's answer about memo [id]: [ack], and how much of it the phone has ([offset]). */
    fun memoAck(id: Int, ack: Int, offset: Int): Map<Int, Any> = mapOf(
        PebbleKeys.TYPE to Wear3PebbleTypes.MEMO_ACK,
        Wear3PebbleKeys.MEMO_ID to id,
        PebbleKeys.INDEX to ack,
        Wear3PebbleKeys.AUDIO_OFFSET to offset,
    )

    /** The reply to [askId] can be played: [total] bytes so far, 0 while more is being made. */
    fun speakerReady(askId: String, total: Int): Map<Int, Any> = mapOf(
        PebbleKeys.TYPE to Wear3PebbleTypes.SPEAKER_READY,
        PebbleKeys.ASK_ID to askId,
        Wear3PebbleKeys.AUDIO_TOTAL to total,
    )

    /** [audio] from [offset] of the reply to [askId]; [total] once the whole is known (0 before). */
    fun speakerData(askId: String, offset: Int, audio: ByteArray, total: Int): Map<Int, Any> = mapOf(
        PebbleKeys.TYPE to Wear3PebbleTypes.SPEAKER_DATA,
        PebbleKeys.ASK_ID to askId,
        Wear3PebbleKeys.AUDIO_OFFSET to offset,
        Wear3PebbleKeys.AUDIO_TOTAL to total,
        Wear3PebbleKeys.AUDIO to audio,
    )
}

/** CRC-32 (IEEE, as zlib's), over [bytes]. */
fun wear3Crc32(bytes: ByteArray, start: Int = 0): Int {
    var crc = start.inv()
    for (b in bytes) {
        crc = crc xor (b.toInt() and 0xFF)
        repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1 }
    }
    return crc.inv()
}

/**
 * A memo arriving from the watch, piece by piece. The watch sends from where the phone says it has ([received]), so a
 * transfer cut off (the watch out of reach, the app closed) goes on from there next time rather than from the start.
 */
class Wear3PebbleMemo(val id: Int, val size: Int, val crc: Int, val recordedAt: Long, val ask: Boolean, val chatId: String?) {
    private val audio = ByteArray(size)

    /** How much has come, in order. */
    var received: Int = 0
        private set

    /** Takes [piece] at [offset]; false when it isn't the next piece (the watch is told where to go on from). */
    fun add(offset: Int, piece: ByteArray): Boolean {
        if (offset != received || offset + piece.size > size) return false
        piece.copyInto(audio, offset)
        received += piece.size
        return true
    }

    val complete: Boolean get() = received == size

    /** The whole memo, when it came complete and unchanged; null otherwise (it's asked for again). */
    fun whole(): ByteArray? = audio.takeIf { complete && (crc == 0 || wear3Crc32(it) == crc) }
}

/** IMA ADPCM, as the watch codes its memos: two 4-bit codes a byte, the low one first, from a silent start. */
object Wear3Adpcm {
    private val INDEX_STEP = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)
    private val STEPS = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97,
        107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
        876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428,
        4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350,
        22385, 24623, 27086, 29794, 32767,
    )

    fun decode(bytes: ByteArray): ShortArray {
        val out = ShortArray(bytes.size * 2)
        var predicted = 0
        var index = 0
        var n = 0
        fun step(code: Int) {
            val step = STEPS[index]
            var diff = step shr 3
            if (code and 4 != 0) diff += step
            if (code and 2 != 0) diff += step shr 1
            if (code and 1 != 0) diff += step shr 2
            predicted = (if (code and 8 != 0) predicted - diff else predicted + diff).coerceIn(-32768, 32767)
            index = (index + INDEX_STEP[code and 7]).coerceIn(0, STEPS.size - 1)
            out[n++] = predicted.toShort()
        }
        for (b in bytes) {
            step(b.toInt() and 0x0F)
            step((b.toInt() shr 4) and 0x0F)
        }
        return out
    }

    /** The coder the watch runs, for tests: [samples] to two codes a byte, the low one first. */
    fun encode(samples: ShortArray): ByteArray {
        val out = ByteArray((samples.size + 1) / 2)
        var predicted = 0
        var index = 0
        for (i in samples.indices) {
            val step = STEPS[index]
            var diff = samples[i] - predicted
            var code = 0
            if (diff < 0) {
                code = 8
                diff = -diff
            }
            var delta = step shr 3
            if (diff >= step) { code = code or 4; diff -= step; delta += step }
            if (diff >= step shr 1) { code = code or 2; diff -= step shr 1; delta += step shr 1 }
            if (diff >= step shr 2) { code = code or 1; delta += step shr 2 }
            predicted = (if (code and 8 != 0) predicted - delta else predicted + delta).coerceIn(-32768, 32767)
            index = (index + INDEX_STEP[code and 7]).coerceIn(0, STEPS.size - 1)
            out[i / 2] = (out[i / 2].toInt() or (code shl (if (i % 2 == 0) 0 else 4))).toByte()
        }
        return out
    }
}

/**
 * The watch's microphone is quiet and has a DC offset: the memo's average taken out, then one gain so its loudest
 * stretch is well up the scale (at most [maxGain] times), as speech-to-text hears best.
 */
fun wear3CleanSpeech(samples: ShortArray, maxGain: Float = 64f): ShortArray {
    if (samples.isEmpty()) return samples
    val mean = samples.sumOf { it.toLong() } / samples.size
    val centred = IntArray(samples.size) { samples[it] - mean.toInt() }
    // A 20 ms window's loudness, its loudest few percent as the speech level: clicks don't set the gain.
    val window = 160
    val levels = (0 until centred.size / window).map { w ->
        var sum = 0L
        for (i in w * window until (w + 1) * window) sum += abs(centred[i])
        sum / window
    }.sorted()
    val speech = levels.getOrNull((levels.size * 0.95).toInt().coerceAtMost(levels.size - 1)) ?: 0L
    val gain = if (speech <= 0) 1f else (6_000f / speech).coerceIn(1f, maxGain)
    return ShortArray(samples.size) { (centred[it] * gain).roundToInt().coerceIn(-32768, 32767).toShort() }
}

/** Turns decoded speech into what a Pebble's speaker plays: mono, 8 kHz, signed 8-bit (after hermes-wristbound, MIT). */
object Wear3PebbleSpeakerPcm {
    const val RATE = 8_000

    /** At most this much of a reply is played: two minutes. */
    const val MAX_SECONDS = 120

    fun toMono(interleaved: ShortArray, channels: Int): ShortArray {
        if (channels <= 1) return interleaved
        val frames = interleaved.size / channels
        return ShortArray(frames) { f ->
            var sum = 0
            for (c in 0 until channels) sum += interleaved[f * channels + c]
            (sum / channels).toShort()
        }
    }

    /** Down by averaging each output period's samples (a box filter); up by straight-line steps. */
    fun resample(mono: ShortArray, inRate: Int, outRate: Int = RATE): ShortArray {
        require(inRate > 0 && outRate > 0)
        if (inRate == outRate || mono.isEmpty()) return mono
        val count = (mono.size.toLong() * outRate / inRate).toInt()
        return if (inRate > outRate) {
            ShortArray(count) { i ->
                val from = (i.toLong() * inRate / outRate).toInt()
                val to = ((i + 1).toLong() * inRate / outRate).toInt().coerceIn(from + 1, mono.size)
                var sum = 0L
                for (j in from until to) sum += mono[j]
                (sum / (to - from)).toInt().toShort()
            }
        } else {
            ShortArray(count) { i ->
                val pos = i.toDouble() * inRate / outRate
                val j = pos.toInt().coerceAtMost(mono.size - 1)
                val k = (j + 1).coerceAtMost(mono.size - 1)
                val t = pos - j
                (mono[j] * (1 - t) + mono[k] * t).roundToInt().toShort()
            }
        }
    }

    /** To signed 8-bit, the loudest peak just under full scale: a watch speaker is small, and speech is often quiet. */
    fun toSigned8(samples: ShortArray): ByteArray {
        val peak = samples.maxOfOrNull { abs(it.toInt()) } ?: 0
        if (peak == 0) return ByteArray(samples.size)
        val scale = 120.0 / peak
        return ByteArray(samples.size) { (samples[it] * scale).roundToInt().coerceIn(-128, 127).toByte() }
    }

    fun forWatch(interleaved: ShortArray, sampleRate: Int, channels: Int): ByteArray {
        val mono = toMono(interleaved, channels)
        val limit = sampleRate.toLong() * MAX_SECONDS
        val bounded = if (mono.size > limit) mono.copyOf(limit.toInt()) else mono
        return toSigned8(resample(bounded, sampleRate))
    }
}
