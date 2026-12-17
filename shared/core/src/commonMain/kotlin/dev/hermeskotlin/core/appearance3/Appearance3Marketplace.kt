package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.network.HermesJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A colour-theme extension found on the Marketplace. */
data class Appearance3MarketplaceExtension(
    /** `publisher.extension`. */
    val id: String,
    val displayName: String,
    val publisher: String,
    val description: String,
    val installs: Long,
)

/** The colour themes of one downloaded extension. */
data class Appearance3MarketplaceThemes(val extensionId: String, val displayName: String, val themes: List<Appearance3VsixTheme>)

/**
 * The Visual Studio Code Marketplace, asked only when the user searches or taps a theme to import (Hermes Desktop's
 * marketplace bridge, electron/vscode-marketplace.ts, MIT, Nous Research): a search is a POST of the gallery's query to
 * [GALLERY], a download fetches the extension's VSIX from the address the gallery gives (Microsoft's CDN) into memory,
 * capped at [Appearance3Vsix.MAX_VSIX], and reads only its colour themes ([Appearance3Vsix]).
 */
class Appearance3Marketplace(private val http: HttpClient) {

    /** Colour-theme extensions for [query]; the most installed with an empty one. Icon packs are left out. */
    suspend fun search(query: String, limit: Int = 20): List<Appearance3MarketplaceExtension> {
        val pageSize = limit.coerceIn(1, 50)
        val payload = buildJsonObject {
            putJsonArray("filters") {
                addJsonObject {
                    putJsonArray("criteria") {
                        criterion(8, "Microsoft.VisualStudio.Code")
                        criterion(5, "Themes")
                        criterion(12, "4096")
                        query.trim().takeIf { it.isNotEmpty() }?.let { criterion(10, it.take(100)) }
                    }
                    put("pageNumber", 1)
                    put("pageSize", minOf(pageSize * 2, 50))
                    put("sortBy", 4)
                    put("sortOrder", 0)
                }
            }
            put("flags", 772)
        }
        val json = queryGallery(payload)
        return appearance3MarketplaceResults(json).filterNot(::looksLikeIconTheme).take(pageSize).map { ext ->
            val publisherName = ext.objectAt("publisher")?.str("publisherName").orEmpty()
            val installs = (ext["statistics"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                .firstOrNull { it.str("statisticName") == "install" }
                ?.let { (it["value"] as? JsonPrimitive)?.doubleOrNull?.toLong() } ?: 0L
            Appearance3MarketplaceExtension(
                id = "$publisherName.${ext.str("extensionName").orEmpty()}",
                displayName = ext.str("displayName") ?: ext.str("extensionName").orEmpty(),
                publisher = ext.objectAt("publisher")?.str("displayName") ?: publisherName,
                description = ext.str("shortDescription").orEmpty(),
                installs = installs,
            )
        }
    }

    /** Downloads extension [id] (`publisher.extension`) and reads its colour themes. */
    suspend fun themes(id: String): Appearance3MarketplaceThemes {
        val trimmed = id.trim()
        if (!ID.matches(trimmed)) throw Appearance3VsixException("Expected a Marketplace id like publisher.extension.")
        val payload = buildJsonObject {
            putJsonArray("filters") {
                addJsonObject {
                    putJsonArray("criteria") { criterion(7, trimmed) }
                    put("pageNumber", 1)
                    put("pageSize", 1)
                }
            }
            put("flags", 914)
        }
        val ext = appearance3MarketplaceResults(queryGallery(payload)).firstOrNull()
            ?: throw Appearance3VsixException("$trimmed isn't on the Marketplace.")
        val version = (ext["versions"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw Appearance3VsixException("$trimmed has no published version.")
        val vsixUrl = (version["files"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { it.str("assetType") == VSIX_ASSET }?.str("source")
            ?.takeIf { it.startsWith("https://") }
            ?: throw Appearance3VsixException("$trimmed has no package to download.")
        val vsix = http.prepareGet(vsixUrl) {
            header(HttpHeaders.UserAgent, USER_AGENT)
            timeout { requestTimeoutMillis = TIMEOUT_MS }
        }.execute { readCapped(it, Appearance3Vsix.MAX_VSIX) }
        return Appearance3MarketplaceThemes(trimmed, ext.str("displayName") ?: trimmed, Appearance3Vsix.themes(vsix))
    }

    private suspend fun queryGallery(payload: JsonObject): JsonObject {
        val bytes = http.preparePost(GALLERY) {
            header(HttpHeaders.Accept, "application/json;api-version=3.0-preview.1")
            header(HttpHeaders.UserAgent, USER_AGENT)
            contentType(ContentType.Application.Json)
            setBody(payload.toString())
            timeout { requestTimeoutMillis = TIMEOUT_MS }
        }.execute { readCapped(it, MAX_QUERY) }
        return HermesJson.parseToJsonElement(bytes.decodeToString()) as? JsonObject
            ?: throw Appearance3VsixException("The Marketplace answered with something unreadable.")
    }

    private suspend fun readCapped(response: HttpResponse, max: Int): ByteArray {
        if (!response.status.isSuccess()) throw Appearance3VsixException("The Marketplace answered ${response.status.value}.")
        val channel = response.bodyAsChannel()
        val out = ArrayList<ByteArray>()
        var total = 0
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = channel.readAvailable(buffer, 0, buffer.size)
            if (n < 0) break
            if (n == 0) continue
            total += n
            if (total > max) throw Appearance3VsixException("The download is larger than ${max / 1024 / 1024} MB.")
            out += buffer.copyOf(n)
        }
        val all = ByteArray(total)
        var at = 0
        for (part in out) { part.copyInto(all, at); at += part.size }
        return all
    }

    companion object {
        const val GALLERY = "https://marketplace.visualstudio.com/_apis/public/gallery/extensionquery"
        private const val VSIX_ASSET = "Microsoft.VisualStudio.Services.VSIXPackage"
        private const val USER_AGENT = "Kyllene"
        private const val MAX_QUERY = 4 * 1024 * 1024
        private const val TIMEOUT_MS = 30_000L
        private val ID = Regex("""^[\w-]+\.[\w-]+$""")

        private fun kotlinx.serialization.json.JsonArrayBuilder.criterion(type: Int, value: String) {
            addJsonObject {
                put("filterType", type)
                put("value", value)
            }
        }
    }
}

/** The extensions of a gallery answer. */
internal fun appearance3MarketplaceResults(json: JsonObject): List<JsonObject> =
    ((json["results"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("extensions").let { it as? JsonArray }.orEmpty()
        .filterIsInstance<JsonObject>()

/**
 * The Themes category also holds icon themes; without downloading one there's no telling for sure, so the obvious icon
 * packs are left out by tag and name (Desktop's `looksLikeIconTheme`).
 */
internal fun looksLikeIconTheme(ext: JsonObject): Boolean {
    val tags = (ext["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase() }
    if ("icon-theme" in tags || "product-icon-theme" in tags) return true
    val text = "${ext.str("displayName").orEmpty()} ${ext.str("shortDescription").orEmpty()}".lowercase()
    return ICON_WORDS.containsMatchIn(text)
}

private val ICON_WORDS = Regex("""\b(icon theme|file icons?|product icons?|icon pack|fileicons)\b""")

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
private fun JsonObject.objectAt(key: String): JsonObject? = this[key] as? JsonObject
