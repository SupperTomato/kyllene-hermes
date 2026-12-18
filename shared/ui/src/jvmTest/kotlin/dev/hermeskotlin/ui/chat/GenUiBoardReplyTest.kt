package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.plugins.GenUiApi
import dev.hermeskotlin.designsystem.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals

/** Upstream #691's reply tests on Luna's reply: the tag becomes a card, and Read aloud says only the prose. */
@OptIn(ExperimentalTestApi::class)
class GenUiBoardReplyTest {

    private fun files(api: GenUiApi) = WidgetFiles(
        identity = "fixture",
        load = { error("No file preview") },
        download = { error("No file download") },
        genUi = GenUiBoardSource(api, GatewayUrl.parse("https://fixture.example"), "work"),
    )

    @Test
    fun readAloudSpeaksProseWithoutTheRenderedGenUiReference() {
        val requests = AtomicInteger()
        createHttpClient(MockEngine { requests.incrementAndGet(); respond("{\"error\":\"not found\"}", HttpStatusCode.NotFound) }).use { client ->
            runComposeUiTest {
                var read: String? = null
                setContent {
                    HermesTheme(ColorScheme.Dark) {
                        CompositionLocalProvider(LocalDesktopLayout provides true, LocalWidgetFiles provides files(GenUiApi(client))) {
                            Box(Modifier.width(420.dp).testTag("reply")) {
                                AssistantReply(
                                    message = ChatMessage.Assistant(key = "reply", text = "Here is the board.\n\n::blocks{id=\"7f3a09bc\"}"),
                                    onBranch = {},
                                    onRegenerate = {},
                                    last = true,
                                    onReadAloud = { read = it },
                                )
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 5_000) { requests.get() >= 1 }
                onNodeWithText("This GenUI board is unavailable.", substring = true).assertExists()
                onNodeWithText("::blocks", substring = true).assertDoesNotExist()
                onNodeWithContentDescription("More").performClick()
                onNodeWithText("Read aloud").performClick()
                waitForIdle()
                assertEquals("Here is the board.", read)
            }
        }
    }

    @Test
    fun aReplyOfOnlyABoardStillOffersRegenerate() {
        createHttpClient(MockEngine { respond("", HttpStatusCode.NotFound) }).use { client ->
            runComposeUiTest {
                setContent {
                    HermesTheme(ColorScheme.Dark) {
                        CompositionLocalProvider(LocalDesktopLayout provides true, LocalWidgetFiles provides files(GenUiApi(client))) {
                            Box(Modifier.width(420.dp)) {
                                AssistantReply(
                                    message = ChatMessage.Assistant(key = "reply", text = "::blocks{id=\"7f3a09bc\"}"),
                                    onBranch = {},
                                    onRegenerate = {},
                                    last = true,
                                    onReadAloud = {},
                                )
                            }
                        }
                    }
                }
                onNodeWithContentDescription("More").performClick()
                onNodeWithText("Regenerate").assertExists()
                onNodeWithText("Read aloud").assertDoesNotExist()
            }
        }
    }

    @Test
    fun aStreamingReplyHidesTheTagButLoadsNothingUntilItEnds() {
        val requests = AtomicInteger()
        createHttpClient(MockEngine { requests.incrementAndGet(); respond("", HttpStatusCode.NotFound) }).use { client ->
            runComposeUiTest {
                setContent {
                    HermesTheme(ColorScheme.Dark) {
                        CompositionLocalProvider(LocalWidgetFiles provides files(GenUiApi(client))) {
                            Box(Modifier.width(420.dp)) {
                                AssistantReply(
                                    message = ChatMessage.Assistant(key = "reply", text = "Drawing it.\n::blocks{id=\"7f3a09bc\"}\n", streaming = true),
                                    onBranch = null,
                                    onRegenerate = null,
                                    last = true,
                                )
                            }
                        }
                    }
                }
                waitForIdle()
                onNodeWithText("::blocks", substring = true).assertDoesNotExist()
                assertEquals(0, requests.get())
            }
        }
    }

    @Test
    fun withoutAGenUiClientTheTagStaysAsWritten() = runComposeUiTest {
        setContent {
            HermesTheme(ColorScheme.Dark) {
                Box(Modifier.width(420.dp)) {
                    AssistantReply(
                        message = ChatMessage.Assistant(key = "reply", text = "Board:\n\n::blocks{id=\"7f3a09bc\"}"),
                        onBranch = null,
                        onRegenerate = null,
                        last = true,
                    )
                }
            }
        }
        onNodeWithText("::blocks", substring = true).assertExists()
    }
}
