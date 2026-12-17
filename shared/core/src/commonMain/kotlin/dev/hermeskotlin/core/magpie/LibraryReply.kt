package dev.hermeskotlin.core.magpie

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The Library tab's replies: `library` (every section of Magpie's Library, no item text) and
// `library/item?kind=&id=&file=` (one item's text, on demand).

/** The Library's sections, in the order the tab lists them; [id] is the reply's key and the item route's `kind`. */
enum class LibraryKind(val id: String) {
    Skills("skills"),
    Subagents("subagents"),
    Commands("commands"),
    Rules("rules"),
    Hooks("hooks"),
    Projects("projects"),
    Plugins("plugins"),
    Artifacts("artifacts"),
    Memory("memory"),
    Shared("shared"),
    ;

    companion object {
        fun of(id: String): LibraryKind? = entries.firstOrNull { it.id == id }

        /** The kinds an agent is given (counted together as "given to agents"). */
        val given: List<LibraryKind> = listOf(Skills, Subagents, Commands, Rules, Hooks, Projects)
    }
}

/** `library`: every section; [sections] is null when Magpie's dashboard couldn't be read at all. */
@Serializable
data class LibraryReply(
    val sections: Map<String, LibrarySection>? = null,
    val counts: Map<String, Int> = emptyMap(),
    val total: Int = 0,
    /** How many agents are connected to the Library. */
    val agents: Int = 0,
    @SerialName("dashboard_url") val dashboardUrl: String = "",
) {
    fun section(kind: LibraryKind): LibrarySection = sections?.get(kind.id) ?: LibrarySection()

    fun count(kind: LibraryKind): Int = counts[kind.id] ?: section(kind).items.size

    /** Skills, subagents, commands, rules, hooks and projects together. */
    val givenTotal: Int get() = LibraryKind.given.sumOf { count(it) }
}

/** One section: its [items] and, by section, what goes with them. */
@Serializable
data class LibrarySection(
    val items: List<LibraryItem> = emptyList(),
    /** Skills: found in the agents' own folders, which Magpie can take over. */
    val found: Int = 0,
    /** How many agents can take this section's items. */
    @SerialName("agents_can") val agentsCan: Int = 0,
    /** Rules: each agent's own instruction file. */
    @SerialName("agent_files") val agentFiles: List<LibraryAgentFile> = emptyList(),
    // Memory only:
    val total: Int = 0,
    val kinds: Map<String, Int> = emptyMap(),
    val statuses: Map<String, Int> = emptyMap(),
    val suggestions: Int = 0,
    val semantic: LibrarySemantic? = null,
    val distill: LibraryDistill? = null,
    val claudemem: LibraryClaudeMem? = null,
)

@Serializable
data class LibraryAgentFile(val agent: String = "", val file: String = "", val on: Boolean = false)

/** Memory's search by meaning: on, its model installed, how much is indexed, the model's size. */
@Serializable
data class LibrarySemantic(
    val on: Boolean = false,
    val installed: Boolean = false,
    val read: Int = 0,
    val of: Int = 0,
    @SerialName("size_mb") val sizeMb: Int? = null,
)

/** Memory's tidy-up: its background pass that merges and retires memories. */
@Serializable
data class LibraryDistill(val on: Boolean = false, val last: String? = null, val model: String = "")

@Serializable
data class LibraryClaudeMem(val new: Int = 0)

/** One item of any section; each section fills the fields it has. */
@Serializable
data class LibraryItem(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val agents: List<String> = emptyList(),
    val size: Long? = null,
    val empty: Boolean = false,
    // skills
    @SerialName("source_kind") val sourceKind: String = "",
    // subagents
    val model: String = "",
    // rules: "rule" or "instructions"; an instruction set may be off
    val type: String = "",
    val on: Boolean = true,
    // hooks
    val event: String = "",
    val problems: Int = 0,
    // projects
    val skills: Int = 0,
    val servers: Int = 0,
    val subagents: Int = 0,
    val hooks: Int = 0,
    val plugins: Int = 0,
    @SerialName("has_instructions") val hasInstructions: Boolean = false,
    val missing: Boolean = false,
    // plugins: "library" or "native" (installed in an agent itself)
    val origin: String = "",
    val version: String = "",
    val parts: Map<String, Int> = emptyMap(),
    val enabled: Boolean = true,
    val update: Boolean = false,
    // artifacts
    val updated: String? = null,
    val versions: Int? = null,
    val shared: Boolean = false,
    // shared: "shared" or "imported"
    val direction: String = "",
    // memory
    val kind: String = "",
    val status: String = "",
    val pinned: Boolean = false,
    /** "everywhere", "agent" or "project". */
    val scope: String = "",
    @SerialName("scope_agent") val scopeAgent: String = "",
    val tags: List<String> = emptyList(),
    val from: String = "",
    val used: String? = null,
    val uses: Int = 0,
) {
    /** When it was last used or changed, if known. */
    val time: String? get() = used ?: updated

    val native: Boolean get() = origin == "native"

    val instructions: Boolean get() = type == "instructions"
}

/** `library/item`: one item's text ([format] `markdown`, `text` or `code`), capped near 50 KB. */
@Serializable
data class LibraryItemReply(
    val kind: String = "",
    val id: String = "",
    val title: String = "",
    val format: String = "markdown",
    val size: Long = 0,
    val truncated: Boolean = false,
    /** Null when the item couldn't be read (the reply's errors say why). */
    val text: String? = null,
    val version: String = "",
    /** A skill's file shown, and every file it has. */
    val file: String = "",
    val files: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
)

