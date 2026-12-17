package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.chat.AttachmentUploads
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.setBody
import io.ktor.client.request.post
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Files the phone keeps on the gateway for the agent to read, in [FOLDER] under the gateway's managed files folder,
 * over the routes attachments and backups use (`POST /api/files/upload-stream`, `DELETE /api/files`): the people list
 * and the daily Health summaries. Each is replaced whole; the user can delete them all from the phone.
 */
class GatewayPhoneFiles(private val client: HttpClient, private val uploads: AttachmentUploads) {

    /** The folder on [gateway], or null when the gateway doesn't serve its files. */
    suspend fun folder(gateway: GatewayUrl, sub: String? = null): String? = try {
        val home = uploads.home(gateway)
        val separator = if ('/' !in home && '\\' in home) "\\" else "/"
        home.trimEnd('/', '\\') + separator + FOLDER + (sub?.let { separator + it }.orEmpty())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Writes [text] as [name] (a plain file name) in the folder, or its [sub] folder, replacing what was there. */
    suspend fun put(gateway: GatewayUrl, name: String, text: String, sub: String? = null, type: ContentType = ContentType.Text.Plain): Boolean {
        require(isPlainName(name) && (sub == null || isPlainName(sub))) { "not a plain file name" }
        val folder = folder(gateway, sub) ?: return false
        val separator = if ('/' !in folder && '\\' in folder) "\\" else "/"
        val bytes = text.encodeToByteArray()
        val form = MultiPartFormDataContent(formData {
            append("path", folder + separator + name)
            append("overwrite", "true")
            append("file", bytes, Headers.build {
                append(HttpHeaders.ContentType, type.toString())
                append(HttpHeaders.ContentDisposition, "filename=\"$name\"")
            })
        })
        return apiCall { client.post(gateway.resolve("api/files/upload-stream")) { setBody(form) } } is ApiResult.Success
    }

    /** Deletes the file [name] from the folder; one already gone counts as deleted. */
    suspend fun delete(gateway: GatewayUrl, name: String): Boolean {
        if (!isPlainName(name)) return false
        val folder = folder(gateway) ?: return false
        val separator = if ('/' !in folder && '\\' in folder) "\\" else "/"
        val result = apiCall {
            client.delete(gateway.resolve("api/files")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("path", folder + separator + name) })
            }
        }
        return result is ApiResult.Success || (result is ApiResult.Failed && result.status == 404)
    }

    /** Deletes [sub] (or the whole folder) and everything in it; one already gone counts as deleted. */
    suspend fun deleteAll(gateway: GatewayUrl, sub: String? = null): Boolean {
        if (sub != null && !isPlainName(sub)) return false
        val folder = folder(gateway, sub) ?: return false
        val result = apiCall {
            client.delete(gateway.resolve("api/files")) {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("path", folder)
                    put("recursive", true)
                })
            }
        }
        return result is ApiResult.Success || (result is ApiResult.Failed && result.status == 404)
    }

    companion object {
        const val FOLDER = ".kyllene-phone"
        const val PEOPLE_FILE = "people.md"
        const val HEALTH_FOLDER = "health"

        private val PLAIN = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$")
        fun isPlainName(name: String) = PLAIN.matches(name) && ".." !in name
    }
}
