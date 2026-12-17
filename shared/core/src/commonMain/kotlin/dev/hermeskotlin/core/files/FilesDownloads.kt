package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.random.Random
import kotlin.time.Clock

enum class FilesDownloadState { Queued, Running, Done, Failed, Cancelled }

/**
 * A gateway file being saved to the device: [done] of [total] bytes are in its partial file (total -1 until the
 * gateway says), [reason] why it failed, [savedTo] where it went once done.
 */
@Serializable
data class FilesDownloadTask(
    val id: String,
    val gateway: String,
    val profile: String? = null,
    val path: String,
    val name: String,
    val total: Long = -1,
    val done: Long = 0,
    val state: FilesDownloadState = FilesDownloadState.Queued,
    val reason: String? = null,
    val savedTo: String? = null,
    val createdAt: Long = 0,
) {
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

/** The partial files on this device, and the step that hands a finished one to the device's Downloads. */
interface FilesPartFiles {
    /** Bytes in [id]'s partial file; 0 when there's none. */
    suspend fun size(id: String): Long

    /** Writes to [id]'s partial file: after what's there with [append], else from an empty one. */
    suspend fun open(id: String, append: Boolean): FilesPartWriter

    suspend fun delete(id: String)

    /** Moves [id]'s finished file to the device's Downloads as [name]; where it went, in words for the user. */
    suspend fun publish(id: String, name: String): String
}

interface FilesPartWriter : AutoCloseable {
    suspend fun write(bytes: ByteArray, count: Int)
}

/**
 * The download queue: gateway files saved to the device one at a time, each into a partial file whose length is kept
 * with the task, so one cut off (the link dropped, the app killed) carries on from there with an HTTP Range request,
 * after the app starts again too ([restore]). A gateway that ignores Range (answers 200) starts the file over.
 * Reads `GET /api/fs/download` through the task's profile, as a reply's linked files are read.
 */
class FilesDownloads(
    private val client: HttpClient,
    private val store: KeyValueStore,
    private val parts: FilesPartFiles,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.System,
) {
    private val _tasks = MutableStateFlow<List<FilesDownloadTask>>(emptyList())
    val tasks: StateFlow<List<FilesDownloadTask>> = _tasks.asStateFlow()

    private val lock = Mutex()
    private var worker: Job? = null
    private var restored = false

    /** Puts [path] on [gateway] in the queue, read through [profile]; saved as [name]. */
    fun enqueue(gateway: GatewayUrl, profile: String?, path: String, name: String): FilesDownloadTask {
        val task = FilesDownloadTask(
            id = "dl-" + Random.nextLong().toULong().toString(16),
            gateway = gateway.value, profile = profile, path = path, name = name,
            createdAt = clock.now().toEpochMilliseconds(),
        )
        _tasks.update { it + task }
        save()
        pump()
        return task
    }

    /**
     * Reads the queue kept from the last run: what was running or waiting goes on from its partial file; one whose
     * partial file is gone starts that file over. Once per run.
     */
    suspend fun restore() {
        if (restored) return
        restored = true
        val kept = store.get(KEY)?.let {
            runCatching { HermesJson.decodeFromString(ListSerializer(FilesDownloadTask.serializer()), it) }.getOrNull()
        }.orEmpty()
        val back = kept.map { task ->
            if (task.state == FilesDownloadState.Running || task.state == FilesDownloadState.Queued) {
                task.copy(state = FilesDownloadState.Queued, done = parts.size(task.id))
            } else {
                task
            }
        }
        _tasks.update { now -> back + now.filter { n -> back.none { it.id == n.id } } }
        save()
        pump()
    }

    /** Stops [id] and drops its partial file. */
    fun cancel(id: String) {
        val task = _tasks.value.find { it.id == id } ?: return
        if (task.state == FilesDownloadState.Done) return
        update(id) { it.copy(state = FilesDownloadState.Cancelled, reason = null) }
        scope.launch { parts.delete(id) }
    }

    /** Tries a failed or cancelled one again, from what it has. */
    fun retry(id: String) {
        val task = _tasks.value.find { it.id == id } ?: return
        if (task.state != FilesDownloadState.Failed && task.state != FilesDownloadState.Cancelled) return
        update(id) { it.copy(state = FilesDownloadState.Queued, reason = null) }
        pump()
    }

    /** Takes the finished, failed and cancelled ones off the list. */
    fun clearEnded() {
        val ended = _tasks.value.filter { it.state == FilesDownloadState.Done || it.state == FilesDownloadState.Failed || it.state == FilesDownloadState.Cancelled }
        _tasks.update { list -> list.filterNot { t -> ended.any { it.id == t.id } } }
        scope.launch { ended.filter { it.state != FilesDownloadState.Done }.forEach { parts.delete(it.id) } }
        save()
    }

    private fun pump() {
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (true) {
                val next = _tasks.value.firstOrNull { it.state == FilesDownloadState.Queued } ?: break
                run(next)
            }
        }
    }

    private suspend fun run(start: FilesDownloadTask) {
        val id = start.id
        val gateway = runCatching { GatewayUrl.parse(start.gateway) }.getOrNull()
        if (gateway == null) {
            update(id) { it.copy(state = FilesDownloadState.Failed, reason = "No such gateway") }
            return
        }
        val have = parts.size(id)
        update(id) { it.copy(state = FilesDownloadState.Running, done = have) }
        try {
            client.prepareGet(gateway.resolve("api/fs/download")) {
                parameter("path", start.path)
                start.profile?.let { parameter("profile", it) }
                if (have > 0) header(HttpHeaders.Range, "bytes=$have-")
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = STALL_MS
                }
            }.execute { response ->
                val status = response.status
                if (status == HttpStatusCode.RequestedRangeNotSatisfiable && have > 0) {
                    // All of it is here already.
                    finish(id)
                    return@execute
                }
                if (!status.value.let { it in 200..299 }) {
                    val words = runCatching { response.bodyAsText() }.getOrNull()?.let(::detailOf)
                    fail(id, if (status == HttpStatusCode.Unauthorized) "Sign in again" else words ?: "HTTP ${status.value}")
                    return@execute
                }
                val resumed = status == HttpStatusCode.PartialContent && have > 0
                val from = if (resumed) have else 0L
                val total = totalOf(response.headers[HttpHeaders.ContentRange]) ?: response.contentLength()?.let { it + from } ?: -1L
                update(id) { it.copy(done = from, total = total) }
                val channel = response.bodyAsChannel()
                var done = from
                var savedAt = done
                parts.open(id, append = resumed).use { out ->
                    val buffer = ByteArray(CHUNK)
                    while (true) {
                        if (_tasks.value.find { it.id == id }?.state != FilesDownloadState.Running) return@execute
                        val n = channel.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        if (n == 0) continue
                        out.write(buffer, n)
                        done += n
                        update(id, persist = done - savedAt >= SAVE_EVERY) { it.copy(done = done) }
                        if (done - savedAt >= SAVE_EVERY) savedAt = done
                    }
                }
                if (total > 0 && done < total) {
                    fail(id, "The download stopped early")
                    return@execute
                }
                finish(id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The partial file stays: Retry, or the next start, goes on from it.
            fail(id, e.message ?: e::class.simpleName ?: "Download failed")
        }
    }

    private suspend fun finish(id: String) {
        val task = _tasks.value.find { it.id == id } ?: return
        try {
            val where = parts.publish(id, task.name)
            update(id) { it.copy(state = FilesDownloadState.Done, savedTo = where, reason = null, done = if (it.total > 0) it.total else it.done) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(id, e.message ?: "Couldn't save it")
        }
    }

    private fun fail(id: String, reason: String) = update(id) { it.copy(state = FilesDownloadState.Failed, reason = reason) }

    private fun update(id: String, persist: Boolean = true, change: (FilesDownloadTask) -> FilesDownloadTask) {
        _tasks.update { list -> list.map { if (it.id == id) change(it) else it } }
        if (persist) save()
    }

    private fun save() {
        // Each save writes the list as it is when its turn comes, so a later state is never overwritten by an earlier one.
        scope.launch {
            lock.withLock { store.put(KEY, HermesJson.encodeToString(ListSerializer(FilesDownloadTask.serializer()), _tasks.value)) }
        }
    }

    companion object {
        const val KEY = "files3.downloads"
        private const val CHUNK = 64 * 1024
        private const val SAVE_EVERY = 1L shl 20
        private const val STALL_MS = 60_000L

        /** The whole length from `Content-Range: bytes 100-999/1000`; null when it doesn't say. */
        fun totalOf(contentRange: String?): Long? =
            contentRange?.substringAfterLast('/', "")?.trim()?.takeIf { it != "*" }?.toLongOrNull()

        private fun detailOf(body: String): String? =
            Regex(""""detail"\s*:\s*"([^"]*)"""").find(body)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
    }
}
