package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The chat transcript and composer settings: their defaults on settings stored before them, and that they stick. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TranscriptPortSettingsTest {

    @Test
    fun settingsStoredBeforeTheseLoadWithTheirDefaults() = runTest {
        val disk = InMemoryKeyValueStore()
        disk.put("settings.v1", """{"theme":"Dark"}""")
        val loaded = SettingsStore(disk, backgroundScope).settings.filterNotNull().first()
        assertEquals(ThemeMode.Dark, loaded.theme)
        assertTrue(loaded.showRoutines)
        assertTrue(loaded.longSectionsInDetails)
        assertTrue(loaded.showContextBar)
        assertFalse(loaded.replyTimingsFromGateway)
        assertEquals(ChatSwipeAction.DoNothing, loaded.chatSwipeLeft)
        assertFalse(loaded.hideKeyboardAfterSend)
    }

    @Test
    fun showRoutinesPersistsBothChoices() = runTest {
        val disk = InMemoryKeyValueStore()
        val first = SettingsStore(disk, backgroundScope)
        first.settings.filterNotNull().first()
        first.update { it.copy(showRoutines = false) }
        advanceUntilIdle()
        assertFalse(SettingsStore(disk, backgroundScope).settings.filterNotNull().first().showRoutines)
        first.update { it.copy(showRoutines = true) }
        advanceUntilIdle()
        assertTrue(SettingsStore(disk, backgroundScope).settings.filterNotNull().first().showRoutines)
    }

    @Test
    fun longSectionsInDetailsPersistsBothChoices() = runTest {
        val disk = InMemoryKeyValueStore()
        val first = SettingsStore(disk, backgroundScope)
        first.settings.filterNotNull().first()
        first.update { it.copy(longSectionsInDetails = false) }
        advanceUntilIdle()
        assertFalse(SettingsStore(disk, backgroundScope).settings.filterNotNull().first().longSectionsInDetails)
        first.update { it.copy(longSectionsInDetails = true) }
        advanceUntilIdle()
        assertTrue(SettingsStore(disk, backgroundScope).settings.filterNotNull().first().longSectionsInDetails)
    }
}
