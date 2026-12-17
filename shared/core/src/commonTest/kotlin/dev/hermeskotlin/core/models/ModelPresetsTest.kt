package dev.hermeskotlin.core.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModelPresetsTest {
    private val opus = ModelOption("claude-opus-5-5", "anthropic", reasoning = true, fast = true)
    private val local = ModelOption("qwen-local", "custom:lan")

    @Test
    fun aPresetHoldsOnlyWhatTheModelTakes() {
        assertEquals(ModelPreset("anthropic", "claude-opus-5-5", "high", true), presetOf(opus, ReasoningEffort.High, fast = true))
        assertEquals(ModelPreset("custom:lan", "qwen-local", null, null), presetOf(local, ReasoningEffort.High, fast = true))
        assertNull(presetOf(null, ReasoningEffort.High, fast = false))
    }

    @Test
    fun theLabelNamesModelLevelAndSpeed() {
        assertEquals("${displayModelName("claude-opus-5-5")} · High · Fast", ModelPreset("anthropic", "claude-opus-5-5", "high", true).label())
        assertEquals(displayModelName("qwen-local"), ModelPreset("custom:lan", "qwen-local").label())
    }

    @Test
    fun savingMovesARepeatToTheEndAndKeepsTheNewest() {
        val a = ModelPreset("p", "a")
        val b = ModelPreset("p", "b")
        assertEquals(listOf(b, a), listOf(a, b).withPreset(a))
        val many = (1..ModelPreset.MAX).map { ModelPreset("p", "m$it") }
        val more = many.withPreset(ModelPreset("p", "new"))
        assertEquals(ModelPreset.MAX, more.size)
        assertEquals("m2", more.first().model)
        assertEquals(listOf(b), listOf(a, b).withoutPreset(a))
    }
}
