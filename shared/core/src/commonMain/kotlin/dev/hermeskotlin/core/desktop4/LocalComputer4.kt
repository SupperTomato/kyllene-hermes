package dev.hermeskotlin.core.desktop4

import kotlinx.serialization.Serializable
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * desktop4's settings, this device's only: the notes vault's folder on the gateway, and Hermes running commands on
 * this computer (the desktop app), off until turned on and then only in the chats linked to it.
 */
@Serializable
data class Desktop4Settings(
    /** The notes vault's folder on the gateway (`~/Notes`), empty until picked. */
    val vaultFolder: String = "",
    /** Hermes may ask to run commands on this computer, in the chats linked to it. Off by default. */
    val localCommands: Boolean = false,
    /** The chats linked to this computer (their [localComputer4ChatKey]), each with the random token its blocks carry. */
    val linkedChats: Map<String, String> = emptyMap(),
    /** Commands the user said may always run, exactly as written; anything else asks. */
    val alwaysAllow: List<String> = emptyList(),
    /** How long one block may run before it's stopped. */
    val commandTimeoutSeconds: Int = 120,
) {
    /** [chat]'s token while commands are on and it is linked; null otherwise (its blocks then run nothing). */
    fun tokenFor(chat: String?): String? = if (localCommands && chat != null) linkedChats[chat] else null

    fun linked(chat: String, token: String = localComputer4NewToken()): Desktop4Settings =
        copy(linkedChats = linkedChats + (chat to token))

    fun unlinked(chat: String): Desktop4Settings = copy(linkedChats = linkedChats - chat)

    fun allowing(command: String): Desktop4Settings {
        val exact = command.trim()
        return if (exact.isEmpty() || exact in alwaysAllow) this else copy(alwaysAllow = (alwaysAllow + exact).takeLast(LOCAL_COMPUTER4_MAX_ALLOWED))
    }
}

/** At most this many commands are kept on the always-allow list (the oldest go first). */
const val LOCAL_COMPUTER4_MAX_ALLOWED = 200

/** The most of a block's output that goes back to Hermes: longer output is cut in the middle. */
const val LOCAL_COMPUTER4_OUTPUT_MAX = 8_000

/** One chat on one gateway and profile: what a link to this computer is kept under. */
fun localComputer4ChatKey(gateway: String, profile: String?, sessionId: String): String = "$gateway|${profile.orEmpty()}|$sessionId"

/** A new random token for a linked chat: 24 hex characters, from the platform's secure random source. */
@OptIn(ExperimentalUuidApi::class)
fun localComputer4NewToken(): String = Uuid.random().toHexString().take(24)

/** This computer as the note describes it. */
data class LocalComputer4Machine(val host: String, val os: String, val shell: String, val home: String)

/** One block of a reply: a script for the shell, or (with [path]) a file to write with [content] as it is. */
data class LocalComputer4Step(val script: String, val path: String? = null, val content: String = "") {
    val isWrite: Boolean get() = path != null
}

/** What a step came to. */
sealed interface LocalComputer4Outcome {
    data class Ran(val exitCode: Int, val output: String) : LocalComputer4Outcome
    data object Refused : LocalComputer4Outcome
    data object Skipped : LocalComputer4Outcome
}

const val LOCAL_COMPUTER4_NOTE_TAG = "<luna-computer>"
const val LOCAL_COMPUTER4_NOTE_END = "</luna-computer>"
const val LOCAL_COMPUTER4_RESULT_TAG = "<luna-computer-result>"
const val LOCAL_COMPUTER4_RESULT_END = "</luna-computer-result>"

/**
 * What the app tells Hermes about this computer, once per linked chat (with the next message after linking, and again
 * after the app restarts). Adapted from Edd-io/Herapp (MIT) lib/hermes.dart macNote.
 */
