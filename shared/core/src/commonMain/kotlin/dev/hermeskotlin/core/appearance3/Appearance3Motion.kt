package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.pet.PetState

/** How long the pet waves or slumps after a turn ends, as it does on the composer. */
const val APPEARANCE3_FLASH_MS = 2_400L

/**
 * The floating pet's pose for the agent's [pulse] at [now]: a wave (or a slump) just after a turn ends, waiting while
 * the agent asks something, running while a tool works, busy while a turn runs, else idle. Not connected: idle.
 */
fun appearance3PetPose(pulse: Appearance3Pulse, now: Long): PetState {
    if (!pulse.connected) return PetState.Idle
    val recent = pulse.last != null && now - pulse.lastAt in 0..APPEARANCE3_FLASH_MS
    return when {
        recent && pulse.last == Appearance3PulseKind.Failed -> PetState.Failed
        recent && pulse.last == Appearance3PulseKind.Finished && !pulse.busy -> PetState.Wave
        pulse.busy && pulse.last == Appearance3PulseKind.Asking -> PetState.Waiting
        pulse.busy && pulse.last == Appearance3PulseKind.Tool -> PetState.Run
        pulse.busy -> PetState.Review
        else -> PetState.Idle
    }
}

/** One ripple on the wallpaper: where it started (0..1 of the width and height), when, and for what. */
data class Appearance3Ripple(val x: Float, val y: Float, val startedAt: Long, val kind: Appearance3PulseKind)

/**
 * The live wallpaper's ripples (M.U.S.E's observatory wallpaper, reimplemented over the app's own events): each action
 * of the agent adds one, which spreads and fades over [lifeMs]; at most [max] at once. Pure state, so it's tested
 * without a surface; the wallpaper only draws it.
 */
class Appearance3Ripples(private val lifeMs: Long = 1_800L, private val max: Int = 8, private val seed: Int = 7) {
    private val list = ArrayDeque<Appearance3Ripple>()
    private var n = 0

    val ripples: List<Appearance3Ripple> get() = list.toList()

    /** A ripple for [kind] at [now], at a spot that varies from one to the next. */
    fun add(kind: Appearance3PulseKind, now: Long) {
        n++
        val h = (n * 0x9E3779B1.toInt()) xor seed
        val x = 0.15f + ((h ushr 8) and 0xFF) / 255f * 0.7f
        val y = 0.2f + ((h ushr 16) and 0xFF) / 255f * 0.6f
        list.addLast(Appearance3Ripple(x, y, now, kind))
        while (list.size > max) list.removeFirst()
    }

    /** Drops the ripples that have faded by [now]; whether any is still moving. */
    fun prune(now: Long): Boolean {
        while (list.isNotEmpty() && now - list.first().startedAt >= lifeMs) list.removeFirst()
        return list.isNotEmpty()
    }

    /** How far [ripple] has spread at [now], 0..1. */
    fun progress(ripple: Appearance3Ripple, now: Long): Float = ((now - ripple.startedAt).toFloat() / lifeMs).coerceIn(0f, 1f)
}

/**
 * The wallpaper's stars: [count] points (x, y in 0..1, size, brightness) from a fixed seed, so they stay put from one
 * draw to the next and only the ripples move.
 */
fun appearance3Stars(count: Int, seed: Long = 0x6B796C6CL): List<FloatArray> {
    var s = seed
    fun next(): Float {
        s = (s * 6364136223846793005L + 1442695040888963407L)
        return ((s ushr 40) and 0xFFFFFF).toFloat() / 0xFFFFFF
    }
    return List(count) { floatArrayOf(next(), next(), 0.6f + next() * 1.6f, 0.25f + next() * 0.75f) }
}
