package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.chat.AttachmentUploads
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random

/** What a change to the gateway's files came to. */
sealed interface FilesOpResult {
    data object Done : FilesOpResult

    /** Something is already at that path: an upload asks before replacing it. */
    data object Exists : FilesOpResult

    /** A folder with things in it: deleting it takes everything in it, so the app asks again. */
    data object NotEmpty : FilesOpResult

    /** This gateway can't do it (no such route, or its backend doesn't rename); [detail] is its own words. */
    data class NotSupported(val detail: String? = null) : FilesOpResult

    data object Expired : FilesOpResult

    data class Failed(val message: String) : FilesOpResult
}

/**
 * The write side of the gateway's files, for the file manager (hermes_cli/web_routers/files.py, the routes Hermes
 * Desktop's file browser uses): upload into a folder (`POST /api/files/upload-stream`), make a folder
 * (`POST /api/files/mkdir`), rename in place (`POST /api/fs/rename`), delete (`DELETE /api/files`). All of them go
 * through the gateway's own checks: its managed-files root when it has one locked, and its refusal to touch
 * credential stores. Moving an entry to another folder needs the `POST /api/files/move` route of the
 * port3-files-attachments gateway patch; without it [move] says [FilesOpResult.NotSupported].
 */
class FilesManagerApi(private val client: HttpClient) {

    suspend fun makeFolder(url: GatewayUrl, path: String): FilesOpResult = outcome(
        apiCall {
            client.post(url.resolve("api/files/mkdir")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("path", path) })
            }
        },
    )

    /** Renames [path] to [name] in its own folder, through [profile]'s file system. */
    suspend fun rename(url: GatewayUrl, profile: String?, path: String, name: String): FilesOpResult = outcome(
        apiCall {
            client.post(url.resolve("api/fs/rename")) {
                profile?.let { parameter("profile", it) }
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("path", path)
                    put("name", name)
                })
            }
        },
        missingRoute = true,
    )

    /** Deletes [path]; a folder with things in it only with [recursive], else [FilesOpResult.NotEmpty]. */
    suspend fun delete(url: GatewayUrl, path: String, recursive: Boolean): FilesOpResult {
        val result = apiCall {
            client.delete(url.resolve("api/files")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("path", path)
                    put("recursive", recursive)
                })
            }
        }
        // The gateway's rmdir of a folder with things in it.
        if (!recursive && result is ApiResult.Failed && result.status == 409) return FilesOpResult.NotEmpty
        return outcome(result)
    }

    /** Moves [path] into the folder [toFolder], keeping its name (the gateway patch's `POST /api/files/move`). */
    suspend fun move(url: GatewayUrl, path: String, toFolder: String): FilesOpResult = outcome(
        apiCall {
            client.post(url.resolve("api/files/move")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("path", path)
                    put("to_dir", toFolder)
                })
            }
        },
        missingRoute = true,
    )

    /**
     * Puts [file] into [folder] under its own name, streamed. Without [overwrite] a file already there is left
     * alone and [FilesOpResult.Exists] comes back, so the app can ask first. [onProgress] hears the bytes sent.
     */
    suspend fun upload(
        url: GatewayUrl,
        folder: String,
        file: OutgoingAttachment,
        overwrite: Boolean,
        onProgress: (Long) -> Unit = {},
    ): FilesOpResult {
        val target = GatewayFolders.join(folder, AttachmentUploads.safeName(file.name))
        val body = FilesUploadBody(listOf("path" to target, "overwrite" to overwrite.toString()), file, onProgress)
        val result = apiCall {
            client.post(url.resolve("api/files/upload-stream")) {
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = STALL_TIMEOUT_MS
                }
                setBody(body)
            }
        }
        body.failure?.let { return FilesOpResult.Failed(it) }
        // "File already exists": the only 409 an upload without overwrite gives for a file; a folder of that name is another.
        if (result is ApiResult.Failed && result.status == 409 && !result.message.contains("directory", ignoreCase = true)) {
            return FilesOpResult.Exists
        }
        return outcome(result)
    }

    private fun outcome(result: ApiResult<*>, missingRoute: Boolean = false): FilesOpResult = when (result) {
        is ApiResult.Success -> FilesOpResult.Done
        ApiResult.SessionExpired -> FilesOpResult.Expired
        is ApiResult.Failed -> when {
            // FastAPI's own 404 for a route it doesn't have says just "Not Found"; the routes' own say more.
            missingRoute && (result.status == 405 || result.status == 404 && result.message.trim().equals("Not Found", true)) ->
                FilesOpResult.NotSupported()
            result.status == 409 -> FilesOpResult.Exists
            else -> FilesOpResult.Failed(result.message.ifBlank { "HTTP ${result.status}" })
        }
        // Rename answers 501 where the profile's backend can't rename atomically.
        is ApiResult.Unavailable -> if ((result.failure as? GatewayFailure.ServerError)?.status == 501) {
            FilesOpResult.NotSupported(result.message.takeIf { it.isNotBlank() })
        } else {
            FilesOpResult.Failed(result.message)
        }
        else -> FilesOpResult.Failed(result.toString())
    }

    companion object {
        private const val STALL_TIMEOUT_MS = 60_000L

        /**
         * Whether [name] can be a new name for an entry: not empty, no folder separators, not `.` or `..`, nothing the
         * gateway's own check turns down.
         */
        fun validName(name: String): Boolean {
            val trimmed = name.trim()
            return trimmed.isNotEmpty() && trimmed != "." && trimmed != ".." && '/' !in trimmed && '\\' !in trimmed &&
                trimmed.none { it < ' ' || it == '\u007f' } && trimmed.length <= 255
        }
    }
}