fun localComputer4Note(token: String, machine: LocalComputer4Machine, cwd: String): String = """
$LOCAL_COMPUTER4_NOTE_TAG
The user's own computer (${machine.host}, ${machine.os}) is linked to this chat through the Luna desktop app, which can run commands on it for you. Your own terminal tool runs on the gateway: whenever a request concerns the user's computer (its files, apps, projects), use this instead.
To run commands there, end your message with one or more blocks fenced as `luna-$token`:

```luna-$token
cd ~/Documents && ls
```

To write a file there as it is (no quoting), use `luna-$token-write <path>`:

```luna-$token-write ~/notes/todo.md
- buy milk
```

When the content itself holds ``` lines, fence the block with ~~~~ instead.

- Put the blocks at the very end of your message, then stop: the user approves each one in the app, which runs them in order and sends their results back in the next message, between $LOCAL_COMPUTER4_RESULT_TAG tags. Never guess a result.
- Each block is a script for ${machine.shell}, run in one shell kept for this chat: the folder and variables carry over. It is now in $cwd (home: ${machine.home}).
- There is no terminal: nothing interactive (editors, pagers, prompts); use flags like -y or --no-pager.
- Don't retry a refused step unasked. Long outputs are cut in the middle: narrow them (grep, head, tail).
- Write `luna-$token` only in blocks meant to run.
$LOCAL_COMPUTER4_NOTE_END""".trim()

/**
 * The blocks of [text] fenced for [token]: ```` ```luna-<token> ```` runs, ```` ```luna-<token>-write <path> ```` writes;
 * `~~~` fences hold content with ``` lines in it. A fence with another token, or none, is no block. Scanned by
 * lines (no regex over the whole reply).
 */
fun localComputer4Steps(text: String, token: String?): List<LocalComputer4Step> {
    if (token.isNullOrBlank()) return emptyList()
    val lines = text.split('\n')
    val steps = mutableListOf<LocalComputer4Step>()
    val tag = "luna-$token"
    var i = 0
    while (i < lines.size) {
        val line = lines[i].trimEnd('\r')
        val fence = fenceOf(line)
        if (fence == null) {
            i++
            continue
        }
        val info = line.substring(fence.length).trim()
        // The closing fence: the same characters, at least as many, nothing after.
        var end = i + 1
        while (end < lines.size) {
            val closing = lines[end].trimEnd('\r').trimEnd()
            if (closing.isNotEmpty() && closing.all { it == fence[0] } && closing.length >= fence.length) break
            end++
        }
        val body = lines.subList(i + 1, minOf(end, lines.size)).joinToString("\n") { it.trimEnd('\r') }
        val write = info.startsWith("$tag-write")
        when {
            end >= lines.size -> Unit // never closed: still being written, or not meant to run
            info == tag -> if (body.isNotBlank()) steps += LocalComputer4Step(body)
            write -> {
                val path = info.removePrefix("$tag-write").trim()
                if (path.isNotEmpty() && info.removePrefix("$tag-write").firstOrNull()?.isWhitespace() == true) {
                    steps += LocalComputer4Step(script = "", path = path, content = if (body.isEmpty()) "" else "$body\n")
                }
            }
        }
        i = end + 1
    }
    return steps
}

private fun fenceOf(line: String): String? {
    val c = line.firstOrNull() ?: return null
    if (c != '`' && c != '~') return null
    val n = line.takeWhile { it == c }.length
    return if (n >= 3) line.substring(0, n) else null
}

/** [path] as an absolute path on this computer: `~` is [home], a relative path is under [cwd]. */
fun localComputer4Path(path: String, home: String, cwd: String): String = when {
    path == "~" -> home
    path.startsWith("~/") -> home.trimEnd('/') + path.substring(1)
    path.startsWith("/") -> path
    else -> cwd.trimEnd('/') + "/" + path
}

