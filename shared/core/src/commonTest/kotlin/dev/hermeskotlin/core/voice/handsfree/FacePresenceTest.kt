package dev.hermeskotlin.core.voice.handsfree

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FacePresenceTest {
    @Test
    fun someoneAlreadyLookingWhenTheCameraStartsDoesntCount() {
        val presence = FacePresence()
        assertNull(presence.present)
        repeat(5) { assertFalse(presence.frame(true)) }
        assertEquals(true, presence.present)
    }

    @Test
    fun lookingAwayAndBackIsTheGesture() {
        val presence = FacePresence(presentAfter = 2, absentAfter = 3)
        repeat(3) { presence.frame(false) }
        assertEquals(false, presence.present)
        assertFalse(presence.frame(true), "one frame could be anything")
        assertTrue(presence.frame(true))
        assertFalse(presence.frame(true), "only the edge")
        // A blink (one frame without) isn't looking away.
        assertFalse(presence.frame(false))
        assertFalse(presence.frame(true))
        assertFalse(presence.frame(true))
        repeat(3) { presence.frame(false) }
        assertEquals(false, presence.present)
        presence.frame(true)
        assertTrue(presence.frame(true))
    }
}
