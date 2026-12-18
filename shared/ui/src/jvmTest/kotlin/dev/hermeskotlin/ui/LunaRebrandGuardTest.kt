package dev.hermeskotlin.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The app is Luna in every file, code and hidden identifiers included (REBRAND.md). This walks the whole repository and
 * fails on either old name ([OLD_NAMES], any case) outside [kept]: the identifiers Luna shares with the gateway, the
 * user's other app or other people, the formats old backups use, credits for ported code, and the readers that still
 * take the old names. The names are built from their bytes, so this file doesn't name them.
 *
 * Words and pictures (`*.md`, `docs/`, `fastlane/`) may also name the original project ([keptInDocs]): in prose by its
 * capitalised name, in links to its repository, in the Pebble port's history and in the README's based-on badge. An
 * identifier there (a package, a scheme, a class name, a domain) still fails.
 */
class LunaRebrandGuardTest {
    private val repo = File("../..").canonicalFile
    private val old = OLD_NAMES[0].lowercase()
    private val older = OLD_NAMES[1].lowercase()
    private val oldName = Regex(OLD_NAMES.joinToString("|"), RegexOption.IGNORE_CASE)

    /** A kept use: [pattern] (any case unless [exactCase]) anywhere, or only in files whose path ends with [file]. */
    private class Kept(val pattern: String, val file: String? = null, exactCase: Boolean = false) {
        val regex = if (exactCase) Regex(pattern) else Regex(pattern, RegexOption.IGNORE_CASE)
    }