private val LC4_SECRETS = Regex("""\.ssh\b|\.gnupg\b|\.aws\b|Keychains|\.netrc\b|\.env\b|id_rsa|id_ed25519|\.password-store|\.kube/config|\.docker/config""")
private val LC4_DANGER = Regex(
    """\bsudo\b|\bdoas\b|\bsu\s|\brm\s+(-\w*[rRf]|--recursive|--force)|\bmkfs|\bdd\s|\bdiskutil\b|\bfdisk\b|\bparted\b|""" +
        """\bchmod\s+-R|\bchown\b|\bkillall\b|\bpkill\b|\bshutdown\b|\breboot\b|\bpoweroff\b|\bcrontab\b|\bsystemctl\b|""" +
        """\|\s*(ba|z|da)?sh\b|\bcurl\b[^|;&]*\|\s*\w|\bwget\b[^|;&]*\|\s*\w|\bgit\s+push\b""",
)
private val LC4_REDIRECT = Regex(""">>?\s*([~/][^\s;|&)]*)""")

/**
 * Whether [step] can do real harm: sudo, deleting recursively or by force, disks, services, secrets (keys,
 * credentials), piping into a shell, pushing, or writing outside [home] (and /tmp). Patterns, not a shell parser:
 * what they miss still asks, as every step does; these may never join the always-allow list.
 * Adapted from Edd-io/Herapp (MIT) lib/hermes.dart macRisky.
 */
fun localComputer4Risky(step: LocalComputer4Step, home: String, cwd: String): Boolean {
    fun outside(p: String): Boolean {
        val abs = localComputer4Path(p, home, cwd)
        return listOf(home.trimEnd('/'), "/tmp", "/private/tmp").none { abs == it || abs.startsWith("$it/") }
    }
    val path = step.path
    if (path != null) return outside(path) || LC4_SECRETS.containsMatchIn(path)
    val script = step.script
    return LC4_SECRETS.containsMatchIn(script) || LC4_DANGER.containsMatchIn(script) ||
        LC4_REDIRECT.findAll(script).any { m -> m.groupValues[1] != "/dev/null" && outside(m.groupValues[1]) }
}

/** Which of [localComputer4Risky]'s rules a step hit, for the question to name it. */
enum class LocalComputer4Risk { Admin, Deletes, Disks, System, PipesToShell, Download, Pushes, Secrets, OutsideHome }

/**
 * [LC4_DANGER] cut into its rules, in its order: joined with `|` they are its pattern exactly (LocalComputer4Test
 * checks that), so naming a rule never changes what counts as risky.
 */
private val LC4_DANGER_PARTS: List<Pair<LocalComputer4Risk, String>> = listOf(
    LocalComputer4Risk.Admin to """\bsudo\b|\bdoas\b|\bsu\s""",
    LocalComputer4Risk.Deletes to """\brm\s+(-\w*[rRf]|--recursive|--force)""",
    LocalComputer4Risk.Disks to """\bmkfs|\bdd\s|\bdiskutil\b|\bfdisk\b|\bparted\b""",
    LocalComputer4Risk.System to """\bchmod\s+-R|\bchown\b|\bkillall\b|\bpkill\b|\bshutdown\b|\breboot\b|\bpoweroff\b|\bcrontab\b|\bsystemctl\b""",
    LocalComputer4Risk.PipesToShell to """\|\s*(ba|z|da)?sh\b""",
    LocalComputer4Risk.Download to """\bcurl\b[^|;&]*\|\s*\w|\bwget\b[^|;&]*\|\s*\w""",
    LocalComputer4Risk.Pushes to """\bgit\s+push\b""",
)
private val LC4_DANGER_RULES = LC4_DANGER_PARTS.map { (risk, pattern) -> risk to Regex(pattern) }

/** For LocalComputer4Test: the risk check's pattern and its rules joined back together. */
internal fun localComputer4DangerPatterns(): Pair<String, String> = LC4_DANGER.pattern to LC4_DANGER_PARTS.joinToString("|") { it.second }

/**
 * The rules [step] hit, by the same patterns as [localComputer4Risky] (empty exactly when it isn't risky). Only for
 * the words of the question: whether a step is risky is still [localComputer4Risky]'s answer.
 */
