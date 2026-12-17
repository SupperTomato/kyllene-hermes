package dev.hermeskotlin.wearlink

import kotlin.math.sqrt

/*
 * Shake to talk on the phone and the watch (round 3, hands-free listening): R3-23-5 (Silexperience210/hermes-watch,
 * MIT: a wrist shake over 1.6 g with a 2.5 s rest) and R3-24-1 (mantaroh/rabbit-r1-recorder, no licence: counting
 * peaks so a walk doesn't pass for a shake; written fresh). Here so the phone and the watch share it.
 */

/**
 * A deliberate shake, from raw accelerometer readings in m/s²: gravity is filtered out, a peak is linear acceleration
 * over [peakG] g at least [gapMs] after the last, and [peaks] of them within [windowMs] are a shake. After one, nothing
 * counts for [cooldownMs]. Walking, a bump or setting the phone down make one or two peaks, not three.
 */
class ShakeDetector(
    private val peakG: Float = 1.3f,
    private val peaks: Int = 3,
    private val windowMs: Long = 1_500,
    private val gapMs: Long = 120,
    private val cooldownMs: Long = 2_500,
) {
    private val gravity = FloatArray(3)
    private var seeded = false
    private val peakTimes = ArrayDeque<Long>()
    private var lastShake = Long.MIN_VALUE / 2

    /** The last reading's linear acceleration, in g, for logging the thresholds. */
    var lastG = 0f
        private set

    /** One reading at [nowMs]; true when it completes a shake. */
    fun reading(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
        if (!seeded) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            seeded = true
            return false
        }
        // A low-pass filter keeps gravity; what's left is the hand.
        gravity[0] = ALPHA * gravity[0] + (1 - ALPHA) * x
        gravity[1] = ALPHA * gravity[1] + (1 - ALPHA) * y
        gravity[2] = ALPHA * gravity[2] + (1 - ALPHA) * z
        val lx = x - gravity[0]
        val ly = y - gravity[1]
        val lz = z - gravity[2]
        val g = sqrt(lx * lx + ly * ly + lz * lz) / EARTH
        lastG = g
        if (nowMs - lastShake < cooldownMs) return false
        while (peakTimes.isNotEmpty() && nowMs - peakTimes.first() > windowMs) peakTimes.removeFirst()
        if (g < peakG) return false
        if (peakTimes.isNotEmpty() && nowMs - peakTimes.last() < gapMs) return false
        peakTimes.addLast(nowMs)
        if (peakTimes.size < peaks) return false
        peakTimes.clear()
        lastShake = nowMs
        return true
    }

    private companion object {
        const val ALPHA = 0.8f
        const val EARTH = 9.81f
    }
}
