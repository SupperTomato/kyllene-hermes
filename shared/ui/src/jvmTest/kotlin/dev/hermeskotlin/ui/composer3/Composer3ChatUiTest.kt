package dev.hermeskotlin.ui.composer3

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.composer3.Composer3Mode
import dev.hermeskotlin.core.composer3.modeFor
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.RunningSend
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.runningSegments
import dev.hermeskotlin.ui.chat.sendModeFor
import dev.hermeskotlin.ui.preview.PreviewChatActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Composer3ChatUiTest {

    private fun chat(settings: SettingsStore, actions: PreviewChatActions = PreviewChatActions()) = Composer3Chat(
        GatewayUrl.parse("https://hermes.example"), profile = null, botName = null, actions = actions, settings = settings,
        jobs = null, drafts = null, links = null, sessionsApi = null, scope = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun theToolsButtonSetsTheChatsMode() = runComposeUiTest {
        val settings = SettingsStore(InMemoryKeyValueStore(), CoroutineScope(Dispatchers.Unconfined))
        val chat = chat(settings)
        setContent {
            val app by settings.settings.collectAsState()
            HermesTheme(ColorScheme.Dark) {
                CompositionLocalProvider(LocalComposer3Chat provides chat, LocalAppSettings provides (app ?: AppSettings())) {
                    Column {
                        Composer3ToolsButton()
                        Composer3Sheets(chat)
                    }
                }
            }
        }
        onNodeWithContentDescription("Prompts and modes").performClick()
        onNodeWithText("Mode for this chat").assertIsDisplayed()
        onNodeWithText("Ask").performClick()
        runOnIdle { assertEquals(Composer3Mode.Ask, settings.settings.value!!.composer3.modeFor(chat.key)) }
        onNodeWithText("Agent").performClick()
        runOnIdle { assertTrue(settings.settings.value!!.composer3.modes.isEmpty()) }
    }

    @Test
    fun aSavedPromptGoesIntoTheComposer() = runComposeUiTest {
        val settings = SettingsStore(InMemoryKeyValueStore(), CoroutineScope(Dispatchers.Unconfined))
        val actions = PreviewChatActions(text = "Please:")
        val chat = chat(settings, actions)
        chat.promptsOpen = true
        setContent {
            val app by settings.settings.collectAsState()
            HermesTheme(ColorScheme.Dark) {
                CompositionLocalProvider(LocalComposer3Chat provides chat, LocalAppSettings provides (app ?: AppSettings())) {
                    Composer3Sheets(chat)
                }
            }
        }
        onNodeWithText("Summarize").performClick()
        runOnIdle {
            assertTrue(actions.composer.text.toString().startsWith("Please: Summarize this conversation"), actions.composer.text.toString())
            assertEquals(false, chat.promptsOpen)
        }
    }

    @Test
    fun theOutlineListsHeadingsAndJumpsCloseTheSheet() = runComposeUiTest {
        val settings = SettingsStore(InMemoryKeyValueStore(), CoroutineScope(Dispatchers.Unconfined))
        val chat = chat(settings)
        chat.messages = listOf(ChatMessage.User("u1", "plan the move"), ChatMessage.Assistant("a1", "## Steps\none\n## Risks\ntwo"))
        chat.outlineOpen = true
        setContent {
            HermesTheme(ColorScheme.Dark) {
                CompositionLocalProvider(LocalComposer3Chat provides chat) { Composer3Sheets(chat) }
            }
        }
        onNodeWithText("plan the move").assertIsDisplayed()
        onNodeWithText("Risks").performClick()
        runOnIdle { assertEquals(false, chat.outlineOpen) }
    }

    @Test
    fun redirectIsAnotherWayToSendThatCarriesNoFiles() {
        assertEquals(listOf(RunningSend.Queue, RunningSend.Redirect), runningSegments(RunningSend.Redirect))
        assertEquals(RunningSend.Queue, sendModeFor(running = true, picked = RunningSend.Redirect, setting = null, withAttachments = true))
        assertEquals(RunningSend.Redirect, sendModeFor(running = true, picked = null, setting = RunningSend.Redirect, withAttachments = false))
    }
}