fun localComputer4RiskReasons(step: LocalComputer4Step, home: String, cwd: String): List<LocalComputer4Risk> {
    fun outside(p: String): Boolean {
        val abs = localComputer4Path(p, home, cwd)
        return listOf(home.trimEnd('/'), "/tmp", "/private/tmp").none { abs == it || abs.startsWith("$it/") }
    }
    val path = step.path
    if (path != null) {
        return buildList {
            if (LC4_SECRETS.containsMatchIn(path)) add(LocalComputer4Risk.Secrets)
            if (outside(path)) add(LocalComputer4Risk.OutsideHome)
        }
    }
    val script = step.script
    return buildList {
        LC4_DANGER_RULES.forEach { (risk, rule) -> if (rule.containsMatchIn(script)) add(risk) }
        if (LC4_SECRETS.containsMatchIn(script)) add(LocalComputer4Risk.Secrets)
        if (LC4_REDIRECT.findAll(script).any { m -> m.groupValues[1] != "/dev/null" && outside(m.groupValues[1]) }) add(LocalComputer4Risk.OutsideHome)
    }
}

/** Whether [step] must be asked for: every write, every risky step, and any command not on the always-allow list. */
fun localComputer4Asks(step: LocalComputer4Step, settings: Desktop4Settings, home: String, cwd: String): Boolean =
    step.isWrite || localComputer4Risky(step, home, cwd) || step.script.trim() !in settings.alwaysAllow

/** [out] cut in the middle when longer than [max], to spare the model's context. */
fun localComputer4Clip(out: String, max: Int = LOCAL_COMPUTER4_OUTPUT_MAX): String = if (out.length <= max) out else
    out.substring(0, max / 4) + "\n[… ${out.length - max} characters cut …]\n" + out.substring(out.length - max * 3 / 4)

/** The message that hands Hermes what each step came to. */
fun localComputer4Result(runs: List<Pair<LocalComputer4Step, LocalComputer4Outcome>>): String = buildString {
    append(LOCAL_COMPUTER4_RESULT_TAG).append('\n')
    for ((step, outcome) in runs) {
        append(if (step.isWrite) "write ${step.path}" else "$ ${step.script.trim()}").append('\n')
        append(
            when (outcome) {
                LocalComputer4Outcome.Refused -> "(refused by the user)"
                LocalComputer4Outcome.Skipped -> "(not run: an earlier step was refused)"
                is LocalComputer4Outcome.Ran -> "exit ${outcome.exitCode}\n${localComputer4Clip(outcome.output.trimEnd())}"
            },
        ).append("\n\n")
    }
    append(LOCAL_COMPUTER4_RESULT_END)
}

/** [text] without the note at its start (a prompt read back from the transcript shows what the person wrote). */
fun localComputer4WithoutNote(text: String): String {
    if (!text.startsWith(LOCAL_COMPUTER4_NOTE_TAG)) return text
    val end = text.indexOf(LOCAL_COMPUTER4_NOTE_END)
    return if (end < 0) text else text.substring(end + LOCAL_COMPUTER4_NOTE_END.length).trimStart()
}

/** What one script or write did on this computer. */
data class LocalComputer4Run(val exitCode: Int, val output: String)

/** One shell kept for a chat, so a `cd` or a variable carries over from one step to the next. */
interface LocalComputer4Shell {
    /** Where the shell is now. */
    val cwd: String

    /** Runs [script]; a script still running after [timeoutMs] is stopped. Output is capped. */
    suspend fun run(script: String, timeoutMs: Long): LocalComputer4Run

    /** Writes [content] to [path] (`~` and relative paths as the shell sees them). */
    suspend fun write(path: String, content: String): LocalComputer4Run

    /** Stops what runs, and the shell. */
    fun close()
}

/** This computer's shells, one per linked chat (desktop only; [available] false where there's no POSIX shell). */
interface LocalComputer4Shells {
    val available: Boolean
    val machine: LocalComputer4Machine
    fun forChat(chat: String): LocalComputer4Shell
    fun close(chat: String)
    fun closeAll()
}
