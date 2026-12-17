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

/**
 * What a project's chats carry besides its folder: standing [instructions] (the framing every run gets), the
 * [model] (with its [provider]) a new chat there starts on, and [skills] the agent is pointed at.
 */
@Serializable
data class ProjectBrief(
    val instructions: String = "",
    val model: String? = null,
    val provider: String? = null,
    val skills: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = instructions.isBlank() && model.isNullOrBlank() && skills.isEmpty()
}

/**
 * Project briefs on this device, by gateway (its address) and project folder. The gateway's projects have no field for
 * them (`projects.db` keeps a label and a path), so they stay here; a chat finds its brief by the folder it runs in.
 */
class ProjectBriefs(private val store: KeyValueStore) {
    private val mutex = Mutex()
    private var loaded = false
    private val _briefs = MutableStateFlow<Map<String, Map<String, ProjectBrief>>>(emptyMap())

    val briefs: StateFlow<Map<String, Map<String, ProjectBrief>>> = _briefs.asStateFlow()

    suspend fun load() {
        mutex.withLock { stored() }
    }

    /** The brief for the project in [folder] on [gateway], as last loaded; null when it has none. */
    fun briefFor(gateway: String, folder: String?): ProjectBrief? {
        val key = folder?.let(::projectFolderKey) ?: return null
        return _briefs.value[gateway]?.get(key)?.takeUnless { it.isEmpty }
    }

    suspend fun set(gateway: String, folder: String, brief: ProjectBrief) = mutex.withLock {
        val all = stored()
        val key = projectFolderKey(folder)
        val mine = all[gateway].orEmpty().let { if (brief.isEmpty) it - key else it + (key to brief.normalized()) }
        val next = if (mine.isEmpty()) all - gateway else all + (gateway to mine)
        if (next.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, next))
        _briefs.value = next
    }

    private suspend fun stored(): Map<String, Map<String, ProjectBrief>> {
        if (loaded) return _briefs.value
        val all = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() }.orEmpty()
        loaded = true
        _briefs.value = all
        return all
    }

    private companion object {
        const val KEY = "chats3.project_briefs.v1"
        val SERIALIZER = MapSerializer(String.serializer(), MapSerializer(String.serializer(), ProjectBrief.serializer()))
    }
}

/** A folder as briefs are keyed: trailing slashes off, so `/repo/` and `/repo` are one project. */
fun projectFolderKey(folder: String): String = folder.trim().trimEnd('/').ifEmpty { "/" }

private fun ProjectBrief.normalized() = copy(
    instructions = instructions.trim(),
    model = model?.trim()?.takeIf { it.isNotEmpty() },
    provider = provider?.trim()?.takeIf { it.isNotEmpty() },
    skills = skills.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
)

/** Parses the skills field as typed: names split by commas, spaces or lines. */
fun parseBriefSkills(typed: String): List<String> = typed.split(Regex("[,\\s]+")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/**
 * What the agent is told for [brief]: its instructions, then the skills to use. Null when there's nothing to tell.
 * Sent with every run (`instructions` on `prompt.submit`) where the gateway takes it, else seeded once when a chat
 * starts in the project.
 */
fun projectBriefInstruction(brief: ProjectBrief?): String? {
    brief ?: return null
    val parts = buildList {
        brief.instructions.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
        if (brief.skills.isNotEmpty()) add("Use these skills where they help (load them with skill_view): ${brief.skills.joinToString(", ")}.")
    }
    if (parts.isEmpty()) return null
    return "$PROJECT_BRIEF_PREFACE\n\n" + parts.joinToString("\n\n")
}

/** Tells the model where the framing comes from, so it follows it instead of answering it. */
const val PROJECT_BRIEF_PREFACE = "[The project's standing instructions, set by the user in Kyllene. Follow them in this chat; don't reply to them.]"

/** [first] and [second] as one instruction, either alone when the other is blank. */
fun joinInstructions(first: String?, second: String?): String? =
    listOfNotNull(first?.takeIf { it.isNotBlank() }, second?.takeIf { it.isNotBlank() }).joinToString("\n\n").takeIf { it.isNotEmpty() }
