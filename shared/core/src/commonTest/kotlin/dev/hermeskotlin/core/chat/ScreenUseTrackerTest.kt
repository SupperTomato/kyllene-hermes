package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.notify3.Notify3Policy
import dev.hermeskotlin.core.notify3.Notify3Verdict
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.screenUseTold
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenUseTrackerTest {

    private fun chat(vararg tools: ToolActivity, id: String = "s1") =
        ChatState(storedSessionId = id, messages = listOf(ChatMessage.Assistant(key = "a", tools = tools.toList(), streaming = true)))

    private fun tool(id: String, name: String, running: Boolean = true) = ToolActivity(id = id, name = name, running = running)

    @Test
    fun browserAndScreenToolsAreToldApart() {
        assertEquals(ScreenUseKind.Browser, screenUseKind("browser_navigate"))
        assertEquals(ScreenUseKind.Screen, screenUseKind("computer_use"))
        assertNull(screenUseKind("terminal"))
        assertNull(screenUseKind(null))
    }

    @Test
    fun aScreenToolStartedLiveIsToldOncePerBotPerWindow() {
        val tracker = ScreenUseTracker(windowMs = 1_000)
        // What the chat already holds when first seen is history.
        assertNull(tracker.next(chat(tool("t0", "browser_click")), "ada", 0))
        val notice = tracker.next(chat(tool("t0", "browser_click"), tool("t1", "browser_navigate")), "ada", 10)
        assertEquals(ScreenUseNotice("ada", ScreenUseKind.Browser, "t1", "s1"), notice)
        // Same tool again, another one inside the window: nothing.
        assertNull(tracker.next(chat(tool("t1", "browser_navigate"), tool("t2", "computer_use")), "ada", 20))
        // After the window: told again.
        assertEquals(ScreenUseKind.Screen, tracker.next(chat(tool("t3", "computer_use")), "ada", 2_000)?.kind)
        // Another tool never is.
        assertNull(tracker.next(chat(tool("t4", "terminal")), "ada", 5_000))
    }

    @Test
    fun anotherChatStartsOverAsHistory() {
        val tracker = ScreenUseTracker(windowMs = 0)
        tracker.next(chat(id = "s1"), null, 0)
        assertNull(tracker.next(chat(tool("t1", "browser_click"), id = "s2"), null, 1))
        assertEquals("t2", tracker.next(chat(tool("t1", "browser_click"), tool("t2", "browser_type"), id = "s2"), null, 2)?.toolId)
    }

    @Test
    fun theNoticeIsOnInTheChatAndItsNotificationOffByDefault() {
        val settings = AppSettings()
        assertTrue(settings.screenUseTold("ada"))
        assertFalse(settings.copy(roomsBots = settings.roomsBots.copy(screenUseQuietBots = setOf("ada"))).screenUseTold("ada"))
        assertEquals(Notify3Verdict.Drop, Notify3Policy.decide(settings, Notify3Kind.ScreenUse, 600))
        val on = settings.copy(roomsBots = settings.roomsBots.copy(notifyScreenUse = true))
        assertEquals(Notify3Verdict.Post, Notify3Policy.decide(on, Notify3Kind.ScreenUse, 600))
    }
}
