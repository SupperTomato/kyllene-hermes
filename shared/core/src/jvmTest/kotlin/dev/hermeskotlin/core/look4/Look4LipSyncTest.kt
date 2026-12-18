package dev.hermeskotlin.core.look4

import kotlin.test.*

class Look4LipSyncTest {
    @Test fun followsThePlaybackHeadAndStopsAtSilence() {
        var head = 0L
        Look4LipSync.watch()
        val stream = assertNotNull(Look4LipSync.stream(1000, 1) { head })
        try {
            // First window is silence, second is an alternating loud waveform. Feed across a split sample.
            val samples = ByteArray(80).apply {
                for (at in 41 until size step 2) this[at] = (if (at % 4 == 1) 64 else -64).toByte()
            }
            stream.feed(samples, length = 41)
            stream.feed(samples, offset = 41)
            assertEquals(0f, Look4LipSync.level())
            head = 20
            assertEquals(1f, Look4LipSync.level())
            head = 40
            assertEquals(0f, Look4LipSync.level())
        } finally {
            stream.end()
            Look4LipSync.unwatch()
        }
        assertNull(Look4LipSync.level())
        assertNull(Look4LipSync.stream(1000, 1) { head })
    }
}
