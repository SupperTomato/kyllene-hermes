package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.appearance3.Appearance3ThemeLook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EInk4SettingsTest {

    @Test
    fun offByDefaultAndLeavesTheLookAsItIs() {
        val settings = AppSettings()
        assertFalse(settings.eInk4.enabled)
        assertFalse(settings.eInk4.volumePaging)
        val look = Appearance3ThemeLook(light = mapOf("accent" to 0xFF123456.toInt()))
        assertSame(look, eInk4ThemeLook(settings.eInk4, look))
        assertSame(Appearance3ThemeLook.Default, eInk4ThemeLook(EInk4Settings(), Appearance3ThemeLook.Default))
    }

    @Test
    fun onItIsPaperAndInkOnBothSides() {
        val look = eInk4ThemeLook(EInk4Settings(enabled = true), Appearance3ThemeLook(light = mapOf("accent" to 0xFF123456.toInt())))
        assertEquals(look.light, look.dark)
        assertEquals(0xFFFFFFFF.toInt(), look.light["background"])
        assertEquals(0xFF000000.toInt(), look.light["text"])
        assertEquals(0xFF000000.toInt(), look.light["accent"])
        // No glass, shadow, lift or soft fills: those are clear.
        for (token in listOf("highlight", "card_shadow", "lift", "accent_soft", "danger_soft")) assertEquals(0, look.light[token], token)
        // Every text colour is dark enough on white for a grey E Ink panel.
        for (token in listOf("text", "text_secondary", "text_tertiary", "text_muted")) assertTrue((look.light.getValue(token) and 0xFF) < 0x60, token)
        assertTrue(EInk4Palette.SPACING in 0.8f..1f)
    }
}
