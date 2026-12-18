package dev.hermeskotlin.ui.chatextras4

import dev.hermeskotlin.core.slash.SlashCatalog
import dev.hermeskotlin.core.slash.SlashKind
import dev.hermeskotlin.core.slash.SlashSuggestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatExtras4UiLogicTest {
    private val catalog = SlashCatalog(
        suggestions = listOf(
            SlashSuggestion("/fixture-skill", "fixture-skill", kind = SlashKind.Skill),
            SlashSuggestion("/restart", "restart"),
        ),
        canon = mapOf("/rs" to "/restart"),
    )

    @Test
    fun theCatalogueNamesItsCommandsAndSkills() {
        assertEquals(setOf("fixture-skill", "restart", "rs"), commandNamesOf(catalog))
        assertTrue(isKnownCommand("compress", null), "answered by this app")
        assertTrue(isKnownCommand("Fixture-Skill", catalog))
        assertFalse(isKnownCommand("nonsense", catalog))
    }

    @Test
    fun theComposerMarksOnlyAKnownLeadingCommand() {
        val names = commandNamesOf(catalog)
        assertEquals(0 until 8, commandToken("/restart now", names))
        assertEquals(0 until 9, commandToken("/compress", emptySet()))
        assertNull(commandToken("/v1/limits", names))
        assertNull(commandToken("/nonsense", names))
        assertNull(commandToken("run /restart", names))
        assertNull(commandToken("", names))
    }

    @Test
    fun videoFactsReadPlainly() {
        assertEquals("1:05", formatSeconds(65))
        assertTrue(VideoCapture(null, 3, 200_000_000).tooLarge)
        assertFalse(VideoCapture(null, 3, 2_000_000).tooLarge)
    }

    @Test
    fun receiptTimesAreShortened() {
        assertEquals("2026-12-19 07:00", receiptTime("2026-12-19T07:00:00+00:00"))
        assertEquals("tomorrow", receiptTime("tomorrow"))
    }
}
