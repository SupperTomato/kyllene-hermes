package dev.hermeskotlin.core.media

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpStatement
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import io.ktor.client.request.parameter
import io.ktor.http.ContentType
import io.ktor.http.contentLength
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
private data class MediaResponse(@SerialName("data_url") val dataUrl: String = "")

@Serializable
private data class ReadTextResponse(
    val text: String = "",
    val byteSize: Long = 0,
    val truncated: Boolean = false,
    val binary: Boolean = false,
    val language: String? = null,
)

@Serializable
private data class WriteTextResponse(val byteSize: Long? = null)

/**
 * Gateway-side images for a remote client (hermes_cli/web_routers/files.py `GET /api/media`), e.g. the
 * photos a stored prompt refers to with `@image:<path>`. Limited by the gateway to its media roots.
 */
class MediaApi(
    private val client: HttpClient,
    /** For pictures from the open web: no gateway cookies go along. */
    private val web: HttpClient = client,
    /** The most a linked file is fetched into memory for Save or Share ([download]). */
    private val maxDownloadBytes: Long = MAX_DOWNLOAD_BYTES,
) {

    /**
     * Any file on the gateway by absolute path (`GET /api/files/download`, what Desktop opens remote
     * `MEDIA:` files with), falling back to [image] for pictures when managed files are locked down.
     *
     * Streamed and capped at [maxDownloadBytes] like [download]: this is also the path an inline
     * `MEDIA:`/`@image:` link in a chat message uses to auto-load its preview, with no user-initiated
     * "too large" dialog to stop it first — left unbounded, one big attachment reliably OOMs the app.
     */
    suspend fun file(url: GatewayUrl, path: String): ApiResult<ByteArray> {
        val download = client.prepareGet(url.resolve("api/files/download")) { parameter("path", path) }.readBounded()
        if (download is ApiResult.Success) return download
        val isImage = path.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
        return if (isImage) image(url, path) else download
    }

    /**
     * Reads a prepared request's body capped at [maxDownloadBytes], the same way [download] already did:
     * reject by `Content-Length` up front when the server reports one, then stop reading mid-stream if it
     * didn't (chunked, or an understated header) rather than buffering an unbounded response into memory.
     */
    private suspend fun HttpStatement.readBounded(): ApiResult<ByteArray> = execute { response ->
        apiCall { response }.let { checked ->
            if (checked !is ApiResult.Success) return@execute checked.map { ByteArray(0) }
            if ((response.contentLength() ?: 0) > maxDownloadBytes) return@execute ApiResult.Failed(413, TOO_LARGE)
            val bytes = try {
                response.bodyAsChannel().readRemaining(maxDownloadBytes + 1).readByteArray()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@execute ApiResult.Unavailable(e.message ?: "Download failed")
            }
            if (bytes.size > maxDownloadBytes) ApiResult.Failed(413, TOO_LARGE) else ApiResult.Success(bytes)
        }
    }

    /**
     * The start of a gateway file as text, for a preview (`GET /api/fs/read-text`, Desktop's file
     * preview): up to the gateway's 512 KB cap, with whether it stopped short and whether the file
     * looked binary. [profile] picks the profile's backend when it runs in a sandbox.
     */
    suspend fun readText(url: GatewayUrl, path: String, profile: String? = null): ApiResult<FileText> = apiCall {
        client.get(url.resolve("api/fs/read-text")) {
            parameter("path", path)
            profile?.let { parameter("profile", it) }
        }
    }.map { response ->
        val body = response.body<ReadTextResponse>()
        FileText(body.text, body.byteSize, body.truncated, body.binary, body.language?.takeIf { it.isNotBlank() && it != "text" })
    }

    /**
     * Writes [content] over the gateway text file [path] (`POST /api/fs/write-text`, Desktop's spot editor):
     * created if missing, but only in a folder that exists, and refused for sensitive files and over 8 MB.
     * Resolved as [readText] resolves it, through [profile]; gives back the bytes written.
     */
    suspend fun writeText(url: GatewayUrl, path: String, content: String, profile: String? = null): ApiResult<Long> = apiCall {
        client.post(url.resolve("api/fs/write-text")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("path", path)
                put("content", content)
            })
        }
    }.map { response -> response.body<WriteTextResponse>().byteSize ?: content.encodeToByteArray().size.toLong() }

    /**
     * A whole gateway file a reply linked to (`GET /api/fs/download`, which reads through the profile's
     * backend like the preview does).
     */
    suspend fun download(url: GatewayUrl, path: String, profile: String? = null): ApiResult<ByteArray> =
        // Streamed and counted: unlike the managed route, /api/fs/download has no size cap of its own.
        client.prepareGet(url.resolve("api/fs/download")) {
            parameter("path", path)
            profile?.let { parameter("profile", it) }
        }.readBounded()

    /**
     * Makes the folder [path] on the gateway's machine, and any folders above it that are missing
     * (`POST /api/files/mkdir`, Desktop's New folder). One already there is fine. `~/` paths are the
     * gateway's home; like the managed downloads, this is the host's disk, not a sandboxed profile's.
     */
    suspend fun makeFolder(url: GatewayUrl, path: String): ApiResult<Unit> = apiCall {
        client.post(url.resolve("api/files/mkdir")) {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("path", path) })
        }
    }.map { }

    /**
     * Whether the gateway streams [path] for a player (`GET /api/files/stream`): asks for its first byte only, so
     * nothing more crosses the network, and an expired sign-in is renewed on the way, as on any call. See
     * [streamPlan] for what each answer means.
     */
    suspend fun probeStream(url: GatewayUrl, path: String, profile: String? = null): ApiResult<Unit> =
        client.prepareGet(mediaStreamUrl(url, path, profile)) { header("Range", "bytes=0-0") }.execute { response ->
            apiCall { response }.map { }
        }

    /** A reply's picture from the web (`![alt](https://...)`). */
    suspend fun remote(url: String): ApiResult<ByteArray> = apiCall { web.get(url) }.map { response ->
        // A reply can point anywhere; a huge "picture" mustn't fill the phone's memory.
        check((response.contentLength() ?: 0) <= MAX_REMOTE_BYTES) { "Picture is too large" }
        response.body<ByteArray>().also { check(it.size <= MAX_REMOTE_BYTES) { "Picture is too large" } }
    }

    companion object {
        private const val MAX_REMOTE_BYTES = 20L * 1024 * 1024

        const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024

        const val TOO_LARGE = "It's over 64 MB, too large to fetch to the phone from the chat."
    }

    /**
     * The image's bytes, decoded from the `data_url` the gateway answers with (media folders only).
     *
     * The JSON body itself carries the base64 payload, ~33% bigger than the decoded bytes, so this reads
     * it through the same [readBounded] cap rather than `.body<MediaResponse>()`, which would buffer
     * a response of any size before `image()` ever got a chance to say no.
     */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun image(url: GatewayUrl, path: String): ApiResult<ByteArray> =
        client.prepareGet(url.resolve("api/media")) { parameter("path", path) }.readBounded().map { bytes ->
            val dataUrl = HermesJson.decodeFromString(MediaResponse.serializer(), bytes.decodeToString()).dataUrl
            Base64.decode(dataUrl.substringAfter("base64,"))
        }
}
