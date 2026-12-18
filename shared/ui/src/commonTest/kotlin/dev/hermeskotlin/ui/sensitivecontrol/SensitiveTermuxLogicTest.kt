package dev.hermeskotlin.ui.sensitivecontrol

import dev.hermeskotlin.core.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SensitiveTermuxLogicTest {
    @Test
    fun runInTermuxStartsOff() {
        assertFalse(AppSettings().sensitiveControl.termux)
    }

    // Termux.

    @Test
    fun onlyShellAndPythonBlocksRunInTermux() {
        assertEquals(SensitiveTermuxShell.Bash, sensitiveTermuxShell(null))
        assertEquals(SensitiveTermuxShell.Bash, sensitiveTermuxShell("Bash"))
        assertEquals(SensitiveTermuxShell.Bash, sensitiveTermuxShell("sh"))
        assertEquals(SensitiveTermuxShell.Python, sensitiveTermuxShell("python3"))
        assertNull(sensitiveTermuxShell("kotlin"))
        assertNull(sensitiveTermuxShell("json"))
        assertNull(sensitiveTermuxCommand("{}", "json"))
        assertNull(sensitiveTermuxCommand("  \n", "bash"))
    }

    @Test
    fun aBlockRunsExactlyAsWrittenWithBashOrPython() {
        val bash = assertNotNull(sensitiveTermuxCommand("ls -la ~\necho 'done'\n", "bash"))
        assertEquals("/data/data/com.termux/files/usr/bin/bash", bash.path)
        assertEquals(listOf("-c", "ls -la ~\necho 'done'"), bash.arguments)
        assertEquals("ls -la ~\necho 'done'", bash.code)
        val python = assertNotNull(sensitiveTermuxCommand("print(1)", "py"))
        assertEquals("/data/data/com.termux/files/usr/bin/python3", python.path)
        assertEquals(listOf("-c", "print(1)"), python.arguments)
    }

    @Test
    fun aConsoleTranscriptRunsOnlyItsPromptedLines() {
        val run = assertNotNull(sensitiveTermuxCommand("$ uname -a\nLinux localhost 5.10\n$ whoami\nu0_a123", "console"))
        assertEquals("uname -a\nwhoami", run.code)
        // A console block without prompts is its commands as they stand.
        assertEquals("pwd", assertNotNull(sensitiveTermuxCommand("pwd", "console")).code)
    }

    @Test
    fun termuxsContractIsThePublishedOne() {
        assertEquals("com.termux.RUN_COMMAND", SensitiveTermuxContract.ACTION)
        assertEquals("com.termux.app.RunCommandService", SensitiveTermuxContract.SERVICE)
        assertEquals("com.termux.permission.RUN_COMMAND", SensitiveTermuxContract.PERMISSION)
        assertEquals("com.termux.RUN_COMMAND_PATH", SensitiveTermuxContract.EXTRA_COMMAND_PATH)
        assertEquals("com.termux.RUN_COMMAND_ARGUMENTS", SensitiveTermuxContract.EXTRA_ARGUMENTS)
        assertEquals("com.termux.RUN_COMMAND_SESSION_ACTION", SensitiveTermuxContract.EXTRA_SESSION_ACTION)
        assertEquals("0", SensitiveTermuxContract.SESSION_ACTION_SWITCH_AND_OPEN)
    }
}
