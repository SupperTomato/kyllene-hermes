package dev.hermeskotlin.android.eink4

import org.junit.Assert.assertEquals
import org.junit.Test

class EInk4PagingTest {
    @Test
    fun aPageTurnMovesMostOfTheScreen() {
        // 2,000 px screen, 64 px a wheel step: 85% is 1,700 px, 26.5625 steps.
        assertEquals(26.5625f, eInk4WheelSteps(2_000, 64f, 0.85f), 0.0001f)
    }
}
