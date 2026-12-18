package dev.hermeskotlin.ui.sensitivecontrol

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SensitiveTalkKeyButton
import dev.hermeskotlin.core.settings.SensitiveTalkKeyGestureKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SensitiveTalkKeyLogicTest {
    @Test
    fun theTalkKeyStartsOff() {
        assertFalse(AppSettings().sensitiveControl.talkKey)
    }

    // The talk key.

    @Test
    fun theTalkKeysCodesAreAndroidsVolumeKeys() {
        assertEquals(24, sensitiveTalkKeyCode(SensitiveTalkKeyButton.VolumeUp))
        assertEquals(25, sensitiveTalkKeyCode(SensitiveTalkKeyButton.VolumeDown))
    }

    @Test
    fun aShortPressStillChangesTheVolumeAndTalksNever() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 450)
        val down = key.onKey(down = true, repeat = 0, timeMs = 1_000)
        assertTrue(down.consume)
        assertEquals(1_450L, down.timerAtMs)
        val up = key.onKey(down = false, repeat = 0, timeMs = 1_200)
        assertEquals(listOf(SensitiveKeyStep.Volume), up.steps)
        // The timer it had asked for comes due late: nothing happens.
        assertEquals(emptyList(), key.onTimer(1_450).steps)
        assertFalse(key.talking)
    }

    @Test
    fun holdingTalksAndLettingGoSends() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 450, maxTalkMs = 60_000)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        // Android's key repeats while held are taken, and don't restart anything.
        assertEquals(emptyList(), key.onKey(down = true, repeat = 3, timeMs = 300).steps)
        val held = key.onTimer(450)
        assertEquals(listOf(SensitiveKeyStep.TalkDown), held.steps)
        assertEquals(60_450L, held.timerAtMs)
        assertTrue(key.talking)
        val up = key.onKey(down = false, repeat = 0, timeMs = 5_000)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), up.steps)
        assertTrue(up.consume)
        assertFalse(key.talking)
    }

    @Test
    fun talkingStopsByItselfWhenTheReleaseNeverComes() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 450, maxTalkMs = 10_000)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        key.onTimer(450)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), key.onTimer(10_450).steps)
        // The late release is taken quietly.
        val late = key.onKey(down = false, repeat = 0, timeMs = 20_000)
        assertTrue(late.consume)
        assertEquals(emptyList(), late.steps)
    }

    @Test
    fun pressingTwiceTalksAndOnceMoreSends() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.DoublePress, gapMs = 350)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        assertEquals(350L + 100, key.onKey(down = false, repeat = 0, timeMs = 100).timerAtMs)
        assertEquals(listOf(SensitiveKeyStep.TalkDown), key.onKey(down = true, repeat = 0, timeMs = 250).steps)
        assertEquals(emptyList(), key.onKey(down = false, repeat = 0, timeMs = 320).steps)
        assertTrue(key.talking)
        // The first press's old timer doesn't end it.
        assertEquals(emptyList(), key.onTimer(450).steps)
        assertTrue(key.talking)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), key.onKey(down = true, repeat = 0, timeMs = 4_000).steps)
        assertEquals(emptyList(), key.onKey(down = false, repeat = 0, timeMs = 4_100).steps)
        assertFalse(key.talking)
    }

    @Test
    fun oneLonePressInDoublePressModeIsAVolumeStep() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.DoublePress, gapMs = 350)
        key.onKey(down = true, repeat = 0, timeMs = 0)
        key.onKey(down = false, repeat = 0, timeMs = 80)
        assertEquals(listOf(SensitiveKeyStep.Volume), key.onTimer(430).steps)
        assertFalse(key.talking)
    }

    @Test
    fun aResetWhileTalkingSendsAndOtherwiseDoesNothing() {
        val key = SensitiveTalkKeyGesture(SensitiveTalkKeyGestureKind.Hold, holdMs = 100)
        assertEquals(emptyList(), key.reset())
        key.onKey(down = true, repeat = 0, timeMs = 0)
        key.onTimer(100)
        assertEquals(listOf(SensitiveKeyStep.TalkUp), key.reset())
        assertFalse(key.talking)
    }
}
