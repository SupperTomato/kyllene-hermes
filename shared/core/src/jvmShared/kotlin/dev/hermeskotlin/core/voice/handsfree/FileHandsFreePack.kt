package dev.hermeskotlin.core.voice.handsfree

import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.voice.engines.*
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * [HandsFreeModelPack] in [root]: downloaded file by file as the Kokoro pack is ([fetchPinnedFile]), each checked
 * against its pinned size and hash; a `.ready` marker holding the revision says the whole pack is here. [onDeleted]
 * runs before the files go, so whoever has them loaded lets go first.
 */
class FileHandsFreePack(
    override val spec: HandsFreePackSpec,
    private val root: File,
    private val http: HttpClient,
    private val scope: CoroutineScope,
    private val isMetered: () -> Boolean = { false },
    private val spareBytes: Long = 50L * 1024 * 1024,
    private val onDeleted: () -> Unit = {},
) : HandsFreeModelPack {
    private val _state = MutableStateFlow(stateOnDisk())
    override val state: StateFlow<HandsFreePackState> = _state.asStateFlow()
    override val folder: String get() = root.absolutePath
    private var job: Job? = null
    private val lock = Mutex()

    override fun metered(): Boolean = runCatching(isMetered).getOrDefault(false)

    override fun freeBytes(): Long = root.apply { mkdirs() }.usableSpace

    override fun download() {
        synchronized(this) {
            if (job?.isActive == true || _state.value == HandsFreePackState.Installed) return
            _state.value = HandsFreePackState.Downloading(partBytes(), spec.totalBytes)
            job = scope.launch(Dispatchers.IO) {
                _state.value = try {
                    lock.withLock { fetch() }
                    HandsFreePackState.Installed
                } catch (e: CancellationException) {
                    _state.value = stateOnDisk()
                    throw e
                } catch (e: ModelDownloadException) {
                    HandsFreePackState.Failed(e.problem, e.message)
                } catch (e: IOException) {
                    HandsFreePackState.Failed(SpeechModelProblem.Network, e.message)
                } catch (e: Exception) {
                    HandsFreePackState.Failed(SpeechModelProblem.Other, e.message)
                }
            }
        }
    }

    override fun cancel() {
        synchronized(this) { job.also { job = null } }?.cancel()
    }

    override suspend fun delete() {
        cancel()
        runCatching(onDeleted)
        withContext(Dispatchers.IO) { lock.withLock { root.deleteRecursively() } }
        _state.value = HandsFreePackState.NotInstalled
    }

    /** The path of [name] in the pack, once it's installed. */
    fun file(name: String): File = File(root, name)

    private fun ready() = File(root, READY)

    private fun stateOnDisk(): HandsFreePackState =
        if (ready().isFile && ready().readText().trim() == spec.revision && spec.files.all { File(root, it.path).length() == it.bytes }) HandsFreePackState.Installed
        else HandsFreePackState.NotInstalled

    private fun partBytes(): Long = spec.files.sumOf { pinnedPartBytes(root, it) }

    private suspend fun fetch() {
        root.mkdirs()
        ready().delete()
        val needed = spec.totalBytes - partBytes()
        if (root.usableSpace < needed + spareBytes) {
            throw ModelDownloadException(SpeechModelProblem.NoSpace, "${needed + spareBytes} bytes needed, ${root.usableSpace} free")
        }
        var done = 0L
        for (file in spec.files) {
            val target = File(root, file.path)
            if (target.length() == file.bytes && pinnedSha256(target) == file.hash) {
                done += file.bytes
                _state.value = HandsFreePackState.Downloading(done, spec.totalBytes)
                continue
            }
            target.delete()
            target.parentFile?.mkdirs()
            fetchPinnedFile(http, file, target, spec.url(file)) { received -> _state.value = HandsFreePackState.Downloading(done + received, spec.totalBytes) }
            done += file.bytes
        }
        ready().writeText(spec.revision)
    }

    companion object {
        private const val READY = ".ready"
    }
}

/** A phone pack in [root], downloaded by a client of its own that follows redirects (GitHub's and Hugging Face's). */
fun phoneHandsFreePack(spec: HandsFreePackSpec, root: File, scope: CoroutineScope, isMetered: () -> Boolean, onDeleted: () -> Unit = {}): FileHandsFreePack =
    FileHandsFreePack(spec, root, createHttpClient().config { followRedirects = true }, scope, isMetered, onDeleted = onDeleted)
