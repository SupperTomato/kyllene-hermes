package dev.hermeskotlin.core.botscreen

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.event
import dev.hermeskotlin.core.rpc.param
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A bot's screen and the app's hold on it, against a fake gateway (after Giton22/kyllene PR #319's tests, MIT): a
 * dropped link is no crash, a failed opening offers another try, an answer for a pane that's gone opens nothing, the
 * lease is recognised by the viewer hash, events are matched by the profile's key, and leaving hands the screen back.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BotScreenSessionTest {
    private val status = """{"profile":"scribe","supported":true,"installed":true,"running":true,"geometry":"1440x900","lease":{"holder":"agent","epoch":3},"profile_key":"/srv/hermes/profiles/scribe"}"""
    private val observe = """{"ticket":"T","path":"/api/display/ws","viewer_id":"V1","profile":"scribe","supported":true,"installed":true,"running":true,"lease":{"holder":"agent","epoch":3},"profile_key":"/srv/hermes/profiles/scribe"}"""
    private val lease = """{"lease":{"holder":"human","viewer_hash":"${botScreenViewerHash("V1")}","epoch":4}}"""
    private val released = """{"lease":{"holder":"agent","epoch":5}}"""

    private class Answers(
        var status: String?,
        var observe: String? = null,
        var acquire: String? = null,
        var release: String? = null,
        var start: String? = null,
    )

    private suspend fun gateway(scope: CoroutineScope, answers: Answers): FakeGateway {
        val gateway = FakeGateway(scope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "display.status" -> answers.status
                "display.observe" -> answers.observe
                "display.lease.acquire" -> answers.acquire
                "display.lease.release" -> answers.release
                "display.start" -> answers.start
                else -> "{}"
            }
        }
        gateway.start()
        return gateway
    }

    private suspend fun working(scope: CoroutineScope) = gateway(scope, Answers(status, observe, lease, released, status))

    private fun session(gateway: FakeGateway, scope: CoroutineScope, profile: String? = "scribe") =
        BotScreenSession(profile, gateway.connection, scope)

    private suspend fun drop(gateway: FakeGateway) {
        gateway.socket.serverClose(1006)
        gateway.connection.state.first { it !is ConnectionState.Connected }
    }

    @Test
    fun watchingNeedsATapNothingOpensByItself() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.refresh()
        runCurrent()

        assertEquals("1440x900", session.state.value.status?.geometry)
        assertNull(session.state.value.streamUrl)
        assertEquals(emptyList(), gateway.sent("display.observe"))
        assertEquals("scribe", gateway.sent("display.status").first().param("profile"))
    }

    @Test
    fun theTicketGoesIntoTheStreamAddressAndTheViewerIdIsKept() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)

        session.open()
        runCurrent()

        assertEquals("wss://hermes.example.ts.net/api/display/ws?display_ticket=T", session.state.value.streamUrl)
        assertEquals("V1", session.state.value.viewerId)
        assertEquals(BotScreenStage.Opening, session.state.value.stage)
    }

    @Test
    fun theLaunchProfileSendsNoProfile() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope, profile = null)

        session.refresh()

        assertNull(gateway.sent("display.status").first().param("profile"))
    }

    @Test
    fun aReopenKeepsTheSameViewerSoAHeldLeaseIsFoundAgain() = runTest {
        val answers = Answers(status, observe, lease, released, status)
        val gateway = gateway(backgroundScope, answers)
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()
        assertTrue(session.takeOver())

        // The stream dropped; the gateway still holds the screen for this viewer.
        answers.observe = observe.replace(""""lease":{"holder":"agent","epoch":3}""", """"lease":{"holder":"human","viewer_hash":"${botScreenViewerHash("V1")}","epoch":4}""")
        session.viewerFailed("closed")
        session.open()
        runCurrent()

        assertEquals("V1", gateway.sent("display.observe").last().param("viewer_id"))
        assertTrue(session.state.value.holding)
    }

    @Test
    fun takingOverIsOursOnlyWhenTheLeaseNamesOurViewer() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()

        assertTrue(session.takeOver())
        assertTrue(session.state.value.holding)
        assertEquals("V1", gateway.sent("display.lease.acquire").single().param("viewer_id"))

        val other = gateway(backgroundScope, Answers(status, observe, """{"lease":{"holder":"human","viewer_hash":"0123456789ab","epoch":4}}"""))
        val theirs = session(other, backgroundScope)
        theirs.open()
        runCurrent()
        theirs.takeOver()
        assertFalse(theirs.state.value.holding)
    }

    @Test
    fun takingOverBeforeTheScreenIsOpenAsksNothing() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)

        assertFalse(session.takeOver())

        assertEquals(BotScreenProblem.Kind.NotOpen, session.state.value.problem?.kind)
        assertEquals(emptyList(), gateway.sent("display.lease.acquire"))
    }

    @Test
    fun aRefusedHandBackKeepsTheLeaseAndSaysSo() = runTest {
        val gateway = gateway(backgroundScope, Answers(status, observe, lease, release = "{}"))
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()
        session.takeOver()

        assertFalse(session.handBack())

        assertTrue(session.state.value.holding)
        assertEquals(BotScreenProblem.Kind.Refused, session.state.value.problem?.kind)
    }

    @Test
    fun handingBackGivesTheScreenToTheBot() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()
        session.takeOver()

        assertTrue(session.handBack())

        assertFalse(session.state.value.holding)
        assertEquals(DisplayLease.AGENT, session.state.value.lease?.holder)
    }

    @Test
    fun leavingWhileInControlHandsTheScreenBack() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()
        session.takeOver()

        session.leave()

        assertEquals("V1", gateway.sent("display.lease.release").single().param("viewer_id"))
        assertNull(session.state.value.streamUrl)
        assertEquals(BotScreenStage.Idle, session.state.value.stage)
    }

    @Test
    fun leavingWhileWatchingAsksNothing() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()

        session.leave()

        assertEquals(emptyList(), gateway.sent("display.lease.release"))
    }

    @Test
    fun aDroppedLinkIsNoCrashAndTheLastAnswerStands() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.refresh()
        drop(gateway)

        session.refresh()
        assertFalse(session.takeOver())
        assertFalse(session.handBack())

        assertEquals("1440x900", session.state.value.status?.geometry)
        assertNotNull(session.state.value.problem)
    }

    @Test
    fun aRefusalIsTheGatewaysOwnWords() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false).also {
            it.answer = { call -> call.error(5300, "a human holds this screen") }
            it.start()
        }
        val session = session(gateway, backgroundScope)

        session.refresh()

        assertEquals(BotScreenProblem(BotScreenProblem.Kind.Gateway, "a human holds this screen"), session.state.value.problem)
    }

    @Test
    fun aGatewayWithoutTheScreenIsUnsupported() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false).also {
            it.answer = { call -> call.error(-32601, "method not found") }
            it.start()
        }
        val session = session(gateway, backgroundScope)

        session.refresh()

        assertFalse(session.state.value.supported)
    }

    @Test
    fun anOpeningThatFailsOffersAnotherTry() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false).also {
            it.answer = { call -> if (call.method == "display.observe") call.error(5300, "not running") else "{}" }
            it.start()
        }
        val session = session(gateway, backgroundScope)

        session.open()
        runCurrent()

        assertEquals(BotScreenStage.Failed, session.state.value.stage)
        assertEquals("not running", session.state.value.problem?.detail)
    }

    @Test
    fun theViewersWordsMoveTheStage() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()

        session.viewerConnected()
        assertEquals(BotScreenStage.Connected, session.state.value.stage)

        session.viewerFailed("refused")
        assertEquals(BotScreenStage.Failed, session.state.value.stage)
        assertNull(session.state.value.streamUrl)
        assertEquals(BotScreenProblem(BotScreenProblem.Kind.ViewerFailed, "refused"), session.state.value.problem)

        session.refresh()
        assertEquals(BotScreenStage.Failed, session.state.value.stage)
    }

    @Test
    fun anAnswerThatArrivesAfterThePaneClosedOpensNothing() = runTest {
        val gateway = gateway(backgroundScope, Answers(status, observe = null))
        val session = session(gateway, backgroundScope)
        session.open()
        runCurrent()
        val id = gateway.sent("display.observe").last()["id"]

        session.close()
        gateway.socket.push("""{"jsonrpc":"2.0","id":$id,"result":$observe}""")
        runCurrent()

        assertNull(session.state.value.streamUrl)
        assertEquals(BotScreenStage.Idle, session.state.value.stage)
    }

    @Test
    fun aStartThatArrivesAfterThePaneClosedOpensNothing() = runTest {
        val gateway = gateway(backgroundScope, Answers(status, observe, start = null))
        val session = session(gateway, backgroundScope)
        val starting = launch { session.start() }
        runCurrent()
        val id = gateway.sent("display.start").last()["id"]

        session.close()
        gateway.socket.push("""{"jsonrpc":"2.0","id":$id,"result":$status}""")
        runCurrent()
        starting.join()

        assertNull(session.state.value.streamUrl)
        assertEquals(emptyList(), gateway.sent("display.observe"))
    }

    @Test
    fun startingOpensTheScreen() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)

        session.start()
        runCurrent()

        assertNotNull(session.state.value.streamUrl)
        assertEquals(1, gateway.sent("display.observe").size)
    }

    @Test
    fun leaseEventsForThisProfilesKeyChangeTheHolderAndOthersDont() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.refresh()
        runCurrent()

        gateway.socket.push(event("display.lease", payload = """{"profile_key":"/srv/hermes/profiles/other","lease":{"holder":"human","epoch":9}}"""))
        runCurrent()
        assertEquals(DisplayLease.AGENT, session.state.value.lease?.holder)

        gateway.socket.push(event("display.lease", payload = """{"profile_key":"/srv/hermes/profiles/scribe","lease":{"holder":"human","viewer_hash":"0123456789ab","epoch":9}}"""))
        runCurrent()
        assertEquals(DisplayLease.HUMAN, session.state.value.lease?.holder)
        assertFalse(session.state.value.holding)
    }

    @Test
    fun aSessionThatWasPutAwayListensNoMore() = runTest {
        val gateway = working(backgroundScope)
        val session = session(gateway, backgroundScope)
        session.refresh()
        runCurrent()

        session.dispose()
        gateway.socket.push(event("display.status", payload = """{"profile_key":"/srv/hermes/profiles/scribe","running":false,"supported":true,"installed":true}"""))
        runCurrent()

        assertTrue(session.state.value.status?.running == true)
    }

    @Test
    fun theViewerHashIsTheGatewaysOwn() {
        // hashlib.sha256(b"V1").hexdigest()[:12], as the gateway's lease.public_view computes it.
        assertEquals("dae96fc0046a", botScreenViewerHash("V1"))
        assertTrue(holdsTheScreen(DisplayLease(DisplayLease.HUMAN, botScreenViewerHash("V1")), "V1"))
        assertFalse(holdsTheScreen(DisplayLease(DisplayLease.HUMAN, botScreenViewerHash("V2")), "V1"))
        assertFalse(holdsTheScreen(DisplayLease(DisplayLease.AGENT), "V1"))
        assertFalse(holdsTheScreen(DisplayLease(DisplayLease.HUMAN, "x"), null))
    }
}
