// Ported from 0-CYBERDYNE-SYSTEMS-0/hermes-bots @f29cfd08dd7c332d2337c88df591f237a2fe89d9 (MIT,
// Copyright (c) 2026 0-CYBERDYNE-SYSTEMS-0), app/src/test/java/ai/hermes/bots/ui/avatar/blobatar/. Changes: package,
// kotlin.test in place of JUnit 4, class names prefixed; the NFC case is dropped (seeds aren't NFC-normalised here).
package dev.hermeskotlin.ui.bots.blobatar

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class Appearance3BlobatarColorTest {
    @Test
    fun `palette hex values match upstream fixtures across tone bands`() {
        assertEquals(
            BlobatarPalette("#f8f1f5", "#e5d1dd", "#150c12"),
            blobatarPalette(340.27814148925245, tone = 0.24154494935646653),
        )
        assertEquals(
            BlobatarPalette("#f0f3fa", "#5c7ee9", "#0c0f18"),
            blobatarPalette(267.968887751922, tone = 0.7841790900565684),
        )
        assertEquals(
            BlobatarPalette("#eff4fa", "#2c394a", "#f0f6fd"),
            blobatarPalette(257.3291913885623, tone = 0.9988165574613959),
        )
    }

    @Test
    fun `tone edges select the authored half-open bands`() {
        val expectedHeads = listOf("#ffbfb6", "#ead1ce", "#f18479", "#d7564d", "#ffc3bc", "#49312e")
        val positions = listOf(0.0, 0.2, 0.36, 0.62, 0.8, 0.93)
        assertEquals(expectedHeads, positions.map { blobatarPalette(27.0, tone = it).head })
    }

    @Test
    fun `authored palette clears body and eye contrast floors`() {
        for (hue in 0 until 360) {
            for (tone in listOf(0.1, 0.3, 0.5, 0.7, 0.88, 0.97)) {
                val palette = blobatarPalette(hue.toDouble(), tone = tone)
                val head = hexToBlobatarOklch(palette.head)
                val eye = hexToBlobatarOklch(palette.eye)
                assertTrue(blobatarContrast(eye, head) >= 4.49, "hue=$hue tone=$tone")
            }
        }
    }
}