    private val kept = listOf(
        // The push plugin on the gateway: its name, routes, protocol constants, repo, and code naming it.
        Kept("""$older[-_]?push"""),
        // Gateway plugins, folders and keys the user's own older app shares on the same gateway.
        Kept("""$old-(proactive|reply-cards|approval-rules|host|memory-guard|routine-dismissals|settings-sync|hook-push|bot-import-|bot\.json)"""),
        Kept("""\.$old-(sync|phone|backups|uploads|bot-imports)"""),
        Kept("""$older-threads"""),
        // Bot Chat reply threads (upstream PR #678): the bot profile's ui_meta keys and the prompt markers every client
        // of the bot reads, so threads made in the user's other app show here and the other way round.
        Kept("""$older-bot-(reply-threads|thread-reads)"""),
        Kept("""\[$old (Thread ID: |Main Chat])"""),
        Kept("""${old}_result_v\d"""),
        Kept("""$old:do"""), Kept("""\\u27E6$old:"""), Kept("""\(\?:$old\|keryx\)"""),
        Kept("""$older-(\d|N\b)""", "core/terminal/TmuxSessions.kt"), Kept(""""$older-"""", "core/terminal/TmuxSessions.kt"),
        Kept("""$older-\d""", "core/terminal/TmuxSessionsTest.kt"),
        // Names of jobs and hidden chats the gateway keeps and the app finds by name.
        Kept("""$old: (daily brief|check-in)"""),
        Kept("""$old (memory review|plugin commands)"""),
        // Backup and bot-archive formats, and grant ids registered on the gateway's connector.
        Kept("""$old-backup(?!-)"""),
        Kept("""val app: String = "$old"""", "core/memorybots/BotArchive.kt"),
        Kept("""GRANT_PREFIX = "$old\."""", "core/phone/tools3/PhoneTools3.kt"),
        Kept(""""$old\.media"""", "core/phone/tools3/PhoneTools3MediaTest.kt"),
        // Readers that still take the old names: links, setup links, intent targets, backups, release files.
        Kept("""setOf\("$older", "$old"\)""", "core/chat/AppLinks.kt"),
        Kept("""setOf\("$older", "$old"\)""", "core/gateway/ConnectLink.kt"),
        Kept(""""luna", "$old", "$older", "hermes"""", "core/phone/access/PhoneDataGuard.kt"),
        Kept(""""dev\.$older\."""", "core/phone/tools3/IntentRules.kt"),
        Kept("""\(\?:luna\|$old\)-backup-""", "core/backup/BackupDevice.kt"),
        Kept(""""$old-desktop-"""", "core/update/UpdateChecker.kt"),
        // Mini-app pages written before Luna call the page API by the old name.
        Kept("""window\.$old\b""", "android/proactive/MiniAppActivity.kt"),
        Kept("""defineProperty\(window,'$old'""", "android/proactive/MiniAppActivity.kt"),
        // Credits: ported code's sources, the About line, and the links that support the original author.
        Kept("""Giton22/$old PR #\d+"""),
        Kept("""Junsung-Lee-coder/$old"""), Kept("""$old/v0\.18\.0-voice-default-and-cache"""),
        Kept("""the $old fork's WatchSilence""", "wear/WatchSilence.kt"),
        Kept("""oriolj/$older"""),
        Kept("""<string name="(luna_credit_based_on|settings_support_kofi_detail|settings_support_sponsors_detail|support_card_detail)">.*"""),
        Kept("""original author of $old\b""", "ui/settings/SupportScreen.kt"),
        Kept("""Luna is based on $old: to support $old's original author""", ".github/workflows/release.yml"),
    )

    private val oldCapitalised = OLD_NAMES[0]

    /** What words and pictures may also say (see the class comment). */
    private val keptInDocs = listOf(
        // The capitalised name in prose, not joined to identifier characters as in `x.y`, `x_y`, `x-y` or `XName`.
        Kept("""(?<![-./_:@\w])$oldCapitalised(?![-_/:@\w]|\.\w)""", exactCase = true),
        Kept("""Giton22/$old\b[\w./#-]*"""),
        Kept("""faultoverload/$older\b[\w./#-]*"""),
        Kept("""based%20on-$oldCapitalised-""", exactCase = true),
    )

    /** Tests of the readers above, which feed them the old names on purpose. */
    private val legacyTests = listOf(
        "core/update/UpdateCheckerTest.kt",
        "core/update/UpdateChannelPortTest.kt",
        "core/chat/AppLinkTest.kt",
        "core/gateway/ConnectLinkTest.kt",
        "core/backup/LunaBackupNamesTest.kt",
    )

    private val skippedDirs = setOf("build", ".git", ".gradle", "node_modules", ".kotlin", ".idea", "kbuild-out")

    /** The repository's files: what git tracks, or, without git, every file outside build and tool folders. */
    private fun repoFiles(): Sequence<File> {
        val tracked = runCatching {
            val git = ProcessBuilder("git", "ls-files", "-z", "--cached").directory(repo).redirectErrorStream(false).start()
            val out = git.inputStream.readBytes().decodeToString()
            check(git.waitFor() == 0)
            out.split('\u0000').filter { it.isNotEmpty() }.map { File(repo, it) }
        }.getOrNull()
        if (tracked != null) return tracked.asSequence().filter { it.isFile }
        return repo.walkTopDown()
            .onEnter { it == repo || it.name !in skippedDirs }
            .filter { it.isFile && it.name != ".git" } // a worktree's .git is a file
    }

    private fun wordsAndPictures(path: String) =
        path.endsWith(".md") || path.startsWith("docs/") || path.startsWith("fastlane/")

    @Test
    fun noFileNamesTheOldAppOutsideWhatIsKept() {
        var read = 0
        val problems = mutableListOf<String>()
        repoFiles().forEach { file ->
            val path = file.relativeTo(repo).invariantSeparatorsPath
            if (oldName.containsMatchIn(path)) problems += "file name: $path"
            if (legacyTests.any { path.endsWith(it) }) return@forEach
            val bytes = file.readBytes()
            if (bytes.take(8000).any { it == 0.toByte() }) return@forEach
            read++
            val rules = kept.filter { it.file == null || path.endsWith(it.file) } +
                (if (wordsAndPictures(path)) keptInDocs else emptyList())
            bytes.decodeToString().lineSequence().forEachIndexed { i, line ->
                if (!oldName.containsMatchIn(line)) return@forEachIndexed
                val rest = rules.fold(line) { acc, rule -> rule.regex.replace(acc, "") }
                if (oldName.containsMatchIn(rest)) problems += "$path:${i + 1}: ${line.trim().take(160)}"
            }
        }
        assertTrue(read > 2000, "Read only $read text files under ${repo.path}")
        assertTrue(problems.isEmpty(), "${problems.size} uses of an old name outside the kept list:\n" + problems.joinToString("\n"))
    }
}
