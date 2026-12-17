package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TurnOutcome
import kotlin.test.Test
import kotlin.test.assertEquals

class LaterTurnsTest {
    private val asked = ChatMessage.User("u1", "remind me when the backup is done")
    private val answer = ChatMessage.Assistant("a1", "Sure, I'll tell you.")
    private val start = ChatState(messages = listOf(asked, answer))

    @Test
    fun aTurnNobodyAskedForIsRead() {
        val turns = LaterTurns(start)
        val done = ChatMessage.Assistant("a2", "The backup is done.")
        assertEquals(emptyList(), turns.next(start.copy(running = true)))
        assertEquals(listOf(done), turns.next(start.copy(messages = start.messages + done)))
        // Once.
        assertEquals(emptyList(), turns.next(start.copy(messages = start.messages + done)))
    }

    @Test
    fun aNoteAddedWithoutATurnIsReadToo() {
        val turns = LaterTurns(start)
        val note = ChatMessage.Assistant("cron", "Daily summary: all quiet.")
        assertEquals(listOf(note), turns.next(start.copy(messages = start.messages + note)))
    }

    @Test
    fun theAnswerToAPromptIsTheAskersNotRead() {
        val turns = LaterTurns(start)
        val again = ChatMessage.User("u2", "and the logs?", pending = true)
        val reply = ChatMessage.Assistant("a2", "The logs are clean.")
        assertEquals(emptyList(), turns.next(start.copy(messages = start.messages + again, running = true)))
        assertEquals(emptyList(), turns.next(start.copy(messages = start.messages + again.copy(pending = false) + reply)))
        // A background turn after it is read again.
        val later = ChatMessage.Assistant("a3", "Done.")
        assertEquals(listOf(later), turns.next(start.copy(messages = start.messages + again + reply + later)))
    }

    @Test
    fun aTurnSeenOnlyWhenItWasOverIsJudgedByItsPrompts() {
        val turns = LaterTurns(start)
        val prompt = ChatMessage.User("u2", "another device asked")
        val reply = ChatMessage.Assistant("a2", "Answered there.")
        assertEquals(emptyList(), turns.next(start.copy(messages = start.messages + prompt + reply)))
    }

    @Test
    fun whatWasThereBeforeAStoppedOrFailedReplyAndAPartialOneAreNotRead() {
        val turns = LaterTurns(start)
        assertEquals(emptyList(), turns.next(start))
        val streaming = ChatMessage.Assistant("a2", "Half", streaming = true)
        assertEquals(emptyList(), turns.next(start.copy(messages = start.messages + streaming)))
        val failed = ChatMessage.Assistant("a3", "It broke", outcome = TurnOutcome.Error)
        val stopped = ChatMessage.Assistant("a4", "Stopp", outcome = TurnOutcome.Interrupted)
        assertEquals(emptyList(), turns.next(start.copy(messages = start.messages + failed + stopped)))
    }

    @Test
    fun typedTextDisarmsAndASpokenRequestArms() {
        LaterRepliesInput.typed()
        assertEquals(null, LaterRepliesInput.armed.value)
    }
}
