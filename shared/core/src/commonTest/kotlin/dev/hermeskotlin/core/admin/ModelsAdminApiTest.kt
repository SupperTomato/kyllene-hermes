package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ModelsAdminApiTest {

    private val raw = HermesJson.parseToJsonElement(
        """{"default_preset":"duo","max_tokens":2048,"presets":{"duo":{"enabled":true,"note":"keep",
            "reference_models":[{"provider":"p1","model":"m1","reasoning_effort":"low"},{"provider":"p2","model":"m2","enabled":false}],
            "aggregator":{"provider":"p3","model":"agg"}}}}""",
    ) as JsonObject

    @Test
    fun presetsAreReadWithTheirSlots() {
        val config = MoaConfig.parseMoa(raw)
        assertEquals("duo", config.defaultPreset)
        val preset = config.presets.single()
        assertEquals(listOf("m1", "m2"), preset.references.map { it.model })
        assertFalse(preset.references[1].enabled)
        assertEquals(MoaSlot("p3", "agg"), preset.aggregator)
    }

    @Test
    fun anEditKeepsWhatItDidNotChange() {
        val config = MoaConfig.parseMoa(raw)
        val preset = config.presets.single()
        val next = config.with(preset.copy(references = preset.references.take(1).map { it.copy(model = "m1b") }))
        assertEquals(JsonPrimitive(2048), next.raw["max_tokens"])
        val saved = (next.raw["presets"] as JsonObject)["duo"] as JsonObject
        assertEquals(JsonPrimitive("keep"), saved["note"])
        val ref = (saved["reference_models"] as JsonArray).single() as JsonObject
        assertEquals(JsonPrimitive("m1b"), ref["model"])
        assertEquals(JsonPrimitive("low"), ref["reasoning_effort"])
    }

    @Test
    fun overridesAreListedWithoutProviderDefaults() {
        val config = HermesJson.parseToJsonElement(
            """{"model_overrides":{"custom":{"_default":{"supports_vision":true},"route/a":{"supports_vision":true,"supports_tools":false}}}}""",
        ) as JsonObject
        assertEquals(listOf(ModelCapabilityOverride("custom", "route/a", vision = true, tools = false)), modelOverrides(config))
        assertEquals(emptyList(), modelOverrides(JsonObject(emptyMap())))
    }
}
