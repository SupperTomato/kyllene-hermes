package dev.hermeskotlin.core.desktop4

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * This computer's shells, one per linked chat: a login shell for the PATH the user's profile sets, fed scripts on its
 * standard input, each followed by a line with a random marker, the exit code and the folder. Linux and macOS only.
 * Adapted from Edd-io/Herapp (MIT) lib/mac_native.dart MacShell (pipes, as its fallback without script(1)).
 */
class LocalComputer4ShellsJvm(
    private val home: String = System.getProperty("user.home") ?: "/",
    private val shellPath: String = System.getenv("SHELL")?.takeIf { File(it).canExecute() } ?: "/bin/sh",
) : LocalComputer4Shells {
    private val shells = mutableMapOf<String, LocalComputer4ShellJvm>()

    override val available: Boolean = run {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        (os.contains("linux") || os.contains("mac")) && File(shellPath).canExecute()
    }

    override val machine: LocalComputer4Machine by lazy {
        LocalComputer4Machine(
            host = runCatching { InetAddress.getLocalHost().hostName }.getOrNull() ?: "this computer",
            os = "${System.getProperty("os.name")} ${System.getProperty("os.version")}",
            shell = shellPath,
            home = home,
        )
    }

    @Synchronized
    override fun forChat(chat: String): LocalComputer4Shell = shells.getOrPut(chat) { LocalComputer4ShellJvm(home, shellPath) }

    @Synchronized
    override fun close(chat: String) {
        shells.remove(chat)?.close()
    }

    @Synchronized
    override fun closeAll() {
        shells.values.forEach { it.close() }
        shells.clear()
    }
}

class LocalComputer4ShellJvm(private val home: String, private val shellPath: String) : LocalComputer4Shell {
    private val mark = "__luna_" + ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) } + "__"
    private val lock = Mutex()
    private var process: Process? = null
    private var reader: java.io.Reader? = null

    @Volatile override var cwd: String = home
        private set

    override suspend fun run(script: String, timeoutMs: Long): LocalComputer4Run = lock.withLock {
        withContext(Dispatchers.IO) {
            val p = process?.takeIf { it.isAlive } ?: start().also { process = it }
            val file = File.createTempFile("luna-cmd-", ".sh").apply {
                deleteOnExit()
                setReadable(false, false)
                setReadable(true, true)
                writeText("$script\n")
            }
            try {
                // Sourced from a file (no quoting); no stdin, which a command would read for the next ones.
                p.outputStream.write("{ . '${file.absolutePath}'; } < /dev/null 2>&1; printf '\\n%s %d %s\\n' $mark \$? \"\$PWD\"\n".toByteArray())
                p.outputStream.flush()
                readUntilMark(p, reader!!, timeoutMs)
            } finally {
                file.delete()
            }
        }
    }

    override suspend fun write(path: String, content: String): LocalComputer4Run = withContext(Dispatchers.IO) {
        val abs = localComputer4Path(path, home, cwd)
        try {
            val target = File(abs)
            target.parentFile?.mkdirs()
            target.writeText(content)
            LocalComputer4Run(0, "wrote ${content.encodeToByteArray().size} bytes to $abs")
        } catch (e: Exception) {
            LocalComputer4Run(1, "${e.message ?: "couldn't write"}: $abs")
        }
    }

    override fun close() {
        process?.let { stopTree(it) }
        process = null
    }

    private fun start(): Process {
        val dir = File(cwd).takeIf { it.isDirectory } ?: File(home)
        val builder = ProcessBuilder(shellPath, "-l").directory(dir).redirectErrorStream(true)
        builder.environment().apply {
            put("TERM", "dumb")
            put("PAGER", "cat")
            put("GIT_PAGER", "cat")
            put("MANPAGER", "cat")
        }
        val p = builder.start()
        reader = java.io.InputStreamReader(p.inputStream, Charsets.UTF_8)
        p.outputStream.write("exec 2>&1; printf '\\n%s %d %s\\n' $mark 0 \"\$PWD\"\n".toByteArray())
        p.outputStream.flush()
        readUntilMark(p, reader!!, START_TIMEOUT_MS)
        return p
    }

    /** Reads until the marker line; keeps at most [KEEP_BYTES] of the output (head and tail). */
    private fun readUntilMark(p: Process, input: java.io.Reader, timeoutMs: Long): LocalComputer4Run {
        val deadline = System.currentTimeMillis() + timeoutMs
        val head = StringBuilder()
        val tail = StringBuilder()
        var dropped = 0L
        val pending = StringBuilder()
        val buffer = CharArray(8192)
        val markLine = Regex("\n?${Regex.escape(mark)} (-?\\d+) (.*)\n")
        while (true) {
            if (System.currentTimeMillis() > deadline) {
                stopTree(p)
                process = null
                val out = head.toString() + (if (dropped > 0) "\n[… $dropped characters cut …]\n" else "") + tail + pending
                return LocalComputer4Run(124, "$out\n[stopped: still running after ${timeoutMs / 1000} s]")
            }
            if (!input.ready()) {
                if (!p.isAlive) {
                    process = null
                    return LocalComputer4Run(p.exitValue(), head.toString() + tail + pending + "\n[the shell ended]")
                }
                Thread.sleep(15)
                continue
            }
            val n = input.read(buffer)
            if (n < 0) {
                process = null
                return LocalComputer4Run(-1, head.toString() + tail + pending)
            }
            pending.appendRange(buffer, 0, n)
            val found = markLine.find(pending)
            if (found != null) {
                val before = pending.substring(0, found.range.first)
                cwd = found.groupValues[2]
                val out = head.toString() + (if (dropped > 0) "\n[… $dropped characters cut …]\n" else "") + tail + before
                return LocalComputer4Run(found.groupValues[1].toInt(), clean(out))
            }
            // Keep what can't hold the marker any more; at most KEEP_CHARS of it, its start and its end.
            val safe = pending.length - (mark.length + 64)
            if (safe > 0) {
                val chunk = pending.substring(0, safe)
                pending.delete(0, safe)
                if (head.length < KEEP_CHARS / 4) {
                    val room = KEEP_CHARS / 4 - head.length
                    head.append(chunk.take(room))
                    tail.append(chunk.drop(room))
                } else {
                    tail.append(chunk)
                }
                if (tail.length > KEEP_CHARS) {
                    val cut = tail.length - KEEP_CHARS
                    dropped += cut
                    tail.delete(0, cut)
                }
            }
        }
    }

    private fun stopTree(p: Process) {
        runCatching { p.descendants().forEach { it.destroy() } }
        p.destroy()
        if (!p.waitFor(2, TimeUnit.SECONDS)) {
            runCatching { p.descendants().forEach { it.destroyForcibly() } }
            p.destroyForcibly()
        }
    }

    private companion object {
        const val START_TIMEOUT_MS = 15_000L
        const val KEEP_CHARS = 64_000

        /** No colours, and a line redrawn in place (a progress bar) only as it ended. */
        fun clean(out: String): String = out
            .replace(Regex("\u001B\\[[0-?]*[ -/]*[@-~]"), "")
            .split('\n')
            .joinToString("\n") { line -> line.trimEnd('\r').substringAfterLast('\r') }
    }
}
