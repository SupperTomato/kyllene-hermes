package dev.hermeskotlin.designsystem.components

import kotlin.math.abs
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [MoonPhase.at] against the published new and full moon times of 2025 and 2026 (UTC, timeanddate.com's lunar
 * calendar, as epoch milliseconds): each must land within a day, which is all a drawn moon can show.
 */
class MoonPhaseTest {

    private val day = 1.0
    private val half = MoonPhase.SYNODIC_DAYS / 2

    /** 2025-01-29 12:35 … 2026-12-09 00:51 UTC. */
    private val newMoons = listOf(
        1738154100000L,
        1740703440000L,
        1743245820000L,
        1745782260000L,
        1748314920000L,
        1750847460000L,
        1753384260000L,
        1755929160000L,
        1758484440000L,
        1761049500000L,
        1763621220000L,
        1766194980000L,
        1768765860000L,
        1771329660000L,
        1773883380000L,
        1776426660000L,
        1778961660000L,
        1781492040000L,
        1784022180000L,
        1786556160000L,
        1789097160000L,
        1791647400000L,
        1794207720000L,
        1796777460000L,
    )

    /** 2025-01-13 22:26 … 2026-12-24 01:28 UTC. */
    private val fullMoons = listOf(
        1736807160000L,
        1739368380000L,
        1741935240000L,
        1744503720000L,
        1747068900000L,
        1749627780000L,
        1752179760000L,
        1754726100000L,
        1757268480000L,
        1759808820000L,
        1762348740000L,
        1764890040000L,
        1767434520000L,
        1769983740000L,
        1772537820000L,
        1775095860000L,
        1777656180000L,
        1780217100000L,
        1782777360000L,
        1785335700000L,
        1787890680000L,
        1790441340000L,
        1792987860000L,
        1795531980000L,
        1798075680000L,
    )

    @Test
    fun everyPublishedNewMoonOf2025And2026IsNewWithinADay() {
        for (t in newMoons) {
            val moon = MoonPhase.at(t)
            val off = min(moon.ageDays, MoonPhase.SYNODIC_DAYS - moon.ageDays)
            assertTrue(off <= day, "new moon at $t is $off days off (age ${moon.ageDays})")
            assertEquals(MoonPhaseName.New, moon.name, "at $t")
        }
    }

    @Test
    fun everyPublishedFullMoonOf2025And2026IsFullWithinADay() {
        for (t in fullMoons) {
            val moon = MoonPhase.at(t)
            assertTrue(abs(moon.ageDays - half) <= day, "full moon at $t is ${abs(moon.ageDays - half)} days off")
            assertEquals(MoonPhaseName.Full, moon.name, "at $t")
            assertEquals(0, moon.daysToFull, "at $t")
        }
    }

    @Test
    fun aWeekAfterNewTheMoonIsAWaxingQuarterAndAWeekAfterFullAWaningOne() {
        val week = 7L * 86_400_000L + 9L * 3_600_000L
        for (t in newMoons) {
            val moon = MoonPhase.at(t + week)
            assertTrue(moon.waxing, "waxing a week after $t")
            assertTrue(abs(moon.litFraction - 0.5) < 0.12, "half lit a week after $t: ${moon.litFraction}")
        }
        for (t in fullMoons) {
            val moon = MoonPhase.at(t + week)
            assertTrue(!moon.waxing, "waning a week after $t")
            assertTrue(abs(moon.litFraction - 0.5) < 0.12, "half lit a week after $t: ${moon.litFraction}")
        }
    }

    @Test
    fun namesFollowTheLitFraction() {
        assertEquals(MoonPhaseName.New, MoonPhase(0.2, 0.01, waxing = true).name)
        assertEquals(MoonPhaseName.WaxingCrescent, MoonPhase(3.0, 0.2, waxing = true).name)
        assertEquals(MoonPhaseName.FirstQuarter, MoonPhase(7.4, 0.53, waxing = true).name)
        assertEquals(MoonPhaseName.WaxingGibbous, MoonPhase(11.0, 0.8, waxing = true).name)
        assertEquals(MoonPhaseName.Full, MoonPhase(14.8, 0.99, waxing = false).name)
        assertEquals(MoonPhaseName.WaningGibbous, MoonPhase(18.0, 0.8, waxing = false).name)
        assertEquals(MoonPhaseName.LastQuarter, MoonPhase(22.1, 0.47, waxing = false).name)
        assertEquals(MoonPhaseName.WaningCrescent, MoonPhase(26.0, 0.15, waxing = false).name)
    }

    @Test
    fun theCalmCrescentIsAYoungWaxingMoon() {
        val calm = MoonPhase.CalmCrescent
        assertEquals(MoonPhaseName.WaxingCrescent, calm.name)
        assertTrue(calm.litFraction in 0.1..0.3)
        assertEquals(1.0, MoonPhase.Full.litFraction)
    }
}
