package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.apiserver.ApiServerApproval
import dev.hermeskotlin.core.apiserver.ApiServerChatState
import dev.hermeskotlin.core.apiserver.ApiServerEntry
import dev.hermeskotlin.core.apiserver.ApiServerJob
import dev.hermeskotlin.core.apiserver.ApiServerJobAction
import dev.hermeskotlin.core.apiserver.ApiServerLine
import dev.hermeskotlin.core.apiserver.ApiServerProbe
import dev.hermeskotlin.core.apiserver.ApiServerSession
import dev.hermeskotlin.core.apiserver.ApiServerTransport
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.ui.connect.AccessTokenProblem
import dev.hermeskotlin.ui.connect.ConnectPangolinRow
import dev.hermeskotlin.ui.connect.LunaOnboardingGroup
import dev.hermeskotlin.ui.connect.PangolinToken
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Pictures of endpoints4's pages and cards, in Night and Dawn, at phone width and on the 340x350 cover screen. */
class ApiServerSnapshotsTest {

    private fun both(name: String, height: Int = 800, cover: Boolean = true, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(magpieSnapshot("ep4-$name-$mode", 412, height, dark) { content() }.exists())
            if (cover) assertTrue(magpieSnapshot("ep4-$name-$mode-cover", 340, 350, dark) { content() }.exists())
        }
    }

    private val ok = ApiServerProbe.Ok("0.50.0", "hermes-agent", setOf("run_submission", "run_events_sse"), audio = false)

    private object NoActions : ApiServerPageActions {
        override fun back() = Unit
        override fun retry() = Unit
        override fun remove() = Unit
        override fun send() = Unit
        override fun stop() = Unit
        override fun answer(choice: String) = Unit
        override fun newChat() = Unit
        override fun dismissError() = Unit
        override fun loadSessions() = Unit
        override fun openSession(session: ApiServerSession) = Unit
        override fun loadJobs() = Unit
        override fun jobAction(job: ApiServerJob, action: ApiServerJobAction) = Unit
    }

    private fun ui(
        chat: ApiServerChatState = ApiServerChatState(),
        probe: ApiServerLoad<ApiServerProbe> = ApiServerLoad.Ready(ok),
        sessions: ApiServerLoad<List<ApiServerSession>> = ApiServerLoad.Loading,
        jobs: ApiServerLoad<List<ApiServerJob>> = ApiServerLoad.Loading,
    ) = ApiServerPageUi(
        title = "Lab server",
        address = "api.fixture.example:8642",
        probe = probe,
        transport = ApiServerTransport.Runs,
        chat = chat,
        composer = TextFieldState(),
        sessions = sessions,
        jobs = jobs,
    )

    private val conversation = ApiServerChatState(
        lines = listOf(
            ApiServerLine(1, ApiServerLine.Role.User, "What's taking space in the build folder?"),
            ApiServerLine(
                2, ApiServerLine.Role.Assistant,
                "The **build** folder holds 2.1 GB:\n\n- `outputs/` 1.4 GB\n- `intermediates/` 0.7 GB\n\nI can clear it if you like.",
                tools = listOf("terminal", "read_file"),
            ),
            ApiServerLine(3, ApiServerLine.Role.User, "Yes, clear it."),
            ApiServerLine(4, ApiServerLine.Role.Assistant, "", streaming = true, tools = listOf("terminal")),
        ),
        busy = true,
        approval = ApiServerApproval("run_1", "req_1", "rm -rf build/", "Delete the build folder", listOf("once", "session", "always", "deny")),
        sessionId = "sess_1",
    )

    @Test
    fun chat() {
        both("chat", 900) { ApiServerPageView(ui(conversation), NoActions, ApiServerTab.Chat, {}) }
        both("chat-empty", 700) { ApiServerPageView(ui(), NoActions, ApiServerTab.Chat, {}) }
        both("chat-thinking", 700, cover = false) {
            ApiServerPageView(
                ui(ApiServerChatState(lines = conversation.lines.take(1) + ApiServerLine(9, ApiServerLine.Role.Assistant, "", streaming = true), busy = true, thinking = "Looking")),
                NoActions, ApiServerTab.Chat, {},
            )
        }
        both("chat-error", 700, cover = false) {
            ApiServerPageView(
                ui(ApiServerChatState(lines = conversation.lines.take(2), error = "Too many concurrent runs")),
                NoActions, ApiServerTab.Chat, {},
            )
        }
    }

    @Test
    fun lists() {
        val now = kotlin.time.Clock.System.now().epochSeconds.toDouble()
        val sessions = listOf(
            ApiServerSession("s1", "Fixture build cleanup", "The build folder holds 2.1 GB", now - 2 * 3600, 6),
            ApiServerSession("s2", null, "Plan the week for the made-up team", now - 26 * 3600, 12),
            ApiServerSession("s3", "Morning brief", null, now - 5 * 86400, 2),
        )
        both("chats", 700) { ApiServerPageView(ui(sessions = ApiServerLoad.Ready(sessions)), NoActions, ApiServerTab.Chats, {}) }
        val jobs = listOf(
            ApiServerJob("j1", "Morning brief", "every day at 08:00", true, "scheduled", "2026-12-19T08:00:00+00:00", null, "ok"),
            ApiServerJob("j2", "Fixture backup check", "every 6h", false, "paused", null, null, null),
        )
        both("jobs", 700) { ApiServerPageView(ui(jobs = ApiServerLoad.Ready(jobs)), NoActions, ApiServerTab.Jobs, {}) }
        both("jobs-empty", 500, cover = false) { ApiServerPageView(ui(jobs = ApiServerLoad.Ready(emptyList())), NoActions, ApiServerTab.Jobs, {}) }
    }

    @Test
    fun aboutAndProblems() {
        both("about", 900) { ApiServerPageView(ui(), NoActions, ApiServerTab.About, {}) }
        both("bad-key", 600) { ApiServerPageView(ui(probe = ApiServerLoad.Ready(ApiServerProbe.BadKey)), NoActions, ApiServerTab.Chat, {}) }
    }

    @Test
    fun connectCard() {
        val entries = listOf(ApiServerEntry("e1", "http://api.fixture.example:8642", "Lab server"))
        val card = @Composable {
            ApiServerConnectView(
                entries, TextFieldState("api.fixture.example"), TextFieldState("fixture-key"), TextFieldState(),
                checking = false, problem = ApiServerFormProblem.Probe(ApiServerProbe.BadKey),
                onAdd = {}, onOpen = {}, formOpenAtFirst = true,
            )
        }
        both("connect", 900, cover = false) { Box(Modifier.padding(12.dp)) { card() } }
        // The cover screen as the connect page has it: the card in the page's scrolling column, scrolled to the form.
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(
                magpieSnapshot("ep4-connect-$mode-cover", 340, 350, dark) {
                    val scrolled = with(LocalDensity.current) { 130.dp.roundToPx() }
                    Column(Modifier.verticalScroll(rememberScrollState(scrolled)).padding(12.dp)) { card() }
                }.exists(),
            )
        }
        both("connect-closed", 400, cover = false) {
            Box(Modifier.padding(12.dp)) {
                ApiServerConnectView(emptyList(), TextFieldState(), TextFieldState(), TextFieldState(), false, null, {}, {})
            }
        }
    }

    @Test
    fun pangolinRow() {
        val url = GatewayUrl.parse("https://gw.fixture.example")
        both("pangolin", 760) {
            Box(Modifier.padding(12.dp)) {
                LunaOnboardingGroup("Help") {
                    ConnectPangolinRow(
                        PangolinToken(TextFieldState("p-id"), TextFieldState(), saved = true, onForget = {}),
                        ProbeResult.PangolinAccessBlocked(url, 401), AccessTokenProblem.HalfFilled, onTest = {},
                    )
                }
            }
        }
    }
}
