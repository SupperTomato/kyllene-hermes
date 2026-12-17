package dev.hermeskotlin.core.chat

/*
 * A reply's command transcript: every command its run executed, in order, with its output, exit code and time, for
 * auditing what a long coding turn did. Built from the tool calls the reply already holds (`tool.start` /
 * `tool.complete` paired by call id, or the stored rows), so nothing more is asked of the gateway.
 */

/** One call as the transcript lists it: `$ command`, what it printed, how it ended. */
data class CommandEntry(
    val id: String,
    val tool: String,
    /** The command (or the call's input for another tool); null when the gateway sent none. */
    val command: String?,
    val output: String?,
    /** The exit code the terminal reported: 0 when it succeeded without saying, null when unknown (still running). */
    val exitCode: Int?,
    val durationSeconds: Double?,
    val failed: Boolean,
    val running: Boolean,
) {
    val isCommand: Boolean get() = tool in CommandLog.COMMAND_TOOLS
}

/** What a reply's marker says: `4 commands · 6.1 s · 1 failed`. */
data class CommandRunSummary(val commands: Int, val seconds: Double, val failed: Int)

object CommandLog {
    /** The tools that run a command line: a shell, or code in the sandbox. */
    internal val COMMAND_TOOLS = setOf("terminal", "execute_code")

    private val EXIT_SUFFIX = Regex("""\n\nExit code (-?\d+)$""")

    /** [reply]'s calls in the order they ran: only commands, or every tool. */
    fun entries(reply: ChatMessage.Assistant, commandsOnly: Boolean): List<CommandEntry> =
        reply.tools.map(::entry).filter { !commandsOnly || it.isCommand }

    /** [reply]'s commands counted, timed and their failures counted; null when it ran none. */
    fun summary(reply: ChatMessage.Assistant): CommandRunSummary? {
        val commands = reply.tools.filter { it.name in COMMAND_TOOLS }
        if (commands.isEmpty()) return null
        return CommandRunSummary(
            commands = commands.size,
            seconds = commands.sumOf { it.durationSeconds?.takeIf { d -> d.isFinite() && d >= 0 } ?: 0.0 },
            failed = commands.count { entry(it).let { e -> e.failed } },
        )
    }

    private fun entry(tool: ToolActivity): CommandEntry {
        val output = tool.output
        // ToolDetails keeps a non-zero exit code under the output it explains.
        val code = output?.let { EXIT_SUFFIX.find(it) }?.groupValues?.get(1)?.toIntOrNull()
        val shown = if (code != null) output.replace(EXIT_SUFFIX, "") else output
        val exit = code ?: if (!tool.running && tool.completed && !tool.failed && tool.name in COMMAND_TOOLS) 0 else null
        return CommandEntry(
            id = tool.id,
            tool = tool.name,
            command = tool.input?.takeIf { it.isNotBlank() } ?: tool.detail?.takeIf { it.isNotBlank() },
            output = shown?.takeIf { it.isNotBlank() },
            exitCode = exit,
            durationSeconds = tool.durationSeconds?.takeIf { it.isFinite() && it >= 0 },
            failed = tool.failed || (code != null && code != 0),
            running = tool.running,
        )
    }
}
