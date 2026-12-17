package dev.hermeskotlin.core.terminal

import kotlin.math.exp

/** A key with no character of its own, from the touch-keys row or a hardware keyboard. */
enum class TerminalKey { Escape, Tab, Enter, Backspace, Up, Down, Left, Right, Home, End, PageUp, PageDown, Insert, Delete, F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12 }

/** Modifiers held for the next key: the sticky Ctrl and Alt of the touch row, or a hardware keyboard's. */
data class TerminalModifiers(val ctrl: Boolean = false, val alt: Boolean = false, val shift: Boolean = false) {
    val any: Boolean get() = ctrl || alt || shift

    /** xterm's modifier parameter: 1 + Shift 1 + Alt 2 + Ctrl 4. */
    val xtermParameter: Int get() = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)

    companion object {
        val None = TerminalModifiers()
    }
}

/**
 * What a key sends to the program, as xterm (and xterm.js in Hermes Desktop) sends it: arrows as `ESC [ A`, or
 * `ESC O A` once the program asked for application cursor keys, with modifiers as `ESC [ 1 ; m A`. Ported from the
 * touch-keys layer of hermes-agent-mobile (`pty-extra-keys.ts`, MIT).
 */
object TerminalKeys {
    fun sequence(key: TerminalKey, mods: TerminalModifiers = TerminalModifiers.None, appCursor: Boolean = false): String {
        val m = mods.xtermParameter
        fun cursor(final: Char): String = when {
            mods.any -> "\u001b[1;$m$final"
            appCursor -> "\u001bO$final"
            else -> "\u001b[$final"
        }
        fun tilde(n: Int): String = if (mods.any) "\u001b[$n;$m~" else "\u001b[$n~"
        fun ss3(final: Char): String = if (mods.any) "\u001b[1;$m$final" else "\u001bO$final"
        return when (key) {
            TerminalKey.Escape -> if (mods.alt) "\u001b\u001b" else "\u001b"
            TerminalKey.Tab -> if (mods.shift) "\u001b[Z" else if (mods.alt) "\u001b\t" else "\t"
            TerminalKey.Enter -> if (mods.alt) "\u001b\r" else "\r"
            TerminalKey.Backspace -> when {
                mods.ctrl -> "\b"
                mods.alt -> "\u001b\u007f"
                else -> "\u007f"
            }
            TerminalKey.Up -> cursor('A')
            TerminalKey.Down -> cursor('B')
            TerminalKey.Right -> cursor('C')
            TerminalKey.Left -> cursor('D')
            TerminalKey.Home -> cursor('H')
            TerminalKey.End -> cursor('F')
            TerminalKey.Insert -> tilde(2)
            TerminalKey.Delete -> tilde(3)
            TerminalKey.PageUp -> tilde(5)
            TerminalKey.PageDown -> tilde(6)
            TerminalKey.F1 -> ss3('P')
            TerminalKey.F2 -> ss3('Q')
            TerminalKey.F3 -> ss3('R')
            TerminalKey.F4 -> ss3('S')
            TerminalKey.F5 -> tilde(15)
            TerminalKey.F6 -> tilde(17)
            TerminalKey.F7 -> tilde(18)
            TerminalKey.F8 -> tilde(19)
            TerminalKey.F9 -> tilde(20)
            TerminalKey.F10 -> tilde(21)
            TerminalKey.F11 -> tilde(23)
            TerminalKey.F12 -> tilde(24)
        }
    }

    /**
     * Typed [text] with the sticky modifiers on it: Ctrl turns one letter (or `@[\]^_`, space) into its control
     * character, Alt puts ESC before it. Longer text (a paste, a word from the keyboard) goes as it is.
     */
    fun applyModifiers(text: String, mods: TerminalModifiers): String {
        if (text.length != 1 || !(mods.ctrl || mods.alt)) return text
        var out = text
        if (mods.ctrl) {
            val c = text[0]
            out = when {
                c == ' ' || c == '@' || c == '2' -> "\u0000"
                c == '/' || c == '7' -> "\u001f"
                c == '?' || c == '8' -> "\u007f"
                c.uppercaseChar().code in 64..95 -> (c.uppercaseChar().code and 31).toChar().toString()
                else -> text
            }
        }
        if (mods.alt) out = "\u001b$out"
        return out
    }

    /** A paste, wrapped when the program asked for bracketed paste; line breaks become Enter. */
    fun paste(text: String, bracketed: Boolean): String {
        val body = text.replace("\r\n", "\r").replace('\n', '\r')
        return if (bracketed) "\u001b[200~${body.replace("\u001b[201~", "")}\u001b[201~" else body
    }

    /**
     * One wheel step at cell ([col], [row]) (0-based) for a program that reads the mouse: SGR form when it asked for
     * it, else the old X10 form (limited to 223 columns).
     */
    fun wheel(up: Boolean, col: Int, row: Int, sgr: Boolean): String {
        val button = if (up) 64 else 65
        return if (sgr) {
            "\u001b[<$button;${col + 1};${row + 1}M"
        } else {
            val cx = (col + 33).coerceAtMost(255).toChar()
            val cy = (row + 33).coerceAtMost(255).toChar()
            "\u001b[M${(button + 32).toChar()}$cx$cy"
        }
    }
}

/**
 * One-finger drag scrolling with momentum, from hermes-agent-mobile's `pty-mobile-scroll.ts` (MIT): finger movement
 * becomes whole lines with the remainder carried, the velocity is smoothed, and after the finger lifts the velocity
 * decays exponentially.
 */
class TerminalTouchScroll {
    private var lastY = 0f
    private var remainder = 0f
    private var lastAt = 0L
    var velocity = 0f
        private set

