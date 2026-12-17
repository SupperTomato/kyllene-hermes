package dev.hermeskotlin.core.admin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PluginSettingsTest {

    /** A `plugins.manage list` answer: one plugin with settings, one without (an older gateway sends no schema at all). */
    private val reply = Json.parseToJsonElement(
        """
        {"plugins":[
          {"name":"price-watch","key":"price-watch","status":"enabled","settings_schema":[
            {"key":"region","type":"enum","label":"Region","choices":["eu","us"],"default":"eu","value":"eu"},
            {"key":"interval","type":"number","label":"Interval","value":15},
            {"key":"notify","type":"boolean","label":"Notify","value":false},
            {"key":"note","type":"string","label":"Note","value":"hi"},
            {"key":"shops","type":"json","label":"Shops","value":["a","b"]},
            {"key":"api_key","type":"secret","label":"API key","env":"PRICE_WATCH_API_KEY","has_value":true}
          ]},
          {"name":"plain","key":"plain","status":"enabled","settings_schema":[]},
          {"name":"old","key":"old","status":"enabled"}
        ]}
        """.trimIndent(),
    ).jsonObject

    private val entry get() = PluginSettingsApi.parseEntries(reply).single()

    @Test
    fun onlyPluginsWithSettingsHaveAForm() {
        assertEquals("price-watch", entry.key)
        assertEquals(listOf("region", "interval", "notify", "note", "shops", "api_key"), entry.fields.map { it.key })
        assertTrue(entry.fields.last().secret)
    }

    @Test
    fun fieldsStartFromTheirValuesAndASecretStartsEmpty() {
        assertEquals(listOf("eu", "15", "false", "hi", """["a","b"]""", ""), entry.fields.map(PluginSettingValues::initialText))
    }

    @Test
    fun onlyChangedValuesAreSavedAsTheirTypes() {
        val texts = entry.fields.associate { it.key to PluginSettingValues.initialText(it) }
        assertTrue(PluginSettingsSave.of(entry.fields, texts).empty)
        // 15.0 is the same number as 15; whitespace in JSON isn't a change either.
        assertTrue(PluginSettingsSave.of(entry.fields, texts + ("interval" to "15.0") + ("shops" to """[ "a", "b" ]""")).empty)

        val save = PluginSettingsSave.of(
            entry.fields,
            texts + mapOf("region" to "us", "interval" to "2.5", "notify" to "true", "shops" to """{"a":1}""", "api_key" to " sk-new "),
        )
        assertEquals(
            mapOf(
                "region" to JsonPrimitive("us"),
                "interval" to JsonPrimitive(2.5),
                "notify" to JsonPrimitive(true),
                "shops" to JsonObject(mapOf("a" to JsonPrimitive(1L))),
            ),
            save.values,
        )
        assertEquals(mapOf("PRICE_WATCH_API_KEY" to "sk-new"), save.secrets)
        assertTrue(save.problems.isEmpty())
    }

    @Test
    fun wronglyTypedValuesAreProblemsAndNothingIsParsedFromThem() {
        val texts = entry.fields.associate { it.key to PluginSettingValues.initialText(it) } +
            mapOf("interval" to "soon", "shops" to "a, b", "region" to "mars")
        val save = PluginSettingsSave.of(entry.fields, texts)
        assertEquals(
            mapOf(
                "region" to PluginSettingProblem.NotAChoice,
                "interval" to PluginSettingProblem.NotANumber,
                "shops" to PluginSettingProblem.NotJson,
            ),
            save.problems,
        )
    }

    @Test
    fun aClearedTextSettingIsSavedEmpty() {
        val texts = entry.fields.associate { it.key to PluginSettingValues.initialText(it) } + ("note" to "")
        assertEquals(mapOf("note" to JsonPrimitive("")), PluginSettingsSave.of(entry.fields, texts).values)
    }

    @Test
    fun aListIsAJsonValue() {
        assertEquals(JsonArray(listOf(JsonPrimitive(1L))), PluginSettingValues.parse(entry.fields[4], "[1]").getOrThrow())
    }
}
