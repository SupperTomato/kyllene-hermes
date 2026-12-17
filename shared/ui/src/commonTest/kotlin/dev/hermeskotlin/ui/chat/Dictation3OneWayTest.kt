package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.ClarifyQuestion
import dev.hermeskotlin.core.chat.InputAnswers
import dev.hermeskotlin.core.chat.InputRequest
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class Dictation3OneWayTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val chat = Dictation3TestChat(dispatcher)
    private val first = ChatTarget(chat.gateway, "s1", "First")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() {
        chat.close()
        Dispatchers.resetMain()
    }

    @Test
    fun nobodyIsThereToAnswerSoApprovalsAreDeniedAndQuestionsSkipped() {
        val approval = InputRequest.Approval("a1", "rm -rf build", "delete files", "terminal", listOf(ApprovalChoice.Once, ApprovalChoice.Deny))
        assertEquals(InputAnswers.approval(ApprovalChoice.Deny), dictation3OneWayAnswer(approval))
        val question = InputRequest.Clarify("c1", listOf(ClarifyQuestion(null, "Which calendar?", emptyList(), false)))
        assertEquals(InputAnswers.clarifyCancel, dictation3OneWayAnswer(question))
        assertNull(dictation3OneWayAnswer(InputRequest.Secret("s1", InputRequest.Secret.Kind.Sudo, "Password", null, "apt")))
    }

    @Test
    fun theDirectiveGoesFirst() {
        val sent = dictation3OneWayText("Remind me to call the bank")
        assertTrue(sent.startsWith(DICT3_ONE_WAY_DIRECTIVE))
        assertTrue(sent.endsWith("\n\nRemind me to call the bank"))
    }

    private fun submitted(): List<String> = chat.sent.filter { "\"prompt.submit\"" in it }

    @Test
    fun aDictatedMessageGoesOneWayAndATypedOneDoesNot() = runTest(dispatcher) {
        val vm = chat.viewModel { it.copy(dictation3 = it.dictation3.copy(oneWay = true)) }
        chat.connect()
        vm.open(first)
        vm.state.first { it.runtimeSessionId == "rt1" }
        vm.toggleDictation()
        runCurrent()
        chat.recognizer.done("add milk to the list")
        runCurrent()
        vm.send(null)
        runCurrent()
        assertTrue(submitted().single().contains("One-way voice note"))

        vm.composer.setTextAndPlaceCursorAtEnd("typed by hand")
        vm.send(null)
        runCurrent()
        assertFalse(submitted().last().contains("One-way voice note"))
    }

    @Test
    fun theChipTurnsItOffForOneMessage() = runTest(dispatcher) {
        val vm = chat.viewModel { it.copy(dictation3 = it.dictation3.copy(oneWay = true)) }
        chat.connect()
        vm.open(first)
        vm.state.first { it.runtimeSessionId == "rt1" }
        val oneWay = vm.dictation3.oneWay!!
        vm.toggleDictation()
        runCurrent()
        chat.recognizer.done("book the dentist")
        runCurrent()
        assertTrue(oneWay.on())
        oneWay.toggle()
        assertFalse(oneWay.on())
        vm.send(null)
        runCurrent()
        assertFalse(submitted().single().contains("One-way voice note"))
        // The next spoken message is one-way again.
        assertTrue(oneWay.on())
    }

    @Test
    fun offNothingChanges() = runTest(dispatcher) {
        val vm = chat.viewModel()
        chat.connect()
        vm.open(first)
        vm.state.first { it.runtimeSessionId == "rt1" }
        vm.toggleDictation()
        runCurrent()
        chat.recognizer.done("add milk")
        runCurrent()
        vm.send(null)
        runCurrent()
        assertFalse(submitted().single().contains("One-way voice note"))
    }
}
