// Ported from 0-CYBERDYNE-SYSTEMS-0/hermes-bots @f29cfd08dd7c332d2337c88df591f237a2fe89d9 (MIT,
// Copyright (c) 2026 0-CYBERDYNE-SYSTEMS-0), app/src/test/java/ai/hermes/bots/ui/avatar/blobatar/. Changes: package,
// kotlin.test in place of JUnit 4, class names prefixed; the NFC case is dropped (seeds aren't NFC-normalised here).
package dev.hermeskotlin.ui.bots.blobatar

import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class Appearance3BlobatarExpressionTest {
    @Test
    fun `generation two exposes all fourteen upstream expressions`() {
        assertEquals(14, BlobatarExpression.values().size)
        assertEquals(
            setOf(
                "Idle", "Happy", "Sad", "Mad", "Surprised", "Wink", "Sleepy",
                "Smug", "Unsure", "Scared", "Love", "Shy", "Sick", "Thinking",
            ),
            BlobatarExpression.values().map { it.name }.toSet(),
        )
    }

    @Test
    fun `pose channels match upstream generation two fixtures`() {
        val happy = BlobatarExpression.Happy.pose()
        assertEquals(1.72, happy.eyeScaleX, 0.0)
        assertEquals(0.3, happy.eyeScaleY, 0.0)
        assertEquals(8.0, happy.tilt, 0.0)
        assertEquals(-2.2, happy.bodyOffsetY, 0.0)

        val thinking = BlobatarExpression.Thinking.pose()
        assertEquals(-8.4, thinking.rightEyeOffsetY, 0.0)
        assertEquals(0.8, thinking.rock, 0.0)
        assertEquals(1.0, thinking.lockSeededTilt, 0.0)
    }

    @Test
    fun `expression changes do not mutate resolved seed layout`() {
        val idle = resolveBlobatar("alain").layout
        val thinking = resolveBlobatar("alain").layout
        assertEquals(idle.body, thinking.body)
        assertEquals(idle.eyes, thinking.eyes)
        assertNotEquals(
            BlobatarExpression.Idle.pose(),
            BlobatarExpression.Thinking.pose(),
        )
        assertTrue(BlobatarExpression.Idle.pose().heat == 0.0)
    }
}