    fun begin(y: Float, atMillis: Long) {
        lastY = y
        remainder = 0f
        lastAt = atMillis
        velocity = 0f
    }

    /** Lines to scroll for the finger moving to [y]; positive: towards older output (finger moving down). */
    fun move(y: Float, cellHeight: Float, atMillis: Long): Int {
        val movement = y - lastY
        val delta = movement + remainder
        val elapsed = (atMillis - lastAt).coerceAtLeast(1)
        velocity = velocity * 0.25f + (movement / elapsed) * 0.75f
        lastY = y
        lastAt = atMillis
        if (cellHeight <= 0f) {
            remainder = 0f
            return 0
        }
        val lines = (delta / cellHeight).toInt()
        remainder = delta - lines * cellHeight
        return lines
    }

    /** Lines for [elapsedMillis] of momentum after the finger lifted; 0 and [settled] once it has died down. */
    fun fling(elapsedMillis: Long, cellHeight: Float): Int {
        if (cellHeight <= 0f || elapsedMillis <= 0) return 0
        val delta = velocity * elapsedMillis + remainder
        val lines = (delta / cellHeight).toInt()
        remainder = delta - lines * cellHeight
        velocity *= exp(-0.004f * elapsedMillis)
        return lines
    }

    /** The momentum is too slow to move another line soon. */
    val settled: Boolean get() = kotlin.math.abs(velocity) < 0.02f
}

/** A slash command of Hermes' terminal UI, for the menu on a TUI tab. */
data class TerminalSlashCommand(val command: String, val description: String, val takesArgument: Boolean = false)

/**
 * The TUI's common slash commands (hermes-agent-mobile `pty-command-menu.ts`, MIT). The descriptions are the TUI's
 * own English ones, as the commands themselves are.
 */
object TerminalSlashCommands {
    val all = listOf(
        TerminalSlashCommand("/new", "Start a new session"),
        TerminalSlashCommand("/resume", "Resume a named session", true),
        TerminalSlashCommand("/title", "Name the current session", true),
        TerminalSlashCommand("/branch", "Branch the current conversation"),
        TerminalSlashCommand("/retry", "Retry the last request"),
        TerminalSlashCommand("/undo", "Remove the last exchange"),
        TerminalSlashCommand("/compress", "Compress the conversation context"),
        TerminalSlashCommand("/stop", "Stop background processes"),
        TerminalSlashCommand("/model", "Show or change the model", true),
        TerminalSlashCommand("/reasoning", "Change reasoning effort", true),
        TerminalSlashCommand("/personality", "Change the assistant personality", true),
        TerminalSlashCommand("/fast", "Toggle fast processing"),
        TerminalSlashCommand("/tools", "Manage available tools"),
        TerminalSlashCommand("/toolsets", "List enabled toolsets"),
        TerminalSlashCommand("/skills", "Browse and install skills"),
        TerminalSlashCommand("/skill", "Load a skill by name", true),
        TerminalSlashCommand("/cron", "Manage scheduled jobs"),
        TerminalSlashCommand("/plugins", "List installed plugins"),
        TerminalSlashCommand("/help", "Show in-session help"),
        TerminalSlashCommand("/status", "Show session status"),
        TerminalSlashCommand("/usage", "Show token usage"),
        TerminalSlashCommand("/history", "Show conversation history"),
        TerminalSlashCommand("/copy", "Copy the last response"),
        TerminalSlashCommand("/debug", "Create a diagnostic report"),
        TerminalSlashCommand("/quit", "End the terminal session"),
    )

    fun filter(query: String): List<TerminalSlashCommand> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter { "${it.command} ${it.description}".lowercase().contains(q) }
    }

    /** What picking [command] types: the command, and a space when it takes an argument. */
    fun typed(command: TerminalSlashCommand): String = if (command.takesArgument) "${command.command} " else command.command
}

/**
 * Typing from a phone keyboard. The keyboard edits a hidden field that always starts with [SENTINEL], so Backspace on
 * an empty line still changes something; each edit becomes the keys a terminal would get: one DEL per character
 * removed (autocorrect replacing a word deletes it and types the new one), then what was inserted.
 */
object TerminalTyping {
    const val SENTINEL = " "

    /** The field's text was [before] and is now [after]: characters to delete, then text to type. */
    fun diff(before: String, after: String): Pair<Int, String> {
        var common = 0
        val max = minOf(before.length, after.length)
        while (common < max && before[common] == after[common]) common++
        // Don't split a surrogate pair.
        if (common > 0 && common < max && before[common - 1].isHighSurrogate()) common--
        val removed = before.substring(common)
        val deletes = removed.codePointCount()
        return deletes to after.substring(common)
    }

    /** What [deletes] and [typed] send: DEL per character, line breaks as Enter. */
    fun keys(deletes: Int, typed: String): String = "\u007f".repeat(deletes) + typed.replace("\r\n", "\r").replace('\n', '\r')

    /** Start the field over (keeps the IME's word short and Enter clean). */
    fun shouldReset(after: String): Boolean = !after.startsWith(SENTINEL) || after.length > 48 || '\n' in after

    private fun String.codePointCount(): Int {
        var n = 0
        var i = 0
        while (i < length) {
            i += if (this[i].isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) 2 else 1
            n++
        }
        return n
    }
}
