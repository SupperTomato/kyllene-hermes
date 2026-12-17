package dev.hermeskotlin.core.config

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Settings › Config › Chat shows 'Hermes sees my reactions' even while the config leaves it unset. */
class ReactionsSwitchTest {

    @Test
    fun theReactionsSwitchShowsEvenWhenTheConfigLeavesItUnset() {
        val chat = ConfigCatalog.sections.first { it.id == "chat" }
        val unset = ConfigCatalog.entries(chat, ConfigSchema(), JsonObject(emptyMap())).firstOrNull { it.key == "display.message_reactions" }
        assertNotNull(unset)
        assertEquals(ConfigControl.Toggle, unset.control)
        assertEquals("Hermes sees my reactions", unset.label)
        val on = ConfigCatalog.entry("display.message_reactions", ConfigSchema(), JsonObject(mapOf("display" to JsonObject(mapOf("message_reactions" to JsonPrimitive(true))))))
        assertEquals(JsonPrimitive(true), on?.value)
    }
}
