package dev.hermeskotlin.core.desktop4

import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One shell per linked chat, with a real /bin/sh in a throwaway home folder. */
class LocalComputer4ShellJvmTest {
    private val home: File = Files.createTempDirectory("luna-lc4-home").toFile()
    private val shells = LocalComputer4ShellsJvm(home = home.absolutePath, shellPath = "/bin/sh")

    @AfterTest
    fun stop() {
        shells.closeAll()
        home.deleteRecursively()
    }

    @Test
    fun theFolderAndVariablesCarryOverBetweenSteps(): Unit = runBlocking {
        File(home, "projects").mkdirs()
        val shell = shells.forChat("chat-a")
        val first = shell.run("cd projects && X=fixture && echo started", 10_000)
        assertEquals(0, first.exitCode)
        assertEquals("started", first.output.trim())
        assertEquals(File(home, "projects").canonicalPath, File(shell.cwd).canonicalPath)
        val second = shell.run("echo \"\$X in \$(basename \"\$PWD\")\"", 10_000)
        assertEquals("fixture in projects", second.output.trim())
        // Another chat has a shell of its own.
        assertEquals(home.canonicalPath, File(shells.forChat("chat-b").run("pwd", 10_000).output.trim()).canonicalPath)
    }

    @Test
    fun exitCodesAndErrorsComeBack(): Unit = runBlocking {
        val shell = shells.forChat("chat-a")
        val failed = shell.run("echo oops >&2; false", 10_000)
        assertEquals(1, failed.exitCode)
        assertTrue("oops" in failed.output)
        // A command that reads its input gets none, so it can't swallow the next ones.
        assertEquals(0, shell.run("cat", 10_000).exitCode)
        assertEquals("still here", shell.run("echo still here", 10_000).output.trim())
    }

    @Test
    fun aStepRunningTooLongIsStoppedAndTheNextGetsANewShell(): Unit = runBlocking {
        val shell = shells.forChat("chat-a")
        shell.run("cd /", 10_000)
        val slow = shell.run("echo before; sleep 30", 1_500)
        assertEquals(124, slow.exitCode)
        assertTrue("before" in slow.output)
        assertTrue("stopped" in slow.output)
        // The new shell starts where the old one was.
        assertEquals("/", shell.run("pwd", 10_000).output.trim())
    }

    @Test
    fun hugeOutputIsCappedWhileItRuns(): Unit = runBlocking {
        val shell = shells.forChat("chat-a")
        val run = shell.run("i=0; while [ \$i -lt 20000 ]; do echo line-\$i-xxxxxxxxxx; i=\$((i+1)); done; echo done", 60_000)
        assertEquals(0, run.exitCode)
        // Its start and its last 64,000 characters, not the whole 440,000.
        assertTrue(run.output.length < 100_000)
        assertTrue(run.output.trim().endsWith("done"))
        assertTrue("line-0-" in run.output)
        assertTrue("characters cut" in run.output)
    }

    @Test
    fun writesLandWhereTheShellIs(): Unit = runBlocking {
        val shell = shells.forChat("chat-a")
        File(home, "notes").mkdirs()
        shell.run("cd notes", 10_000)
        val wrote = shell.write("todo.md", "- buy milk\n")
        assertEquals(0, wrote.exitCode)
        assertEquals("- buy milk\n", File(home, "notes/todo.md").readText())
        shell.write("~/deep/new/file.txt", "x")
        assertEquals("x", File(home, "deep/new/file.txt").readText())
    }

    @Test
    fun closingAChatEndsItsShell(): Unit = runBlocking {
        val shell = shells.forChat("chat-a")
        shell.run("cd /", 10_000)
        shells.close("chat-a")
        // A fresh shell, back in the home folder.
        assertEquals(home.canonicalPath, File(shells.forChat("chat-a").run("pwd", 10_000).output.trim()).canonicalPath)
    }

    @Test
    fun theMachineIsDescribed() {
        assertTrue(shells.available)
        assertEquals(home.absolutePath, shells.machine.home)
        assertEquals("/bin/sh", shells.machine.shell)
    }
}
