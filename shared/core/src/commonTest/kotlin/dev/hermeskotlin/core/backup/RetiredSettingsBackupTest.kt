package dev.hermeskotlin.core.backup

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.ThemeMode
import dev.hermeskotlin.core.settings.Wear3Settings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A backup made by a version that still had the Pebble watch (Luna's, or the original app's: the format is shared)
 * holds its settings. It restores every other setting, and the Pebble's are left out quietly: they aren't counted as
 * settings from a newer version.
 */
class RetiredSettingsBackupTest {

    private val backedUp = AppSettings(
        theme = ThemeMode.Dark,
        startInstruction = "Keep it short",
        wrapCode = true,
        watchRings = false,
        quietHours = true,
        wear3 = Wear3Settings(visionWhenAsked = true),
    )

    /** [backedUp]'s settings section as a phone with the Pebble wrote it. */
    private fun settingsSection(): String {
        val json = HermesJson.encodeToJsonElement(AppSettings.serializer(), backedUp).jsonObject
        val wear3 = JsonObject(
            json.getValue("wear3").jsonObject + mapOf(
                "pebbleSpeaker" to JsonPrimitive(true),
                "pebbleSpeech" to JsonPrimitive("Phone"),
                "pebbleMemos" to JsonPrimitive(false),
            ),
        )
        return JsonObject(
            json + mapOf(
                "pebble" to JsonPrimitive(false),
                "pebbleAnswers" to JsonPrimitive(true),
                "pebblePrompts" to JsonArray(listOf(JsonPrimitive("Status?"))),
                "wear3" to wear3,
            ),
        ).toString()
    }

    @Test
    fun aBackupWithThePebbleFieldsRestoresEveryOtherSetting() = runTest {
        val install = TestInstall(this)
        val file = backupFile("""{"settings":${settingsSection()}}""", platform = "android")

        val preview = install.backup.preview(file).value()
        assertEquals(emptyList(), preview.sections.getValue("settings").unknownKeys)

        val summary = install.backup.restore(file).value()
        assertEquals(emptyList(), summary.unknownKeys)
        assertTrue(summary.skipped.isEmpty(), summary.skipped.toString())
        assertEquals(backedUp, install.current())
    }

    @Test
    fun aKeyFromANewerVersionBesideThemIsStillListed() {
        val plan = planSettingsRestore(
            AppSettings(),
            Json.parseToJsonElement("""{"wrapCode":true,"pebble":false,"pebblePrompts":["Status?"],"holograms":true}"""),
        )
        assertTrue(plan.settings.wrapCode)
        assertEquals(listOf("holograms"), plan.unknownKeys)
        assertEquals(1, plan.changed)
    }
}
