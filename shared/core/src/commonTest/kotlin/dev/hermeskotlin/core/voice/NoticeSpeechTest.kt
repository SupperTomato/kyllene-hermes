package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoticeSpeechTest {

    @Test
    fun aPickedAppsNotificationIsReadWhenEverythingAllows() {
        val settings = AppSettings(readNotificationsAloud = true, readNotificationsApps = listOf("chat.app"))
        val notice = NoticeSpeech.Notice("chat.app", "Chat", "Jane", "Running late 🏃 https://maps.example/x")
        val pocket = NoticeSpeech.Situation(screenOn = false, headphones = true, inCall = false, minuteOfDay = 12 * 60)
        assertNull(NoticeSpeech.skip(settings, notice, pocket))
        assertEquals("Chat. Jane: Running late", NoticeSpeech.phrase(notice))
        assertEquals(NoticeSpeech.Skip.Off, NoticeSpeech.skip(AppSettings(), notice, pocket))
        assertEquals(NoticeSpeech.Skip.NotChosen, NoticeSpeech.skip(settings, notice.copy(app = "other.app"), pocket))
        assertEquals(NoticeSpeech.Skip.Ongoing, NoticeSpeech.skip(settings, notice.copy(ongoing = true), pocket))
        assertEquals(NoticeSpeech.Skip.GroupSummary, NoticeSpeech.skip(settings, notice.copy(groupSummary = true), pocket))
        assertEquals(NoticeSpeech.Skip.Silent, NoticeSpeech.skip(settings, notice.copy(silent = true), pocket))
        assertEquals(NoticeSpeech.Skip.Category, NoticeSpeech.skip(settings, notice.copy(category = "call"), pocket))
        assertEquals(NoticeSpeech.Skip.OwnApp, NoticeSpeech.skip(settings, notice.copy(own = true), pocket))
        assertEquals(NoticeSpeech.Skip.ScreenOn, NoticeSpeech.skip(settings, notice, pocket.copy(screenOn = true)))
        assertEquals(NoticeSpeech.Skip.NoHeadphones, NoticeSpeech.skip(settings, notice, pocket.copy(headphones = false)))
        assertEquals(NoticeSpeech.Skip.InCall, NoticeSpeech.skip(settings, notice, pocket.copy(inCall = true)))
        assertEquals(NoticeSpeech.Skip.QuietHours, NoticeSpeech.skip(settings, notice, pocket.copy(minuteOfDay = 23 * 60)))
        assertEquals(NoticeSpeech.Skip.QuietHours, NoticeSpeech.skip(settings, notice, pocket.copy(minuteOfDay = 6 * 60)))
        // Turned off, the screen and the earphones don't matter.
        val anywhere = settings.copy(readNotificationsScreenOff = false, readNotificationsHeadphones = false, readNotificationsQuietStart = 0, readNotificationsQuietEnd = 0)
        assertNull(NoticeSpeech.skip(anywhere, notice, pocket.copy(screenOn = true, headphones = false, minuteOfDay = 23 * 60)))
    }

    @Test
    fun aNotificationIsSaidBrieflyAndOnlyOnce() {
        assertEquals("Mail. New invoice", NoticeSpeech.phrase(NoticeSpeech.Notice("m", "Mail", "Mail", "New invoice")))
        assertEquals("Mail. Jane", NoticeSpeech.phrase(NoticeSpeech.Notice("m", "Mail", "Jane", "")))
        assertEquals("", NoticeSpeech.phrase(NoticeSpeech.Notice("m", "Mail", "", "")))
        val long = NoticeSpeech.clean("word ".repeat(100))
        assertTrue(long.length <= NoticeSpeech.MAX_CHARS + 1 && long.endsWith("…"), long)
        val recent = NoticeSpeech.Recent(windowMs = 1_000)
        assertTrue(recent.fresh("k", "Hi", 0))
        assertFalse(recent.fresh("k", "Hi", 500))
        assertTrue(recent.fresh("k", "Hi again", 600))
        assertTrue(recent.fresh("k", "Hi", 2_000))
        assertTrue(NoticeSpeech.quiet(22 * 60, 7 * 60, 0))
        assertFalse(NoticeSpeech.quiet(22 * 60, 7 * 60, 12 * 60))
        assertFalse(NoticeSpeech.quiet(0, 0, 12 * 60))
    }
}
