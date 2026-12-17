package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.voice.SpeechPlayer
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** Makes speech with the Kokoro pack in a folder: sherpa-onnx on Android's `full` flavour. One call at a time. */
interface KokoroSynth {
    fun unsupported(): OnDeviceSpeechUnsupported?

    /** The rate its speech comes at, loading the pack from [dir] first. */
    fun sampleRate(dir: File): Int

    /** [text] read by [speaker] at [speed], as mono floats at the returned rate. Loads the pack from [dir] first. */
    fun generate(dir: File, text: String, speaker: Int, speed: Float): Pair<FloatArray, Int>

    fun release()
}

/**
 * [KokoroVoice] with its pack in [root]: each file downloads into `<path>.part`, carries on with a `Range` request,
 * and is put in place only once its size and hash match the pinned ones ([KokoroPack.files]); a `.ready` marker says
 * the whole pack is here. Reading loads the pack once and lets it go a minute after it last spoke.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FileKokoroVoice(
    private val root: File,
    private val http: HttpClient,
    private val synth: KokoroSynth,
    private val scope: CoroutineScope,
    private val isMetered: () -> Boolean = { false },
    private val files: List<KokoroFile> = KokoroPack.files,
    private val url: (KokoroFile) -> String = KokoroPack::url,
    private val spareBytes: Long = 200L * 1024 * 1024,
) : KokoroVoice {
    private val total = files.sumOf { it.bytes }
    private val _state = MutableStateFlow(stateOnDisk())
    override val state: StateFlow<KokoroState> = _state.asStateFlow()
    private var job: Job? = null
    private val lock = Mutex()
    private val making = Dispatchers.IO.limitedParallelism(1)
    private var idle: Job? = null

    override fun unsupported(): OnDeviceSpeechUnsupported? = synth.unsupported()

    override fun metered(): Boolean = runCatching(isMetered).getOrDefault(false)

    override fun freeBytes(): Long = root.apply { mkdirs() }.usableSpace

    override fun download() {
        synchronized(this) {
            if (job?.isActive == true) return
            _state.value = KokoroState.Downloading(partBytes(), total)
            job = scope.launch(Dispatchers.IO) {
                _state.value = try {
                    lock.withLock { fetch() }
                    KokoroState.Installed
                } catch (e: CancellationException) {
                    _state.value = stateOnDisk()
                    throw e
                } catch (e: ModelDownloadException) {
                    KokoroState.Failed(e.problem, e.message)
                } catch (e: IOException) {
                    KokoroState.Failed(SpeechModelProblem.Network, e.message)
                } catch (e: Exception) {
                    KokoroState.Failed(SpeechModelProblem.Other, e.message)
                }
            }
        }
    }

    override fun cancel() {
        synchronized(this) { job.also { job = null } }?.cancel()
    }

    override suspend fun delete() {
        cancel()
        withContext(making) { synth.release() }
        withContext(Dispatchers.IO) { lock.withLock { root.deleteRecursively() } }
        _state.value = KokoroState.NotInstalled
    }

    override suspend fun speak(phrases: List<Pair<String, String>>, player: SpeechPlayer, speed: Float, speakerFor: (String) -> Int): Boolean {
        if (_state.value != KokoroState.Installed || synth.unsupported() != null || phrases.isEmpty()) return false
        idle?.cancel()
        val rate = withContext(making) { runCatching { synth.sampleRate(root) }.getOrNull() } ?: return false
        try {
            coroutineScope {
                // Each phrase is made while the one before plays: a reply starts after its first sentence.
                val pcm = Channel<ByteArray>(capacity = 2)
                launch(making) {
                    try {
                        for ((text, language) in phrases) {
                            if (text.isBlank()) continue
                            val (samples, _) = synth.generate(root, text, speakerFor(language), speed)
                            pcm.send(kokoroPcm16(samples))
                        }
                    } finally {
                        pcm.close()
                    }
                }
                player.playPcm(rate, 1, pcm) {}
            }
        } finally {
            idle = scope.launch {
                delay(RELEASE_AFTER_MS)
                withContext(making) { synth.release() }
            }
        }
        return true
    }

    private fun ready() = File(root, READY)

    private fun stateOnDisk(): KokoroState =
        if (ready().isFile && ready().readText().trim() == KokoroPack.REVISION && files.all { File(root, it.path).length() == it.bytes }) KokoroState.Installed
        else KokoroState.NotInstalled

    private fun partBytes(): Long = files.sumOf { file ->
        val whole = File(root, file.path)
        if (whole.length() == file.bytes) file.bytes else File(root, file.path + PART).length().coerceAtMost(file.bytes)
    }

    private suspend fun fetch() {
        root.mkdirs()
        ready().delete()
        val needed = total - partBytes()
        if (root.usableSpace < needed + spareBytes) {
            throw ModelDownloadException(SpeechModelProblem.NoSpace, "${needed + spareBytes} bytes needed, ${root.usableSpace} free")
        }
        var done = 0L
        for (file in files) {
            val target = File(root, file.path)
            if (target.length() == file.bytes && kokoroHash(file, if (file.sha256) null else target.readBytesBounded()) == file.hash) {
                done += file.bytes
                _state.value = KokoroState.Downloading(done, total)
                continue
            }
            target.delete()
            target.parentFile?.mkdirs()
            fetchFile(file, target) { received -> _state.value = KokoroState.Downloading(done + received, total) }
            done += file.bytes
        }
        ready().writeText(KokoroPack.REVISION)
    }

    /** The big files are hashed as they stream; [readBytesBounded] is for the small ones only. */
    private fun File.readBytesBounded(): ByteArray? = if (length() <= SMALL_FILE) readBytes() else null

    private fun kokoroHash(file: KokoroFile, small: ByteArray?): String? = when {
        file.sha256 -> {
            val target = File(root, file.path)
            val digest = MessageDigest.getInstance("SHA-256")
            target.inputStream().use { input -> digest.feed(input) }
            digest.digest().toHex()
        }
        small != null -> gitBlobSha1(small)
        else -> null
    }

    private suspend fun fetchFile(file: KokoroFile, target: File, progress: (Long) -> Unit) {
        val part = File(target.path + PART)
        if (part.length() > file.bytes || !file.sha256) part.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        var have = part.length()
        if (have > 0) part.inputStream().use { input -> digest.feed(input) }
        if (have < file.bytes) {
            http.prepareGet(url(file)) {
                if (have > 0) header(HttpHeaders.Range, "bytes=$have-")
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = SOCKET_TIMEOUT_MS
                }
            }.execute { response ->
                val append = when (response.status) {
                    HttpStatusCode.PartialContent -> have > 0
                    HttpStatusCode.OK -> false
                    else -> throw IOException("${file.path}: HTTP ${response.status.value}")
                }
                if (!append) {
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
                        if (have + n > file.bytes) throw ModelDownloadException(SpeechModelProblem.Checksum, "${file.path} is bigger than it should be")
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        have += n
                        progress(have)
                    }
                }
            }
        }
        if (have != file.bytes) throw IOException("${file.path}: the download stopped at $have of ${file.bytes} bytes")
        val hash = if (file.sha256) digest.digest().toHex() else gitBlobSha1(part.readBytes())
        if (hash != file.hash) {
            part.delete()
            throw ModelDownloadException(SpeechModelProblem.Checksum, "${file.path} doesn't match its hash")
        }
        if (!part.renameTo(target)) throw IOException("Couldn't move ${file.path} into place")
    }

    private fun MessageDigest.feed(input: java.io.InputStream) {
        val buffer = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return
            update(buffer, 0, n)
        }
    }

    companion object {
        private const val PART = ".part"
        private const val READY = ".ready"
        private const val BUFFER = 64 * 1024
        private const val SOCKET_TIMEOUT_MS = 60_000L
        private const val RELEASE_AFTER_MS = 60_000L
        /** The pack's git-hashed files are all smaller than this (the big ones are LFS, SHA-256). */
        private const val SMALL_FILE = 32L * 1024 * 1024
    }
}

/** Git's id for a file's contents: SHA-1 of `blob <size>\0` and the bytes; what Hugging Face lists for small files. */
fun gitBlobSha1(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII))
    digest.update(bytes)
    return digest.digest().toHex()
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/** Mono floats in -1..1 as 16-bit little-endian PCM. */
fun kokoroPcm16(samples: FloatArray): ByteArray {
    val out = ByteArray(samples.size * 2)
    for (i in samples.indices) {
        val v = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt()
        out[2 * i] = (v and 0xFF).toByte()
        out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
    }
    return out
}

/** The phone's Kokoro voice, its pack in [root], downloaded by a client of its own that follows Hugging Face's redirect. */
fun phoneKokoroVoice(root: File, synth: KokoroSynth, scope: CoroutineScope, isMetered: () -> Boolean): KokoroVoice =
    FileKokoroVoice(root, createHttpClient().config { followRedirects = true }, synth, scope, isMetered)
