package dev.hermeskotlin.core.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.security.MessageDigest

/** What downloading and checking an update's file came to. */
sealed interface VerifiedFile {
    /** The file, checked against the release's SHA-256. */
    data class Ready(val file: File) : VerifiedFile

    /** The release gives no checksum for it: it isn't fetched here. */
    data object NoChecksum : VerifiedFile

    /** The file isn't the one the release published; it was deleted. */
    data object Mismatch : VerifiedFile
    data class Failed(val reason: String) : VerifiedFile
}

/**
 * Downloads [update]'s file into [dir] and checks its SHA-256 against the release's (GitHub's digest, else the
 * `.sha256` file beside it) before saying it's [VerifiedFile.Ready]. A file already there that checks out is used
 * as it is; one that doesn't is deleted. Nothing is ever kept that didn't match.
 */
suspend fun downloadVerified(
    update: AppUpdate,
    dir: File,
    onProgress: (percent: Int?) -> Unit = {},
    onVerifying: () -> Unit = {},
): VerifiedFile = withContext(Dispatchers.IO) {
    val url = update.downloadUrl ?: return@withContext VerifiedFile.NoChecksum
    try {
        val expected = parseSha256(update.sha256) ?: update.checksumUrl?.let { parseSha256(readSmall(it)) }
            ?: return@withContext VerifiedFile.NoChecksum
        dir.mkdirs()
        val name = url.substringAfterLast('/').substringBefore('?').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update" }
        val target = File(dir, name)
        if (target.isFile) {
            onVerifying()
            if (sha256Matches(expected, sha256Of(target))) return@withContext VerifiedFile.Ready(target)
            target.delete()
        }
        val part = File(dir, "$name.part")
        val actual = fetchHashing(url, part, onProgress)
        onVerifying()
        if (!sha256Matches(expected, actual)) {
            part.delete()
            return@withContext VerifiedFile.Mismatch
        }
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        VerifiedFile.Ready(target)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        VerifiedFile.Failed(e.message ?: e::class.simpleName ?: "failed")
    }
}

/** [file]'s SHA-256, as hex. */
fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return hexOf(digest.digest())
}

private fun open(url: String): URLConnection = URL(url).openConnection().apply {
    connectTimeout = 20_000
    readTimeout = 60_000
    setRequestProperty("User-Agent", "herald-android")
    (this as? HttpURLConnection)?.instanceFollowRedirects = true
}

private fun URLConnection.checked(): URLConnection {
    val http = this as? HttpURLConnection ?: return this
    val code = http.responseCode
    if (code !in 200..299) error("HTTP $code")
    return this
}

/** A checksum file: at most a few KB is read. */
private fun readSmall(url: String): String? = runCatching {
    open(url).checked().getInputStream().use { input ->
        val buffer = ByteArray(4096)
        var size = 0
        while (size < buffer.size) {
            val n = input.read(buffer, size, buffer.size - size)
            if (n < 0) break
            size += n
        }
        buffer.copyOf(size).decodeToString()
    }
}.getOrNull()

private suspend fun fetchHashing(url: String, part: File, onProgress: (Int?) -> Unit): String {
    val connection = open(url).checked()
    val total = connection.contentLengthLong.takeIf { it > 0 }
    val digest = MessageDigest.getInstance("SHA-256")
    var done = 0L
    var lastPercent = -1
    connection.getInputStream().use { input ->
        part.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                kotlin.coroutines.coroutineContext.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                done += n
                // Each whole percent once; with no size known, once.
                val percent = total?.let { (done * 100 / it).toInt().coerceIn(0, 100) } ?: -2
                if (percent != lastPercent) {
                    lastPercent = percent
                    onProgress(percent.takeIf { it >= 0 })
                }
            }
        }
    }
    return hexOf(digest.digest())
}
