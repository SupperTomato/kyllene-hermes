package dev.hermeskotlin.core.media

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class AudioWavesTest {
    @Test
    fun peaksAreTheLoudestOfEachStretchScaledToTheLoudest() {
        // 1 kHz, 10 ms windows: 10 frames a window.
        val meter = PeakMeter(1_000)
        val pcm = ShortArray(40) { i -> if (i / 10 == 1) 16_384 else if (i / 10 == 3) 8_192 else 0 }
        meter.addPcm16(pcm)
        assertEquals(40, meter.frames)
        val peaks = meter.finish(4)!!
        assertContentEquals(floatArrayOf(0f, 1f, 0f, 0.5f), peaks)
    }

    @Test
    fun anyLengthStaysWithinItsWindows() {
        val meter = PeakMeter(1_000, maxWindows = 4)
        meter.addFloat(FloatArray(100) { if (it == 95) -0.5f else 0.1f })
        assertEquals(100, meter.frames)
        kotlin.test.assertTrue(meter.windowCount <= 5)
        val peaks = meter.finish(2)!!
        assertEquals(1f, peaks[1])
    }

    @Test
    fun stereoTakesTheLouderChannelAndNothingDecodedIsNoWave() {
        val meter = PeakMeter(1_000)
        meter.addPcm16(shortArrayOf(100, -3_000, 200, 50), channels = 2)
        assertEquals(2, meter.frames)
        assertNull(PeakMeter(1_000).finish(8))
    }

    @Test
    fun poolingShrinksByTheLoudestAndStretchesByTheNearest() {
        assertContentEquals(floatArrayOf(0.5f, 0.9f), poolPeaks(floatArrayOf(0.1f, 0.5f, 0.9f, 0.2f), 2))
        assertContentEquals(floatArrayOf(0.3f, 0.3f, 0.7f, 0.7f), poolPeaks(floatArrayOf(0.3f, 0.7f), 4))
        assertEquals(0, poolPeaks(floatArrayOf(), 0).size)
    }

    @Test
    fun barsFitAndFillPastTheirMiddle() {
        assertEquals(20, waveBarCount(100f, 3f, 2f))
        assertEquals(0, waveBarCount(2f, 3f, 2f))
        assertEquals(0, playedBars(0f, 64))
        assertEquals(32, playedBars(0.5f, 64))
        assertEquals(64, playedBars(2f, 64))
    }

    @Test
    fun theCacheLetsTheLeastRecentlyUsedGo() {
        val one = AudioWave(1_000, FloatArray(10))
        val cache = AudioWaveCache(maxBytes = one.bytes * 2)
        cache.put("a", one)
        cache.put("b", AudioWave(1_000, FloatArray(10)))
        assertSame(one, cache.get("a"))
        cache.put("c", AudioWave(1_000, FloatArray(10)))
        assertNull(cache.get("b"))
        assertSame(one, cache.get("a"))
        assertEquals(2, cache.size())
    }

    @Test
    fun aStuckOrSlowDecodeEndsAndClosesEveryTime() {
        var closed = 0
        var t = 0L
        assertEquals(PumpEnd.Stalled, WaveDecodeBounds.pump({ PumpStep.Idle }, { closed++ }, { t }, 1_000, idleTurns = 3))
        assertEquals(PumpEnd.OutOfTime, WaveDecodeBounds.pump({ t += 600; PumpStep.Progress }, { closed++ }, { t }, 1_000))
        var turns = 0
        assertEquals(PumpEnd.Done, WaveDecodeBounds.pump({ if (++turns == 3) PumpStep.End else PumpStep.Progress }, { closed++ }, { t }, 1_000))
        assertEquals(3, closed)
        assertEquals(60_000, WaveDecodeBounds.budgetMs(0))
        assertEquals(15_000 + 10_000, WaveDecodeBounds.budgetMs(40_000))
    }
}
