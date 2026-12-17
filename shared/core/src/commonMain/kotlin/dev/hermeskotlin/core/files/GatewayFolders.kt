package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.projects.PathEntry
import dev.hermeskotlin.core.projects.ProjectsApi
import dev.hermeskotlin.core.rpc.RpcException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A file or folder on the gateway's machine: its [name] in the folder listed and its absolute [path]. */
data class FolderEntry(val name: String, val path: String, val dir: Boolean)

/** Why a folder couldn't be listed; [FolderProblem.Other] carries the gateway's own words in [FolderContents.detail]. */
enum class FolderProblem { NotFound, Denied, NotAFolder, OldGateway, Offline, Other }

/**
 * One folder's entries on the gateway, folders first. [more] when the listing may be missing entries (the older
 * `complete.path` fallback caps each page); [problem] why it couldn't be read, with the gateway's words in [detail].
 */
data class FolderContents(
    val entries: List<FolderEntry> = emptyList(),
    val more: Boolean = false,
    val problem: FolderProblem? = null,
    val detail: String? = null,
)

/**
 * The gateway's file system as a folder browser, for a project's Files page and a chat's working-folder picker:
 * `GET /api/fs/list`, `/api/fs/default-cwd` and `/api/fs/git-root` (hermes_cli/web_routers/files.py), the routes
 * Hermes Desktop's file tree and folder picker use. A gateway without `/api/fs/list` (404/405) is read through
 * `complete.path` instead, a page per first letter, as the project folder picker already does.
 */
class GatewayFolders(private val client: HttpClient, private val projects: ProjectsApi? = null) {

    /** [dir]'s files and folders (an absolute path, or `~/…`), folders first, through [profile]'s file system. */
    suspend fun list(url: GatewayUrl, profile: String?, dir: String): FolderContents {
        val folder = normalized(dir)
        val reply = apiCall {
            client.get(url.resolve("api/fs/list")) {
                parameter("path", folder)
                profile?.let { parameter("profile", it) }
            }
        }
        return when (reply) {
            is ApiResult.Success -> parseList(reply.value.bodyAsText(), folder)
            is ApiResult.Failed -> when (reply.status) {
                404, 405 -> fallback(profile, folder)
                403 -> FolderContents(problem = FolderProblem.Denied, detail = reply.message)
                else -> FolderContents(problem = FolderProblem.Other, detail = reply.message.ifBlank { "HTTP ${reply.status}" })
            }
            is ApiResult.Unavailable -> FolderContents(problem = FolderProblem.Offline, detail = reply.message)
            else -> FolderContents(problem = FolderProblem.Other)
        }
    }

    /** The folder a new chat starts in on this profile (`/api/fs/default-cwd`); null when the gateway can't say. */
    suspend fun defaultFolder(url: GatewayUrl, profile: String?): String? = textField(url, "api/fs/default-cwd", "cwd") {
        profile?.let { parameter("profile", it) }
    }

    /** The git repository [path] is in (`/api/fs/git-root`); null outside one, or on a gateway without the route. */
    suspend fun gitRoot(url: GatewayUrl, profile: String?, path: String): String? = textField(url, "api/fs/git-root", "root") {
        parameter("path", path)
        profile?.let { parameter("profile", it) }
    }

