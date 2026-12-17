package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.chat.OutgoingAttachment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilesVideoFramesTest {

    @Test
    fun framesAreSpreadAcrossTheClip() {
        assertEquals(listOf(1_000L, 5_000L, 9_000L), filesFrameTimes(10_000))
        assertEquals(listOf(0L), filesFrameTimes(0))
    }

    @Test
    fun videosAreKnownByTypeOrName() {
        assertTrue(filesIsVideo(OutgoingAttachment("1", "clip.bin", "video/mp4", ByteArray(0))))
        assertTrue(filesIsVideo(OutgoingAttachment("2", "Noise.MOV", "application/octet-stream", ByteArray(0))))
        assertFalse(filesIsVideo(OutgoingAttachment("3", "photo.jpg", "image/jpeg", ByteArray(0))))
    }

    @Test
    fun framesAreNamedAfterTheirClip() {
        assertEquals("noise-frame-2.jpg", filesFrameName("noise.mp4", 1))
        assertEquals("video-frame-1.jpg", filesFrameName(".mp4", 0))
    }
}