// ── helpers ────────────────────────────────────────────────────────────────────────────────

/** An item with the section it's in. */
data class LibraryEntry(val kind: LibraryKind, val item: LibraryItem) {
    val key: String get() = kind.id + "|" + item.id
}

/** Every section's items, in section order. */
fun LibraryReply.entries(kind: LibraryKind): List<LibraryEntry> = section(kind).items.map { LibraryEntry(kind, it) }

fun LibraryReply.allEntries(): List<LibraryEntry> = LibraryKind.entries.flatMap { entries(it) }

/** The words an item is found by: its name, description, agents, tags, model, event, kind and source. */
fun LibraryItem.haystack(): String =
    (listOf(name, id.takeIf { name.isBlank() }.orEmpty(), description, model, event, kind, from, scopeAgent, version) + agents + tags + parts.keys)
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .lowercase()

/** Items of every section that match [query] (all words, any order); empty for a blank query. */
fun LibraryReply.search(query: String): List<LibraryEntry> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return allEntries().filter { entry -> entry.item.haystack().let { hay -> words.all { it in hay } } }
}

/** [kind]'s items, a memory [memoryKind] picked keeping only those. */
fun LibraryReply.list(kind: LibraryKind, memoryKind: String? = null): List<LibraryEntry> =
    entries(kind).filter { memoryKind.isNullOrEmpty() || kind != LibraryKind.Memory || it.item.kind == memoryKind }

/** Memory's kinds with their counts, most first. */
fun LibrarySection.memoryKinds(): List<Pair<String, Int>> = kinds.entries.sortedByDescending { it.value }.map { it.key to it.value }

/** Memories in use: those active, or all when statuses aren't given. */
fun LibraryReply.activeMemories(): Int {
    val mem = section(LibraryKind.Memory)
    return if (mem.statuses.isNotEmpty()) mem.statuses["active"] ?: 0 else count(LibraryKind.Memory)
}

/** Plugins installed inside the agents themselves, and those from the Library. */
fun LibraryReply.pluginOrigins(): Pair<Int, Int> {
    val items = section(LibraryKind.Plugins).items
    val native = items.count { it.native }
    return native to items.size - native
}

/** How a section's items break down, for its summary: a key per item (or several), counted, most first. */
enum class LibraryBreakdown { ByKind, ByAgentInstalled, ByType, BySharing, ByAgent }

fun LibraryKind.breakdown(): LibraryBreakdown = when (this) {
    LibraryKind.Memory -> LibraryBreakdown.ByKind
    LibraryKind.Plugins -> LibraryBreakdown.ByAgentInstalled
    LibraryKind.Rules -> LibraryBreakdown.ByType
    LibraryKind.Artifacts -> LibraryBreakdown.BySharing
    else -> LibraryBreakdown.ByAgent
}

/**
 * The keys [item] counts under for [breakdown]: a memory kind, the agent a native plugin is in (empty for the
 * Library's own), `instructions` or `rule`, `shared` or `private`, or the agents it's given to.
 */
fun libraryBreakdownKeys(item: LibraryItem, breakdown: LibraryBreakdown): List<String> = when (breakdown) {
    LibraryBreakdown.ByKind -> listOf(item.kind.ifBlank { "note" })
    LibraryBreakdown.ByAgentInstalled -> listOf(if (item.native) item.agents.firstOrNull().orEmpty() else "")
    LibraryBreakdown.ByType -> listOf(if (item.instructions) "instructions" else "rule")
    LibraryBreakdown.BySharing -> listOf(if (item.shared) "shared" else "private")
    LibraryBreakdown.ByAgent -> item.agents
}

fun libraryBreakdown(items: List<LibraryItem>, breakdown: LibraryBreakdown): List<Pair<String, Int>> =
    items.flatMap { libraryBreakdownKeys(it, breakdown) }
        .groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
        .map { it.key to it.value }

/** The section's top items: the most used first, then the latest. */
fun libraryTop(items: List<LibraryEntry>, max: Int = 5): List<LibraryEntry> =
    items.sortedWith(compareByDescending<LibraryEntry> { it.item.uses }.thenByDescending { it.item.time.orEmpty() }).take(max)

/** Markdown split from its front matter (`---` … `---` at the top): the matter's `key: value` rows and the body. */
data class LibraryMarkdown(val front: List<Pair<String, String>>, val body: String)

fun librarySplitFrontMatter(text: String): LibraryMarkdown {
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    if (lines.firstOrNull()?.trim() != "---") return LibraryMarkdown(emptyList(), text)
    val end = lines.drop(1).indexOfFirst { it.trim() == "---" }.takeIf { it >= 0 }?.plus(1) ?: return LibraryMarkdown(emptyList(), text)
    if (end >= 60) return LibraryMarkdown(emptyList(), text)
    val row = Regex("^([\\w-]{1,40}):\\s*(.*)$")
    val front = lines.subList(1, end).mapNotNull { row.find(it) }.map { m ->
        m.groupValues[1] to m.groupValues[2].trim().removeSurrounding("\"").removeSurrounding("'")
    }
    if (front.isEmpty()) return LibraryMarkdown(emptyList(), text)
    return LibraryMarkdown(front, lines.drop(end + 1).joinToString("\n").trimStart('\n'))
}