    private suspend fun textField(
        url: GatewayUrl,
        route: String,
        field: String,
        params: io.ktor.client.request.HttpRequestBuilder.() -> Unit,
    ): String? {
        val reply = apiCall { client.get(url.resolve(route), params) }
        if (reply !is ApiResult.Success) return null
        return try {
            (HermesJson.parseToJsonElement(reply.value.bodyAsText()) as? JsonObject)
                ?.get(field)?.let { it as? JsonPrimitive }?.contentOrNull?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fallback(profile: String?, folder: String): FolderContents {
        val projects = projects ?: return FolderContents(problem = FolderProblem.OldGateway)
        return try {
            browseByCompletion(profile, folder, projects)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcException) {
            FolderContents(problem = FolderProblem.OldGateway, detail = e.message?.takeIf { it.isNotBlank() })
        }
    }

    /**
     * `complete.path` lists at most [ProjectsApi.FOLDER_PAGE] entries, dot-files first, so a full page is asked
     * again once per first character, a few at a time, and the pages put together.
     */
    private suspend fun browseByCompletion(profile: String?, folder: String, projects: ProjectsApi): FolderContents {
        val base = if (folder.endsWith("/")) folder else "$folder/"
        val first = projects.completePath(profile, base)
        if (first.size < ProjectsApi.FOLDER_PAGE) return FolderContents(entriesOf(base, first))
        val gate = Semaphore(ASKS_AT_ONCE)
        val pages = coroutineScope {
            BROWSE_STARTS.map { c ->
                async {
                    gate.withPermit {
                        // One letter's page failing leaves the rest to show.
                        try {
                            projects.completePath(profile, base + c)
                        } catch (e: RpcException) {
                            emptyList()
                        }
                    }
                }
            }.awaitAll()
        }
        return FolderContents(entriesOf(base, (first + pages.flatten()).distinctBy { it.name }), more = true)
    }

    companion object {
        private const val ASKS_AT_ONCE = 4

        /** What a name usually starts with, dot-files included; the gateway matches without case. */
        private const val BROWSE_STARTS = "abcdefghijklmnopqrstuvwxyz0123456789_-."

        /** `~` and `~/x/` as `~/` and `~/x`: the gateway expands `~`, and a trailing slash isn't part of the folder. */
        fun normalized(dir: String): String {
            val trimmed = dir.trim()
            if (trimmed.isEmpty() || trimmed == "~") return "~/"
            if (trimmed == "/") return "/"
            return trimmed.trimEnd('/').ifEmpty { "/" }
        }

        /** The parent of [dir], or null at the top (`/`, `~/`, a drive). */
        fun parentOf(dir: String): String? {
            val folder = normalized(dir)
            if (folder == "/" || folder == "~/") return null
            val cut = folder.lastIndexOf('/')
            return when {
                cut < 0 -> null
                cut == 0 -> "/"
                folder.substring(0, cut) == "~" -> "~/"
                else -> folder.substring(0, cut)
            }
        }

        /** [child] in [dir]. */
        fun join(dir: String, child: String): String {
            val folder = normalized(dir)
            return if (folder.endsWith("/")) folder + child else "$folder/$child"
        }

        internal fun parseList(body: String, folder: String): FolderContents {
            val root = try {
                HermesJson.parseToJsonElement(body) as? JsonObject
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return FolderContents(problem = FolderProblem.Other)
            val entries = (root["entries"] as? JsonArray).orEmpty().mapNotNull { node ->
                val o = node as? JsonObject ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val path = (o["path"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: join(folder, name)
                val dir = (o["isDirectory"] as? JsonPrimitive)?.booleanOrNull ?: false
                FolderEntry(name, path, dir)
            }
            val error = (root["error"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            return FolderContents(sorted(entries), problem = error?.let(::problemOf), detail = error)
        }

        private fun entriesOf(base: String, paths: List<PathEntry>): List<FolderEntry> =
            sorted(paths.map { FolderEntry(it.name, base + it.name, it.dir) })

        private fun sorted(entries: List<FolderEntry>) =
            entries.sortedWith(compareBy<FolderEntry> { !it.dir }.thenBy { it.name.lowercase() }.thenBy { it.name })

        /** The gateway's errno codes (`_FS_LIST_ERRNO`). */
        internal fun problemOf(code: String): FolderProblem = when (code) {
            "ENOENT" -> FolderProblem.NotFound
            "EACCES", "EPERM" -> FolderProblem.Denied
            "ENOTDIR" -> FolderProblem.NotAFolder
            else -> FolderProblem.Other
        }
    }
}
