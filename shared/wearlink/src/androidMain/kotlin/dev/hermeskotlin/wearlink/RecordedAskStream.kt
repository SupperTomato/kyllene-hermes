package dev.hermeskotlin.wearlink

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * A [RecordedAsk] down a channel, as [RecordedAsk.write] of [ask] and [audio]'s bytes would make it, written a piece
 * at a time from the file, so a long Talk recording is never all in the watch's memory.
 */
fun writeRecordedAsk(output: OutputStream, ask: WatchAsk, audio: File) {
    output.write(RecordedAsk.write(ask, ByteArray(0)))
    audio.inputStream().use { it.copyTo(output, RECORDED_ASK_CHUNK) }
    output.flush()
}

/**
 * A [RecordedAsk] read as it arrives: its header first, then the recording, however long Talk ran (it has no time
 * limit; only a stream far past any recording, [RECORDED_ASK_MAX_AUDIO], is refused). Null when the stream isn't one.
 */
fun readRecordedAsk(stream: InputStream): Pair<WatchAsk, ByteArray>? {
    val input = DataInputStream(stream)
    val prefix = ByteArray(4)
    if (!input.readAll(prefix)) return null
    val size = RecordedAsk.headerSize(prefix)?.takeIf { it <= RECORDED_ASK_MAX_HEADER } ?: return null
    val header = ByteArray(size)
    if (!input.readAll(header)) return null
    val ask = RecordedAsk.header(header) ?: return null
    val audio = ByteArrayOutputStream()
    val buffer = ByteArray(RECORDED_ASK_CHUNK)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        audio.write(buffer, 0, read)
        if (audio.size() > RECORDED_ASK_MAX_AUDIO) return null
    }
    return ask to audio.toByteArray()
}

private fun DataInputStream.readAll(bytes: ByteArray): Boolean = try {
    readFully(bytes)
    true
} catch (_: EOFException) {
    false
}

private const val RECORDED_ASK_CHUNK = 64 * 1024

/** An ask's header is a few hundred bytes of JSON; past this the stream isn't one. */
private const val RECORDED_ASK_MAX_HEADER = 64 * 1024

/** Over an hour of 16 kHz speech: past this the stream isn't a recording (and would only run the phone out of memory). */
internal const val RECORDED_ASK_MAX_AUDIO = 128 * 1024 * 1024
