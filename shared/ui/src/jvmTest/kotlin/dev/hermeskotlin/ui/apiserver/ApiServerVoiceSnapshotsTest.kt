package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.apiserver.ApiServerChatState
import dev.hermeskotlin.core.apiserver.ApiServerJob
import dev.hermeskotlin.core.apiserver.ApiServerJobAction
import dev.hermeskotlin.core.apiserver.ApiServerLine
import dev.hermeskotlin.core.apiserver.ApiServerProbe
import dev.hermeskotlin.core.apiserver.ApiServerSession
import dev.hermeskotlin.core.apiserver.ApiServerTransport
import dev.hermeskotlin.core.apiserver.ApiServerVoiceSupport
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlin.test.Test
import kotlin.test.assertTrue

/** Gateway voice on the API-server page: About's row in each state, Read aloud and the microphone. */
class ApiServerVoiceSnapshotsTest {

    private fun both(name: String, height: Int, cover: Boolean = true, content: @Composable () -> Unit) {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            assertTrue(magpieSnapshot("ep4v-$name-$mode", 412, height, dark) { content() }.exists())
            if (cover) assertTrue(magpieSnapshot("ep4v-$name-$mode-cover", 340, 350, dark) { content() }.exists())
        }
    }

    @Test
    fun aboutRow() {
        both("about", 620) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ApiServerVoiceAbout(ApiServerVoiceSupport.Routes("api/audio", tts = "edge", stt = "local"))
                ApiServerVoiceAbout(ApiServerVoiceSupport.Missing)
                ApiServerVoiceAbout(null)
            }
        }
    }

    private object Slots : ApiServerVoiceSlots {
        @Composable override fun replyActions(reply: String) = ApiServerReadAloudButton(playing = false) {}
        @Composable override fun composerAction() = ApiServerMicButton(listening = false, enabled = true) {}
        @Composable override fun about() = ApiServerVoiceAbout(ApiServerVoiceSupport.Missing)
    }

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

    @Test
    fun chatWithVoice() {
        val chat = ApiServerChatState(
            lines = listOf(
                ApiServerLine(1, ApiServerLine.Role.User, "Is the fixture backup done?"),
                ApiServerLine(2, ApiServerLine.Role.Assistant, "Done: the backup finished at 03:10 and took 4 minutes."),
            ),
        )
        val ui = ApiServerPageUi(
            "Lab server", "api.fixture.example:8642",
            ApiServerLoad.Ready(ApiServerProbe.Ok("0.50.0", "hermes-agent", setOf("run_submission", "run_events_sse"), audio = true)),
            ApiServerTransport.Runs, chat, TextFieldState(), ApiServerLoad.Loading, ApiServerLoad.Loading,
        )
        both("chat", 640) { ApiServerPageView(ui, NoActions, ApiServerTab.Chat, {}, Slots) }
        both("about-page", 900, cover = false) { ApiServerPageView(ui, NoActions, ApiServerTab.About, {}, Slots) }
        both("buttons", 120, cover = false) {
            Row(Modifier.padding(12.dp)) {
                ApiServerReadAloudButton(false) {}
                ApiServerReadAloudButton(true) {}
                ApiServerMicButton(false, true) {}
                ApiServerMicButton(true, true) {}
            }
        }
    }
}
