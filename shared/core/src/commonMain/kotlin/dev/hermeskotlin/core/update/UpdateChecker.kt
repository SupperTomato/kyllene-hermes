package dev.hermeskotlin.core.update

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * A release newer than the installed app. [downloadUrl] is the file attached to it for this device (an APK, or a
 * desktop's installer), when there is one.
 */
data class AppUpdate(
    val version: String,
    val pageUrl: String,
    val downloadUrl: String?,
    /** The download's SHA-256 (64 hex digits), from GitHub's asset `digest`; null when the release didn't give one. */
    val sha256: String? = null,
    /** The `.sha256` file published beside the download (`sha256sum`'s line), when there is one. */
    val checksumUrl: String? = null,
    /** GitHub marks the release a pre-release (only offered on [UpdateChannel.PreRelease]). */
    val prerelease: Boolean = false,
) {
    /** There's a way to check the download before it's offered for install. */
    val verifiable: Boolean get() = downloadUrl != null && (sha256 != null || checksumUrl != null)
}

/** The ABIs this device runs, most preferred first (`Build.SUPPORTED_ABIS`). */
internal expect fun deviceAbis(): List<String>

/** On a desktop, the end of its installer's name (".msi", ".dmg", ".deb"); null on a phone, which takes an APK. */
internal expect fun desktopInstaller(): String?

/**
 * Looks for a newer release of the app on GitHub, where it is published: on [UpdateChannel.Stable] `releases/latest`
 * (which skips drafts and pre-releases), on [UpdateChannel.PreRelease] the newest of the recent releases. Nothing is
 * sent but the request itself; a failure just means no update. [abis] picks which of the release's APKs to offer.
 *
 * GitHub is asked at most once per [minIntervalMillis] (6 hours), the answer in between coming from the last one
 * kept here; when it is asked, the last answer's ETag goes with it, and an unchanged release (304) costs nothing.
 */
class UpdateChecker(
    private val client: HttpClient,
    private val store: KeyValueStore,
    private val abis: List<String> = deviceAbis(),
    private val installer: String? = desktopInstaller(),
    private val clock: () -> Long = { getTimeMillis() },
    private val minIntervalMillis: Long = CHECK_INTERVAL_MILLIS,
) {

    /**
     * The release of [repo] (`owner/name`) [channel] follows when it is newer than [current], unless it was
     * dismissed.
     */
    suspend fun check(repo: String, current: String, channel: UpdateChannel = UpdateChannel.Stable): AppUpdate? {
        if (repo.isBlank() || parseVersion(current) == null) return null
        val release = when (channel) {
            UpdateChannel.Stable -> fetch("$GITHUB_API/repos/$repo/releases/latest") as? JsonObject
            UpdateChannel.PreRelease -> newestRelease(fetch("$GITHUB_API/repos/$repo/releases?per_page=$RECENT") as? JsonArray)
        } ?: return null
        val update = parseRelease(release, abis, installer) ?: return null
        val newer = if (channel == UpdateChannel.Stable) isNewer(update.version, current) else isNewerRelease(update.version, current)
        if (!newer) return null
        if (store.get(DISMISSED_KEY) == update.version) return null
        return update
    }

    /** Stops offering [version]; a later one is offered again. */
    suspend fun dismiss(version: String) = store.put(DISMISSED_KEY, version)

    /** [url]'s JSON: the copy kept here while it is fresh, else GitHub's answer (304: the kept copy is still it). */
    private suspend fun fetch(url: String): JsonElement? {
        val cached = cache(url)
        val now = clock()
        if (cached != null && now - cached.atMillis in 0 until minIntervalMillis) return parse(cached.body)
        return try {
            // A renamed repo answers at its old name with a redirect; the client doesn't follow those itself.
            var at = url
            var response = latest(at, cached?.etag)
            repeat(MAX_REDIRECTS) {
                if (response.status.value !in REDIRECTS) return@repeat
                at = response.headers[HttpHeaders.Location]?.takeIf { it.startsWith("$GITHUB_API/") } ?: return null
                response = latest(at, cached?.etag)
            }
            when {
                response.status == HttpStatusCode.NotModified && cached != null -> {
                    keep(UpdateCache(url, cached.etag, cached.body, now))
                    parse(cached.body)
                }
                !response.status.isSuccess() -> null
                else -> {
                    val body = response.bodyAsText()
                    val parsed = parse(body)
                    if (parsed != null) keep(UpdateCache(url, response.headers[HttpHeaders.ETag], body, now))
                    parsed
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun parse(body: String): JsonElement? = runCatching { HermesJson.parseToJsonElement(body) }.getOrNull()

    private suspend fun cache(url: String): UpdateCache? =
        store.get(CACHE_KEY)?.let { runCatching { HermesJson.decodeFromString(UpdateCache.serializer(), it) }.getOrNull() }
            ?.takeIf { it.url == url }

    private suspend fun keep(cache: UpdateCache) = store.put(CACHE_KEY, HermesJson.encodeToString(UpdateCache.serializer(), cache))

    private suspend fun latest(url: String, etag: String?) = client.get(url) {
        header(HttpHeaders.Accept, "application/vnd.github+json")
        header(HttpHeaders.UserAgent, "luna-android")
        if (etag != null) header(HttpHeaders.IfNoneMatch, etag)
    }

    private companion object {
        const val DISMISSED_KEY = "update.dismissed.v1"
        const val GITHUB_API = "https://api.github.com"
        const val CACHE_KEY = "update.cache.v1"
        /** How many recent releases the pre-release channel looks through. */
        const val RECENT = 20
        const val MAX_REDIRECTS = 3
        val REDIRECTS = setOf(301, 302, 307, 308)
    }
}

/**
 * A release names one APK per ABI (`luna-1.2.3_arm64-v8a.apk`) beside the universal one (`luna-1.2.3.apk`):
 * the one for the first of [abis] that has its own wins, then the universal one, then any APK. The watch app's APK
 * (`luna-wear-1.2.3.apk`) is never offered: it installs on the watch, not the phone. It is known by `-wear-` after
 * the app's name, whatever that name is, so older `luna-wear-1.2.3.apk` releases are skipped too.
 *
 * A desktop ([installer] set) takes the installer for its system instead (`luna-desktop-1.2.3.msi`).
 */
internal fun parseRelease(release: JsonObject, abis: List<String>, installer: String? = null): AppUpdate? {
    val tag = release.text("tag_name") ?: return null
    val page = release.text("html_url") ?: return null
    val prerelease = (release["prerelease"] as? JsonPrimitive)?.booleanOrNull == true
    val assets = (release["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    // The file's checksum: GitHub's own digest of it, and the `.sha256` file release.yml puts beside it.
    fun offer(file: JsonObject?): AppUpdate {
        val name = file?.text("name")
        val sidecar = name?.let { n -> assets.firstOrNull { it.text("name").equals("$n.sha256", ignoreCase = true) } }
        return AppUpdate(
            tag.removePrefix("v"), page, file?.text("browser_download_url"),
            sha256 = parseSha256(file?.text("digest")),
            checksumUrl = sidecar?.text("browser_download_url"),
            prerelease = prerelease,
        )
    }
    if (installer != null) {
        val file = assets.firstOrNull { asset ->
            asset.text("name")?.let { DESKTOP_PREFIXES.any { p -> it.startsWith(p, ignoreCase = true) } && it.endsWith(installer, ignoreCase = true) } == true
        }
        return offer(file)
    }
    val apks = assets
        .mapNotNull { asset -> asset.text("name")?.takeIf { it.endsWith(".apk", ignoreCase = true) }?.let { it.dropLast(4) to asset } }
        .filterNot { (name, _) -> WEAR_APK.containsMatchIn(name) }
    val forAbi = abis.firstNotNullOfOrNull { abi -> apks.firstOrNull { (name, _) -> name.endsWith("_$abi") } }
    val universal = apks.firstOrNull { (name, _) -> APK_ABIS.none { name.endsWith("_$it") } }
    return offer((forAbi ?: universal ?: apks.firstOrNull())?.second)
}

/** The newest release in a `releases` listing, pre-releases included, drafts not; by version, then GitHub's order. */
internal fun newestRelease(releases: JsonArray?): JsonObject? =
    releases.orEmpty().mapNotNull { it as? JsonObject }
        .filter { (it["draft"] as? JsonPrimitive)?.booleanOrNull != true }
        .filter { r -> r.text("tag_name")?.let { parseVersion(it) } != null }
        .fold(null as JsonObject?) { best, r ->
            if (best == null || isNewerRelease(r.text("tag_name")!!, best.text("tag_name")!!)) r else best
        }

/** The last answer GitHub gave for [url], kept with its ETag and when it was asked ([atMillis]). */
@Serializable
internal data class UpdateCache(val url: String, val etag: String? = null, val body: String, val atMillis: Long)

/** How often GitHub is asked at most: every 6 hours. */
const val CHECK_INTERVAL_MILLIS: Long = 6 * 60 * 60 * 1000L

/** The ABIs a release builds an APK of its own for; see androidApp's `splits`. */
private val APK_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

/** How release.yml names the Wear OS app's APK: the app's name, then `-wear-` and the version. */
private val WEAR_APK = Regex("-wear-\\d", RegexOption.IGNORE_CASE)

/** How release.yml names the desktop installers; releases from before Luna used the old app name. */
private val DESKTOP_PREFIXES = listOf("luna-desktop-", "kyllene-desktop-")

/** True when [candidate] is a higher `major.minor.patch` than [current]; a leading `v` and any `-suffix` are ignored. */
internal fun isNewer(candidate: String, current: String): Boolean {
    val a = parseVersion(candidate) ?: return false
    val b = parseVersion(current) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

private fun parseVersion(text: String): List<Int>? =
    text.trim().removePrefix("v").substringBefore('-').substringBefore('+').split('.')
        .map { it.toIntOrNull() ?: return null }
        .takeIf { it.isNotEmpty() }

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
