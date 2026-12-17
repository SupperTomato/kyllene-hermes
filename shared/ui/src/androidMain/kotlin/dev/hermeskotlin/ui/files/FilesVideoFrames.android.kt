package dev.hermeskotlin.ui.files

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import dev.hermeskotlin.core.chat.OutgoingAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.random.Random

internal actual suspend fun filesVideoFrames(video: OutgoingAttachment, maxEdge: Int): List<OutgoingAttachment> {
    // A clip read as it's sent is copied aside first: the retriever needs to seek in it.
    val spooled = video.source?.let { source ->
        withContext(Dispatchers.IO) {
            val file = File.createTempFile("frames-", ".video")
            try {
                source.open().use { reader ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = reader.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                        }
                    }
                }
                file
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        }
    }
    return withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            if (spooled != null) retriever.setDataSource(spooled.absolutePath) else retriever.setDataSource(FilesBytesSource(video.bytes))
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            filesFrameTimes(duration).mapIndexedNotNull { i, ms ->
                val frame = if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxEdge, maxEdge)
                } else {
                    retriever.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } ?: return@mapIndexedNotNull null
                val upload = frame.filesScaledTo(maxEdge)
                OutgoingAttachment(
                    "att-${Random.nextLong().toULong().toString(16)}",
                    filesFrameName(video.name, i),
                    "image/jpeg",
                    upload.filesJpeg(85),
                    thumbnail = upload.filesScaledTo(320).filesJpeg(80),
                )
            }
        } finally {
            runCatching { retriever.release() }
            spooled?.delete()
        }
    }
}

private class FilesBytesSource(private val bytes: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= bytes.size) return -1
        val n = minOf(size, bytes.size - position.toInt())
        System.arraycopy(bytes, position.toInt(), buffer, offset, n)
        return n
    }

    override fun getSize(): Long = bytes.size.toLong()

    override fun close() {}
}

internal fun Bitmap.filesScaledTo(maxEdge: Int): Bitmap {
    val edge = max(width, height)
    if (edge <= maxEdge) return this
    val scale = maxEdge.toFloat() / edge
    return Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
}

internal fun Bitmap.filesJpeg(quality: Int): ByteArray =
    ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
