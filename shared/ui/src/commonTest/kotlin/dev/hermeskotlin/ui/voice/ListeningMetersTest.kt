package dev.hermeskotlin.ui.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListeningMetersTest {

    @Test
    fun theLineSitsJustOverTheRoomsLoudMoments() {
        // A steady hum at 0.05 with a few louder moments at 0.1.
        val room = FloatArray(100) { if (it % 10 == 0) 0.1f else 0.05f }
        val line = assertNotNull(noiseLineFrom(room))
        assertTrue(line > 0.1f && line < 0.2f, "line $line")
    }

    @Test
    fun tooLittleOfTheRoomSetsNoLine() {
        assertNull(noiseLineFrom(FloatArray(10) { 0.05f }))
    }

    @Test
    fun aSilentRoomStillGetsALineAboveNothing() {
        assertEquals(0.03f, noiseLineFrom(FloatArray(100)))
    }

    @Test
    fun theMeterReadsAsLoudnessIsHeard() {
        assertEquals(0.5f, meterPosition(0.25f))
        assertEquals(0.25f, levelAt(0.5f))
        assertEquals(1f, meterPosition(4f))
    }

    @Test
    fun onlyTheChatThatOwnsTheMeterMovesIt() {
        val mine = Any()
        val other = Any()
        ListeningMeters.started(mine)
        ListeningMeters.frame(other, 0.9f, null, quiet = true)
        assertEquals(0f, ListeningMeters.meter.value.level)
        repeat(80) { ListeningMeters.frame(mine, 0.05f, 0.2f, quiet = true) }
        assertEquals(0.2f, ListeningMeters.meter.value.bar)
        assertTrue(ListeningMeters.meter.value.roomHeard)
        assertNotNull(ListeningMeters.lineFromRoom())
        ListeningMeters.ended(mine)
        assertNull(ListeningMeters.meter.value.bar)
    }
}
