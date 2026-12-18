package dev.hermeskotlin.ui.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class Spoken4LiveDecisionTest {
    @Test
    fun declineAndSilenceNeverSend() = runTest {
        val state = MutableStateFlow(VoiceChatState())
        val gate = Spoken4LiveDecision(state, { true }, { false })
        var sends = 0
        val request = "Send the report"
        assertTrue(gate.hold(this, request, request, 1, false, {}, { sends++ }))
        assertNotNull(state.value.spoken4Decision).answer(false)
        runCurrent()
        assertTrue(gate.alreadyHandled(request, 1))
        assertTrue(gate.hold(this, request, request, 2, false, {}, { sends++ }))
        advanceTimeBy(SPOKEN4_CONFIRM_MS + 1)
        assertNull(state.value.spoken4Decision)
        assertEquals(0, sends)
    }

    @Test
    fun modelFlagAndFreshVoiceApprovalSendOnce() = runTest {
        val state = MutableStateFlow(VoiceChatState())
        val gate = Spoken4LiveDecision(state, { true }, { false })
        var sends = 0
        val request = "Do what we discussed"
        assertFalse(gate.hold(this, request, request, 1, false, {}, { sends++ }))
        assertTrue(gate.hold(this, request, request, 1, true, {}, { sends++ }))
        assertTrue(gate.heard("yes", fresh = false, turn = 2))
        runCurrent()
        assertEquals(0, sends)
        assertTrue(gate.heard("yes, but wait", fresh = true, turn = 2))
        runCurrent()
        assertEquals(0, sends)
        assertTrue(gate.heard("yes", fresh = true, turn = 2))
        runCurrent()
        assertNull(state.value.spoken4Decision)
        assertEquals(1, sends)
        assertTrue(gate.alreadyHandled("yes", 2))
    }

    @Test
    fun endingCallInvalidatesTheCard() = runTest {
        val state = MutableStateFlow(VoiceChatState())
        val gate = Spoken4LiveDecision(state, { true }, { false })
        assertTrue(gate.hold(this, "Book it", "Book it", 1, false, {}, { fail("Dispatched after hangup") }))
        val old = assertNotNull(state.value.spoken4Decision)
        gate.cancel()
        old.answer(true)
        runCurrent()
        assertNull(state.value.spoken4Decision)
    }
}
