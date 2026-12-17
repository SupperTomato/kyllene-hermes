package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.time.Clock

/** Which agent document a version belongs to: SOUL.md, a skill's SKILL.md, a memory entry. */
enum class DocKind { Soul, Skill, Memory }

/**
 * One document on one gateway and profile, as versions are kept by: [path] names it within the profile
 * (`SOUL.md`, a skill's node id, a memory entry's id).
 */
data class DocRef(val gateway: String, val profile: String?, val kind: DocKind, val path: String, val label: String = path) {
    val key: String get() = listOf(gateway, profile.orEmpty(), kind.name, path).joinToString("\u0001")
}

/** An earlier text of a document, kept on this device when it was replaced from here. */
@Serializable
data class DocVersion(val text: String, val savedAt: Long, val note: String? = null)

/** Where a document's versions live: the key it's stored under, and when it was last written (to drop the oldest). */
@Serializable
private data class DocIndexEntry(val key: String, val storeKey: String, val label: String, val touched: Long)

/**
 * Earlier versions of agent documents edited from this app, kept on this device only (never sent anywhere): before a
 * save replaces SOUL.md, a skill or a memory entry, the text it replaces is captured here. Up to [MAX_VERSIONS] per
 * document and [MAX_DOCS] documents, each text cut at [MAX_CHARS]; the least recently changed document goes first.
 * Reimplemented after clawket's document-versions (AGPL; no code copied).
 */
class DocumentVersions(private val store: KeyValueStore, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    private val mutex = Mutex()

    /** Keeps [text] as [doc]'s latest earlier version, unless it's the same as the one kept last or empty. */
    suspend fun capture(doc: DocRef, text: String, note: String? = null) = mutex.withLock {
        if (text.isBlank()) return@withLock
        val kept = text.take(MAX_CHARS)
        val index = index().toMutableList()
        val entry = index.firstOrNull { it.key == doc.key }
        val storeKey = entry?.storeKey ?: (PREFIX + fnv(doc.key))
        val versions = read(storeKey)
        if (versions.firstOrNull()?.text == kept) return@withLock
        val updated = (listOf(DocVersion(kept, now(), note)) + versions).take(MAX_VERSIONS)
        store.put(storeKey, HermesJson.encodeToString(VERSIONS, updated))
        index.removeAll { it.key == doc.key }
        index.add(0, DocIndexEntry(doc.key, storeKey, doc.label, now()))
        while (index.size > MAX_DOCS) store.remove(index.removeAt(index.lastIndex).storeKey)
        writeIndex(index)
    }

    /** [doc]'s earlier versions, newest first. */
    suspend fun list(doc: DocRef): List<DocVersion> = mutex.withLock {
        index().firstOrNull { it.key == doc.key }?.let { read(it.storeKey) }.orEmpty()
    }

    /** Forgets [doc]'s versions. */
    suspend fun clear(doc: DocRef) = mutex.withLock {
        val index = index().toMutableList()
        val entry = index.firstOrNull { it.key == doc.key } ?: return@withLock
        store.remove(entry.storeKey)
        index.remove(entry)
        writeIndex(index)
    }

    private suspend fun read(storeKey: String): List<DocVersion> =
        store.get(storeKey)?.let { runCatching { HermesJson.decodeFromString(VERSIONS, it) }.getOrNull() }.orEmpty()

    private suspend fun index(): List<DocIndexEntry> =
        store.get(INDEX_KEY)?.let { runCatching { HermesJson.decodeFromString(INDEX, it) }.getOrNull() }.orEmpty()

    private suspend fun writeIndex(index: List<DocIndexEntry>) {
        if (index.isEmpty()) store.remove(INDEX_KEY) else store.put(INDEX_KEY, HermesJson.encodeToString(INDEX, index))
    }

    companion object {
        const val MAX_VERSIONS = 12
        const val MAX_DOCS = 40
        const val MAX_CHARS = 50_000
        private const val INDEX_KEY = "memorybots.versions.index"
        private const val PREFIX = "memorybots.versions."
        private val VERSIONS = ListSerializer(DocVersion.serializer())
        private val INDEX = ListSerializer(DocIndexEntry.serializer())

        /** FNV-1a, 64 bit, as hex: a short stable store key for a document. */
        internal fun fnv(text: String): String {
            var hash = -0x340d631b7bdddcdbL
            for (byte in text.encodeToByteArray()) {
                hash = hash xor (byte.toLong() and 0xff)
                hash *= 0x100000001b3L
            }
            return hash.toULong().toString(16)
        }
    }
}
