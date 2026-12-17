// Ported from 0-CYBERDYNE-SYSTEMS-0/hermes-bots @f29cfd08dd7c332d2337c88df591f237a2fe89d9 (MIT,
// Copyright (c) 2026 0-CYBERDYNE-SYSTEMS-0), app/src/test/java/ai/hermes/bots/ui/avatar/blobatar/. Changes: package,
// kotlin.test in place of JUnit 4, class names prefixed; the NFC case is dropped (seeds aren't NFC-normalised here).
package dev.hermeskotlin.ui.bots.blobatar

import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class Appearance3BlobatarTraitsTest {
    @Test
    fun `derived readers and clamping match upstream`() {
        val traits = BlobatarTraits(
            "alain",
            overrides = mapOf(
                "zero" to fixedTrait(0.0),
                "middle" to fixedTrait(0.5),
                "high" to fixedTrait(1.0),
                "nan" to fixedTrait(Double.NaN),
            ),
        )

        assertEquals(10.0, traits.number("zero", 10.0, 20.0), 0.0)
        assertEquals(5, traits.integer("middle", 0, 10))
        assertEquals("z", traits.pick("high", listOf("x", "y", "z")))
        assertEquals(0.0, traits("nan"), 0.0)
        assertTrue(traits.boolean("zero"))
        assertEquals(-4.0, traits.jitter("zero", 4.0), 0.0)
    }

    @Test
    fun `a narrowed list is stable seed selected and leaves neighbors unchanged`() {
        val choices = oneOfTraits(0.11, 0.825, 0.965)
        val plain = BlobatarTraits("alain")
        val narrowed = BlobatarTraits("alain", overrides = mapOf("shape" to choices))
        val withNeighbors = BlobatarTraits(
            "alain",
            overrides = mapOf("shape" to choices, "hue" to fixedTrait(0.5)),
        )

        assertEquals(0.11, narrowed("shape"), 0.0)
        assertEquals(narrowed("shape"), withNeighbors("shape"), 0.0)
        assertEquals(plain("tone"), narrowed("tone"), 0.0)
        assertNotEquals(plain("shape"), narrowed("shape"))
    }

    @Test
    fun `empty narrowing list behaves as an absent override`() {
        val plain = BlobatarTraits("alain")("shape")
        val empty = BlobatarTraits(
            "alain",
            overrides = mapOf("shape" to BlobatarTraitOverride.OneOf(emptyList())),
        )("shape")
        assertEquals(plain, empty, 0.0)
    }
}
