package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.designsystem.components.ReplyMarkdown
import dev.hermeskotlin.ui.markdown3.markdown3SessionTarget
import dev.hermeskotlin.ui.settings.Markdown3RuleProblem
import dev.hermeskotlin.ui.settings.markdown3RuleProblem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Markdown3HostTest {

    @Test
    fun aRuleNeedsAPatternThatCompilesAndAnHttpsAddress() {
        assertNull(markdown3RuleProblem("ENG-[0-9]+", "https://tracker.example/$0"))
        assertEquals(Markdown3RuleProblem.Pattern, markdown3RuleProblem("ENG-(", "https://tracker.example/$0"))
        assertEquals(Markdown3RuleProblem.Pattern, markdown3RuleProblem("x*", "https://tracker.example/$0"))
        assertEquals(Markdown3RuleProblem.Address, markdown3RuleProblem("ENG-[0-9]+", "http://tracker.example/$0"))
        assertEquals(Markdown3RuleProblem.Empty, markdown3RuleProblem("", ""))
    }

    @Test
    fun aSessionChipOpensItsChatInItsProfile() {
        val link = ReplyMarkdown.linkSessionRefs("@session:work/20260101_abc").substringAfter("](").removeSuffix(")")
        assertEquals("work" to "20260101_abc", markdown3SessionTarget(link))
        val launch = ReplyMarkdown.linkSessionRefs("@session:default/abc").substringAfter("](").removeSuffix(")")
        assertEquals(null to "abc", markdown3SessionTarget(launch))
        assertNull(markdown3SessionTarget("https://example.com"))
    }
}
