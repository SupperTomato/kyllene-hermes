package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.chat.AttachmentUploadException
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.sessions.SessionsApi
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** An archive the gateway made of a bot, cleaned of key files on this side too, ready to save. */
data class BotExport(val bytes: ByteArray, val summary: BotArchiveSummary?, val removedSecrets: List<String>)

/**
 * Moving a bot (a Hermes profile) between gateways, over the dashboard's own routes (hermes_cli/web_routers/
 * profiles.py), as murmur and hylo do: `POST /api/profiles/{name}/export/download` streams a `.tar.gz` (Hermes leaves
 * out `.env`, `auth.json` and other credential files and redacts what it stages), and `POST /api/profiles/import`
 * makes a new profile from an archive already on the gateway's disk, so the file goes up first
 * (`/api/files/upload-stream`, as backups do) and is deleted afterwards.
 */
class BotTransferApi(private val client: HttpClient, private val sessions: SessionsApi) {

    /** [profile] as an archive, with [look] beside it so another app shows the bot as it looked here. */
    suspend fun export(gateway: GatewayUrl, profile: String, look: BotLookFile): ApiResult<BotExport> {
        val result = apiCall {
            client.post(gateway.resolve("api/profiles/${profile.encodeURLPathPart()}/export/download")) {
                timeout { requestTimeoutMillis = SLOW_MS; socketTimeoutMillis = SLOW_MS }
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { putJsonObject("extra_files") { put(BotArchives.LOOK_FILE, HermesJson.encodeToString(BotLookFile.serializer(), look)) } })
            }
        }
        return when (result) {
            is ApiResult.Success -> {
                val raw = result.value.readRawBytes()
                val summary = BotArchives.summary(raw) ?: return ApiResult.Failed(0, "The gateway's archive couldn't be read.")
                val clean = if (summary.secretFiles.isEmpty()) raw else BotArchives.withoutSecrets(raw) ?: return ApiResult.Failed(0, "The gateway's archive couldn't be read.")
                ApiResult.Success(BotExport(clean, if (clean === raw) summary else BotArchives.summary(clean), summary.secretFiles))
            }
            is ApiResult.Failed -> result
            ApiResult.SessionExpired -> ApiResult.SessionExpired
            ApiResult.InvalidCredentials -> ApiResult.InvalidCredentials
            ApiResult.RateLimited -> ApiResult.RateLimited
            is ApiResult.Unavailable -> result
        }
    }

    /**
     * Makes a new bot from [archive] (already cleaned of key files) on [gateway], named [name] or the archive's own
     * folder name. Returns the new profile's name. The uploaded copy is deleted whatever happens.
     */
    suspend fun import(gateway: GatewayUrl, archive: ByteArray, name: String?): ApiResult<String> {
        val home = try {
            sessions.uploads.home(gateway)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AttachmentUploadException) {
            return ApiResult.Unavailable(e.message.orEmpty())
        }
        val separator = if ('/' !in home && '\\' in home) "\\" else "/"
        val file = "kyllene-bot-import-${DocumentVersions.fnv(archive.size.toString() + archive.take(64).joinToString())}.tar.gz"
        val target = home.trimEnd('/', '\\') + separator + FOLDER + separator + file
        val form = MultiPartFormDataContent(formData {
            append("path", target)
            append("overwrite", "true")
            append("file", archive, Headers.build {
                append(HttpHeaders.ContentType, "application/gzip")
                append(HttpHeaders.ContentDisposition, "filename=\"$file\"")
            })
        })
        val uploaded = apiCall {
            client.post(gateway.resolve("api/files/upload-stream")) {
                timeout { requestTimeoutMillis = SLOW_MS; socketTimeoutMillis = SLOW_MS }
                setBody(form)
            }
        }
        if (uploaded !is ApiResult.Success) return uploaded.cast()
        val path = runCatching { HermesJson.parseToJsonElement(uploaded.value.bodyAsText()).jsonObject }.getOrNull()?.let { reply ->
            ((reply["entry"] as? JsonObject)?.get("path") as? JsonPrimitive)?.contentOrNull ?: (reply["path"] as? JsonPrimitive)?.contentOrNull
        }?.takeIf { it.isNotBlank() && (it.startsWith("/") || it.contains(":\\")) } ?: target
        try {
            val imported = apiCall {
                client.post(gateway.resolve("api/profiles/import")) {
                    timeout { requestTimeoutMillis = SLOW_MS; socketTimeoutMillis = SLOW_MS }
                    contentType(ContentType.Application.Json)
                    setBody(buildJsonObject {
                        put("archive", path)
                        name?.trim()?.takeIf { it.isNotEmpty() }?.let { put("name", it) }
                    })
                }
            }
            return when (imported) {
                is ApiResult.Success -> {
                    val reply = runCatching { HermesJson.parseToJsonElement(imported.value.bodyAsText()).jsonObject }.getOrNull()
                    val made = (reply?.get("name") as? JsonPrimitive)?.contentOrNull
                    if (made.isNullOrBlank()) ApiResult.Failed(0, "The gateway didn't say which bot it made.") else ApiResult.Success(made)
                }
                else -> imported.cast()
            }
        } finally {
            runCatching {
                apiCall {
                    client.delete(gateway.resolve("api/files")) {
                        contentType(ContentType.Application.Json)
                        setBody(buildJsonObject { put("path", path) })
                    }
                }
            }
        }
    }

    private fun <T> ApiResult<*>.cast(): ApiResult<T> = when (this) {
        is ApiResult.Success -> ApiResult.Failed(0, "Unexpected answer")
        is ApiResult.Failed -> this
        ApiResult.SessionExpired -> ApiResult.SessionExpired
        ApiResult.InvalidCredentials -> ApiResult.InvalidCredentials
        ApiResult.RateLimited -> ApiResult.RateLimited
        is ApiResult.Unavailable -> this
    }

    private companion object {
        const val FOLDER = ".kyllene-bot-imports"
        const val SLOW_MS = 180_000L
    }
}
