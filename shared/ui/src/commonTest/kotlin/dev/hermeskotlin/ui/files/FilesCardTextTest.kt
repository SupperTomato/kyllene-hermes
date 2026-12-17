package dev.hermeskotlin.ui.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FilesCardTextTest {

    @Test
    fun aShortReplyGoesOnTheCardWhole() {
        assertEquals("Hello there", filesCardText("  Hello there \n"))
    }

    @Test
    fun aLongReplyIsCutAtALineWithAnEllipsis() {
        val long = (1..2000).joinToString("\n") { "line $it" }
        val card = filesCardText(long)
        assertTrue(card.length <= FILES_CARD_MAX_CHARS + 2)
        assertTrue(card.endsWith(" …"))
        assertTrue(card.removeSuffix(" …").lines().last().startsWith("line "))
    }
}
