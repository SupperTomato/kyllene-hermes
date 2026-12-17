package dev.hermeskotlin.core.chats3

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** A gateway's starred working folders, in the order starred, and the ones used lately, newest first. */
@Serializable
data class FolderMarks(val favourites: List<String> = emptyList(), val recents: List<String> = emptyList())

/** Favourite and recent working folders, by gateway (its address), on this device. */
class WorkingFolderMarks(private val store: KeyValueStore) {
    private val mutex = Mutex()
    private var loaded = false
    private val _marks = MutableStateFlow<Map<String, FolderMarks>>(emptyMap())

    val marks: StateFlow<Map<String, FolderMarks>> = _marks.asStateFlow()

    suspend fun load() {
        mutex.withLock { stored() }
    }

    fun of(gateway: String): FolderMarks = _marks.value[gateway] ?: FolderMarks()

    /** Stars [folder], or takes its star off. */
    suspend fun toggleFavourite(gateway: String, folder: String) = edit(gateway) { marks ->
        val key = projectFolderKey(folder)
        marks.copy(favourites = if (key in marks.favourites) marks.favourites - key else (marks.favourites + key).takeLast(MAX_FAVOURITES))
    }

    /** [folder] was picked for a chat: it goes to the front of the recent ones. */
    suspend fun used(gateway: String, folder: String) = edit(gateway) { marks -> marks.copy(recents = withRecentFolder(marks.recents, folder)) }

    private suspend fun edit(gateway: String, change: (FolderMarks) -> FolderMarks) = mutex.withLock {
        val all = stored()
        val next = change(all[gateway] ?: FolderMarks())
        val updated = if (next.favourites.isEmpty() && next.recents.isEmpty()) all - gateway else all + (gateway to next)
        if (updated == all) return@withLock
        if (updated.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, updated))
        _marks.value = updated
    }

    private suspend fun stored(): Map<String, FolderMarks> {
        if (loaded) return _marks.value
        val all = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _marks.value = all
        return all
    }

    companion object {
        const val MAX_RECENTS = 6
        const val MAX_FAVOURITES = 12
        private const val KEY = "chats3.folder_marks.v1"
        private val SERIALIZER = MapSerializer(String.serializer(), FolderMarks.serializer())
    }
}

/** [recents] with [folder] moved to the front, at most [WorkingFolderMarks.MAX_RECENTS]. */
fun withRecentFolder(recents: List<String>, folder: String): List<String> {
    val key = projectFolderKey(folder)
    return (listOf(key) + recents.filter { it != key }).take(WorkingFolderMarks.MAX_RECENTS)
}

/** A folder's last part, for a chip: `/home/me/repo` is `repo`. */
fun folderChipName(folder: String): String = projectFolderKey(folder).substringAfterLast('/').ifEmpty { folder }
