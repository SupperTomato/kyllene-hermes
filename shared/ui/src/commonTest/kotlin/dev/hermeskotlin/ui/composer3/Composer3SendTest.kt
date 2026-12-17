package dev.hermeskotlin.ui.composer3

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.ui.text.TextRange
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.composer3.COMPOSER3_ASK_INSTRUCTION
import dev.hermeskotlin.core.composer3.Composer3ChatDisplay
import dev.hermeskotlin.core.composer3.Composer3Mode
import dev.hermeskotlin.core.composer3.Composer3SavedPrompt
import dev.hermeskotlin.core.composer3.Composer3Settings
import dev.hermeskotlin.core.composer3.composer3ChatKey
import dev.hermeskotlin.core.composer3.withMode
import dev.hermeskotlin.core.composer3.withSlashUse
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.slash.SlashKind
import dev.hermeskotlin.core.slash.SlashSuggestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Composer3SendTest {
    private val gw = "https://hermes.example"

    @Test
    fun withNoModeOrTriggerTheTextGoesAsTyped() {
        val out = composer3Shape(AppSettings(), gw, null, "s1", "hello there", withAttachments = false)
        assertEquals("hello there", out.text)
        assertNull(out.display)
        assertEquals("x", composer3Shape(null, gw, null, "s1", "x", false).text)
    }

    @Test
    fun theChatsModeShapesItsMessages() {
        val key = composer3ChatKey(gw, "work", "s1")
        val settings = AppSettings(composer3 = Composer3Settings().withMode(key, Composer3Mode.Ask))
        val out = composer3Shape(settings, gw, "work", "s1", "is the disk full?", withAttachments = false)
        assertEquals("$COMPOSER3_ASK_INSTRUCTION\n\nis the disk full?", out.text)
        assertEquals("is the disk full?", out.display)
        // Another chat keeps Agent.
        assertEquals("is the disk full?", composer3Shape(settings, gw, "work", "s2", "is the disk full?", false).text)
    }

    @Test
    fun aTriggerPhraseGoesAsItsPrompt() {
        val settings = AppSettings(composer3 = Composer3Settings(savedPrompts = listOf(Composer3SavedPrompt("p", "Brief", "Give me the morning brief.", trigger = "brief me"))))
        assertEquals("Give me the morning brief.", composer3Shape(settings, gw, null, null, "Brief me.", false).text)
        // With files attached it's an ordinary message.
        assertEquals("Brief me.", composer3Shape(settings, gw, null, null, "Brief me.", true).text)
    }

    @Test
    fun theSlashListLeadsWithTheMostUsedWhileRankingIsOn() {
        val rows = listOf(
            SlashSuggestion("/help", "help", group = "Session"),
            SlashSuggestion("/model", "model", group = "Session"),
            SlashSuggestion("/usage", "usage", group = "Info"),
        )
        val used = AppSettings(composer3 = Composer3Settings().withSlashUse("work", "usage").withSlashUse("work", "usage").withSlashUse("work", "model"))
        val ranked = composer3RankSlash(rows, bare = true, used, "work")
        assertEquals(listOf("/usage", "/model", "/help"), ranked.map { it.text })
        assertEquals(listOf(COMPOSER3_MOST_USED_GROUP, COMPOSER3_MOST_USED_GROUP, "Session"), ranked.map { it.group })
        assertEquals(rows, composer3RankSlash(rows, bare = true, used.copy(composer3 = used.composer3.copy(rankSlash = false)), "work"))
        assertEquals(rows, composer3RankSlash(rows, bare = true, used, "home"))
        val options = listOf(SlashSuggestion("/model gpt", "gpt", kind = SlashKind.Option), SlashSuggestion("/model claude", "claude", kind = SlashKind.Option))
        assertEquals(options, composer3RankSlash(options, bare = false, used, "work"))
    }

    @Test
    fun aChatsDisplayChoicesGoOverTheAppsOnly() {
        val base = AppSettings(showReasoning = true, showToolActivity = true, wrapCode = false)
        val merged = base.withComposer3Display(Composer3ChatDisplay(showToolActivity = false, wrapCode = true))
        assertEquals(false, merged.showToolActivity)
        assertEquals(true, merged.wrapCode)
        assertEquals(true, merged.showReasoning)
        assertEquals(base, base.withComposer3Display(Composer3ChatDisplay()))
    }

    @Test
    fun aQuoteLeadsBackToTheMessageItCameFrom() {
        val messages = listOf(
            ChatMessage.User("u1", "what about the logs"),
            ChatMessage.Assistant("a1", "The logs  show two\nerrors in the night."),
            ChatMessage.User("u2", "> The logs show two errors in the n…\n\nwhich ones?"),
        )
        val quote = quotedLine(messages[2].let { (it as ChatMessage.User).text })!!
        assertEquals("The logs show two errors in the n", quote)
        assertEquals(1, quotedIndex(messages, 2, quote))
        assertEquals(-1, quotedIndex(messages, 1, quote))
        assertNull(quotedLine("no quote here"))
    }

    @Test
    fun aPromptGoesInWhereTheCursorIs() {
        val field = TextFieldState("Check  please")
        field.edit { selection = TextRange(6) }
        field.insertAtCursor("the NAS")
        assertEquals("Check the NAS please", field.text.toString())
        val empty = TextFieldState("")
        empty.insertAtCursor("hello")
        assertEquals("hello", empty.text.toString())
        val after = TextFieldState("Note:")
        after.edit { placeCursorAtEnd() }
        after.insertAtCursor("x")
        assertEquals("Note: x", after.text.toString())
    }
}
