package dev.hermeskotlin.core.memorybots

/** Which of Hermes's write-approval queues an item waits in (approval/write_approval.py). */
enum class PendingSubsystem(val command: String) { Memory("memory"), Skills("skills") }

/** What a staged write would do: the badge the list shows. */
enum class PendingWriteKind { Add, Replace, Remove, Skill }

/** Where a staged write came from: a chat's own turn, or the background review that runs after chats. */
enum class PendingOrigin { Chat, Background }

/**
 * One write Hermes staged until someone approves it: memory (when "Ask before saving" is on, and always for a
 * background review's replace or remove) or a skill (when `skills.write_approval` is on). [oldText] is the entry it
 * replaces or removes (the whole entry the gateway pinned it to, when it says), [newText] what it writes.
 */
data class PendingWrite(
    val subsystem: PendingSubsystem,
    val id: String,
    val kind: PendingWriteKind,
    val origin: PendingOrigin,
    /** The memory file's label (`memory`, `user`) or the skill's name; null when the summary doesn't say. */
    val target: String?,
    /** The gateway's one-line gist, as printed. */
    val summary: String,
    val oldText: String? = null,
    val newText: String? = null,
)

/** One queue as `/memory pending` or `/skills pending` printed it. */
data class PendingListing(
    val items: List<PendingWrite> = emptyList(),
    /** The gateway said the approval gate is off and nothing waits (`/skills pending` with the gate off). */
    val gateOff: Boolean = false,
    /** The gateway doesn't have the command at all: an older Hermes. */
    val unsupported: Boolean = false,
)

/** What approving or rejecting printed: how many went through, and the lines saying which failed and why. */
data class PendingOutcome(val text: String, val failed: List<String> = emptyList(), val notFound: Boolean = false) {
    val ok: Boolean get() = failed.isEmpty() && !notFound
}

/**
 * Reads the listings `hermes_cli/write_approval_commands.py` prints. Lenient on purpose, as the source app's parser is:
 * an item is a line `  <id>[ [auto]]  <summary>`; the lines under it (a replace's second line, the entry a staged
 * replace or remove is pinned to) belong to it until the next item or the closing hints.
 */
object PendingWritesParser {
    private val ITEM = Regex("""^ {2}([0-9A-Za-z_-]{4,40})( \[auto])? {2}(.*)$""")
    private val MATCHED = Regex("""^ {4,}(add|replace|remove|patch|batch)s? entry: (.*)$""")
    private val QUOTED = Regex("""'([^']+)'""")

    fun parse(subsystem: PendingSubsystem, output: String?): PendingListing {
        if (output == null) return PendingListing(unsupported = true)
        val text = output.replace("\r\n", "\n")
        if (text.contains("approval is off", ignoreCase = true) && text.lines().none { ITEM.matchEntire(it) != null }) {
            return PendingListing(gateOff = true)
        }
        val items = mutableListOf<PendingWrite>()
        var id: String? = null
        var auto = false
        val summary = StringBuilder()
        val matched = mutableListOf<String>()
        fun flush() {
            val current = id ?: return
            items += build(subsystem, current, auto, summary.toString().trim(), matched.toList())
            id = null
            summary.clear()
            matched.clear()
        }
        for (line in text.lines()) {
            val item = ITEM.matchEntire(line)
            when {
                item != null && !line.startsWith("   ") -> {
                    flush()
                    id = item.groupValues[1]
                    auto = item.groupValues[2].isNotEmpty()
                    summary.append(item.groupValues[3])
                }
                id == null -> Unit
                line.isBlank() || line.startsWith("Apply:") || line.startsWith("Review full diff") -> flush()
                else -> {
                    val m = MATCHED.matchEntire(line)
                    if (m != null) matched += m.groupValues[2].trim() else summary.append('\n').append(line.trim())
                }
            }
        }
        flush()
        return PendingListing(items)
    }

