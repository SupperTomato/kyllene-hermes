package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Luna's one-time move from the old default look (graphite and Blue) to Moonlight and Gold. */
class LunaLookMigrationTest {

    @Test
    fun theOldDefaultsMoveToMoonlightAndGoldOnce() {
        val old = AppSettings(darkStyle = "graphite", accent = "Blue")
        val moved = lunaMigrateLook(old)
        assertEquals("moonlight", moved.darkStyle)
        assertEquals("Gold", moved.accent)
        assertTrue(moved.lunaLookMigrated)
        // Picking graphite and Blue again afterwards stays picked.
        val picked = moved.copy(darkStyle = "graphite", accent = "Blue")
        assertEquals(picked, lunaMigrateLook(picked))
    }

    @Test
    fun anyoneWhoPickedSomethingElseKeepsIt() {
        for (chosen in listOf(AppSettings(darkStyle = "graphite", accent = "Teal"), AppSettings(darkStyle = "ayu", accent = "Blue"), AppSettings(darkStyle = "olympus", accent = "#33AA77"))) {
            val after = lunaMigrateLook(chosen)
            assertEquals(chosen.darkStyle, after.darkStyle)
            assertEquals(chosen.accent, after.accent)
            assertTrue(after.lunaLookMigrated)
        }
    }

    @Test
    fun aNewInstallStartsInMoonlightAndGoldWithTheSkyOn() {
        val fresh = AppSettings()
        assertEquals(LUNA_DEFAULT_DARK_STYLE, fresh.darkStyle)
        assertEquals("Gold", fresh.accent)
        assertTrue(fresh.lunaSkyStars && fresh.lunaSkyGlow && fresh.lunaRealMoon)
        assertFalse(fresh.lunaLookMigrated)
    }

    @Test
    fun theStoreMovesStoredOldDefaultsOnReadAndRecordsIt() = runTest {
        val disk = InMemoryKeyValueStore()
        disk.put("settings.v1", HermesJson.encodeToString(AppSettings.serializer(), AppSettings(darkStyle = "graphite", accent = "Blue")))
        val first = SettingsStore(disk, backgroundScope).settings.filterNotNull().first()
        assertEquals("moonlight", first.darkStyle)
        assertEquals("Gold", first.accent)
        advanceUntilIdle()
        val stored = HermesJson.decodeFromString(AppSettings.serializer(), disk.get("settings.v1")!!)
        assertTrue(stored.lunaLookMigrated)
        assertEquals("moonlight", stored.darkStyle)
    }

    @Test
    fun aNewInstallThatPicksGraphiteAndBlueKeepsThemAfterARestart() = runTest {
        val disk = InMemoryKeyValueStore()
        val first = SettingsStore(disk, backgroundScope)
        assertEquals(AppSettings(), first.settings.filterNotNull().first())
        first.update { it.copy(darkStyle = "graphite", accent = "Blue") }
        advanceUntilIdle()
        val reopened = SettingsStore(disk, backgroundScope).settings.filterNotNull().first()
        assertEquals("graphite", reopened.darkStyle)
        assertEquals("Blue", reopened.accent)
    }

    @Test
    fun settingsFromBeforeLunaReadWithTheSkyOn() = runTest {
        val disk = InMemoryKeyValueStore()
        disk.put("settings.v1", """{"theme":"Dark","accent":"Teal","darkStyle":"kanagawa"}""")
        val read = SettingsStore(disk, backgroundScope).settings.filterNotNull().first()
        assertEquals("kanagawa", read.darkStyle)
        assertEquals("Teal", read.accent)
        assertTrue(read.lunaSkyStars && read.lunaSkyGlow && read.lunaRealMoon && read.lunaLookMigrated)
    }
}
