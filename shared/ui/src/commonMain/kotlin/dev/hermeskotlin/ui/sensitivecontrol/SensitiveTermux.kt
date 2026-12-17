package dev.hermeskotlin.ui.sensitivecontrol

/*
 * Run a reply's code block in Termux on this phone (R3-33-6, after murf's Termux.kt and confirmRunInTermux, MIT): the
 * block's code goes to Termux's RUN_COMMAND service as a visible terminal session, only after a tap and a dialog that
 * shows the exact code. Not the Terminal page, which runs commands on the gateway.
 */

/**
 * Termux's RUN_COMMAND contract, from termux-app's own source at commit e2b18af452cd4a67e349e85a2de74b226613717b:
 * termux-shared/src/main/java/com/termux/shared/termux/TermuxConstants.java (TERMUX_PACKAGE_NAME, PERMISSION_RUN_COMMAND,
 * PROP_ALLOW_EXTERNAL_APPS, TERMUX_APP.RUN_COMMAND_SERVICE_NAME and RUN_COMMAND_SERVICE.ACTION_RUN_COMMAND /
 * EXTRA_COMMAND_PATH / EXTRA_ARGUMENTS / EXTRA_WORKDIR / EXTRA_BACKGROUND / EXTRA_SESSION_ACTION / EXTRA_COMMAND_LABEL,
 * TERMUX_SERVICE.VALUE_EXTRA_SESSION_ACTION_SWITCH_TO_NEW_SESSION_AND_OPEN_ACTIVITY = 0) and
 * app/src/main/java/com/termux/app/RunCommandService.java (reads the session action as a String extra, the arguments as
 * a String[] extra); the permission is `protectionLevel="dangerous"` in app/src/main/AndroidManifest.xml.
 */
object SensitiveTermuxContract {
    const val PACKAGE = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val SERVICE = "com.termux.app.RunCommandService"
    const val ACTION = "com.termux.RUN_COMMAND"
    const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"

    /** A new session, made the current one, with Termux opened on it: the person sees the code run. */
    const val SESSION_ACTION_SWITCH_AND_OPEN = "0"

    /** The termux.properties line Termux needs before any other app may run commands in it. */
    const val ALLOW_EXTERNAL_APPS = "allow-external-apps=true"

    const val BIN = "/data/data/com.termux/files/usr/bin"
    const val HOME = "/data/data/com.termux/files/home"
}

/** What a code block is run with. */
enum class SensitiveTermuxShell { Bash, Python }

/** A fence language Termux can run, or null: shell (and unnamed) blocks with bash, Python with python3. */
fun sensitiveTermuxShell(language: String?): SensitiveTermuxShell? {
    val name = language?.trim()?.lowercase()?.substringBefore(' ').orEmpty()
    return when (name) {
        "", "sh", "bash", "shell", "zsh", "console", "shellsession", "shell-session", "termux" -> SensitiveTermuxShell.Bash
        "py", "python", "python3" -> SensitiveTermuxShell.Python
        else -> null
    }
}

/** One run: the program, its arguments and the session's label, as RUN_COMMAND takes them. */
data class SensitiveTermuxCommand(val path: String, val arguments: List<String>, val code: String)

/**
 * The command that runs [code] (a block in [language]) in a visible Termux session, or null when the block isn't one
 * Termux can run or holds nothing. A `console` block runs only its `$ ` lines (the rest is output shown in the reply).
 */
fun sensitiveTermuxCommand(code: String, language: String?): SensitiveTermuxCommand? {
    val shell = sensitiveTermuxShell(language) ?: return null
    val lang = language?.trim()?.lowercase()?.substringBefore(' ').orEmpty()
    val body = if (lang == "console" || lang == "shellsession" || lang == "shell-session") consoleCommands(code) else code.trimEnd()
    if (body.isBlank()) return null
    return when (shell) {
        SensitiveTermuxShell.Bash -> SensitiveTermuxCommand("${SensitiveTermuxContract.BIN}/bash", listOf("-c", body), body)
        SensitiveTermuxShell.Python -> SensitiveTermuxCommand("${SensitiveTermuxContract.BIN}/python3", listOf("-c", body), body)
    }
}

/** A console transcript's commands: its `$ ` or `% ` prompt lines, without the prompt. */
private fun consoleCommands(code: String): String {
    val lines = code.lines()
    val prompted = lines.mapNotNull { line ->
        val t = line.trimStart()
        when {
            t.startsWith("$ ") -> t.removePrefix("$ ")
            t == "$" -> null
            t.startsWith("% ") -> t.removePrefix("% ")
            else -> null
        }
    }
    // No prompts at all: the block is the commands themselves.
    return if (prompted.isEmpty()) code.trimEnd() else prompted.joinToString("\n").trimEnd()
}