/** A multipart form: text [fields], then [file] as its `file` part, streamed with a known length. */
private class FilesUploadBody(
    fields: List<Pair<String, String>>,
    private val file: OutgoingAttachment,
    private val onProgress: (Long) -> Unit,
) : OutgoingContent.WriteChannelContent() {

    var failure: String? = null
        private set

    private val boundary = "kyllene-" + Random.nextLong().toULong().toString(16) + Random.nextLong().toULong().toString(16)

    override val contentType: ContentType = ContentType.MultiPart.FormData.withParameter("boundary", boundary)

    private val head: ByteArray = buildString {
        for ((name, value) in fields) {
            append("--").append(boundary).append("\r\n")
            append("Content-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n")
            append(value).append("\r\n")
        }
        append("--").append(boundary).append("\r\n")
        val headerName = file.name.filter { it in ' '..'~' && it != '"' && it != '\\' }.ifEmpty { "file" }
        append("Content-Disposition: form-data; name=\"file\"; filename=\"").append(headerName).append("\"\r\n")
        append("Content-Type: ").append(file.mimeType.ifBlank { "application/octet-stream" }).append("\r\n\r\n")
    }.encodeToByteArray()

    private val tail: ByteArray = "\r\n--$boundary--\r\n".encodeToByteArray()

    override val contentLength: Long = head.size + file.size + tail.size

    override suspend fun writeTo(channel: ByteWriteChannel) {
        channel.writeFully(head)
        val source = file.source
        if (source == null) {
            channel.writeFully(file.bytes)
            onProgress(file.bytes.size.toLong())
        } else {
            var written = 0L
            val reader = try {
                source.open()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = "Couldn't read ${file.name}."
                channel.cancel(e)
                return
            }
            reader.use {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    written += read
                    if (written > source.size) {
                        failure = "${file.name} changed while it was being sent."
                        channel.cancel(IllegalStateException(failure))
                        return
                    }
                    channel.writeFully(buffer, 0, read)
                    onProgress(written)
                }
            }
            if (written != source.size) {
                failure = "${file.name} changed while it was being sent."
                channel.cancel(IllegalStateException(failure))
                return
            }
        }
        channel.writeFully(tail)
    }
}
