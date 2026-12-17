package dev.hermeskotlin.android.wear3

import android.media.MediaCodec
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The pendant's Opus frames to 16-bit PCM, with Android's own Opus decoder (MediaCodec, `audio/opus`): no library.
 * Frames go in the order they were sent ([dev.hermeskotlin.wearlink.Wear3PendantOrder]); [finish] returns what they
 * say, little-endian, mono at [sampleRate]. One recording each.
 */
internal class Wear3OpusDecoder(private val sampleRate: Int = 16_000) : AutoCloseable {
    private val codec: MediaCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
    private val pcm = ByteArrayOutputStream()
    private val info = MediaCodec.BufferInfo()
    private var timeUs = 0L

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRate, 1)
        format.setByteBuffer("csd-0", ByteBuffer.wrap(opusHead(sampleRate)))
        // No pre-skip and an 80 ms seek pre-roll, both in nanoseconds, as Android's decoder wants them.
        format.setByteBuffer("csd-1", nanos(0))
        format.setByteBuffer("csd-2", nanos(80_000_000))
        codec.configure(format, null, null, 0)
        codec.start()
    }

    /** One frame; a broken one is skipped. */
    fun frame(opus: ByteArray) {
        if (opus.isEmpty()) return
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index < 0) return
        codec.getInputBuffer(index)?.apply {
            clear()
            put(opus)
        }
        codec.queueInputBuffer(index, 0, opus.size, timeUs, 0)
        // 20 ms a frame at most; the time only has to grow.
        timeUs += 20_000
        drain(endOfStream = false)
    }

    /** Everything decoded, once the last frame is in. */
    fun finish(): ByteArray {
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index >= 0) codec.queueInputBuffer(index, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(endOfStream = true)
        return pcm.toByteArray()
    }

    private fun drain(endOfStream: Boolean) {
        var idle = 0
        while (true) {
            val out = codec.dequeueOutputBuffer(info, if (endOfStream) TIMEOUT_US else 0)
            when {
                out >= 0 -> {
                    idle = 0
                    codec.getOutputBuffer(out)?.let { buffer ->
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val bytes = ByteArray(info.size)
                        buffer.get(bytes)
                        pcm.write(bytes)
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                else -> if (!endOfStream || ++idle > 50) return
            }
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
    }

    private companion object {
        const val TIMEOUT_US = 10_000L

        /** The Ogg Opus identification header Android's decoder takes as its first codec-specific data. */
        fun opusHead(rate: Int): ByteArray = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusHead".encodeToByteArray())
            put(1) // version
            put(1) // channels
            putShort(0) // pre-skip
            putInt(rate)
            putShort(0) // output gain
            put(0) // mapping family
        }.array()

        fun nanos(value: Long): ByteBuffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).apply { flip() }
    }
}
