package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Runs a downloaded speech model: sherpa-onnx on Android. Calls come one at a time, off the main thread.
 */
interface SpeechModelDecoder {
    /** Why this device can't run models; null when it can. */
    fun unsupported(): OnDeviceSpeechUnsupported?

    /** What [samples] (mono floats at [sampleRate]) say, by [model] whose files are in [dir]. Blocks while it works. */
    fun decode(model: SpeechModelSpec, dir: File, samples: FloatArray, sampleRate: Int, language: String?): String

    /** Lets go of any model it holds loaded. */
    fun release()
}

/**
 * [OnDeviceSpeech] keeping each model in its own folder under [root]. A file downloads into `<name>.part`, carries on
 * from there with a `Range` request when a download is tried again, and becomes `<name>` only once its size and
 * SHA-256 match the pinned ones; a `.ready` marker says the whole model is in place.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FileOnDeviceSpeech(
    private val root: File,
    private val http: HttpClient,
    private val decoder: SpeechModelDecoder,
    private val scope: CoroutineScope,
    private val isMetered: () -> Boolean = { false },
    override val models: List<SpeechModelSpec> = SpeechModelCatalogue.all,
    /** Room left free beside a model, so a download never fills the phone. */
    private val spareBytes: Long = SPARE_BYTES,
    /** How long a loaded model stays loaded after it last wrote something down. */
    private val releaseAfterMs: Long = RELEASE_AFTER_MS,
) : OnDeviceSpeech {
    private val _states = MutableStateFlow(models.associate { it.id to stateOnDisk(it) })
    override val states: StateFlow<Map<String, SpeechModelState>> = _states.asStateFlow()

    private val downloads = mutableMapOf<String, Job>()

    /** Lets go of the loaded model once nothing has been written down for a while. */
    private var idle: Job? = null
    private val decoding = Dispatchers.IO.limitedParallelism(1)
    private val files = Mutex()

    override fun unsupported(): OnDeviceSpeechUnsupported? = decoder.unsupported()

    override fun metered(): Boolean = runCatching(isMetered).getOrDefault(false)

    override fun freeBytes(): Long = root.apply { mkdirs() }.usableSpace

    override fun installed(id: String): Boolean = _states.value[id] == SpeechModelState.Installed

    override fun download(id: String) {
        val model = models.firstOrNull { it.id == id } ?: return
        synchronized(downloads) {
            if (downloads[id]?.isActive == true) return
            set(id, SpeechModelState.Downloading(partBytes(model), model.totalBytes))
            downloads[id] = scope.launch(Dispatchers.IO) {
                val state = try {
                    files.withLock { fetch(model) }
                    SpeechModelState.Installed
                } catch (e: CancellationException) {
                    set(id, stateOnDisk(model))
                    throw e
                } catch (e: ModelDownloadException) {
                    SpeechModelState.Failed(e.problem, e.message)
                } catch (e: IOException) {
                    SpeechModelState.Failed(SpeechModelProblem.Network, e.message)
                } catch (e: Exception) {
                    SpeechModelState.Failed(SpeechModelProblem.Other, e.message)
                }
                set(id, state)
            }
        }
    }

    override fun cancel(id: String) {
        synchronized(downloads) { downloads.remove(id) }?.cancel()
    }

    override suspend fun delete(id: String) {
        val model = models.firstOrNull { it.id == id } ?: return
        synchronized(downloads) { downloads.remove(id) }?.cancel()
        withContext(decoding) { decoder.release() }
        withContext(Dispatchers.IO) { files.withLock { dir(model).deleteRecursively() } }
        set(id, SpeechModelState.NotInstalled)
    }

    override suspend fun transcribe(id: String, pcm: SpeechPcm, language: String?): String {
        val model = models.firstOrNull { it.id == id } ?: throw ModelDownloadException(SpeechModelProblem.Other, "No such model: $id")
        if (!installed(id)) throw ModelDownloadException(SpeechModelProblem.Other, "${model.label} isn't downloaded.")
        decoder.unsupported()?.let { throw ModelDownloadException(SpeechModelProblem.Unsupported, it.name) }
        val mono = if (pcm.channels == 1 && pcm.sampleRate == SpeechEngines.ON_DEVICE_RATE) pcm else pcm.monoAt(SpeechEngines.ON_DEVICE_RATE)
        // A click or a breath: nothing a model would make words of.
        if (mono.durationMs < MIN_CLIP_MS) return ""
        val samples = mono.floats()
        idle?.cancel()
        val text = withContext(decoding) {
            // Whisper hears at most 30 s at a time: a longer recording is written down in pieces.
            val window = if (model.kind == SpeechModelKind.Whisper) WHISPER_WINDOW_S * mono.sampleRate else samples.size
            samples.indices.step(window).joinToString(" ") { from ->
                val piece = samples.copyOfRange(from, minOf(samples.size, from + window))
                if (piece.size < mono.sampleRate * MIN_CLIP_MS / 1000) "" else decoder.decode(model, dir(model), piece, mono.sampleRate, language).trim()
            }.replace(WHITESPACE, " ").trim()
        }
        // A loaded model holds a lot of memory (most of a gigabyte for Parakeet): it goes once dictation has stopped.
        idle = scope.launch {
            delay(releaseAfterMs)
            withContext(decoding) { decoder.release() }
        }
        return text
    }

    private fun set(id: String, state: SpeechModelState) = _states.update { it + (id to state) }

    private fun dir(model: SpeechModelSpec) = File(root, model.id)

    private fun ready(model: SpeechModelSpec) = File(dir(model), READY)

    private fun stateOnDisk(model: SpeechModelSpec): SpeechModelState =
        if (ready(model).isFile && model.files.all { File(dir(model), it.name).length() == it.bytes }) SpeechModelState.Installed
        else SpeechModelState.NotInstalled

    /** What's already here of [model]: whole files and parts. */
    private fun partBytes(model: SpeechModelSpec): Long = model.files.sumOf { file ->
        val whole = File(dir(model), file.name)
        if (whole.length() == file.bytes) file.bytes else File(dir(model), file.name + PART).length().coerceAtMost(file.bytes)
    }

    private suspend fun fetch(model: SpeechModelSpec) {
        val dir = dir(model).apply { mkdirs() }
        File(dir, READY).delete()
        val needed = model.totalBytes - partBytes(model)
        if (dir.usableSpace < needed + spareBytes) {
            throw ModelDownloadException(SpeechModelProblem.NoSpace, "${needed + spareBytes} bytes needed, ${dir.usableSpace} free")
        }
        var done = 0L
        for (file in model.files) {
            val target = File(dir, file.name)
            if (target.length() == file.bytes && sha256(target) == file.sha256) {
                done += file.bytes
                set(model.id, SpeechModelState.Downloading(done, model.totalBytes))
                continue
            }
            target.delete()
            fetchFile(model, file, target) { received -> set(model.id, SpeechModelState.Downloading(done + received, model.totalBytes)) }
            done += file.bytes
        }
        File(dir, READY).writeText(model.revision)
    }

    /** Downloads [file] to [target] through its `.part`, carrying on from what a part already holds. */
    private suspend fun fetchFile(model: SpeechModelSpec, file: SpeechModelFile, target: File, progress: (Long) -> Unit) {
        val part = File(target.path + PART)
        if (part.length() > file.bytes) part.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var have = part.length()
        if (have > 0) part.inputStream().use { input -> digest.feed(input) }
        if (have < file.bytes) {
            http.prepareGet(model.url(file)) {
                if (have > 0) header(HttpHeaders.Range, "bytes=$have-")
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = SOCKET_TIMEOUT_MS
                }
            }.execute { response ->
                val append = when (response.status) {
                    HttpStatusCode.PartialContent -> have > 0
                    HttpStatusCode.OK -> false
                    else -> throw IOException("${file.name}: HTTP ${response.status.value}")
                }
                if (!append) {
                    // The server sent the whole file: start the part over.
                    have = 0
                    digest.reset()
                }
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(BUFFER)
                FileOutputStream(part, append).use { out ->
                    while (true) {
                        val n = channel.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        if (n == 0) continue
                        if (have + n > file.bytes) throw ModelDownloadException(SpeechModelProblem.Checksum, "${file.name} is bigger than it should be")
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        have += n
                        progress(have)
                    }
                }
            }
        }
        if (have != file.bytes) throw IOException("${file.name}: the download stopped at $have of ${file.bytes} bytes")
        val hash = digest.digest().toHex()
        if (hash != file.sha256) {
            part.delete()
            throw ModelDownloadException(SpeechModelProblem.Checksum, "${file.name} doesn't match its SHA-256")
        }
        if (!part.renameTo(target)) throw IOException("Couldn't move ${file.name} into place")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { digest.feed(it) }
        return digest.digest().toHex()
    }

    private fun MessageDigest.feed(input: java.io.InputStream) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            update(buffer, 0, n)
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val PART = ".part"
        const val READY = ".ready"
        const val BUFFER = 64 * 1024
        const val SOCKET_TIMEOUT_MS = 60_000L
        const val SPARE_BYTES = 200L * 1024 * 1024
        const val MIN_CLIP_MS = 300L
        const val WHISPER_WINDOW_S = 28
        const val RELEASE_AFTER_MS = 60_000L
        val WHITESPACE = Regex("""\s+""")
    }
}

/**
 * The phone's [FileOnDeviceSpeech], kept in [root]: its downloads get a client of their own, without the gateway's
 * cookies or keys, that follows Hugging Face's redirect to its file store (the gateway's client follows none).
 */
fun phoneSpeechModels(root: File, decoder: SpeechModelDecoder, scope: CoroutineScope, isMetered: () -> Boolean): OnDeviceSpeech =
    FileOnDeviceSpeech(root, createHttpClient().config { followRedirects = true }, decoder, scope, isMetered)

/** A model download that failed for a reason the user can act on. */
class ModelDownloadException(val problem: SpeechModelProblem, message: String) : Exception(message)
