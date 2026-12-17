package dev.hermeskotlin.ui.terminal

import dev.hermeskotlin.core.terminal.TerminalEmulator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TerminalUiLogicTest {
    @Test
    fun sentTextIsACodeBlockWithALongEnoughFence() {
        assertEquals("```\nls -la\n```", terminalCodeBlock("ls -la"))
        assertEquals("````\na ``` b\n````", terminalCodeBlock("a ``` b"))
    }

    @Test
    fun selectionReadsTheSameEitherWayItWasDragged() {
        val emulator = TerminalEmulator(10, 3)
        emulator.feed("first\r\nsecond\r\nthird")
        val forward = TerminalSelection(0, 2, 1, 2)
        val backward = TerminalSelection(1, 2, 0, 2)
        assertEquals("rst\nsec", forward.text(emulator))
        assertEquals(forward.text(emulator), backward.text(emulator))
        assertEquals(2..9, forward.columns(0, 10))
        assertEquals(0..2, forward.columns(1, 10))
        assertNull(forward.columns(2, 10))
    }
}
