package dev.hermeskotlin.core.voice.engines

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/*
 * Downloading model files pinned by size and hash, as the Kokoro pack does (FileKokoroVoice) and the hands-free
 * listening packs do (FileHandsFreePack): each file goes to `<path>.part`, carries on with a `Range` request, and is
 * put in place only once its size and hash match.
 */

/** Fetches [file] from [url] into [target] through `<target>.part`; throws when it stops short or doesn't match. */
internal suspend fun fetchPinnedFile(http: HttpClient, file: KokoroFile, target: File, url: String, progress: (Long) -> Unit) {
    val part = File(target.path + PINNED_PART)
    if (part.length() > file.bytes || !file.sha256) part.delete()
    val digest = MessageDigest.getInstance("SHA-256")
    var have = part.length()
    if (have > 0) part.inputStream().use { input -> digest.feedPinned(input) }
    if (have < file.bytes) {
        http.prepareGet(url) {
            if (have > 0) header(HttpHeaders.Range, "bytes=$have-")
            timeout {
                requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                socketTimeoutMillis = PINNED_SOCKET_TIMEOUT_MS
            }
        }.execute { response ->
            val append = when (response.status) {
                HttpStatusCode.PartialContent -> have > 0
                HttpStatusCode.OK -> false
                else -> throw IOException("${file.path}: HTTP ${response.status.value}")
            }
            if (!append) {
                have = 0
                digest.reset()
            }
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(PINNED_BUFFER)
            FileOutputStream(part, append).use { out ->
                while (true) {
                    val n = channel.readAvailable(buffer, 0, buffer.size)
                    if (n < 0) break
                    if (n == 0) continue
                    if (have + n > file.bytes) throw ModelDownloadException(SpeechModelProblem.Checksum, "${file.path} is bigger than it should be")
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    have += n
                    progress(have)
                }
            }
        }
    }
    if (have != file.bytes) throw IOException("${file.path}: the download stopped at $have of ${file.bytes} bytes")
    val hash = if (file.sha256) digest.digest().toPinnedHex() else gitBlobSha1(part.readBytes())
    if (hash != file.hash) {
        part.delete()
        throw ModelDownloadException(SpeechModelProblem.Checksum, "${file.path} doesn't match its hash")
    }
    if (!part.renameTo(target)) throw IOException("Couldn't move ${file.path} into place")
}

/** The SHA-256 of [target], streamed. */
internal fun pinnedSha256(target: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    target.inputStream().use { input -> digest.feedPinned(input) }
    return digest.digest().toPinnedHex()
}

/** How much of [file] is already on disk under [root], whole or as its `.part`. */
internal fun pinnedPartBytes(root: File, file: KokoroFile): Long {
    val whole = File(root, file.path)
    return if (whole.length() == file.bytes) file.bytes else File(root, file.path + PINNED_PART).length().coerceAtMost(file.bytes)
}

private fun MessageDigest.feedPinned(input: InputStream) {
    val buffer = ByteArray(PINNED_BUFFER)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return
        update(buffer, 0, n)
    }
}

internal fun ByteArray.toPinnedHex(): String = joinToString("") { "%02x".format(it) }

internal const val PINNED_PART = ".part"
private const val PINNED_BUFFER = 64 * 1024
private const val PINNED_SOCKET_TIMEOUT_MS = 60_000L
