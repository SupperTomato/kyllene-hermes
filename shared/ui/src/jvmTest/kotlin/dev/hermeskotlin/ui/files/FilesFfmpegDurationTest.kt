package dev.hermeskotlin.ui.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FilesFfmpegDurationTest {

    @Test
    fun theClipsLengthIsReadFromFfmpeg() {
        val said = "Input #0, mov,mp4, from 'clip':\n  Duration: 00:01:02.34, start: 0.000000, bitrate: 1205 kb/s"
        assertEquals(62_340L, filesFfmpegDurationMs(said))
        assertEquals(3_600_000L, filesFfmpegDurationMs("Duration: 01:00:00"))
        assertNull(filesFfmpegDurationMs("Duration: N/A"))
    }
}
