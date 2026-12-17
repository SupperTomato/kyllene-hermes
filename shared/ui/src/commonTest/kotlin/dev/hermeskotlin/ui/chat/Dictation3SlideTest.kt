package dev.hermeskotlin.ui.chat

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Dictation3SlideTest {

    @Test
    fun slidBackPastTheLineCancels() {
        val slide = Dictation3Slide(cancelPx = 92f, lockPx = 58f)
        assertEquals(Dictation3Slide.Outcome.None, slide.move(-46f, 0f))
        assertEquals(0.5f, slide.cancelProgress)
        assertEquals(Dictation3Slide.Outcome.Cancel, slide.move(-92f, -10f))
        // Decided: the rest of the drag does nothing.
        assertEquals(Dictation3Slide.Outcome.None, slide.move(0f, -100f))
        assertEquals(Dictation3Slide.Outcome.Cancel, slide.outcome)
    }

    @Test
    fun slidUpPastTheLineLocks() {
        val slide = Dictation3Slide(cancelPx = 92f, lockPx = 58f)
        assertEquals(Dictation3Slide.Outcome.None, slide.move(0f, -30f))
        assertEquals(Dictation3Slide.Outcome.Lock, slide.move(-10f, -60f))
        slide.reset()
        assertEquals(Dictation3Slide.Outcome.None, slide.outcome)
        assertEquals(0f, slide.lockProgress)
    }

    @Test
    fun aDiagonalDragGoesTheWayItWentFurther() {
        val slide = Dictation3Slide(cancelPx = 92f, lockPx = 58f)
        // Past both lines, more up than back: locked, not cancelled.
        assertEquals(Dictation3Slide.Outcome.Lock, slide.move(-93f, -120f))
    }

    @Test
    fun rightToLeftCancelsSlidingRight() {
        val slide = Dictation3Slide(cancelPx = 92f, lockPx = 58f, rtl = true)
        assertEquals(Dictation3Slide.Outcome.None, slide.move(-200f, 0f))
        assertEquals(Dictation3Slide.Outcome.Cancel, slide.move(100f, 0f))
    }

    @Test
    fun theDropZoneReachesTwelvePixelsPastTheCross() {
        // A 48 px mic at density 1: the ✕ is 72 px before its centre, 40 px wide.
        val target = dictation3DropTarget(micSize = 48f, density = 1f, rtl = false)
        assertEquals(-48f - 20f, target.left)
        assertEquals(-48f + 20f, target.right)
        assertTrue(dictation3DroppedOn(Offset(-48f, 24f), target, DICT3_DROP_SLOP_PX))
        assertTrue(dictation3DroppedOn(Offset(-48f + 20f + 11f, 24f), target, DICT3_DROP_SLOP_PX))
        assertFalse(dictation3DroppedOn(Offset(-48f + 20f + 13f, 24f), target, DICT3_DROP_SLOP_PX))
        assertFalse(dictation3DroppedOn(Offset(24f, 24f), target, DICT3_DROP_SLOP_PX))
    }

    @Test
    fun aSlidHoldNeitherFinishesNorCountsAsATap() {
        val gesture = MicGesture()
        assertEquals(MicGesture.Action.Start, gesture.down(0, recording = false, voiceChat = true))
        gesture.slid()
        // Held long and let go: locked, it goes on.
        assertEquals(MicGesture.Action.None, gesture.up(1_000))
        // The next tap finishes it, and isn't taken for a double tap.
        assertEquals(MicGesture.Action.None, gesture.down(1_100, recording = true, voiceChat = true))
        assertEquals(MicGesture.Action.Finish, gesture.up(1_150))
    }
}
