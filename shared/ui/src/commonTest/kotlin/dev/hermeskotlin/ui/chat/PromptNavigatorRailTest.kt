package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ChatMessage
import kotlin.test.Test
import kotlin.test.assertEquals

/** The prompt rail's ticks: one per prompt, evenly spread, and a press finds the prompt under it. */
class PromptNavigatorRailTest {

    @Test
    fun onlyPromptsAreMarkedWithTheirPlaceInTheList() {
        val messages = listOf(
            ChatMessage.User("u1", "first\n  prompt"),
            ChatMessage.Assistant("a1", "reply"),
            ChatMessage.User("u2", "second"),
        )

        assertEquals(listOf(PromptMark(0, "first prompt"), PromptMark(2, "second")), promptMarks(messages))
    }

    @Test
    fun ticksAreSpreadEvenlyAndAPressFindsTheOneUnderIt() {
        assertEquals(0.125f, promptRailFraction(0, 4))
        assertEquals(0.875f, promptRailFraction(3, 4))
        assertEquals(0, promptRailOrdinalAt(0f, 4))
        assertEquals(1, promptRailOrdinalAt(0.3f, 4))
        assertEquals(3, promptRailOrdinalAt(1f, 4))
        assertEquals(3, promptRailOrdinalAt(1.4f, 4))
        assertEquals(0, promptRailOrdinalAt(-2f, 4))
        assertEquals(-1, promptRailOrdinalAt(0.5f, 0))
    }

    @Test
    fun thousandsOfPromptsStillMapEachPress() {
        val count = 3870
        for (ordinal in listOf(0, 1, 1934, 3869)) assertEquals(ordinal, promptRailOrdinalAt(promptRailFraction(ordinal, count), count))
    }
}
