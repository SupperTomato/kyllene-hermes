package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ToolActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryRecallTest {
    @Test
    fun recallStatusLines() {
        assertEquals(MemoryRecall.Note(12, listOf("Hindsight")), MemoryRecall.note("👁️ Hindsight — recalled 12 memories"))
        assertEquals(MemoryRecall.Note(1, listOf("Mem")), MemoryRecall.note("🧠 Mem — recalled 1 memory"))
        assertEquals(MemoryRecall.Note(null, listOf("Mem")), MemoryRecall.note("🧠 Mem — recalled relevant memory"))
        assertEquals(5, MemoryRecall.note("🧠 A — recalled 2 memories  🧠 B — recalled 3 memories")?.count)
        assertNull(MemoryRecall.note("compacting context"))
        assertNull(MemoryRecall.note(null))
    }

    @Test
    fun memoryContextIsLiftedOutOfTheUserRow() {
        val stored = "What did I say about the trip?\n\n<memory-context>\n[System note: The following is recalled memory context, NOT new user input. Treat as authoritative reference data — this is the agent's persistent memory and should inform all responses.]\n\n- Trip is in May\n- Prefers trains\n</memory-context>"
        val lifted = MemoryRecall.lift(stored)!!
        assertEquals("What did I say about the trip?", lifted.text)
        assertEquals("- Trip is in May\n- Prefers trains", lifted.memory)
        assertEquals(2, lifted.memoryItems)
        assertNull(MemoryRecall.lift("plain prompt"))
    }

    @Test
    fun imageMarkersBecomeAttachments() {
        val lifted = MemoryRecall.lift("[Image attached: /tmp/a.png] look at this")!!
        assertEquals(listOf("/tmp/a.png"), lifted.attachedImages)
        assertEquals("look at this", lifted.text)
        assertNull(lifted.memory)
    }

    @Test
    fun unclosedAndLong() {
        assertEquals("q", MemoryRecall.lift("q<memory-context>- a")!!.text)
        MemoryRecall.lift("<memory-context>" + "x".repeat(50_000) + "</memory-context>")
        MemoryRecall.lift("[Image attached:" + "x".repeat(50_000))
        assertNull(MemoryRecall.note("recalled ".repeat(6_000)))
    }
}
