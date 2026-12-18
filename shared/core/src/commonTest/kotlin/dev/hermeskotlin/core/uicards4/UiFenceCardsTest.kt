package dev.hermeskotlin.core.uicards4

import kotlin.test.*

class UiFenceCardsTest {
    @Test fun cardActionsAndFields() {
        val node = assertNotNull(UiFenceCards.parseOrNull("""[{"type":"button","label":"Refresh","action":{"kind":"send","event":"Refresh the estimate"}}]"""))
        val button = node.children.single()
        val send = assertIs<UiCardAction.Send>(button.action())
        assertEquals("Refresh the estimate\n- Seats: 12", UiFenceCards.sendText(send, button, listOf("Seats" to "12")))
    }

    @Test fun untrustedInputFailsClosed() {
        for (source in listOf("null", "{", "[]".repeat(65_000), "{}", """{"type":"unrecognised"}""")) {
            assertNull(UiFenceCards.parseOrNull(source))
        }
        assertNull(UiFenceCards.safeOpen("javascript:alert(1)"))
        assertNull(UiFenceCards.safeOpen("https://fixture.example/\npath"))
    }

    @Test fun bundledSkillHasAValidDescription() {
        assertTrue(UiCardsSkill.DESCRIPTION.length <= 60)
        assertEquals(UiCardsSkill.VERSION, UiCardsSkill.versionOf(UiCardsSkill.CONTENT))
    }
}
