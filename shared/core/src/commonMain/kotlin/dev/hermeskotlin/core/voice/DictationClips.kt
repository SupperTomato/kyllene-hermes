package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.BlobFile
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.random.Random
import kotlin.time.Clock

/**
 * A gateway dictation's recording, kept on the device until its words are in the draft. [gateway] and [profile] are
 * where it was recorded for: only their composer offers it, and Retry goes there.
 */
@Serializable
data class DictationClip(
    val id: String,
    val recordedAt: Long,
    /** How long it plays; 0 when the recording doesn't say. */
    val millis: Long,
    val mimeType: String,
    val gateway: String,
    val profile: String? = null,
    /** Uploads tried so far, and how the last one failed. */
    val attempts: Int = 0,
    val lastError: String? = null,
)

/**
 * The kept recordings: each one's audio in a file of its own ([fileFor] its id), and the list of them in [store]. The
 * audio is written first, so a list entry always has its file; a file whose entry never got written (the app stopped
 * between the two) is left behind, never offered.
 */
class DictationClipStore(private val fileFor: (String) -> BlobFile, private val store: KeyValueStore) {
    private val lock = Mutex()

    suspend fun list(): List<DictationClip> = lock.withLock { read() }

    suspend fun save(clip: DictationClip, audio: ByteArray) {
        fileFor(clip.id).write(audio)
        lock.withLock { write(read().filterNot { it.id == clip.id } + clip) }
    }

    /** Rewrites [clip]'s entry (its attempts); a clip that's gone stays gone. */
    suspend fun update(clip: DictationClip) = lock.withLock {
        val clips = read()
        if (clips.any { it.id == clip.id }) write(clips.map { if (it.id == clip.id) clip else it })
    }

    suspend fun audio(id: String): ByteArray? = runCatching { fileFor(id).read() }.getOrNull()

    suspend fun remove(id: String) {
        lock.withLock { write(read().filterNot { it.id == id }) }
        runCatching { fileFor(id).delete() }
    }

    private suspend fun read(): List<DictationClip> = store.get(KEY)
        ?.let { runCatching { HermesJson.decodeFromString(ListSerializer(DictationClip.serializer()), it) }.getOrNull() }
        .orEmpty()

    private suspend fun write(clips: List<DictationClip>) {
        if (clips.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(ListSerializer(DictationClip.serializer()), clips))
    }

    companion object {
        const val KEY = "dictation.clips.v1"
    }
}

/**
 * The gateway dictations whose words haven't reached a draft yet. A dictation [keep]s its recording before it goes up
 * and owns it until the words land ([settle]) or it gives up ([release]): a dropped connection, a timed-out upload or
 * the app being stopped then leaves it offered over the composer, with Retry and Delete. A brief gap is tried again
 * quietly first ([transcribe]). Unclaimed recordings go after [MAX_AGE_MS]; at most [CAPACITY] are kept.
 */
