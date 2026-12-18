package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.chat.AgentScreen
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.plugins.GenUiApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.DesktopWeb
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.headersOf
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.JsonElement
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** Upstream #697's InlineWidgetCacheTest addition: a board keeps its page and size off screen, and Reload reads it again. */
@OptIn(ExperimentalTestApi::class)
class GenUiBoardCacheTest {

    private class FakeWeb(val views: AtomicInteger) : DesktopWeb {
        @Composable
        override fun Widget(
            document: String,
            name: String,
            modifier: Modifier,
            keepsWheel: (String?, Boolean) -> Boolean,
            onTitle: (String?) -> Unit,
            onFailure: (String) -> Unit,
        ) {
            Box(modifier.testTag("board"))
            DisposableEffect(Unit) {
                val height = if (views.incrementAndGet() == 1) 320 else 182
                onTitle("widget:tb||size|$height,280")
                onDispose {}
            }
        }

        @Composable
        override fun AgentCard(
            draftKey: String,
            revision: String,
            screen: AgentScreen,
            takesTaps: Boolean,
            validateOnly: Boolean,
            modifier: Modifier,
            onRendered: (Set<String>) -> Unit,
            onAnswer: (String, JsonElement) -> Unit,
            onFailure: () -> Unit,
        ) = Unit

        @Composable
        override fun PluginPage(url: String, gateway: String, title: String, onClose: () -> Unit) = Unit
    }

    @Test
    fun genUiBoardRestoresItsSizeAndDocumentAfterLeavingTheChatViewport() {
        val loads = AtomicInteger()
        val headers = headersOf("Content-Type" to listOf("text/html"), "X-Hermes-GenUI-Page" to listOf("1"))
        createHttpClient(MockEngine {
            respond("<p>Board ${loads.incrementAndGet()}</p>", headers = headers)
        }).use { client ->
            runComposeUiTest {
                val views = AtomicInteger()
                val app = koinApplication { modules(module { single<DesktopWeb> { FakeWeb(views) } }) }
                val source = GenUiBoardSource(GenUiApi(client), GatewayUrl.parse("https://fixture.example"), null)
                val files = WidgetFiles("chat", { error("No file preview") }, { error("No download") }, genUi = source)
                var visible by mutableStateOf(true)
                setContent {
                    KoinIsolatedContext(app) {
                        HermesTheme {
                            CompositionLocalProvider(LocalWidgetFiles provides files) {
                                if (visible) Box(Modifier.width(400.dp)) {
                                    AssistantReply(
                                        message = ChatMessage.Assistant("reply", "::blocks{id=\"7f3a09bc\"}"),
                                        onBranch = null,
                                        onRegenerate = null,
                                        last = true,
                                    )
                                }
                            }
                        }
                    }
                }
                val board = onNodeWithTag("board")
                waitUntil(timeoutMillis = 5000) { loads.get() == 1 && views.get() >= 1 }
                waitForIdle()
                val firstHeight = board.fetchSemanticsNode().boundsInRoot.height
                runOnIdle { visible = false }
                board.assertDoesNotExist()
                runOnIdle { visible = true }
                waitUntil(timeoutMillis = 5000) { views.get() >= 2 }
                waitForIdle()
                assertEquals(firstHeight, board.fetchSemanticsNode().boundsInRoot.height)
                assertEquals(1, loads.get())

                onNodeWithContentDescription("Reload board").performClick()
                waitUntil(timeoutMillis = 5000) { views.get() >= 3 }
                waitForIdle()
                assertEquals(2, loads.get())
                assertNotEquals(firstHeight, board.fetchSemanticsNode().boundsInRoot.height)
            }
        }
    }

    @Test
    fun linkedBoardsOpenInTheCardAndLeadBack() {
        val pages = mutableListOf<String>()
        val html = headersOf("Content-Type" to listOf("text/html"), "X-Hermes-GenUI-Page" to listOf("1"))
        val json = headersOf("Content-Type" to listOf("application/json"))
        createHttpClient(MockEngine { request ->
            val path = request.url.encodedPath.substringAfter("/blocks/")
            when {
                path.endsWith("/page") -> { pages += path.substringBefore("/"); respond("<p>$path</p>", headers = html) }
                path == "7f3a09bc/versions" -> respond("""{"versions":[]}""", headers = json)
                path == "7f3a09bc" -> respond("""{"blocks":[],"links":[{"id":"0badc0de","note":"Last quarter"}]}""", headers = json)
                else -> respond("""{"versions":[]}""", headers = json)
            }
        }).use { client ->
            runComposeUiTest {
                val app = koinApplication { modules(module { single<DesktopWeb> { FakeWeb(AtomicInteger()) } }) }
                val source = GenUiBoardSource(GenUiApi(client), GatewayUrl.parse("https://fixture.example"), "work")
                val files = WidgetFiles("chat", { error("No file preview") }, { error("No download") }, genUi = source)
                setContent {
                    KoinIsolatedContext(app) {
                        HermesTheme {
                            CompositionLocalProvider(LocalWidgetFiles provides files) {
                                Box(Modifier.width(400.dp)) {
                                    AssistantReply(ChatMessage.Assistant("reply", "::blocks{id=\"7f3a09bc\"}"), onBranch = null, onRegenerate = null, last = true)
                                }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 5000) { pages.size == 1 }
                onNodeWithContentDescription("Show details").performClick()
                waitUntil(timeoutMillis = 5000) { onAllNodes(androidx.compose.ui.test.hasText("Last quarter")).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Copy current Markdown").assertExists()
                onNodeWithText("Last quarter").performClick()
                waitUntil(timeoutMillis = 5000) { pages.size == 2 }
                assertEquals(listOf("7f3a09bc", "0badc0de"), pages)
                onNodeWithText("Back to the original board").performClick()
                waitForIdle()
                // The original's page is still in the chat's cache: going back reads nothing again.
                assertEquals(2, pages.size)
            }
        }
    }
}
