package dev.hermeskotlin.core.voice.qwen

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.sqrt

actual fun qwenLivePlatform(): QwenLivePlatform? = JvmQwenLivePlatform(OkHttpQwenSockets()) { DesktopQwenAudio() }

/**
 * A Qwen call's sound on the desktop, through Java Sound's default devices. A desktop has no echo canceller Luna can
 * reach, so while the voice plays (and a moment after) the microphone sends silence: a speaker would otherwise cut the
 * voice off with its own sound. Talking over the voice needs headphones and isn't heard until it stops.
 */
class DesktopQwenAudio : QwenAudio {
    @Volatile private var closed = false
    @Volatile private var micLevel = 0f
    @Volatile private var lastSoundAt = 0L
    private var mic: TargetDataLine? = null
    private var speaker: SourceDataLine? = null
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val generation = AtomicInteger()

    override fun start(onFrame: (ByteArray) -> Unit) {
        val output = AudioSystem.getSourceDataLine(AudioFormat(QWEN_OUTPUT_SAMPLE_RATE.toFloat(), 16, 1, true, false))
        output.open()
        output.start()
        speaker = output
        thread(name = "qwen-live-voice", isDaemon = true) {
            try {
                while (!closed) {
                    val chunk = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    val gen = generation.get()
                    var offset = 0
                    while (offset < chunk.size && gen == generation.get() && !closed) {
                        val n = min(chunk.size - offset, 4_800)
                        output.write(chunk, offset, n)
                        offset += n
                        lastSoundAt = System.currentTimeMillis()
                    }
                }
            } catch (_: Exception) {
            }
        }
        val input = try {
            AudioSystem.getTargetDataLine(AudioFormat(QWEN_INPUT_SAMPLE_RATE.toFloat(), 16, 1, true, false)).apply {
                open()
                start()
            }
        } catch (e: Exception) {
            close()
            throw IllegalStateException("The microphone isn't available.", e)
        }
        mic = input
        thread(name = "qwen-live-mic", isDaemon = true) {
            val chunk = ByteArray(QWEN_INPUT_CHUNK_SAMPLES * 2)
            try {
                while (!closed) {
                    val read = input.read(chunk, 0, chunk.size)
                    if (read <= 0) continue
                    val pcm = chunk.copyOf(read)
                    if (speaking()) {
                        micLevel = 0f
                        onFrame(ByteArray(read))
                    } else {
                        micLevel = level(pcm)
                        onFrame(pcm)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    override fun play(pcm: ByteArray) {
        if (!closed && pcm.isNotEmpty()) queue.offer(pcm)
    }

    override fun flush() {
        generation.incrementAndGet()
        queue.clear()
        runCatching { speaker?.flush() }
    }

    override fun speaking(): Boolean = queue.isNotEmpty() || System.currentTimeMillis() - lastSoundAt < TAIL_MS

    override fun micLevel(): Float = micLevel

    override fun close() {
        if (closed) return
        closed = true
        queue.clear()
        runCatching { mic?.stop(); mic?.close() }
        runCatching { speaker?.stop(); speaker?.flush(); speaker?.close() }
    }

    private fun level(pcm: ByteArray): Float {
        val count = pcm.size / 2
        if (count == 0) return 0f
        var sum = 0.0
        for (i in 0 until count) {
            val sample = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xFF)).toShort().toDouble()
            sum += sample * sample
        }
        return min(1.0, sqrt(sum / count) / 256.0 / 42.0).toFloat()
    }

    private companion object {
        /** What's written plays a little after; the room's echo of it lasts a moment more. */
        const val TAIL_MS = 400L
    }
}
