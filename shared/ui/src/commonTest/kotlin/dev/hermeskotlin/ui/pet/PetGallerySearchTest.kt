package dev.hermeskotlin.ui.pet

import dev.hermeskotlin.core.pet.PetChoice
import kotlin.test.Test
import kotlin.test.assertEquals

/** The gallery's search: a name or a slug holds the words typed. */
class PetGallerySearchTest {

    private fun pet(name: String, slug: String) = PetChoice(slug = slug, displayName = name, installed = true, spritesheetUrl = "", generated = false)

    private val gallery = listOf(pet("Shiba", "shiba"), pet("小助手", "assistant"), pet("Pebble", "pebble"))

    @Test
    fun anEmptyQueryKeepsEveryPetInTheGatewaysOrder() {
        assertEquals(gallery, gallery.petGalleryMatching(""))
        assertEquals(gallery, gallery.petGalleryMatching("   "))
    }

    @Test
    fun aNameOrASlugHoldsTheWordsTyped() {
        assertEquals(listOf(gallery[0]), gallery.petGalleryMatching("shib"))
        assertEquals(listOf(gallery[1]), gallery.petGalleryMatching("小助"))
        assertEquals(listOf(gallery[1]), gallery.petGalleryMatching("assist"))
        assertEquals(emptyList(), gallery.petGalleryMatching("cat"))
        assertEquals(listOf(gallery[0]), gallery.petGalleryMatching("  SHIBA "))
    }
}
