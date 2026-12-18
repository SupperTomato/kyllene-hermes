package dev.hermeskotlin.ui.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.kanban4.Kanban4Api
import dev.hermeskotlin.core.kanban4.Kanban4Event
import dev.hermeskotlin.core.kanban4.Kanban4EventBatch
import dev.hermeskotlin.core.kanban4.Kanban4Events
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The native board's view model against a fake kanban plugin: changes show at once and go back when refused. */
@OptIn(ExperimentalCoroutinesApi::class)
class Kanban4BoardViewModelTest {
    private val gw = GatewayUrl.parse("https://fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private class Gateway {
        var status = "todo"
        var refuse = false
        val boardReads = MutableStateFlow(0)
        val patches = mutableListOf<String>()
        var hold: CompletableDeferred<Unit>? = null
    }

    private fun api(g: Gateway) = Kanban4Api(createHttpClient(MockEngine { req ->
        when (req.url.encodedPath.substringAfter("/api/plugins/kanban/")) {
            "boards" -> respond("""{"boards":[{"slug":"default","name":"Default","is_current":true,"total":1}],"current":"default"}""", HttpStatusCode.OK, json)
            "board" -> {
                val read = ++g.boardReads.value
                respond(
                    """{"columns":[{"name":"${g.status}","tasks":[{"id":"t_1","title":"Plan","status":"${g.status}"}]}],"assignees":["alpha"],"latest_event_id":$read,"now":100}""",
                    HttpStatusCode.OK, json,
                )
            }
            "tasks/t_1" -> if (req.method == HttpMethod.Patch) {
                g.hold?.await()
                val sent = req.body.toByteArray().decodeToString()
                g.patches += sent
                if (g.refuse) {
                    respond("""{"detail":"Cannot move"}""", HttpStatusCode.Conflict, json)
                } else {
                    if ("status" in sent) g.status = "ready"
                    respond("""{"task":{}}""", HttpStatusCode.OK, json)
                }
            } else {
                respond("""{"task":{"id":"t_1","title":"Plan","status":"${g.status}"}}""", HttpStatusCode.OK, json)
            }
            else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
        }
    }))

    @Test
    fun aMoveShowsAtOnceAndStaysWhenTheGatewayTakesIt() = runTest {
        val g = Gateway()
        val model = Kanban4BoardViewModel(api(g), null, null)
        model.bind(gw, null)
        model.state.first { it.view != null }
        g.hold = CompletableDeferred()

        model.move("t_1", "ready")
        // Before the gateway answers, the card is already in Ready.
        assertEquals("ready", model.state.value.view!!.task("t_1")!!.status)
        g.hold!!.complete(Unit)
        // The read after the change has landed: nothing is left running when the test ends.
        model.state.first { (it.view?.latestEventId ?: 0) >= 2 }
        assertEquals("ready", model.state.value.view!!.task("t_1")!!.status)
        assertEquals(1, g.patches.size)
        assertTrue("ready" in g.patches.single())
    }

    @Test
    fun aRefusedMoveGoesBackAndSaysWhy() = runTest {
        val g = Gateway().apply { refuse = true }
        val model = Kanban4BoardViewModel(api(g), null, null)
        model.bind(gw, null)
        model.state.first { it.view != null }

        model.move("t_1", "ready")
        model.notice.first { it != null }
        assertEquals("todo", model.state.value.view!!.task("t_1")!!.status)
        assertTrue(model.notice.value!!.error)
    }

    @Test
    fun anAssignmentShowsAtOnce() = runTest {
        val g = Gateway()
        val model = Kanban4BoardViewModel(api(g), null, null)
        model.bind(gw, null)
        model.state.first { it.view != null }
        g.hold = CompletableDeferred()
        model.assign("t_1", "alpha")
        assertEquals("alpha", model.state.value.view!!.task("t_1")!!.assignee)
        g.hold!!.complete(Unit)
        // Wait for the read after the change, so no work outlives the test (it would reach Dispatchers.Main after resetMain).
        model.state.first { (it.view?.latestEventId ?: 0) >= 2 }
    }

    @Test
    fun theLiveTailReadsTheBoardAgain() = runTest {
        val g = Gateway()
        val sinces = mutableListOf<Long?>()
        val events = Kanban4Events { _, _, _, since ->
            sinces += since
            // One batch, then the socket stays open until the page closes (no reconnect loop in the test).
            flow {
                emit(Kanban4EventBatch(listOf(Kanban4Event(id = 6, taskId = "t_1", kind = "moved")), cursor = 6))
                awaitCancellation()
            }
        }
        val model = Kanban4BoardViewModel(api(g), events, null)
        model.bind(gw, null)
        model.state.first { it.view != null }
        val job = launch { model.follow() }
        // An event read the board again (its answer landed), from the cursor the board gave.
        model.state.first { (it.view?.latestEventId ?: 0) >= 2 }
        assertEquals(1L, sinces.first())
        job.cancel()
    }
}
