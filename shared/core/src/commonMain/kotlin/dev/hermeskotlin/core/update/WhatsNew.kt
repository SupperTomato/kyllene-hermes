package dev.hermeskotlin.core.update

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** One release's notes, as its GitHub release has them: [title] (its name, or the tag) and [body] in Markdown. */
data class ReleaseNote(val version: String, val title: String, val body: String)

/** What to show once after an update: the notes of every release since [since], newest first. */
data class WhatsNewNotes(val since: String, val current: String, val notes: List<ReleaseNote>)

/**
 * The notes of the releases since the version last opened here, once, on the first start of a newer version. The
 * last version seen is kept on the device; a first install only notes its version and shows nothing. The notes are the
 * GitHub releases' own, read from [repo] (the build's release repo): a local build has none and never asks.
 */
class WhatsNew(private val client: HttpClient, private val store: KeyValueStore) {

    /**
     * The notes to show for [current], or null when there's nothing to show: a first start, the same version as last
     * time, no [repo] (a local build), or GitHub couldn't be asked. Nothing is noted as seen until [markSeen], so notes
     * that couldn't be shown come again next time, unless [current] is no newer, which is noted at once.
     */
    suspend fun notesFor(repo: String?, current: String?): WhatsNewNotes? {
        val version = current?.trim()?.removePrefix("v")?.takeIf { it.isNotEmpty() } ?: return null
        val seen = store.get(KEY)
        if (seen == null) {
            store.put(KEY, version)
            return null
        }
        if (!isNewerRelease(version, seen)) {
            if (seen != version) store.put(KEY, version)
            return null
        }
        if (repo.isNullOrBlank()) {
            store.put(KEY, version)
            return null
        }
        val releases = fetch(repo) ?: return null
        val notes = releasesBetween(releases, seen, version)
        if (notes.isEmpty()) {
            store.put(KEY, version)
            return null
        }
        return WhatsNewNotes(seen, version, notes)
    }

    /** [version]'s notes were shown (or turned away): they aren't shown again. */
    suspend fun markSeen(version: String) = store.put(KEY, version.trim().removePrefix("v"))

    private suspend fun fetch(repo: String): JsonArray? = try {
        val response = client.get("$GITHUB_API/repos/$repo/releases?per_page=$PAGE") {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, "herald-android")
        }
        if (!response.status.isSuccess()) null else HermesJson.parseToJsonElement(response.bodyAsText()) as? JsonArray
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val KEY = "whats_new.seen.v1"
        const val GITHUB_API = "https://api.github.com"
        const val PAGE = 30
    }
}

/**
 * The releases in [releases] later than [seen] and no later than [current], newest first, drafts left out: a release
 * past the version installed (a newer beta) isn't shown.
 */
internal fun releasesBetween(releases: JsonArray, seen: String, current: String): List<ReleaseNote> =
    releases.mapNotNull { it as? JsonObject }
        .filter { (it["draft"] as? JsonPrimitive)?.booleanOrNull != true }
        .mapNotNull { release ->
            val tag = (release["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val version = tag.removePrefix("v")
            if (!isNewerRelease(version, seen)) return@mapNotNull null
            if (isNewerRelease(version, current)) return@mapNotNull null
            val title = (release["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: tag
            val body = (release["body"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            ReleaseNote(version, title, body)
        }
        .sortedWith { a, b -> if (isNewerRelease(a.version, b.version)) -1 else if (isNewerRelease(b.version, a.version)) 1 else 0 }