class DictationClips(
    private val store: DictationClipStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    /** The waits before each quiet retry of an upload that failed on the way (no connection, the gateway restarting). */
    private val retryDelaysMs: List<Long> = listOf(3_000L, 8_000L),
) {
    private val _clips = MutableStateFlow<List<DictationClip>>(emptyList())

    /** Kept recordings, newest first. */
    val clips: StateFlow<List<DictationClip>> = _clips.asStateFlow()

    /** Recordings a running dictation still owns: not offered. */
    private val owned = MutableStateFlow<Set<String>>(emptySet())

    private val _retrying = MutableStateFlow<Set<String>>(emptySet())

    /** Recordings a Retry is uploading. */
    val retrying: StateFlow<Set<String>> = _retrying.asStateFlow()

    private val loading = Mutex()
    private var loaded = false

    /** Reads what an earlier run left, once, dropping what's too old or past [CAPACITY]. */
    suspend fun load() = loading.withLock {
        if (loaded) return@withLock
        loaded = true
        val stored = runCatching { store.list() }.getOrDefault(emptyList()).sortedByDescending { it.recordedAt }
        val (kept, dropped) = stored.withIndex().partition { (i, clip) -> i < CAPACITY && now() - clip.recordedAt <= MAX_AGE_MS }
        for ((_, clip) in dropped) runCatching { store.remove(clip.id) }
        _clips.update { current -> current + kept.map { it.value }.filter { clip -> current.none { it.id == clip.id } } }
    }

    /** The recordings to offer in a composer for [gateway] and [profile], apart from any a dictation still owns. */
    fun offered(gateway: String, profile: String?): Flow<List<DictationClip>> = combine(clips, owned) { clips, owned ->
        clips.filter { it.gateway == gateway && it.profile == profile && it.id !in owned }
    }

    /**
     * Writes a finished recording to the device before it goes up; the caller owns it until it [settle]s or
     * [release]s it. Null when it couldn't be written: the upload goes ahead from memory, as before.
     */
    suspend fun keep(audio: ByteArray, mimeType: String, gateway: String, profile: String?): DictationClip? {
        load()
        val clip = DictationClip(
            id = "${now()}-${Random.nextLong().toULong().toString(16)}",
            recordedAt = now(),
            millis = wavMillis(audio),
            mimeType = mimeType,
            gateway = gateway,
            profile = profile,
        )
        owned.update { it + clip.id }
        try {
            store.save(clip, audio)
        } catch (e: CancellationException) {
            owned.update { it - clip.id }
            throw e
        } catch (_: Exception) {
            owned.update { it - clip.id }
            runCatching { store.remove(clip.id) }
            return null
        }
        _clips.update { listOf(clip) + it }
        trim()
        return clip
    }

    /**
     * Uploads [clip]'s words with [attempt]: a failure on the way (no connection, a timeout, the gateway restarting) is
     * tried again quietly a few times, one the same recording would only meet again (a sign-in, a refusal) isn't.
     * Each failure is noted on the clip. Without a kept [clip], one try, as before.
     */
    suspend fun transcribe(clip: DictationClip?, attempt: suspend () -> ApiResult<String>): ApiResult<String> {
        var tries = 0
        while (true) {
            val result = attempt()
            if (result is ApiResult.Success || clip == null) return result
            failed(clip.id, result)
            if (result !is ApiResult.Unavailable || tries >= retryDelaysMs.size) return result
            delay(retryDelaysMs[tries++])
        }
    }

    /**
     * The dictation came to [words]: they're in the draft, so the recording goes. Nothing heard in a short one, and
     * it goes too; a long one stays, since the gateway answers empty only for quiet audio.
     */
    suspend fun settle(clip: DictationClip, words: String) {
        if (words.isNotBlank() || clip.millis < QUIET_CLIP_MS) delete(clip.id) else release(clip)
    }

    /** Its dictation is over without its words: it's offered from now on. */
    fun release(clip: DictationClip) = owned.update { it - clip.id }

    /** Its words are in a draft, or the person deleted it: gone from the device. */
    suspend fun delete(id: String) {
        owned.update { it - id }
        _retrying.update { it - id }
        _clips.update { clips -> clips.filterNot { it.id == id } }
        runCatching { store.remove(id) }
    }

    /**
     * Retry: one upload of [clip] with [transcribe] (its audio and type). The words on success, which the caller puts
     * in the draft before it [delete]s the clip; a short recording that had no words goes at once. Null when there's
     * nothing to send: its audio is gone (the row goes too) or a Retry of it is already under way.
     */
    suspend fun retry(clip: DictationClip, transcribe: suspend (ByteArray, String) -> ApiResult<String>): ApiResult<String>? {
        if (clip.id in owned.value || clip.id in _retrying.value) return null
        _retrying.update { it + clip.id }
        try {
            val audio = store.audio(clip.id)
            if (audio == null) {
                delete(clip.id)
                return null
            }
            val result = transcribe(audio, clip.mimeType)
            when {
                result is ApiResult.Success -> if (result.value.isBlank() && clip.millis < QUIET_CLIP_MS) delete(clip.id)
                else -> failed(clip.id, result)
            }
            return result
        } finally {
            _retrying.update { it - clip.id }
        }
    }

    private suspend fun failed(id: String, result: ApiResult<*>) {
        val reason = when (result) {
            is ApiResult.Unavailable -> result.message
            is ApiResult.Failed -> result.message
            ApiResult.SessionExpired -> "Signed out"
            ApiResult.RateLimited -> "Too many requests"
            else -> null
        }
        var noted: DictationClip? = null
        _clips.update { clips ->
            clips.map { if (it.id == id) it.copy(attempts = it.attempts + 1, lastError = reason).also { c -> noted = c } else it }
        }
        noted?.let { runCatching { store.update(it) } }
    }

    /** Past [CAPACITY], the oldest ones nobody owns go. */
    private suspend fun trim() {
        val over = _clips.value.drop(CAPACITY).filter { it.id !in owned.value }
        for (clip in over) delete(clip.id)
    }

    companion object {
        /** Unclaimed recordings go after two weeks. */
        const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        const val CAPACITY = 20

        /** A recording this long or longer that came back with no words is kept for Retry. */
        const val QUIET_CLIP_MS = 10_000L
    }
}

/** How long a WAV recording plays, from its header; 0 for anything else. */
internal fun wavMillis(audio: ByteArray): Long {
    if (audio.size < 44 || audio.decodeToString(0, 4) != "RIFF" || audio.decodeToString(8, 12) != "WAVE") return 0
    fun intAt(i: Int) = (audio[i].toInt() and 0xFF) or ((audio[i + 1].toInt() and 0xFF) shl 8) or
        ((audio[i + 2].toInt() and 0xFF) shl 16) or ((audio[i + 3].toInt() and 0xFF) shl 24)
    val byteRate = intAt(28)
    if (byteRate <= 0) return 0
    return (audio.size - 44).toLong() * 1000 / byteRate
}
