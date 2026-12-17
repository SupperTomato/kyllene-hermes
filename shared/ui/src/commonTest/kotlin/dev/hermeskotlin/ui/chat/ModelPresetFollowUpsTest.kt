package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.models.ModelOption
import dev.hermeskotlin.core.models.ModelPreset
import dev.hermeskotlin.core.models.ReasoningEffort
import kotlin.test.Test
import kotlin.test.assertEquals

class ModelPresetFollowUpsTest {
    private val opus = ModelOption("opus", "anthropic", reasoning = true, fast = true)
    private val plain = ModelOption("plain", "custom")

    @Test
    fun theLevelAndSpeedFollowWhereTheChatIsntThereYet() {
        assertEquals(ReasoningEffort.High to true, presetFollowUps(ModelPreset("anthropic", "opus", "high", true), opus, ReasoningEffort.Medium, fast = false))
        assertEquals(null to null, presetFollowUps(ModelPreset("anthropic", "opus", "high", true), opus, ReasoningEffort.High, fast = true))
    }

    @Test
    fun aModelWithoutThemTakesNeither() {
        assertEquals(null to null, presetFollowUps(ModelPreset("custom", "plain", "high", true), plain, null, fast = false))
        // Off is only for models that can switch reasoning off.
        assertEquals(null to null, presetFollowUps(ModelPreset("anthropic", "opus", "none"), opus, ReasoningEffort.Medium, fast = false))
    }
}
