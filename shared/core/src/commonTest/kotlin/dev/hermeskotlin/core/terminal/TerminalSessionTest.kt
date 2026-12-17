package dev.hermeskotlin.core.terminal

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.rpc.TransportClosedException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An in-process terminal socket: the test plays the gateway's side. The sessions run in `backgroundScope`, which
 * `advanceUntilIdle` doesn't wait for, so the tests step with `runCurrent` and `advanceTimeBy`.
 */
internal class FakeTerminalSocket : TerminalSocket {
    private val frames = Channel<TerminalFrame>(Channel.UNLIMITED)
    private var endCode: Short? = null
    private var endReason: String? = null
    val sent = mutableListOf<String>()
    var closed = false

    override val incoming: Flow<TerminalFrame> = flow {
        for (frame in frames) emit(frame)
        throw TransportClosedException(endCode, endReason)
    }

    fun output(text: String) = frames.trySend(TerminalFrame.Binary(text.encodeToByteArray()))
    fun text(text: String) = frames.trySend(TerminalFrame.Text(text))

    /** The gateway closes the socket with [code] (null: the connection dropped). */
    fun end(code: Short?, reason: String? = null) {
        endCode = code
        endReason = reason
        frames.close()
    }

    override suspend fun send(text: String) {
        sent += text
    }

    override suspend fun close(code: Short, reason: String) {
        closed = true
        frames.close()
    }
}