    private fun build(subsystem: PendingSubsystem, id: String, auto: Boolean, summary: String, matched: List<String>): PendingWrite {
        val origin = if (auto || summary.startsWith("background review")) PendingOrigin.Background else PendingOrigin.Chat
        if (subsystem == PendingSubsystem.Skills) {
            val name = QUOTED.find(summary)?.groupValues?.get(1)
            val kind = if (summary.startsWith("delete") || summary.startsWith("remove")) PendingWriteKind.Remove else PendingWriteKind.Skill
            return PendingWrite(subsystem, id, kind, origin, name, summary)
        }
        val head = summary.substringBefore(':')
        val rest = summary.substringAfter(": ", "").trim()
        val firstWord = head.trim().substringBefore(' ').lowercase()
        // "background review consolidation (replace on memory)": the action and file are in the brackets.
        val bracket = Regex("""\((\w+) on (\w+)\)""").find(head)
        val action = bracket?.groupValues?.get(1)?.lowercase() ?: firstWord
        val target = bracket?.groupValues?.get(2) ?: head.substringAfter(" in ", "").ifBlank { head.substringAfter(" to ", "") }
            .ifBlank { head.substringAfter(" from ", "") }.trim().ifBlank { null }
        val kind = when (action) {
            "add" -> PendingWriteKind.Add
            "remove" -> PendingWriteKind.Remove
            else -> PendingWriteKind.Replace
        }
        var oldText: String? = matched.firstOrNull()
        var newText: String? = null
        when (kind) {
            PendingWriteKind.Add -> newText = rest
            PendingWriteKind.Remove -> if (oldText == null) oldText = rest.removePrefix("remove: ").takeIf { it.isNotBlank() }
            else -> {
                val lines = rest.lines()
                if (oldText == null) oldText = lines.firstOrNull { it.startsWith("entry matching:") }?.substringAfter("entry matching:")?.trim()
                newText = lines.firstOrNull { it.startsWith("whole entry becomes:") }?.substringAfter("whole entry becomes:")?.trim()
                    ?: lines.firstOrNull { it.contains(" becomes: ") }?.substringAfter(" becomes: ")?.removeSuffix("(rest of the entry is kept)")?.trim()
            }
        }
        return PendingWrite(subsystem, id, kind, origin, target, summary, oldText?.takeIf { it.isNotBlank() }, newText?.takeIf { it.isNotBlank() })
    }

    /** What `/<memory|skills> approve|reject <id|all>` printed. */
    fun outcome(output: String?): PendingOutcome {
        val text = output?.trim().orEmpty()
        val notFound = text.startsWith("No pending") && text.contains("with id")
        val failed = text.lines().dropWhile { it.trim() != "Failed:" }.drop(1).map { it.trim() }.filter { it.isNotEmpty() }
        return PendingOutcome(text, failed, notFound)
    }
}

/**
 * The waiting-for-you queues of one profile: listing them and approving or rejecting what waits, through the
 * gateway's own `/memory` and `/skills` commands, so the gateway applies a write exactly as its CLI would.
 */
class PendingWritesApi(private val commands: MemoryBotsCommandRunner) {

    suspend fun list(profile: String?, subsystem: PendingSubsystem): PendingListing =
        PendingWritesParser.parse(subsystem, commands.run(profile, subsystem.command, "pending"))

    /** Both queues: memory first. */
    suspend fun listAll(profile: String?): List<PendingListing> = PendingSubsystem.entries.map { list(profile, it) }

    /** Approves [id], or every waiting write with `all`. */
    suspend fun approve(profile: String?, subsystem: PendingSubsystem, id: String): PendingOutcome =
        PendingWritesParser.outcome(commands.run(profile, subsystem.command, "approve $id"))

    suspend fun reject(profile: String?, subsystem: PendingSubsystem, id: String): PendingOutcome =
        PendingWritesParser.outcome(commands.run(profile, subsystem.command, "reject $id"))

    /** A staged skill write's full diff (`/skills diff <id>`), as a unified diff after a title line. */
    suspend fun skillDiff(profile: String?, id: String): String? = commands.run(profile, PendingSubsystem.Skills.command, "diff $id")
}
