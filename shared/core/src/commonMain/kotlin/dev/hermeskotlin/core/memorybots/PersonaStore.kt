package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.time.Clock

/** A persona text saved under a name, to switch a bot back to later. */
@Serializable
data class PersonaPreset(val name: String, val text: String, val savedAt: Long)

/** An unsaved SOUL.md draft, kept when its page is left, with the text it was started from. */
@Serializable
data class PersonaDraft(val text: String, val base: String, val savedAt: Long)

/**
 * Persona presets and drafts, on this device only (Hermes-CN-Desktop keeps them beside SOUL.md; here they never leave
 * the phone). Presets are per gateway, so a tuned persona can go on any of its bots; a draft is per bot.
 * Reimplemented after Hermes-CN-Desktop's soul-store (PolyForm Noncommercial; no code copied).
 */
class PersonaStore(private val store: KeyValueStore, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    private val mutex = Mutex()

    suspend fun presets(gateway: String): List<PersonaPreset> = mutex.withLock { readPresets(gateway) }

    /** Saves [text] as [name], replacing a preset of that name. */
    suspend fun savePreset(gateway: String, name: String, text: String) = mutex.withLock {
        val clean = name.trim().take(60)
        if (clean.isEmpty() || text.isBlank()) return@withLock
        val list = listOf(PersonaPreset(clean, text.take(DocumentVersions.MAX_CHARS), now())) + readPresets(gateway).filter { it.name != clean }
        store.put(presetsKey(gateway), HermesJson.encodeToString(PRESETS, list.take(MAX_PRESETS)))
    }

    suspend fun deletePreset(gateway: String, name: String) = mutex.withLock {
        val list = readPresets(gateway).filter { it.name != name }
        if (list.isEmpty()) store.remove(presetsKey(gateway)) else store.put(presetsKey(gateway), HermesJson.encodeToString(PRESETS, list))
    }

    suspend fun draft(gateway: String, profile: String): PersonaDraft? = mutex.withLock {
        store.get(draftKey(gateway, profile))?.let { runCatching { HermesJson.decodeFromString(PersonaDraft.serializer(), it) }.getOrNull() }
    }

    /** Keeps [text] as the bot's draft over [base]; a draft the same as its base is no draft, so it goes. */
    suspend fun keepDraft(gateway: String, profile: String, text: String, base: String) = mutex.withLock {
        if (text == base) store.remove(draftKey(gateway, profile))
        else store.put(draftKey(gateway, profile), HermesJson.encodeToString(PersonaDraft.serializer(), PersonaDraft(text.take(DocumentVersions.MAX_CHARS), base, now())))
    }

    suspend fun dropDraft(gateway: String, profile: String) = mutex.withLock { store.remove(draftKey(gateway, profile)) }

    private suspend fun readPresets(gateway: String): List<PersonaPreset> =
        store.get(presetsKey(gateway))?.let { runCatching { HermesJson.decodeFromString(PRESETS, it) }.getOrNull() }.orEmpty()

    private fun presetsKey(gateway: String) = "memorybots.persona.presets." + DocumentVersions.fnv(gateway)
    private fun draftKey(gateway: String, profile: String) = "memorybots.persona.draft." + DocumentVersions.fnv("$gateway\u0001$profile")

    companion object {
        const val MAX_PRESETS = 30
        private val PRESETS = ListSerializer(PersonaPreset.serializer())
    }
}

/** A ready-made role persona from the bundled catalog. */
@Serializable
data class CatalogPersona(
    val id: String,
    val category: String = "",
    val name: String,
    val description: String = "",
    val emoji: String = "",
    val text: String,
)

@Serializable
data class PersonaCatalog(val source: String = "", val license: String = "", val personas: List<CatalogPersona> = emptyList()) {
    val categories: List<String> get() = personas.map { it.category }.filter { it.isNotBlank() }.distinct()

    fun search(query: String, category: String?): List<CatalogPersona> {
        val q = query.trim().lowercase()
        return personas.filter { p ->
            (category == null || p.category == category) &&
                (q.isEmpty() || p.name.lowercase().contains(q) || p.description.lowercase().contains(q) || p.category.lowercase().contains(q))
        }
    }

    companion object {
        fun parse(json: String): PersonaCatalog =
            runCatching { HermesJson.decodeFromString(serializer(), json) }.getOrElse { PersonaCatalog() }
    }
}
