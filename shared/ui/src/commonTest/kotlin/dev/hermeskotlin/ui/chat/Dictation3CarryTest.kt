package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.chat.DraftStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.ui.voice.DictationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class Dictation3CarryTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val chat = Dictation3TestChat(dispatcher)
    private val gateway = chat.gateway
    private val recognizer = chat.recognizer
    private val first = ChatTarget(gateway, "s1", "First")
    private val second = ChatTarget(gateway, "s2", "Second")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() {
        chat.close()
        Dispatchers.resetMain()
    }

    @Test
    fun thePillShowsOnlyAwayFromTheDictationsChat() {
        val away = Dictation3Away(first, "First")
        val recording = DictationState(recording = true)
        assertTrue(dictation3PillShown(away, recording, second, inFront = true))
        assertFalse(dictation3PillShown(away, recording, first, inFront = true))
        // Its own chat behind a page or a room: the pill shows it.
        assertTrue(dictation3PillShown(away, recording, first, inFront = false))
        // The same chat reopened from a notification, at another read position.
        assertFalse(dictation3PillShown(away, recording, first.copy(readUpTo = 12.0), inFront = true))
        // A failure stays on it; a dictation that's over and fine doesn't show.
        assertTrue(dictation3PillShown(away, DictationState(error = "No connection"), second, inFront = true))
        assertFalse(dictation3PillShown(away, DictationState(), second, inFront = true))
        assertFalse(dictation3PillShown(null, recording, second, inFront = true))
    }

    @Test
    fun aNewChatIsTheSameWhereverItsProjectMoved() {
        val fresh = ChatTarget(gateway, null, null)
        assertTrue(dictation3SameChat(fresh, fresh.copy(cwd = "/work")))
        assertFalse(dictation3SameChat(fresh, fresh.copy(profile = "other")))
        assertFalse(dictation3SameChat(first, second))
    }

    @Test
    fun wordsJoinWhatWasTyped() {
        assertEquals("hello", dictation3Joined("  ", "hello"))
        assertEquals("Hi there hello", dictation3Joined("Hi there  ", "hello"))
    }

    @Test
    fun aDictationCarriesOnIntoItsOwnChatsDraftWhenAnotherChatOpens() = runTest(dispatcher) {
        val drafts = DraftStore(InMemoryKeyValueStore())
        val vm = chat.viewModel(drafts)
        vm.open(first)
        runCurrent()
        vm.composer.setTextAndPlaceCursorAtEnd("Hello")
        vm.toggleDictation()
        runCurrent()
        recognizer.partial("how are")
        assertEquals("Hello how are", vm.composer.text.toString())
        assertEquals(Dictation3Away(first, "First"), vm.dictation3Carry.away.value)

        vm.open(second)
        runCurrent()
        // Still listening, and the other chat's composer has none of it.
        assertTrue(vm.voice.dictation.value.recording)
        assertEquals("", vm.composer.text.toString())
        assertEquals("Hello", drafts.get(gateway.gatewayUrl, "s1"))
        recognizer.partial("how are you")
        assertEquals("", vm.composer.text.toString())

        recognizer.done("how are you")
        runCurrent()
        assertEquals("Hello how are you", drafts.get(gateway.gatewayUrl, "s1"))
        assertEquals("", vm.composer.text.toString())
        assertNull(vm.dictation3Carry.away.value)
        assertFalse(vm.voice.dictation.value.active)
    }

    @Test
    fun backInItsChatTheWordsLandInTheComposer() = runTest(dispatcher) {
        val vm = chat.viewModel()
        vm.open(first)
        runCurrent()
        vm.composer.setTextAndPlaceCursorAtEnd("Note:")
        vm.toggleDictation()
        runCurrent()
        recognizer.partial("buy")
        vm.open(second)
        runCurrent()
        vm.open(first)
        runCurrent()
        assertEquals("Note:", vm.composer.text.toString())
        recognizer.partial("buy milk")
        assertEquals("Note: buy milk", vm.composer.text.toString())
        recognizer.done("buy milk")
        runCurrent()
        assertEquals("Note: buy milk", vm.composer.text.toString())
    }

    @Test
    fun turnedOffLeavingTheChatStopsTheDictationAsBefore() = runTest(dispatcher) {
        val drafts = DraftStore(InMemoryKeyValueStore())
        val vm = chat.viewModel(drafts) { it.copy(dictation3 = it.dictation3.copy(carryOn = false)) }
        vm.open(first)
        runCurrent()
        vm.composer.setTextAndPlaceCursorAtEnd("Hello")
        vm.toggleDictation()
        runCurrent()
        recognizer.partial("there")
        vm.open(second)
        runCurrent()
        assertFalse(vm.voice.dictation.value.active)
        // The half-said words aren't kept in the chat's draft either.
        assertEquals("Hello", drafts.get(gateway.gatewayUrl, "s1"))
        assertNull(vm.dictation3Carry.away.value)
    }
}
