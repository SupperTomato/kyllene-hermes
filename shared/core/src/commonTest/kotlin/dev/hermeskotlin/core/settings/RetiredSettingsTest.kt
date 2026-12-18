package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings saved by a version that still had the Pebble watch hold its fields (`pebble`, `pebbleAnswers`,
 * `pebblePrompts`, and `pebbleSpeaker`, `pebbleSpeech`, `pebbleMemos` inside `wear3`). They load as before, with
 * every other setting kept: the settings' Json ignores keys it doesn't know.
 */
class RetiredSettingsTest {

    private val saved = AppSettings(
        theme = ThemeMode.Dark,
        startInstruction = "Keep it short",
        wrapCode = true,
        watchRings = false,
        quietHours = true,
        quietFrom = 60,
        wear3 = Wear3Settings(visionWhenAsked = true),
        lunaLookMigrated = true,
    )

    /** [saved] as a version with the Pebble wrote it. */
    private fun withPebbleFields(settings: AppSettings): String {
        val json = HermesJson.encodeToJsonElement(AppSettings.serializer(), settings).jsonObject
        val wear3 = JsonObject(
            json.getValue("wear3").jsonObject + mapOf(
                "pebbleSpeaker" to JsonPrimitive(true),
                "pebbleSpeech" to JsonPrimitive("PebbleDictation"),
                "pebbleMemos" to JsonPrimitive(false),
            ),
        )
        return JsonObject(
            json + mapOf(
                "pebble" to JsonPrimitive(false),
                "pebbleAnswers" to JsonPrimitive(true),
                "pebblePrompts" to JsonArray(listOf(JsonPrimitive("Status?"), JsonPrimitive("What's running?"))),
                "wear3" to wear3,
            ),
        ).toString()
    }

    @Test
    fun storedSettingsWithThePebbleFieldsLoadWithEveryOtherSettingKept() = runTest {
        val disk = InMemoryKeyValueStore()
        val stored = withPebbleFields(saved)
        assertTrue("\"pebblePrompts\"" in stored && "\"pebbleSpeech\"" in stored)
        disk.put("settings.v1", stored)

        val loaded = SettingsStore(disk, backgroundScope).settings.filterNotNull().first()

        assertEquals(saved, loaded)
    }

    @Test
    fun theyAreDroppedTheNextTimeTheSettingsAreSaved() = runTest {
        val disk = InMemoryKeyValueStore()
        disk.put("settings.v1", withPebbleFields(saved))
        val store = SettingsStore(disk, backgroundScope)
        store.settings.filterNotNull().first()

        store.update { it.copy(wrapCode = false) }
        // The write is queued behind the change; reading the settings back again waits for it.
        val reloaded = SettingsStore(disk, backgroundScope).settings.filterNotNull().first()

        assertEquals(saved.copy(wrapCode = false), reloaded)
        val written = disk.get("settings.v1").orEmpty()
        assertTrue("pebble" !in written, written)
    }
}
