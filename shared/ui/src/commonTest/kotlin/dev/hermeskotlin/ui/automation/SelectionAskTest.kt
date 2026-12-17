package dev.hermeskotlin.ui.automation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SelectionAskTest {

    @Test
    fun aPickedActionPutsTheSelectionIntoItsPrompt() {
        assertEquals(
            "Explain this:\n\nquantum entanglement",
            selectionPrompt(SelectionAction.Explain, "Explain this:\n\n%1\$s", "  quantum entanglement \n", "English"),
        )
    }

    @Test
    fun translateNamesThePhonesLanguage() {
        assertEquals(
            "Übersetze das in meine Sprache (Deutsch):\n\nGood morning",
            selectionPrompt(SelectionAction.Translate, "Übersetze das in meine Sprache (%2\$s):\n\n%1\$s", "Good morning", "Deutsch"),
        )
    }

    @Test
    fun aSelectionHoldingAPlaceholderStaysAsItWas() {
        assertEquals(
            "Summarise this:\n\nprintf(\"%2\$s\")",
            selectionPrompt(SelectionAction.Summarise, "Summarise this:\n\n%1\$s", "printf(\"%2\$s\")", "English"),
        )
    }

    @Test
    fun askAboutQuotesEveryLineForAQuestionBelow() {
        assertEquals("> first line\n> second line\n\n", selectionPrompt(SelectionAction.AskAbout, "", "first line\nsecond line", "English"))
    }

    @Test
    fun onlyAskAboutWaitsForTheUser() {
        assertFalse(SelectionAction.AskAbout.sends)
        assertTrue(SelectionAction.entries.filter { it != SelectionAction.AskAbout }.all { it.sends })
    }

    @Test
    fun aWholePageGoesAsItsFirstPart() {
        val prompt = selectionPrompt(SelectionAction.Explain, "%1\$s", "x".repeat(SELECTION_ASK_MAX + 500), "English")
        assertEquals(SELECTION_ASK_MAX, prompt.length)
    }

    @Test
    fun theTaskerWaitIsANumberWithinItsBounds() {
        assertEquals(90, taskerTimeoutFrom(" 90 ", 60))
        assertEquals(5, taskerTimeoutFrom("1", 60))
        assertEquals(1800, taskerTimeoutFrom("99999", 60))
        assertEquals(60, taskerTimeoutFrom("soon", 60))
    }
}
