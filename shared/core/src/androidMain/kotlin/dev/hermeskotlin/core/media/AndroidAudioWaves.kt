package dev.hermeskotlin.core.media

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder

/**
 * Waveforms decoded on the phone (after avifenesh/hermes-android-app's Waves.decode, MIT): the first audio track to PCM
 * with MediaExtractor and MediaCodec, the peak of each slice kept ([PeakMeter]), the length measured from the decoded
 * frames (the container's where none were). At most two decodes at once, so a chat full of voice notes doesn't take
 * every core; a file over [WaveDecodeBounds.MAX_BYTES], a stuck decoder or one past its time budget gives null peaks.
 */
class AndroidAudioWaveDecoder : AudioWaveDecoder {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val decoding: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(2)

    override suspend fun decode(source: PlaySource, buckets: Int): AudioWave = withContext(decoding) {
        val ex = MediaExtractor()
        var containerMs = 0L
        try {
            when (source) {
                is PlaySource.Gateway -> ex.setDataSource(source.url, source.headers)
                is PlaySource.Web -> ex.setDataSource(source.url, emptyMap())
                is PlaySource.Bytes -> {
                    if (source.bytes.size > WaveDecodeBounds.MAX_BYTES) return@withContext AudioWave(0, null)
                    ex.setDataSource(BytesSource(source.bytes))
                }
                else -> return@withContext AudioWave(0, null)
            }
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return@withContext AudioWave(0, null)
            val fmt = ex.getTrackFormat(track)
            if (fmt.containsKey(MediaFormat.KEY_DURATION)) containerMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000
            ex.selectTrack(track)
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            var meter = PeakMeter(rate)
            val info = MediaCodec.BufferInfo()
            var shorts = ShortArray(0)
            var floats = FloatArray(0)
            var inputDone = false
            var read = 0L
            val context = currentCoroutineContext()
            val end = WaveDecodeBounds.pump(
                step = {
                    var moved = false
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            moved = true
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0 || read > WaveDecodeBounds.MAX_BYTES) {
                                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                read += n
                                codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o >= 0 -> {
                            val out = codec.getOutputBuffer(o)
                            if (out != null && info.size > 0) {
                                out.position(info.offset)
                                out.limit(info.offset + info.size)
                                out.order(ByteOrder.nativeOrder())
                                if (float) {
                                    val fb = out.asFloatBuffer()
                                    val n = fb.remaining()
                                    if (floats.size < n) floats = FloatArray(n)
                                    fb.get(floats, 0, n)
                                    meter.addFloat(floats, n, channels)
                                } else {
                                    val sb = out.asShortBuffer()
                                    val n = sb.remaining()
                                    if (shorts.size < n) shorts = ShortArray(n)
                                    sb.get(shorts, 0, n)
                                    meter.addPcm16(shorts, n, channels)
                                }
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) PumpStep.End else PumpStep.Progress
                        }
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            float = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                            if (meter.frames == 0L) meter = PeakMeter(rate)
                            PumpStep.Progress
                        }
                        moved -> PumpStep.Progress
                        else -> PumpStep.Idle
                    }
                },
                close = {
                    runCatching { codec.stop() }
                    codec.release()
                },
                now = { android.os.SystemClock.elapsedRealtime() },
                budgetMs = WaveDecodeBounds.budgetMs(containerMs),
                checkActive = { context.ensureActive() },
                open = {
                    codec.configure(fmt, null, null, 0)
                    codec.start()
                },
            )
            // Part of a wave would misdraw the clip.
            if (end != PumpEnd.Done || read > WaveDecodeBounds.MAX_BYTES) return@withContext AudioWave(containerMs, null)
            val measured = if (meter.frames > 0) meter.frames * 1000 / rate else 0L
            AudioWave(if (measured > 0) measured else containerMs, meter.finish(buckets))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AudioWave(containerMs, null)
        } finally {
            ex.release()
        }
    }

    /** A clip held in memory, for MediaExtractor. */
    private class BytesSource(private val bytes: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size.toLong(), bytes.size - position).toInt()
            System.arraycopy(bytes, position.toInt(), buffer, offset, n)
            return n
        }

        override fun getSize(): Long = bytes.size.toLong()

        override fun close() = Unit
    }
}
