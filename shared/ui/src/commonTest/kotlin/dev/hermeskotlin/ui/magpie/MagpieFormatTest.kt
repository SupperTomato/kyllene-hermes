package dev.hermeskotlin.ui.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.ExperimentalTime

class MagpieFormatTest {

    @Test
    fun fixedDecimalsWithoutALocale() {
        assertEquals("3.14", magpieFixed(3.14159, 2))
        assertEquals("-0.50", magpieFixed(-0.5, 2))
        assertEquals("0.0", magpieFixed(-0.01, 1))
        assertEquals("12", magpieFixed(12.4, 0))
        assertEquals("—", magpieFixed(Double.NaN))
    }

    @Test
    fun moneyCountsSharesAndSpans() {
        assertEquals("$0.42", magpieUsd(0.42))
        assertEquals("<$0.01", magpieUsd(0.004))
        assertEquals("—", magpieUsd(null))
        assertEquals("42%", magpiePercent(0.423))
        assertEquals("42.3%", magpiePercent(0.4234, 1))
        assertEquals("850 ms", magpieDuration(850.0))
        assertEquals("2.4 s", magpieDuration(2_400.0))
        assertEquals("3 min 5 s", magpieDuration(185_000.0))
        assertEquals("2 h 10 min", magpieDuration(7_800_000.0))
        assertEquals("12.4 KB", magpieBytes(12_700))
        assertEquals("950", magpieCount(950L))
        assertEquals("20.9B", magpieCount(20_948_000_000L))
        assertEquals("10B", magpieCount(9_970_000_000L))
        assertEquals("—", magpieCount(null as Long?))
    }

    @OptIn(ExperimentalTime::class)
    @Test
    fun timesInTheFormsThePluginWrites() {
        val iso = assertNotNull(magpieInstant("2026-12-17T02:14:31.384809+00:00"))
        assertEquals(1797473671L, iso.epochSeconds)
        assertEquals(iso.epochSeconds, magpieInstant("1797473671.384")?.epochSeconds)
        assertEquals(iso.epochSeconds, magpieInstant("1797473671384")?.epochSeconds)
        assertEquals("2026-12-17T00:00:00Z", magpieInstant("2026-12-17").toString())
        assertNull(magpieInstant("soon"))
        assertNull(magpieInstant(""))
    }

    @Test
    fun everyTabIsInOneGroupInTheDesktopOrder() {
        assertEquals(18, MagpieTab.entries.size)
        assertEquals(MagpieTab.entries, MagpieGroup.entries.flatMap { MagpieTab.of(it) })
        assertEquals(MagpieTab.Overview, MagpieTab.of(MagpieGroup.Usage).first())
        assertEquals(MagpieTab.Quotas, MagpieTab.of(MagpieGroup.Accounts).first())
        assertEquals(MagpieTab.Gateway, MagpieTab.of(MagpieGroup.Gateway).first())
    }

    @Test
    fun aRouteAndItsQueryAreOneKeyWhateverTheOrder() {
        assertEquals(
            MagpieViewModel.keyOf("/chats", mapOf("days" to "30", "refresh" to "false")),
            MagpieViewModel.keyOf("chats", mapOf("refresh" to "false", "days" to "30")),
        )
    }
}
