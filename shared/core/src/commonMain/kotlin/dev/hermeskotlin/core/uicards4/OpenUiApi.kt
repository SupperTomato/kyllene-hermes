package dev.hermeskotlin.core.uicards4

import dev.hermeskotlin.core.gateway.*
import io.ktor.client.HttpClient
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePut
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.readByteArray
import kotlinx.serialization.json.*

sealed interface OpenUiLoad {
    data class Ready(val source: String, val card: OpenUiLang.Value.Block, val state: JsonObject) : OpenUiLoad
    data object Missing : OpenUiLoad
    data object Failed : OpenUiLoad
    data class Invalid(val source: String) : OpenUiLoad
}

/** OpenUI documents and state on the gateway and profile that own the reply. Calls are made after explicit taps. */
class OpenUiApi(private val client: HttpClient) {
    private val stateLock = Mutex()

    suspend fun load(url: GatewayUrl, profile: String?, id: String): OpenUiLoad {
        if (!OpenUiLang.documentId.matches(id)) return OpenUiLoad.Failed
        return guarded(OpenUiLoad.Failed) {
            val (status, doc) = get(url, profile, "doc/$id", 6L * OpenUiLang.MAX_SOURCE + 512)
            if (status == HttpStatusCode.NotFound) return@guarded OpenUiLoad.Missing
            val source = (doc?.get("source") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if ((doc?.get("id") as? JsonPrimitive)?.content != id || source == null || source.length > OpenUiLang.MAX_SOURCE) {
                return@guarded OpenUiLoad.Failed
            }
            val card = OpenUiLang.parse(source) ?: return@guarded OpenUiLoad.Invalid(source)
            val state = get(url, profile, "state/$id", MAX_STATE).second
            OpenUiLoad.Ready(source, card, state ?: JsonObject(emptyMap()))
        }
    }

    /** The plugin replaces the entire state object. Serialize read/merge/write on this client across reply instances. */
    suspend fun save(url: GatewayUrl, profile: String?, id: String, key: String, value: JsonElement): Boolean {
        if (!OpenUiLang.documentId.matches(id)) return false
        return guarded(false) {
            stateLock.withLock {
                val current = get(url, profile, "state/$id", MAX_STATE).second ?: return@withLock false
                val payload = JsonObject(current + (key to value)).toString()
                if (payload.encodeToByteArray().size > MAX_STATE) return@withLock false
                client.preparePut(url.resolve("$ROUTE/state/$id")) {
                    profile?.let { parameter("profile", it) }
                    setBody(TextContent(payload, ContentType.Application.Json))
                }.execute { it.status == HttpStatusCode.OK }
            }
        }
    }

    private suspend fun get(url: GatewayUrl, profile: String?, path: String, limit: Long): Pair<HttpStatusCode, JsonObject?> =
        client.prepareGet(url.resolve("$ROUTE/$path")) {
            profile?.let { parameter("profile", it) }
        }.execute { response ->
            val status = response.status
            if (status != HttpStatusCode.OK || response.contentType()?.withoutParameters() != ContentType.Application.Json ||
                (response.contentLength() ?: 0) > limit
            ) return@execute status to null
            val bytes = response.bodyAsChannel().readBuffer(limit + 1).readByteArray()
            if (bytes.size > limit) return@execute status to null
            val body = runCatching { Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject }.getOrNull()
            status to body
        }

    private suspend fun <T> guarded(fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        fallback
    }

    private companion object {
        const val ROUTE = "api/plugins/hermes-openui"
        const val MAX_STATE = 64L * 1024
    }
}