/** A gateway whose dials hand out [sockets] in order (a fresh one when they run out), recording each dial. */
internal class FakeTerminalGateway(
    private val ticket: ApiResult<String> = ApiResult.Success("ticket"),
    private val refuse: TerminalRefusedException? = null,
) {
    val dials = mutableListOf<TerminalDial>()
    val sockets = ArrayDeque<FakeTerminalSocket>()
    val opened = mutableListOf<FakeTerminalSocket>()
    var tickets = 0

    val gateway = TerminalGateway(
        mintTicket = { _, _ -> tickets++; ticket },
        dial = { _, how, _ ->
            dials += how
            refuse?.let { throw it }
            (sockets.removeFirstOrNull() ?: FakeTerminalSocket()).also { opened += it }
        },
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalSessionTest {
    private val url = GatewayUrl.parse("http://gateway.test:9119")

    private fun TestScope.session(fake: FakeTerminalGateway, kind: TerminalKind = TerminalKind.HostShell, start: String? = null, resume: String? = null) =
        TerminalSession(kind, url, "work", fake.gateway, backgroundScope, resume = resume, startInput = start, cols = 20, rows = 5)

    @Test
    fun nothingConnectsUntilStarted() = runTest {
        val fake = FakeTerminalGateway()
        val s = session(fake)
        runCurrent()
        assertEquals(0, fake.tickets)
        assertEquals(TerminalSessionState.Phase.Idle, s.state.value.phase)
    }

    @Test
    fun opensSizedFeedsOutputAndSendsKeys() = runTest {
        val fake = FakeTerminalGateway()
        val socket = FakeTerminalSocket().also { fake.sockets += it }
        val s = session(fake)
        s.start()
        runCurrent()
        assertEquals(TerminalSessionState.Phase.Open, s.state.value.phase)
        assertEquals(TerminalDial(TerminalKind.HostShell, 20, 5, "work"), fake.dials.single())
        assertEquals(listOf("\u001b[RESIZE:20;5]"), socket.sent)
        socket.text(TerminalGateway.META_PREFIX + """{"shell":"bash","terminalId":"abc","cwd":"/","reconnected":false}""")
        socket.output("hi \u001b[1mthere")
        runCurrent()
        assertEquals("abc", s.state.value.terminalId)
        assertEquals("bash", s.state.value.shell)
        assertEquals("hi there", s.emulator.screenText()[0])
        s.send("ls\r")
        s.resize(30, 6)
        runCurrent()
        assertEquals(listOf("\u001b[RESIZE:20;5]", "ls\r", "\u001b[RESIZE:30;6]"), socket.sent)
        // The emulator's answers go back to the program.
        socket.output("\u001b[6n")
        runCurrent()
        assertEquals("\u001b[1;9R", socket.sent.last())
    }

    @Test
    fun aDropAttachesToTheSameShellOnACleanScreen() = runTest {
        val fake = FakeTerminalGateway()
        val first = FakeTerminalSocket().also { fake.sockets += it }
        val second = FakeTerminalSocket().also { fake.sockets += it }
        val s = session(fake, start = " exec tmux\r")
        s.start()
        runCurrent()
        first.text(TerminalGateway.META_PREFIX + """{"terminalId":"shell-1"}""")
        first.output("old output")
        runCurrent()
        assertEquals(listOf("\u001b[RESIZE:20;5]", " exec tmux\r"), first.sent)
        first.end(null)
        runCurrent()
        assertEquals(TerminalSessionState.Phase.Reconnecting, s.state.value.phase)
        // Input while it isn't open is dropped.
        s.send("lost")
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(TerminalSessionState.Phase.Open, s.state.value.phase)
        assertEquals("shell-1", fake.dials.last().attach)
        assertEquals("", s.emulator.screenText()[0])
        // The start input is typed once, not again on the shell it already went to.
        assertEquals(listOf("\u001b[RESIZE:20;5]"), second.sent)
    }

    @Test
    fun anEndedProgramEndsTheTab() = runTest {
        val fake = FakeTerminalGateway()
        val socket = FakeTerminalSocket().also { fake.sockets += it }
        val s = session(fake, kind = TerminalKind.Tui, resume = "chat-1")
        s.start()
        runCurrent()
        assertEquals("chat-1", fake.dials.single().resume)
        assertNull(fake.dials.single().attach)
        socket.end(4410, "Process exited")
        runCurrent()
        assertEquals(TerminalSessionState.Phase.Ended, s.state.value.phase)
        assertEquals(TerminalProblem.Exited, s.state.value.problem)
        assertEquals(1, fake.dials.size)
    }

    @Test
    fun refusalsEndWithTheirReason() = runTest {
        val fake = FakeTerminalGateway(refuse = TerminalRefusedException(TerminalRefusal.NotSupported))
        val s = session(fake)
        s.start()
        runCurrent()
        assertEquals(TerminalProblem.NotSupported, s.state.value.problem)
        val expired = FakeTerminalGateway(ticket = ApiResult.SessionExpired)
        val e = session(expired)
        e.start()
        runCurrent()
        assertEquals(TerminalProblem.SignIn, e.state.value.problem)
        assertTrue(expired.dials.isEmpty())
    }

    @Test
    fun closingEndsTheShellOnTheGateway() = runTest {
        val fake = FakeTerminalGateway()
        val socket = FakeTerminalSocket().also { fake.sockets += it }
        val closer = FakeTerminalSocket().also { fake.sockets += it }
        val s = session(fake)
        s.start()
        runCurrent()
        socket.text(TerminalGateway.META_PREFIX + """{"terminalId":"shell-9"}""")
        runCurrent()
        closer.end(1000)
        s.close()
        runCurrent()
        assertTrue(socket.closed)
        val last = fake.dials.last()
        assertEquals("shell-9", last.attach)
        assertTrue(last.closeShell)
        assertEquals(TerminalSessionState.Phase.Ended, s.state.value.phase)
        assertEquals(2, fake.dials.size)
    }

    @Test
    fun closeCodesInTheUsersTerms() {
        assertEquals(TerminalProblem.Expired, TerminalSession.closeOutcome(4410, "Terminal or profile expired; open a new terminal"))
        assertEquals(TerminalProblem.Disabled, TerminalSession.closeOutcome(4404, null))
        assertEquals(TerminalProblem.SignIn, TerminalSession.closeOutcome(4401, "Signed out"))
        assertEquals(TerminalProblem.Forbidden, TerminalSession.closeOutcome(4408, null))
        assertEquals(TerminalProblem.TakenOver, TerminalSession.closeOutcome(4409, null))
        assertEquals(TerminalProblem.Capacity, TerminalSession.closeOutcome(1013, "Terminal capacity reached; close a terminal and retry"))
        assertNull(TerminalSession.closeOutcome(1013, "PTY input stalled"))
        assertNull(TerminalSession.closeOutcome(null, null))
        assertNull(TerminalSession.closeOutcome(1001, "Terminal viewer stopped reading; reconnect"))
    }
}
