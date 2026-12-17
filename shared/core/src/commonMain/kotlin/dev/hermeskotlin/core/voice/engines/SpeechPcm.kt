package dev.hermeskotlin.core.voice.engines

/** 16-bit little-endian PCM: the samples, their rate and how many channels are interleaved in them. */
class SpeechPcm(val bytes: ByteArray, val sampleRate: Int, val channels: Int) {
    /** How long it plays, in milliseconds. */
    val durationMs: Long get() = if (sampleRate <= 0 || channels <= 0) 0 else bytes.size / 2L / channels * 1000 / sampleRate

    /** Mono at [rate], channels averaged and the rate changed by linear interpolation: what a speech model takes. */
    fun monoAt(rate: Int): SpeechPcm {
        val frames = bytes.size / 2 / channels.coerceAtLeast(1)
        val mono = ShortArray(frames) { frame ->
            var sum = 0
            for (c in 0 until channels) sum += sample(frame * channels + c)
            (sum / channels).toShort()
        }
        if (rate == sampleRate || frames == 0) return SpeechPcm(mono.toLittleEndian(), sampleRate, 1)
        val outFrames = (frames.toLong() * rate / sampleRate).toInt()
        val step = sampleRate.toDouble() / rate
        val out = ShortArray(outFrames) { i ->
            val at = i * step
            val left = at.toInt().coerceAtMost(frames - 1)
            val right = (left + 1).coerceAtMost(frames - 1)
            val t = at - left
            (mono[left] * (1 - t) + mono[right] * t).toInt().toShort()
        }
        return SpeechPcm(out.toLittleEndian(), rate, 1)
    }

    /** The samples as floats in -1..1, as sherpa-onnx takes them. */
    fun floats(): FloatArray = FloatArray(bytes.size / 2) { sample(it) / 32768f }

    private fun sample(index: Int): Int = (bytes[2 * index].toInt() and 0xFF) or (bytes[2 * index + 1].toInt() shl 8)

    companion object {
        /**
         * The PCM inside a WAV file: its `fmt ` chunk must say 16-bit integer PCM (format 1, or the extensible format
         * 0xFFFE). Null for anything else (a compressed recording, a broken file), which only the gateway can read.
         */
        fun fromWav(wav: ByteArray): SpeechPcm? {
            if (wav.size < 12 || wav.decodeToString(0, 4) != "RIFF" || wav.decodeToString(8, 12) != "WAVE") return null
            var at = 12
            var rate = 0
            var channels = 0
            var bits = 0
            var format = 0
            while (at + 8 <= wav.size) {
                val id = wav.decodeToString(at, at + 4)
                val size = wav.intLe(at + 4)
                val body = at + 8
                when (id) {
                    "fmt " -> if (body + 16 <= wav.size) {
                        format = wav.shortLe(body)
                        channels = wav.shortLe(body + 2)
                        rate = wav.intLe(body + 4)
                        bits = wav.shortLe(body + 14)
                    }
                    "data" -> {
                        if ((format != 1 && format != 0xFFFE) || bits != 16 || channels <= 0 || rate <= 0) return null
                        // A recorder that never went back to write the size leaves it 0 or too big: the rest is data.
                        val end = if (size <= 0 || body + size > wav.size) wav.size else body + size
                        val length = (end - body) / (2 * channels) * (2 * channels)
                        return SpeechPcm(wav.copyOfRange(body, body + length), rate, channels)
                    }
                }
                if (size < 0) return null
                at = body + size + (size and 1)
            }
            return null
        }

        private fun ByteArray.intLe(at: Int): Int =
            (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8) or ((this[at + 2].toInt() and 0xFF) shl 16) or (this[at + 3].toInt() shl 24)

        private fun ByteArray.shortLe(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

        private fun ShortArray.toLittleEndian(): ByteArray {
            val out = ByteArray(size * 2)
            for (i in indices) {
                out[2 * i] = this[i].toInt().toByte()
                out[2 * i + 1] = (this[i].toInt() shr 8).toByte()
            }
            return out
        }
    }
}
