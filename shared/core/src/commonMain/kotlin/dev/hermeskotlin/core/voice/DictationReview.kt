package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.BlobFile
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.random.Random
import kotlin.time.Clock

/** A dictation kept to review: its recording (in a file of its own), what was heard, and the person's correction. */
@Serializable
data class ReviewedDictation(
    val id: String,
    val at: Long,
    val millis: Long,
    val mimeType: String,
    /** What speech-to-text wrote down, before the clean-up rules and learned words. */
    val heard: String,
    /** The person's correction; null until they make one. */
    val fixed: String? = null,
)

/**
 * Dictations kept with their audio for review (Settings › Voice › Keep dictations to review, off): on the device only,
 * for [MAX_AGE_MS] (Hermes Vox's seven days), at most [CAPACITY]. A correction made there feeds the words learned from
 * corrections; nothing is uploaded anywhere.
 */
class DictationReviewStore(
    private val fileFor: (String) -> BlobFile,
    private val store: KeyValueStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val lock = Mutex()
    private var loaded = false
    private val _items = MutableStateFlow<List<ReviewedDictation>>(emptyList())

    /** Kept dictations, newest first. */
    val items: StateFlow<List<ReviewedDictation>> = _items.asStateFlow()

    /** Reads the list once, letting go of what's past [MAX_AGE_MS] or [CAPACITY]. */
    suspend fun load() = lock.withLock { loadLocked() }

    private suspend fun loadLocked() {
        if (!loaded) {
            loaded = true
            _items.value = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(ListSerializer(ReviewedDictation.serializer()), it) }.getOrNull() }
                .orEmpty().sortedByDescending { it.at }
        }
        prune()
    }

    /** Keeps a dictation's [audio] and what was [heard]; nothing for blank words. */
    suspend fun keep(audio: ByteArray, mimeType: String, heard: String, millis: Long): ReviewedDictation? {
        if (heard.isBlank() || audio.isEmpty()) return null
        val item = ReviewedDictation("${now()}-${Random.nextLong().toULong().toString(16)}", now(), millis, mimeType, heard.trim())
        fileFor(item.id).write(audio)
        lock.withLock {
            loadLocked()
            write(listOf(item) + _items.value)
            prune()
        }
        return item
    }

    /** The person put [id]'s words right as [fixed] (blank: back to what was heard). */
    suspend fun correct(id: String, fixed: String) = lock.withLock {
        loadLocked()
        write(_items.value.map { if (it.id == id) it.copy(fixed = fixed.trim().takeIf { t -> t.isNotEmpty() && t != it.heard }) else it })
    }

    suspend fun audio(id: String): ByteArray? = runCatching { fileFor(id).read() }.getOrNull()

    suspend fun delete(id: String) = lock.withLock {
        loadLocked()
        write(_items.value.filterNot { it.id == id })
        runCatching { fileFor(id).delete() }
    }

    suspend fun clear() = lock.withLock {
        loadLocked()
        val all = _items.value
        write(emptyList())
        for (item in all) runCatching { fileFor(item.id).delete() }
    }

    private suspend fun prune() {
        val all = _items.value
        val (kept, gone) = all.withIndex().partition { (i, item) -> i < CAPACITY && now() - item.at <= MAX_AGE_MS }
        if (gone.isEmpty()) return
        write(kept.map { it.value })
        for ((_, item) in gone) runCatching { fileFor(item.id).delete() }
    }

    private suspend fun write(items: List<ReviewedDictation>) {
        if (items.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(ListSerializer(ReviewedDictation.serializer()), items))
        _items.value = items
    }

    companion object {
        const val KEY = "dictation3.review.v1"
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val CAPACITY = 100
    }
}
