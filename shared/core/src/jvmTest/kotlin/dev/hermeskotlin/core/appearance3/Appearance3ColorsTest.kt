package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Appearance3Settings
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.settings.appearance3Snapshot
import dev.hermeskotlin.core.settings.withAppearance3Theme
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Appearance3ColorsTest {

    private fun skinPayload(text: String) = HermesJson.parseToJsonElement(text) as JsonObject

    @Test
    fun everyAppearanceSettingIsOffByDefaultAndChangesNothing() {
        val look = appearance3ThemeLook(Appearance3Settings(), skin = null)
        assertTrue(look.isDefault)
        assertEquals("", look.key)
        val defaults = AppSettings().appearance3
        assertEquals("", defaults.typeface)
        assertEquals(Appearance3SkinMode.Off, defaults.gatewaySkin)
        assertFalse(defaults.customPalette)
        assertEquals("", defaults.highContrast)
        assertFalse(defaults.blobFaces)
        assertFalse(AppSettings().appearance3Device.petOverlay)
        assertEquals("", AppSettings().appearance3Device.galaxyFont)
    }

    @Test
    fun aSkinIsIgnoredWhileTheAppDoesNotFollowIt() {
        val skin = Appearance3GatewaySkin("mono", mapOf("ui_accent" to "#FF8800", "background" to "#101010"))
        assertTrue(appearance3ThemeLook(Appearance3Settings(), skin).isDefault)
    }

    @Test
    fun skinPayloadParsesWithItsOverlays() {
        val skin = Appearance3GatewaySkin.parse(
            skinPayload("""{"name":"ares","colors":{"ui_accent":"#AA2222","banner_title":7},"light_colors":{"ui_accent":"#880000"},"dark_colors":{}}"""),
        )
        assertNotNull(skin)
        assertEquals("ares", skin.name)
        assertEquals(mapOf("ui_accent" to "#AA2222"), skin.colors)
        assertEquals("#880000", skin.rolesFor(dark = false)["ui_accent"])
        assertEquals("#AA2222", skin.rolesFor(dark = true)["ui_accent"])
        assertNull(Appearance3GatewaySkin.parse(skinPayload("""{}""")))
        assertNull(Appearance3GatewaySkin.parse(skinPayload("""{"name":"x","colors":{}}""")))
    }

    @Test
    fun aFollowedSkinGivesEveryTokenAndReadableText() {
        val skin = Appearance3GatewaySkin("ares", mapOf("background" to "#1A0A0A", "ui_text" to "#F0E0D0", "ui_accent" to "#7A1010"))
        val tokens = assertNotNull(appearance3SkinTokens(skin, dark = true))
        assertEquals(Appearance3Tokens.all.toSet(), tokens.keys)
        assertEquals(0x1A0A0A, appearance3Rgb(tokens.getValue(Appearance3Tokens.BACKGROUND)))
        assertTrue(appearance3WorstTextContrast(tokens) >= 4.5, "worst ${appearance3WorstTextContrast(tokens)}")
        // A dark red accent is lifted until it reads on the dark grounds.
        val accentText = appearance3Rgb(tokens.getValue(Appearance3Tokens.ACCENT_TEXT))
        assertTrue(appearance3Contrast(accentText, 0x1A0A0A) >= 4.5)
    }

    @Test
    fun accentOnlyModeLeavesTheGroundsAlone() {
        val skin = Appearance3GatewaySkin("x", mapOf("ui_accent" to "#3366FF", "background" to "#000000"))
        val look = appearance3ThemeLook(Appearance3Settings(gatewaySkin = Appearance3SkinMode.Accent), skin)
        assertEquals(0x3366FF, look.accent)
        assertTrue(look.light.isEmpty() && look.dark.isEmpty())
    }

    @Test
    fun everyHighContrastThemeHoldsSevenToOneOnEveryGround() {
        for (hc in Appearance3HighContrast.entries) for (dark in listOf(false, true)) {
            val palette = hc.palette(dark)
            assertEquals(Appearance3Tokens.all.toSet(), palette.keys, "$hc $dark")
            val worst = appearance3WorstTextContrast(palette)
            assertTrue(worst >= APPEARANCE3_HC_TEXT, "$hc dark=$dark worst=$worst")
            val bg = appearance3Rgb(palette.getValue(Appearance3Tokens.BACKGROUND))
            for (outline in Appearance3Tokens.outlines) {
                assertTrue(appearance3Contrast(appearance3Rgb(palette.getValue(outline)), bg) >= APPEARANCE3_HC_OUTLINE, "$hc $outline")
            }
            val onAccent = appearance3Contrast(appearance3Rgb(palette.getValue(Appearance3Tokens.ON_ACCENT)), appearance3Rgb(palette.getValue(Appearance3Tokens.ACCENT)))
            assertTrue(onAccent >= APPEARANCE3_HC_TEXT, "$hc on accent $onAccent")
        }
    }

    @Test
    fun highContrastWinsOverThePaletteAndTheSkin() {
        val settings = Appearance3Settings(
            gatewaySkin = Appearance3SkinMode.Full,
            customPalette = true,
            paletteDark = mapOf(Appearance3Tokens.BACKGROUND to "#123456"),
            highContrast = Appearance3HighContrast.Obsidian.key,
        )
        val skin = Appearance3GatewaySkin("x", mapOf("background" to "#222222"))
        val look = appearance3ThemeLook(settings, skin)
        assertEquals(0x000000, appearance3Rgb(look.dark.getValue(Appearance3Tokens.BACKGROUND)))
    }

    @Test
    fun thePaletteBeatsTheSkinTokenByTokenAndDerivesItsTints() {
        val settings = Appearance3Settings(
            gatewaySkin = Appearance3SkinMode.Full,
            customPalette = true,
            paletteDark = mapOf(Appearance3Tokens.ACCENT to "#00FF00", "not_a_token" to "#FFFFFF", Appearance3Tokens.TEXT to "nonsense"),
        )
        val skin = Appearance3GatewaySkin("x", mapOf("background" to "#202020", "ui_text" to "#EEEEEE"))
        val dark = appearance3ThemeLook(settings, skin).dark
        assertEquals(0x00FF00, appearance3Rgb(dark.getValue(Appearance3Tokens.ACCENT)))
        assertEquals(0x00FF00, appearance3Rgb(dark.getValue(Appearance3Tokens.ACCENT_SOFT)))
        assertTrue((dark.getValue(Appearance3Tokens.ACCENT_SOFT) ushr 24) < 0xFF)
        assertEquals(0x202020, appearance3Rgb(dark.getValue(Appearance3Tokens.BACKGROUND)))
        assertFalse("not_a_token" in dark)
    }

    @Test
    fun aSavedThemeComesBackWhole() {
        val now = AppSettings(theme = ThemeMode.Dark, pureBlack = true).let {
            it.copy(appearance3 = it.appearance3.copy(typeface = "inter", customPalette = true, paletteLight = mapOf("accent" to "#112233"), highContrast = "hc_amber"))
        }
        val saved = now.appearance3Snapshot("t1", "  Night  ")
        assertEquals("Night", saved.name)
        val restored = AppSettings().withAppearance3Theme(saved)
        assertEquals(ThemeMode.Dark, restored.theme)
        assertTrue(restored.pureBlack)
        assertEquals("inter", restored.appearance3.typeface)
        assertEquals(mapOf("accent" to "#112233"), restored.appearance3.paletteLight)
        assertEquals("hc_amber", restored.appearance3.highContrast)
    }

    @Test
    fun settingsSavedBeforeThisPortStillLoad() {
        val old = HermesJson.decodeFromString(AppSettings.serializer(), """{"theme":"Dark"}""")
        assertEquals(Appearance3Settings(), old.appearance3)
        val round = HermesJson.decodeFromString(AppSettings.serializer(), HermesJson.encodeToString(AppSettings.serializer(), AppSettings().let {
            it.copy(appearance3 = it.appearance3.copy(blobFaces = true, savedThemes = listOf(it.appearance3Snapshot("a", "A"))))
        }))
        assertTrue(round.appearance3.blobFaces)
        assertEquals("A", round.appearance3.savedThemes.single().name)
    }

    @Test
    fun desktopThemesAllConvertToReadablePalettes() {
        assertTrue(appearance3DesktopThemes.size >= 5)
        for (theme in appearance3DesktopThemes) for (dark in listOf(false, true)) {
            val stored = appearance3DesktopThemePalette(theme, dark)
            val parsed = appearance3ParsePalette(stored)
            assertTrue(Appearance3Tokens.BACKGROUND in parsed, theme.id)
            stored.values.forEach { assertTrue(Regex("#[0-9A-Fa-f]{6}").matches(it), "${theme.id} $it") }
        }
    }

    @Test
    fun hexParsingFlattensAlphaAndRejectsNonsense() {
        assertEquals(0x112233, appearance3ParseHex("#112233"))
        assertEquals(0x112233, appearance3ParseHex("112233"))
        assertEquals(0xFFAA00, appearance3ParseHex("#FA0"))
        assertNull(appearance3ParseHex("blue"))
        assertNull(appearance3ParseHex(null))
        assertEquals("#0A0B0C", appearance3Hex(0x0A0B0C).uppercase())
        assertTrue(appearance3Contrast(0xFFFFFF, 0x000000) > 20.9)
    }
}
