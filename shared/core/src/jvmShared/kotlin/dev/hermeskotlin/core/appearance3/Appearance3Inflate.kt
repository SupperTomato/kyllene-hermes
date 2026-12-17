package dev.hermeskotlin.core.appearance3

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

internal actual fun appearance3InflateRaw(data: ByteArray, maxBytes: Int): ByteArray {
    val inflater = Inflater(true)
    try {
        inflater.setInput(data)
        val out = ByteArrayOutputStream(minOf(maxBytes, maxOf(1024, data.size * 4)))
        val buffer = ByteArray(16 * 1024)
        while (!inflater.finished()) {
            val n = inflater.inflate(buffer)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            if (out.size() + n > maxBytes) throw Appearance3VsixException("A file in the package is too large.")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    } finally {
        inflater.end()
    }
}
