package dev.hermeskotlin.wearlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShakeDetectorTest {
    private val g = 9.81f

    /** At rest, then a jolt of [jolt] g along x at each of [at] (ms), readings every 20 ms; how many shakes it saw. */
    private fun shakes(detector: ShakeDetector, at: List<Long>, jolt: Float, untilMs: Long = 4_000): Int {
        var seen = 0
        var t = 0L
        while (t <= untilMs) {
            val x = if (at.any { it == t }) jolt * g else 0f
            if (detector.reading(x, 0f, g, t)) seen++
            t += 20
        }
        return seen
    }

    @Test
    fun threeStrongJoltsInASecondAndAHalfAreAShake() {
        assertEquals(1, shakes(ShakeDetector(), listOf(1_000, 1_300, 1_600), jolt = 3f))
    }

    @Test
    fun aStepOrABumpIsNot() {
        // Two jolts: setting the phone down, a bump.
        assertEquals(0, shakes(ShakeDetector(), listOf(1_000, 1_300), jolt = 3f))
        // Soft ones: walking.
        assertEquals(0, shakes(ShakeDetector(), listOf(1_000, 1_300, 1_600, 1_900), jolt = 0.5f))
        // Spread out over seconds: steps.
        assertEquals(0, shakes(ShakeDetector(), listOf(500, 1_500, 2_500, 3_500), jolt = 3f))
    }

    @Test
    fun afterAShakeItRestsAWhile() {
        val joltsTwice = listOf(1_000L, 1_200, 1_400, 1_800, 2_000, 2_200)
        assertEquals(1, shakes(ShakeDetector(cooldownMs = 2_500), joltsTwice, jolt = 3f))
        assertEquals(2, shakes(ShakeDetector(cooldownMs = 100), joltsTwice, jolt = 3f))
    }

    @Test
    fun gravityAloneIsNothing() {
        val detector = ShakeDetector()
        var t = 0L
        repeat(200) {
            assertFalse(detector.reading(0f, g, 0f, t))
            t += 20
        }
        assertTrue(detector.lastG < 0.1f)
    }
}
