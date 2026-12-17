package dev.hermeskotlin.core.voice

/*
 * The spoken acknowledgement and progress lines of a chained voice turn: when the agent goes quiet (a tool starts, or
 * nothing is said for VOICE_ACK_DELAY_MS) before any reply text exists, the voice says one short line ("Checking that
 * now.") so the user hears the request was taken. At most once per turn, never once the agent has written reply text.
 *
 * After it, a tool that keeps running gets a progress line for its kind ("Still researching, looking through sources
 * now.") once it has run VOICE_PROGRESS_TOOL_MS, and a turn that stays quiet VOICE_PROGRESS_QUIET_MS (short tools with
 * the agent thinking between them) gets one for the newest tool, at most one line per VOICE_PROGRESS_EVERY_MS, until
 * reply text arrives. A kind has two lines, so two in a row are never the same words.
 *
 * Adapted from Hermes Desktop's apps/desktop/src/lib/voice-acknowledgement.ts and voice-progress.ts (MIT, Nous
 * Research). The clock is given, so the timing is tested without waiting.
 */

/** How long a voice turn may stay silent before it's acknowledged. */
const val VOICE_ACK_DELAY_MS = 700L

/** How long one tool must run, with no reply text yet, before its progress line. */
const val VOICE_PROGRESS_TOOL_MS = 4_000L

/** At most one progress line per this interval. */
const val VOICE_PROGRESS_EVERY_MS = 10_000L

/** A turn this long without a spoken line (and no reply text) gets one, whatever its tools did. */
const val VOICE_PROGRESS_QUIET_MS = 12_000L

/** How often the narrator looks at the turn. */
const val VOICE_NARRATION_POLL_MS = 100L

/** Which acknowledgement fits what the agent started with. */
enum class VoiceAckKind { Code, Default, Web }

/** Which progress line fits the tool at work. */
enum class VoiceProgressKind { Code, Default, Read, Search }

/** One line to say. */
sealed interface VoiceNarrationLine {
    data class Ack(val kind: VoiceAckKind) : VoiceNarrationLine

    /** [later]: the kind's second line, said when the last progress line was this kind's first. */
    data class Progress(val kind: VoiceProgressKind, val later: Boolean) : VoiceNarrationLine
}

private val ACK_KINDS = listOf(
    Regex("^(web|browser)") to VoiceAckKind.Web,
    Regex("^(terminal|execute_code|process|patch|write_file|read_file|search_files|code|shell|run)") to VoiceAckKind.Code,
    Regex("search|fetch|extract|weather|news|http") to VoiceAckKind.Web,
)

private val PROGRESS_KINDS = listOf(
    Regex("^(web_search|search_web|google_search)") to VoiceProgressKind.Search,
    Regex("^(web_extract|web_fetch|fetch_url|fetch)") to VoiceProgressKind.Read,
    Regex("^browser") to VoiceProgressKind.Read,
    Regex("^(terminal|execute_code|process|shell|run_)") to VoiceProgressKind.Code,
    Regex("^(read_file|search_files)") to VoiceProgressKind.Default,
    Regex("^(write_file|patch)") to VoiceProgressKind.Default,
    Regex("^delegate_task") to VoiceProgressKind.Default,
    Regex("search") to VoiceProgressKind.Search,
)

/** A tool's own name, past an MCP server's prefix (`mcp__server__web_search` is a web search). */
private fun toolName(tool: String?): String = tool.orEmpty().substringAfterLast("__").lowercase()

fun voiceAckKind(tool: String?): VoiceAckKind {
    val name = toolName(tool)
    if (name.isEmpty()) return VoiceAckKind.Default
    return ACK_KINDS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(name) }?.second ?: VoiceAckKind.Default
}

fun voiceProgressKind(tool: String?): VoiceProgressKind {
    val name = toolName(tool)
    if (name.isEmpty()) return VoiceProgressKind.Default
    return PROGRESS_KINDS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(name) }?.second ?: VoiceProgressKind.Default
}

/**
 * When to say what while a chained turn runs. [arm] it as the prompt goes; then [tick] it every
 * [VOICE_NARRATION_POLL_MS] with what the turn is at, and say the line it returns.
 */
class VoiceAckGate(private val clock: () -> Long) {
    private enum class Phase { Idle, Armed, Played, Done }

    private var phase = Phase.Idle
    private var armedAt = 0L
    private var progressTool: String? = null
    private var toolSince = 0L
    private var lastProgressAt = -1L
    private var lastLineAt = 0L
    private var lastTool: String? = null
    private var lastLine: VoiceNarrationLine.Progress? = null

    /** A voice turn was sent: watch for silence from now. */
    fun arm() {
        phase = Phase.Armed
        armedAt = clock()
        progressTool = null
        lastTool = null
        lastLine = null
        lastProgressAt = -1L
    }

    /** No more lines this turn: the reply speaks, someone cut in, or the turn is over. */
    fun stop() {
        phase = Phase.Done
    }

    /** Whether lines may still come this turn. */
    val watching: Boolean get() = phase == Phase.Armed || phase == Phase.Played

    /**
     * The line to say now, or null. [activeTool]: the tool running now, if any. [hasReplyText]: the agent has written
     * reply text this turn, which ends the lines. [lineBusy]: a line is still being said, so no other starts over it.
     */
    fun tick(activeTool: String?, hasReplyText: Boolean, lineBusy: Boolean = false): VoiceNarrationLine? {
        val now = clock()
        if (hasReplyText) {
            phase = Phase.Done
            return null
        }
        when (phase) {
            Phase.Idle, Phase.Done -> return null
            Phase.Armed -> {
                if (activeTool == null && now - armedAt < VOICE_ACK_DELAY_MS) return null
                phase = Phase.Played
                lastLineAt = now
                progressTool = activeTool
                toolSince = now
                lastTool = activeTool
                return VoiceNarrationLine.Ack(voiceAckKind(activeTool))
            }
            Phase.Played -> {
                if (activeTool != progressTool) {
                    progressTool = activeTool
                    toolSince = now
                }
                lastTool = activeTool ?: lastTool
                val longTool = activeTool != null && now - toolSince >= VOICE_PROGRESS_TOOL_MS
                val longQuiet = now - lastLineAt >= VOICE_PROGRESS_QUIET_MS
                val due = lastProgressAt < 0 || now - lastProgressAt >= VOICE_PROGRESS_EVERY_MS
                if (lineBusy || !(longTool || longQuiet) || !due) return null
                lastProgressAt = now
                lastLineAt = now
                val kind = voiceProgressKind(activeTool ?: lastTool)
                val line = VoiceNarrationLine.Progress(kind, later = lastLine?.let { it.kind == kind && !it.later } == true)
                lastLine = line
                return line
            }
        }
    }
}
