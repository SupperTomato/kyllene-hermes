package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Dictation3Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class Dictation3AutoSendTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val chat = Dictation3TestChat(dispatcher)
    private val first = ChatTarget(chat.gateway, "s1", "First")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() {
        chat.close()
        Dispatchers.resetMain()
    }

    @Test
    fun onlyWithTheSettingAndNothingElseWaiting() {
        val on = AppSettings(dictation3 = Dictation3Settings(autoSend = true))
        assertTrue(dictation3AutoSends(on, attachments = false, editing = false))
        assertFalse(dictation3AutoSends(on, attachments = true, editing = false))
        assertFalse(dictation3AutoSends(on, attachments = false, editing = true))
        assertFalse(dictation3AutoSends(AppSettings(), attachments = false, editing = false))
    }

    @Test
    fun aFinishedDictationIsSentAsItLands() = runTest(dispatcher) {
        val vm = chat.viewModel { it.copy(dictation3 = it.dictation3.copy(autoSend = true)) }
        chat.connect()
        vm.open(first)
        vm.state.first { it.runtimeSessionId == "rt1" }
        vm.toggleDictation()
        runCurrent()
        chat.recognizer.done("turn the lights off")
        runCurrent()
        // Sent: the composer is empty again, and the prompt went.
        assertEquals("", vm.composer.text.toString())
        assertTrue("prompt.submit" in chat.methods())
    }

    @Test
    fun filesInTheTrayKeepItInTheDraft() = runTest(dispatcher) {
        val vm = chat.viewModel { it.copy(dictation3 = it.dictation3.copy(autoSend = true)) }
        vm.open(first)
        runCurrent()
        vm.addAttachments(listOf(OutgoingAttachment("a", "notes.txt", "text/plain", "x".encodeToByteArray())))
        vm.composer.setTextAndPlaceCursorAtEnd("About these:")
        vm.toggleDictation()
        runCurrent()
        chat.recognizer.done("summarise them")
        runCurrent()
        assertEquals("About these: summarise them", vm.composer.text.toString())
    }

    @Test
    fun offItWaitsForSend() = runTest(dispatcher) {
        val vm = chat.viewModel()
        vm.open(first)
        runCurrent()
        vm.toggleDictation()
        runCurrent()
        chat.recognizer.done("hello")
        runCurrent()
        assertEquals("hello", vm.composer.text.toString())
    }
}
