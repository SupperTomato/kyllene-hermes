package dev.hermeskotlin.core.models

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModelsUsagePickerTest {

    private fun parse(json: String) = ModelCatalog.parse(Json.parseToJsonElement(json) as JsonObject)

    private val catalog = parse(
        """{"providers":[{"slug":"magpie","name":"Magpie","models":["big","small","plain"],"capabilities":{
            "big":{"reasoning":true,"can_disable_reasoning":true,"reasoning_efforts":["none","low","high"]},
            "small":{"reasoning":true,"reasoning_efforts":["low","medium"]},
            "plain":{"reasoning":true}
        }}]}""",
    )

    @Test
    fun aModelOffersOnlyTheLevelsItDeclares() {
        assertEquals(listOf("none", "low", "high"), ReasoningEffort.choicesFor(catalog.find("magpie", "big")).map { it.wire })
        assertEquals(listOf("low", "medium"), ReasoningEffort.choicesFor(catalog.find("magpie", "small")).map { it.wire })
    }

    @Test
    fun aModelThatDeclaresNothingKeepsEveryLevel() {
        assertEquals(ReasoningEffort.entries - ReasoningEffort.Off, ReasoningEffort.choicesFor(catalog.find("magpie", "plain")))
        val odd = ModelOption("x", "p", reasoning = true, reasoningEfforts = listOf("turbo"))
        assertEquals(ReasoningEffort.entries - ReasoningEffort.Off, ReasoningEffort.choicesFor(odd))
    }

    @Test
    fun aTypedIdIsOfferedOnTheScopedOrChatProvider() {
        assertEquals(ModelOption("route/fast-1", "magpie"), catalog.customModelCandidate(" route/fast-1 ", PickerScope.All, "magpie"))
        assertEquals("magpie", catalog.customModelCandidate("x1", PickerScope.Provider("magpie"), null)?.provider)
        assertNull(catalog.customModelCandidate("BIG", PickerScope.All, "magpie"), "already listed")
        assertNull(catalog.customModelCandidate("two words", PickerScope.All, "magpie"))
        assertNull(catalog.customModelCandidate("x1", PickerScope.All, "nowhere"))
    }

    @Test
    fun aUsedCustomIdShowsAsARowUnderItsProvider() {
        val keys = emptyList<String>().withCustomModel(ModelOption("route/fast-1", "magpie"), catalog)
        assertEquals(listOf("magpie/route/fast-1"), keys)
        val merged = catalog.withCustomModels(keys + "gone/x" + "magpie/big")
        assertEquals(listOf("big", "small", "plain", "route/fast-1"), merged.providers.single().models.map { it.id })
    }
}
