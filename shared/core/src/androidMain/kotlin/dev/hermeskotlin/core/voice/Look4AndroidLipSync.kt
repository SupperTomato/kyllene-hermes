package dev.hermeskotlin.core.voice

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.hermeskotlin.core.look4.Look4LipSync
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** During AudioTrack's final drain, its playback head may reset. Keep time from the last reported frame. */
internal class Look4TrackMouth(
    private val rate: Int,
    channels: Int,
    head: () -> Long,
    paused: () -> Boolean,
) {
    @Volatile private var drainAt = -1L
    @Volatile private var drainMs = 0L
    private val mouth = Look4LipSync.stream(rate, channels) {
        if (paused()) -rate.toLong() else drainAt.takeIf { it >= 0 }?.let { it + drainMs * rate / 1000 } ?: head()
    }

    fun feed(bytes: ByteArray, start: Int, length: Int) { mouth?.feed(bytes, start, length) }
    fun draining(frame: Long) {
        mouth?.finishInput()
        drainAt = frame
    }
    fun advance(ms: Long) { drainMs += ms }
    fun end() { mouth?.end() }
}

/** Read only the PCM payload of a 16-bit RIFF WAV clip. Compressed clips keep their normal playback. */
internal fun look4WavMouth(bytes: ByteArray, positionMs: () -> Long): Look4LipSync.Stream? {
    if (!Look4LipSync.observed || bytes.size < 44) return null
    fun tag(at: Int, expected: String) = expected.indices.all { bytes[at + it].toInt() == expected[it].code }
    fun uint(at: Int, size: Int): Long = (0 until size).sumOf { (bytes[at + it].toLong() and 255) shl (8 * it) }
    if (!tag(0, "RIFF") || !tag(8, "WAVE")) return null
    var rate = 0
    var channels = 0
    var cursor = 12
    while (cursor <= bytes.size - 8) {
        val length = uint(cursor + 4, 4)
        val start = cursor + 8
        val end = start + length
        if (end > bytes.size) return null
        if (tag(cursor, "fmt ") && length >= 16) {
            if (uint(start, 2) != 1L || uint(start + 14, 2) != 16L) return null
            channels = uint(start + 2, 2).toInt()
            rate = uint(start + 4, 4).toInt()
            if (channels !in 1..2 || rate !in 8000..192000) return null
        }
        if (tag(cursor, "data") && rate > 0) return Look4LipSync.stream(rate, channels) {
            val ms = positionMs()
            if (ms < 0) -rate.toLong() else ms * rate / 1000
        }?.also { mouth ->
            mouth.feed(bytes, start, length.toInt())
            mouth.finishInput()
        }
        if (end + (length % 2) > bytes.size) return null
        cursor = (end + (length % 2)).toInt()
    }
    return null
}

/** Decode a copy of a compressed clip for its envelope, independent of the player and its audio route. */
internal suspend fun look4DecodeClipMouth(file: File, positionMs: () -> Long, onStream: (Look4LipSync.Stream) -> Unit) {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return
        val format = extractor.getTrackFormat(track)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return
        if (mime == "audio/raw") return
        extractor.selectTrack(track)
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var doneReading = false
            var mouth: Look4LipSync.Stream? = null
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!doneReading) {
                    val input = codec.dequeueInputBuffer(CODEC_WAIT_US)
                    if (input >= 0) {
                        val buffer = codec.getInputBuffer(input) ?: return
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            doneReading = true
                        } else {
                            codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, CODEC_WAIT_US)
                if (output < 0) continue
                try {
                    if (info.size > 0) {
                        if (mouth == null) {
                            val result = codec.getOutputFormat(output)
                            val rate = result.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val channels = result.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (rate !in 8000..192000 || channels !in 1..2) return
                            if (result.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                result.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                            ) return
                            mouth = Look4LipSync.stream(rate, channels) {
                                val ms = positionMs()
                                if (ms < 0) -rate.toLong() else ms * rate / 1000
                            } ?: return
                            onStream(mouth)
                        }
                        val buffer = codec.getOutputBuffer(output) ?: return
                        val bytes = ByteArray(info.size)
                        buffer.position(info.offset)
                        buffer.get(bytes)
                        mouth.feed(bytes)
                    }
                } finally {
                    codec.releaseOutputBuffer(output, false)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    mouth?.finishInput()
                    return
                }
            }
        } finally {
            codec.release()
        }
    } finally {
        extractor.release()
    }
}

private const val CODEC_WAIT_US = 10_000L
