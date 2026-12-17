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

/**
 * A note kept in the notes inbox: typed, or spoken and recorded ([audio]), its words written down later when the person
 * asks ([transcribed]).
 */
@Serializable
data class VoiceNote(
    val id: String,
    val createdAt: Long,
    val text: String = "",
    /** A recording is kept with it, in its own file. */
    val audio: Boolean = false,
    val millis: Long = 0,
    val mimeType: String? = null,
    /** Its recording's words are in [text]. */
    val transcribed: Boolean = false,
) {
    /** A recording whose words aren't written down yet. */
    val pending: Boolean get() = audio && !transcribed
}

/** A prompt put together from notes in the prompt builder, saved to run later. */
@Serializable
data class VoicePrompt(val id: String, val createdAt: Long, val text: String)

/**
 * The notes inbox (r1ptt's workspace): spoken and typed notes captured now, put together into one prompt later. Kept on
 * the device only, nothing goes anywhere until the person sends it: each recording in a file of its own ([fileFor] its
 * id), the lists in [store]. Read once ([load]), then served from memory.
 */
class VoiceNotesInbox(
    private val fileFor: (String) -> BlobFile,
    private val store: KeyValueStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val lock = Mutex()
    private var loaded = false
    private val _notes = MutableStateFlow<List<VoiceNote>>(emptyList())
    private val _prompts = MutableStateFlow<List<VoicePrompt>>(emptyList())

    /** The notes, newest first. */
    val notes: StateFlow<List<VoiceNote>> = _notes.asStateFlow()

    /** Saved prompts, newest first. */
    val prompts: StateFlow<List<VoicePrompt>> = _prompts.asStateFlow()

    suspend fun load() = lock.withLock { loadLocked() }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        _notes.value = store.get(NOTES)?.let { runCatching { HermesJson.decodeFromString(ListSerializer(VoiceNote.serializer()), it) }.getOrNull() }.orEmpty()
        _prompts.value = store.get(PROMPTS)?.let { runCatching { HermesJson.decodeFromString(ListSerializer(VoicePrompt.serializer()), it) }.getOrNull() }.orEmpty()
    }

    /** A typed note; nothing for blank [text]. */
    suspend fun addText(text: String): VoiceNote? {
        if (text.isBlank()) return null
        val note = VoiceNote(newId(), now(), text.trim())
        edit { listOf(note) + it }
        return note
    }

    /** A spoken note: the recording is written first, so a note in the list always has its file. */
    suspend fun addRecording(audio: ByteArray, mimeType: String, millis: Long): VoiceNote {
        val note = VoiceNote(newId(), now(), audio = true, millis = millis, mimeType = mimeType)
        fileFor(note.id).write(audio)
        edit { listOf(note) + it }
        return note
    }

    /** [id]'s words, typed over or written down from its recording ([transcribed]). */
    suspend fun setText(id: String, text: String, transcribed: Boolean = false) = edit { notes ->
        notes.map { if (it.id == id) it.copy(text = text.trim(), transcribed = it.transcribed || transcribed) else it }
    }

    suspend fun audio(id: String): ByteArray? = runCatching { fileFor(id).read() }.getOrNull()

    suspend fun delete(ids: Collection<String>) {
        val gone = _notes.value.filter { it.id in ids }
        edit { notes -> notes.filterNot { it.id in ids } }
        for (note in gone) if (note.audio) runCatching { fileFor(note.id).delete() }
    }

    suspend fun savePrompt(text: String, id: String? = null): VoicePrompt? {
        if (text.isBlank()) return null
        val prompt = VoicePrompt(id ?: newId(), now(), text.trim())
        lock.withLock {
            loadLocked()
            val next = listOf(prompt) + _prompts.value.filterNot { it.id == prompt.id }
            store.put(PROMPTS, HermesJson.encodeToString(ListSerializer(VoicePrompt.serializer()), next))
            _prompts.value = next
        }
        return prompt
    }

    suspend fun deletePrompt(id: String) = lock.withLock {
        loadLocked()
        val next = _prompts.value.filterNot { it.id == id }
        if (next.isEmpty()) store.remove(PROMPTS) else store.put(PROMPTS, HermesJson.encodeToString(ListSerializer(VoicePrompt.serializer()), next))
        _prompts.value = next
    }

    private suspend fun edit(change: (List<VoiceNote>) -> List<VoiceNote>) = lock.withLock {
        loadLocked()
        val next = change(_notes.value)
        if (next.isEmpty()) store.remove(NOTES) else store.put(NOTES, HermesJson.encodeToString(ListSerializer(VoiceNote.serializer()), next))
        _notes.value = next
    }

    private fun newId() = "${now()}-${Random.nextLong().toULong().toString(16)}"

    companion object {
        const val NOTES = "dictation3.notes.v1"
        const val PROMPTS = "dictation3.prompts.v1"

        /**
         * One prompt from [notes], oldest first as they were captured: each note's words a paragraph of their own,
         * recordings still waiting for theirs left out.
         */
        fun compose(notes: List<VoiceNote>): String =
            notes.sortedBy { it.createdAt }.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
    }
}
