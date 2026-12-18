package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.look4.Look4LipSync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class Look4WavMouthTest {
    @Test fun usesTheClipPositionAndChecksTheWavHeader() {
        val pcm = ByteArray(640).apply { for (at in 321 until size step 2) this[at] = 64 }
        val audio = wav(pcm, sampleRate = 8000)
        Look4LipSync.watch()
        try {
            assertNull(look4WavMouth(audio.copyOf(audio.size - 1)) { 0L })
            var position = 0L
            val mouth = assertNotNull(look4WavMouth(audio) { position })
            try {
                assertEquals(0f, Look4LipSync.level())
                position = 20L
                assertEquals(1f, Look4LipSync.level())
                position = -1L
                assertEquals(0f, Look4LipSync.level())
            } finally {
                mouth.end()
            }
        } finally {
            Look4LipSync.unwatch()
        }
    }
}
