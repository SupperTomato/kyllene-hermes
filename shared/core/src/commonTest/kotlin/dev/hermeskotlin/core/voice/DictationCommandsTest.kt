package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DictationCommandsTest {

    @Test
    fun aCommandSaidAloneIsTheCommand() {
        assertEquals(DictationCommand.Send, dictationCommand("Send."))
        assertEquals(DictationCommand.Send, dictationCommand("okay, send it"))
        assertEquals(DictationCommand.Clear, dictationCommand("Clear"))
        assertEquals(DictationCommand.NewChat, dictationCommand("New conversation!"))
        assertEquals(DictationCommand.ReadAgain, dictationCommand("read that again please"))
        assertEquals(DictationCommand.Stop, dictationCommand("Stop."))
    }

    @Test
    fun theAppsOtherLanguagesToo() {
        assertEquals(DictationCommand.Send, dictationCommand("发送。"))
        assertEquals(DictationCommand.NewChat, dictationCommand("新对话"))
        assertEquals(DictationCommand.ReadAgain, dictationCommand("再读一遍"))
        assertEquals(DictationCommand.Clear, dictationCommand("Alles löschen."))
        assertEquals(DictationCommand.Send, dictationCommand("Envoyer"))
    }

    @Test
    fun aMessageThatMentionsOneIsAMessage() {
        assertNull(dictationCommand("Send the report to the team."))
        assertNull(dictationCommand("Why did it stop?"))
        assertNull(dictationCommand("发送报告给团队"))
        assertNull(dictationCommand(""))
        assertNull(dictationCommand("please"))
    }

    @Test
    fun aTidiedReplyLosesItsWrapping() {
        assertEquals("Book a table for two.", tidiedText("  \"Book a table for two.\" "))
        assertEquals("Book a table.", tidiedText("```\nBook a table.\n```"))
        assertEquals("He said \"hi\" twice.", tidiedText("He said \"hi\" twice."))
        assertNull(tidiedText("   "))
    }
}
