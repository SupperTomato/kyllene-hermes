package dev.hermeskotlin.core.terminal

import dev.hermeskotlin.core.gateway.GatewayUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TmuxSessionsTest {
    private val url = GatewayUrl.parse("http://gateway.test:9119")

    @Test
    fun parsesTheSessionList() {
        val sessions = Tmux.parseList("1|2|1700000000|herald-1\n0|1|1700000100|odd|name\n\nnot a session\n")
        assertEquals(
            listOf(TmuxSession("herald-1", 2, 1, 1_700_000_000), TmuxSession("odd|name", 1, 0, 1_700_000_100)),
            sessions,
        )
        assertTrue(Tmux.parseList("").isEmpty())
    }

    @Test
    fun namesAndQuoting() {
        assertEquals("build_2", Tmux.cleanName("  build_2 "))
        assertNull(Tmux.cleanName("a.b"))
        assertNull(Tmux.cleanName("kettő"))
        assertNull(Tmux.cleanName("-x"))
        assertNull(Tmux.cleanName("x".repeat(33)))
        assertEquals("herald-3", Tmux.nextName(listOf("herald-1", "herald-2", "other")))
        assertEquals("'it'\\''s'", Tmux.quote("it's"))
        assertEquals(" exec tmux -u new-session -A -s 'herald-1' \\; set-option mouse on\r", Tmux.attachInput("herald-1"))
        assertEquals("tmux -u rename-session -t '=a' 'b'", Tmux.renameCommand("a", "b"))
        assertEquals("tmux -u kill-session -t '=a'", Tmux.killCommand("a"))
    }

    @Test
    fun theScriptsOutputIsToldFromTheEcho() {
        val typed = Tmux.scriptInput("tmux ls")
        // The echo of the typed line never spells a marker joined up.
        assertNull(Tmux.parseScript("user@host:~$ $typed"))
        val transcript = "user@host:~$ $typed\r\n\u001b[0mKYTMUX_BEGIN\r\nline one\r\nline two\r\nKYTMUX_END:0\r\n"
        assertEquals("line one\nline two" to 0, Tmux.parseScript(transcript))
        assertEquals("" to 1, Tmux.parseScript("KYTMUX_BEGIN\nKYTMUX_END:1\n"))
        assertEquals("ab", Tmux.stripAnsi("\u001b[31ma\u001b]0;t\u0007b"))
    }

    @Test
    fun runsACommandInAThrowawayShell() = runTest {
        val fake = FakeTerminalGateway()
        val socket = FakeTerminalSocket().also { fake.sockets += it }
        val runner = TmuxRunner(fake.gateway)
        val result = async { runner.list(url, null) }
        runCurrent()
        socket.text(TerminalGateway.META_PREFIX + """{"terminalId":"t1"}""")
        runCurrent()
        val typed = socket.sent.last()
        assertEquals(Tmux.scriptInput(Tmux.LIST_COMMAND), typed)
        socket.output("$ $typed\r\nKYTMUX_BEGIN\r\n1|1|1|herald-1\r\nKYTMUX_END:0\r\n")
        runCurrent()
        socket.end(4410, "Process exited")
        runCurrent()
        assertEquals(listOf(TmuxSession("herald-1", 1, 1, 1)), result.await().getOrThrow())
        assertTrue(socket.closed)
        // It finished, so no extra dial to end the shell.
        assertEquals(1, fake.dials.size)
        assertEquals(TerminalKind.HostShell, fake.dials.single().kind)
    }

    @Test
    fun aFailingCommandAndATimeout() = runTest {
        val fake = FakeTerminalGateway()
        val socket = FakeTerminalSocket().also { fake.sockets += it }
        val runner = TmuxRunner(fake.gateway, timeoutMillis = 5_000)
        val kill = async { runner.kill(url, null, "gone") }
        runCurrent()
        socket.text(TerminalGateway.META_PREFIX + """{"terminalId":"t2"}""")
        socket.output("KYTMUX_BEGIN\ncan't find session: gone\nKYTMUX_END:1\n")
        runCurrent()
        val failure = kill.await().exceptionOrNull()
        assertIs<TmuxFailure>(failure)
        assertEquals("can't find session: gone", failure.detail)

        val slow = FakeTerminalSocket().also { fake.sockets += it }
        val closer = FakeTerminalSocket().also { it.end(1000); fake.sockets += it }
        val list = async { runner.list(url, null) }
        runCurrent()
        slow.text(TerminalGateway.META_PREFIX + """{"terminalId":"t3"}""")
        runCurrent()
        advanceTimeBy(6_000)
        runCurrent()
        val timedOut = list.await().exceptionOrNull()
        assertIs<TmuxFailure>(timedOut)
        assertNull(timedOut.problem)
        // A shell that never finished is ended on the gateway.
        assertTrue(fake.dials.last().closeShell)
        assertEquals("t3", fake.dials.last().attach)
        assertFalse(closer.sent.isNotEmpty())
    }

    @Test
    fun aRefusedShell() = runTest {
        val fake = FakeTerminalGateway(refuse = TerminalRefusedException(TerminalRefusal.Forbidden))
        val result = TmuxRunner(fake.gateway).list(url, "work")
        assertEquals(TerminalProblem.Forbidden, (result.exceptionOrNull() as TmuxFailure).problem)
        assertEquals("work", fake.dials.single().profile)
    }
}
