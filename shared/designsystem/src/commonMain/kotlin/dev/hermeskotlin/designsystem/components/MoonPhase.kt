package dev.hermeskotlin.designsystem.components

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The moon's phase by name, as a calendar names it. */
enum class MoonPhaseName { New, WaxingCrescent, FirstQuarter, WaxingGibbous, Full, WaningGibbous, LastQuarter, WaningCrescent }

/**
 * The moon on a given day: its [ageDays] since the last new moon (0 up to one synodic month), the [litFraction] of
 * its face that is lit (0 new, 1 full) and whether it is [waxing]. [MoonOrb] draws it; [at] works it out for a moment.
 */
@Immutable
class MoonPhase(val ageDays: Double, val litFraction: Double, val waxing: Boolean) {

    /**
     * The phase's name by its lit fraction: under 3 % New, over 97 % Full, within 6 % of half a quarter, otherwise a
     * crescent or a gibbous moon, waxing or waning.
     */
    val name: MoonPhaseName
        get() = when {
            litFraction < 0.03 -> MoonPhaseName.New
            litFraction > 0.97 -> MoonPhaseName.Full
            kotlin.math.abs(litFraction - 0.5) < 0.06 -> if (waxing) MoonPhaseName.FirstQuarter else MoonPhaseName.LastQuarter
            litFraction < 0.5 -> if (waxing) MoonPhaseName.WaxingCrescent else MoonPhaseName.WaningCrescent
            else -> if (waxing) MoonPhaseName.WaxingGibbous else MoonPhaseName.WaningGibbous
        }

    /** Whole days until the next full moon: 0 when it is full tonight. */
    val daysToFull: Int
        get() = ((((SYNODIC_DAYS / 2 - ageDays) % SYNODIC_DAYS) + SYNODIC_DAYS) % SYNODIC_DAYS).roundToInt() % SYNODIC_DAYS.roundToInt()

    override fun equals(other: Any?): Boolean =
        other is MoonPhase && other.ageDays == ageDays && other.litFraction == litFraction && other.waxing == waxing

    override fun hashCode(): Int = ageDays.hashCode() * 31 + waxing.hashCode()

    override fun toString(): String = "MoonPhase($name, age=$ageDays, lit=$litFraction)"

    companion object {
        /** The mean length of a lunar month, new moon to new moon, in days. */
        const val SYNODIC_DAYS = 29.530588853

        /** A full moon: what the moon shows while Hermes listens or speaks. */
        val Full = MoonPhase(SYNODIC_DAYS / 2, 1.0, waxing = false)

        /** The calm crescent drawn when the moon isn't following the real one (a young moon, about a fifth lit). */
        val CalmCrescent = ofAge(4.2)

        /** A moon [age] days after new, from the mean month alone (for drawing a chosen phase). */
        fun ofAge(age: Double): MoonPhase {
            val a = ((age % SYNODIC_DAYS) + SYNODIC_DAYS) % SYNODIC_DAYS
            return MoonPhase(a, (1 - cos(2 * PI * a / SYNODIC_DAYS)) / 2, a < SYNODIC_DAYS / 2)
        }

        /**
         * The moon at [epochMillis] (UTC). Its phase angle comes from the sun's and the moon's mean positions with the
         * six largest periodic terms (Meeus, Astronomical Algorithms, ch. 48–49), good to within an hour or two of the
         * published new and full moon times: far finer than a day, which is all a drawn moon shows.
         */
        fun at(epochMillis: Long): MoonPhase {
            val jd = epochMillis / 86_400_000.0 + 2_440_587.5
            val t = (jd - 2_451_545.0) / 36_525.0
            val d = deg(297.8501921 + 445_267.1114034 * t)
            val m = deg(357.5291092 + 35_999.0502909 * t)
            val mp = deg(134.9633964 + 477_198.8675055 * t)
            // The phase angle i (0 full, 180 new) and from it the moon's elongation from the sun, 0 to 360 as it waxes.
            val i = 180 - d -
                6.289 * sinDeg(mp) + 2.100 * sinDeg(m) - 1.274 * sinDeg(2 * d - mp) -
                0.658 * sinDeg(2 * d) - 0.214 * sinDeg(2 * mp) - 0.110 * sinDeg(d)
            val elongation = deg(180 - i)
            val lit = (1 + cos(i * PI / 180)) / 2
            return MoonPhase(elongation / 360 * SYNODIC_DAYS, lit, elongation < 180)
        }

        private fun deg(x: Double): Double = ((x % 360) + 360) % 360

        private fun sinDeg(x: Double): Double = sin(x * PI / 180)
    }
}
