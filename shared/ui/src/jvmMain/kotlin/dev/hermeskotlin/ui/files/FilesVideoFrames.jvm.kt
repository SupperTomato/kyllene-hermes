package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.voice.desktopFfmpegFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.random.Random

/** On the desktop, through ffmpeg when there is one (as spoken replies use it); none, no frames. */
internal actual suspend fun filesVideoFrames(video: OutgoingAttachment, maxEdge: Int): List<OutgoingAttachment> {
    val ffmpeg = desktopFfmpegFile ?: return emptyList()
    return withContext(Dispatchers.IO) {
        val dir = kotlin.io.path.createTempDirectory("kyllene-frames").toFile()
        try {
            val clip = File(dir, "clip")
            val source = video.source
            if (source != null) {
                source.open().use { reader ->
                    clip.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = reader.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                        }
                    }
                }
            } else {
                clip.writeBytes(video.bytes)
            }
            val probe = run(ffmpeg, listOf("-hide_banner", "-i", clip.absolutePath))
            val duration = filesFfmpegDurationMs(probe) ?: 0L
            filesFrameTimes(duration).mapIndexedNotNull { i, ms ->
                val out = File(dir, "f$i.jpg")
                run(ffmpeg, listOf(
                    "-hide_banner", "-loglevel", "error", "-y", "-ss", "%.3f".format(java.util.Locale.ROOT, ms / 1000.0),
                    "-i", clip.absolutePath, "-frames:v", "1",
                    "-vf", "scale='min($maxEdge,iw)':'min($maxEdge,ih)':force_original_aspect_ratio=decrease",
                    "-q:v", "3", out.absolutePath,
                ))
                if (!out.isFile || out.length() == 0L) return@mapIndexedNotNull null
                val bytes = out.readBytes()
                val thumb = ImageIO.read(out)?.let { thumbnail(it, 320) }
                OutgoingAttachment("att-${Random.nextLong().toULong().toString(16)}", filesFrameName(video.name, i), "image/jpeg", bytes, thumbnail = thumb)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}

/** ffmpeg's `Duration: 00:01:02.34` in milliseconds; null when it didn't say. */
internal fun filesFfmpegDurationMs(output: String): Long? {
    val match = Regex("""Duration:\s*(\d+):(\d{2}):(\d{2})(?:\.(\d+))?""").find(output) ?: return null
    val (h, m, s) = match.destructured
    val fraction = match.groupValues[4].take(3).padEnd(3, '0').ifEmpty { "000" }.toLong()
    return ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + fraction
}

private fun run(ffmpeg: File, args: List<String>): String {
    val process = ProcessBuilder(listOf(ffmpeg.absolutePath) + args).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    if (!process.waitFor(30, TimeUnit.SECONDS)) process.destroyForcibly()
    return output
}

private fun thumbnail(image: BufferedImage, edge: Int): ByteArray {
    val scale = minOf(1.0, edge.toDouble() / maxOf(image.width, image.height))
    val w = (image.width * scale).toInt().coerceAtLeast(1)
    val h = (image.height * scale).toInt().coerceAtLeast(1)
    val small = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    small.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        drawImage(image, 0, 0, w, h, null)
        dispose()
    }
    return ByteArrayOutputStream().also { ImageIO.write(small, "jpg", it) }.toByteArray()
}
